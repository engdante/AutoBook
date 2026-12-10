package app.ownapps.speech

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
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

/**
 * The Kokoro voices the apps offer: those rated best by the Kokoro authors (the owner wanted a short
 * list, 2026-12-10). [VOICES] stays complete because the ids are the speaker ids in voices.bin.
 */
val KOKORO_VOICES: List<Voice> = listOf("af_heart", "af_bella", "af_nicole", "am_michael", "am_fenrir", "bf_emma", "bm_george")
    .map { code -> VOICES.first { it.code == code } }

/** [id] if it is offered, else the default voice (settings saved before the list was shortened). */
fun offeredKokoroVoice(id: Int): Int = if (KOKORO_VOICES.any { it.id == id }) id else DEFAULT_VOICE_ID

const val DEFAULT_VOICE_ID = 3 // af_heart

/** A loaded TTS model. Not thread-safe: each user (player, exporter) owns its own instance. */
interface SpeechEngine {
    val sampleRate: Int
    fun release()
}

/**
 * Kokoro 82M v1.0 (sherpa-onnx export) from [dir]: [modelFile] (model.onnx = fp32, the faster one on
 * phone CPUs; model.int8.onnx), voices.bin, tokens.txt and, if present, the misaki lexicons
 * lexicon-us-en.txt / lexicon-gb-en.txt (better pronunciation than plain espeak).
 */
class KokoroEngine(context: Context, val dir: File, val modelFile: String, val threads: Int) : SpeechEngine {
    private val tts: OfflineTts
    /** Codepoints the model has an embedding for. */
    private val vocabulary: Set<Int>

    init {
        Espeak.init(context)
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = File(dir, modelFile).absolutePath,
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
        Log.i("KokoroEngine", "Loaded ${dir.name}/$modelFile with $threads threads in ${System.currentTimeMillis() - t0} ms")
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
        return tts.generateWithConfig("", cfg).samples
    }

    override fun release() = tts.release()
}
