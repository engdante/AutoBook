package com.audiobook.reader.tts

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsPocketModelConfig
import java.io.File

data class Voice(val id: Int, val code: String, val name: String, val accent: String, val gender: String) {
    val isBritish get() = code.startsWith("b")
    /** espeak-ng voice used to turn text into phonemes. */
    val phonemeLang get() = if (isBritish) "en" else "en-us" // espeak-ng voice files: "en" is British English
    val label get() = "$name · $accent $gender"
}

/** English speakers of Kokoro v1.0 (speaker ids 0..27 of the multi-lang voices.bin). */
val VOICES: List<Voice> = listOf(
    "af_alloy", "af_aoede", "af_bella", "af_heart", "af_jessica", "af_kore", "af_nicole",
    "af_nova", "af_river", "af_sarah", "af_sky", "am_adam", "am_echo", "am_eric", "am_fenrir",
    "am_liam", "am_michael", "am_onyx", "am_puck", "am_santa", "bf_alice", "bf_emma",
    "bf_isabella", "bf_lily", "bm_daniel", "bm_fable", "bm_george", "bm_lewis",
).mapIndexed { i, code ->
    Voice(
        id = i,
        code = code,
        name = code.substringAfter('_').replaceFirstChar { it.uppercase() },
        accent = if (code[0] == 'b') "British" else "American",
        gender = if (code[1] == 'f') "female" else "male",
    )
}

/** Voices rated best by the Kokoro authors come first in the picker. */
val RECOMMENDED_VOICES = setOf("af_heart", "af_bella", "am_michael", "am_fenrir", "bf_emma", "bm_george", "af_nicole")

const val DEFAULT_VOICE_ID = 3 // af_heart

/** A loaded TTS model. Not thread-safe: each user (player, exporter) owns its own instance. */
interface SpeechEngine {
    val sampleRate: Int
    fun release()
}

class KokoroEngine(context: Context, val variant: ModelVariant, val threads: Int) : SpeechEngine {
    private val dir = ModelManager.dir(variant)
    private val tts: OfflineTts
    /** Codepoints the model has an embedding for. */
    private val vocabulary: Set<Int>

    init {
        Espeak.init(context)
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = File(dir, variant.modelFile).absolutePath,
                    voices = File(dir, "voices.bin").absolutePath,
                    tokens = File(dir, "tokens.txt").absolutePath,
                ),
                numThreads = threads,
                debug = false,
                provider = "cpu",
            ),
            maxNumSentences = 1,
            silenceScale = 0.2f,
        )
        val t0 = System.currentTimeMillis()
        tts = OfflineTts(assetManager = null, config = config)
        vocabulary = File(dir, "tokens.txt").readLines().mapNotNull { line ->
            val sp = line.lastIndexOf(' ')
            if (sp <= 0) null else line.substring(0, sp).codePointAt(0)
        }.toSet()
        Log.i("KokoroEngine", "Loaded ${variant.key} with $threads threads in ${System.currentTimeMillis() - t0} ms")
    }

    override val sampleRate: Int get() = tts.sampleRate()

    /** Misaki-style phonemes when the lexicon is installed, plain espeak otherwise. */
    fun phonemes(text: String, voice: Voice): Array<IntArray> {
        val g2p = Lexicons.get(dir, voice.isBritish)
        if (g2p == null) return Espeak.codepoints(text, voice.phonemeLang)
        val cps = g2p(text).codePoints().filter { it in vocabulary }.toArray()
        return if (cps.isEmpty()) emptyArray() else arrayOf(cps)
    }

    /** Mono float PCM at [sampleRate]. */
    fun synthesize(text: String, voice: Voice, speed: Float): FloatArray {
        val phonemes = phonemes(text, voice)
        if (phonemes.isEmpty()) return FloatArray(0)
        val cfg = GenerationConfig(silenceScale = 0.2f, speed = speed, sid = voice.id, phonemeCodepoints = phonemes)
        val out = tts.generateWithConfig("", cfg).samples
        return out
    }

    override fun release() = tts.release()
}

/**
 * Kyutai Pocket TTS: a larger, slower model that clones the voice of a short reference recording.
 * Used for MP3 export, where speed matters less than quality.
 */
class PocketEngine(val threads: Int, private val reference: FloatArray, private val referenceRate: Int) : SpeechEngine {
    private val dir = PocketModel.dir
    private val tts: OfflineTts

    init {
        fun f(name: String) = File(dir, name).absolutePath
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                pocket = OfflineTtsPocketModelConfig(
                    lmFlow = f(PocketModel.file("lm_flow")),
                    lmMain = f(PocketModel.file("lm_main")),
                    encoder = f("encoder.onnx"),
                    decoder = f(PocketModel.file("decoder")),
                    textConditioner = f("text_conditioner.onnx"),
                    vocabJson = f("vocab.json"),
                    tokenScoresJson = f("token_scores.json"),
                ),
                numThreads = threads,
                debug = false,
                provider = "cpu",
            ),
        )
        val t0 = System.currentTimeMillis()
        tts = OfflineTts(assetManager = null, config = config)
        Log.i("PocketEngine", "Loaded with $threads threads in ${System.currentTimeMillis() - t0} ms, sr=${tts.sampleRate()}")
    }

    override val sampleRate: Int get() = tts.sampleRate()

    /** [steps]: flow-matching steps; more is slower and a little cleaner (5 is the default). */
    fun synthesize(text: String, steps: Int = 5): FloatArray {
        val cfg = GenerationConfig(
            referenceAudio = reference,
            referenceSampleRate = referenceRate,
            numSteps = steps,
        )
        return tts.generateWithConfig(normalize(text), cfg).samples
    }

    companion object {
        private val HEADING_NUM = Regex("""\b(Chapter|Book|Part|Volume|Act|Scene|Section|Canto|Stave|Adventure)\s+([MDCLXVI]+)\b""")

        /**
         * Pocket TTS reads raw text and stumbles on ALL-CAPS headings and Roman numerals ("CHAPTER II.")
         * and on very short inputs, so headings are turned into plain words.
         */
        fun normalize(text: String): String {
            val letters = text.filter { it.isLetter() }
            var t = if (letters.length >= 3 && letters.count { it.isUpperCase() } > letters.length * 0.7)
                text.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
                    .replace(Regex("""\b([IVXLCDM]+)\b""", RegexOption.IGNORE_CASE)) { it.value.uppercase() }
            else text
            t = HEADING_NUM.replace(t) { m ->
                val n = MisakiG2P.romanValue(m.groupValues[2])
                if (n > 0) m.groupValues[1] + " " + MisakiG2P.cardinal(n).replaceFirstChar { it.uppercase() } + "." else m.value
            }.replace("..", ".")
            // A full stop at the end gives the model a clear place to stop.
            if (t.isNotEmpty() && t.last().isLetterOrDigit()) t += "."
            return t
        }
    }

    override fun release() = tts.release()
}

/** The player's Kokoro instance. Used from the player's TTS thread only. */
object TtsEngine {
    private var engine: KokoroEngine? = null

    val sampleRate: Int get() = engine?.sampleRate ?: 24000

    fun isLoaded(v: ModelVariant) = engine?.variant == v

    fun load(context: Context, v: ModelVariant, threads: Int = 4) {
        val e = engine
        if (e != null && e.variant == v && e.threads == threads) return
        release()
        engine = KokoroEngine(context, v, threads)
    }

    /** Loads the lexicon for [voice] ahead of the first sentence. */
    fun warmUp(voice: Voice) {
        engine?.phonemes("Hello.", voice)
    }

    fun release() {
        engine?.release()
        engine = null
    }

    fun synthesize(text: String, voice: Voice, speed: Float): FloatArray =
        (engine ?: throw IllegalStateException("Voice model not loaded")).synthesize(text, voice, speed)
}
