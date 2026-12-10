package app.ownapps.speech

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File

/**
 * Voices that are fast on any phone (MODELS.md, Redmi Note 9S: Piper RTF ~0.19, Kitten micro ~0.57,
 * Kokoro 1.5). Each voice is one speaker of a small model; the model comes from model-manager
 * ([modelId] in the app's catalog).
 */
data class LightVoice(
    /** Stable key for settings. */
    val key: String,
    val name: String,
    val accent: String,
    val gender: String,
    val modelId: String,
    val kind: Kind,
    val modelFile: String,
    /** Speaker of a multi-speaker model. */
    val sid: Int = 0,
    /** Multiplied with the user's speed (some voices read slowly). */
    val speedFactor: Float = 1f,
    /** espeak-ng voice for the phonemes, as in the Piper voice's .onnx.json. */
    val espeakVoice: String = "en-us",
    /** Shown in the app's credits (CC BY needs it). */
    val credit: String,
) {
    enum class Kind { PIPER, KITTEN }

    val label get() = "$name · $accent $gender"
}

/**
 * Chosen by ear on the Redmi (2026-12-10). The British male "Oliver" (Piper aru) was dropped
 * before the first release: the sherpa-onnx export is fine-tuned from lessac, whose licence is
 * not clear for an app in a store, and one voice is not worth that risk.
 */
val LIGHT_VOICES: List<LightVoice> = listOf(
    LightVoice("kristin", "Kristin", "American", "female", "piper-kristin", LightVoice.Kind.PIPER,
        "en_US-kristin-medium.onnx", espeakVoice = "en",
        credit = "Kristin: Piper voice by Bryce Beattie, recordings from LibriVox (public domain)"),
    LightVoice("bryce", "Bryce", "American", "male", "piper-bryce", LightVoice.Kind.PIPER,
        "en_US-bryce-medium.onnx", speedFactor = 1.2f, espeakVoice = "en",
        credit = "Bryce: Piper voice by Bryce Beattie (public domain)"),
    LightVoice("kitten-5", "Lily", "American", "female", "kitten-micro", LightVoice.Kind.KITTEN,
        "model.onnx", sid = 5,
        credit = "Lily: Kitten TTS micro v0.8 by KittenML (Apache 2.0)"),
)

fun lightVoice(key: String?): LightVoice? = LIGHT_VOICES.firstOrNull { it.key == key }

/**
 * A Piper (VITS) or Kitten model from [dir]. sherpa-onnx 2.x has no espeak inside, so the phonemes
 * come from piper-phonemize ([Espeak]) like for Kokoro. Not thread-safe.
 */
class LightEngine(context: Context, val dir: File, val kind: LightVoice.Kind, val modelFile: String, val threads: Int) : SpeechEngine {
    private val tts: OfflineTts

    init {
        Espeak.init(context)
        val model = File(dir, modelFile).absolutePath
        val tokens = File(dir, "tokens.txt").absolutePath
        val cfg = when (kind) {
            LightVoice.Kind.PIPER -> OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(model = model, tokens = tokens),
                numThreads = threads, debug = false, provider = "cpu")
            LightVoice.Kind.KITTEN -> OfflineTtsModelConfig(
                kitten = OfflineTtsKittenModelConfig(model = model, voices = File(dir, "voices.bin").absolutePath, tokens = tokens),
                numThreads = threads, debug = false, provider = "cpu")
        }
        val t0 = System.currentTimeMillis()
        tts = OfflineTts(assetManager = null, config = OfflineTtsConfig(model = cfg, maxNumSentences = 1, silenceScale = 0.2f))
        Log.i("LightEngine", "Loaded ${dir.name}/$modelFile with $threads threads in ${System.currentTimeMillis() - t0} ms")
    }

    override val sampleRate: Int get() = tts.sampleRate()

    /**
     * Mono float PCM at [sampleRate]. Small Piper/Kitten models hardly pause at a comma and run
     * through a sentence in one breath, so the text is cut at , ; : and dashes ([Clauses]), each part
     * is spoken on its own and a narrator's pause goes between them (shorter at a higher [speed]).
     */
    fun synthesize(text: String, voice: LightVoice, speed: Float): FloatArray {
        val sr = sampleRate
        val parts = Clauses.split(text)
        val out = ArrayList<FloatArray>(parts.size * 2)
        for ((i, part) in parts.withIndex()) {
            val phonemes = Espeak.codepoints(part.text, voice.espeakVoice)
            if (phonemes.isEmpty()) continue
            val cfg = GenerationConfig(silenceScale = 0.2f, speed = speed * voice.speedFactor, sid = voice.sid, phonemeCodepoints = phonemes)
            val pcm = tts.generateWithConfig("", cfg).samples
            val last = i == parts.size - 1
            // inside the sentence: cut the model's own silence and put the clause pause instead
            out += if (last) pcm else Clauses.trimEnd(pcm, sr)
            if (!last) out += FloatArray((sr * part.pauseMs / 1000f / speed).toInt())
        }
        val all = FloatArray(out.sumOf { it.size })
        var pos = 0
        for (a in out) { a.copyInto(all, pos); pos += a.size }
        return all
    }
    override fun release() = tts.release()

    companion object {
        /** Fast on every phone measured: 2 threads (more only adds waiting on the little cores). */
        const val DEFAULT_THREADS = 2
    }
}

/** Splits a sentence where a narrator takes a short breath. Pure Kotlin, unit-tested. */
object Clauses {
    data class Part(val text: String, val pauseMs: Int)

    /** A part with fewer words is joined to the next one ("and then, if I like…" stays one breath). */
    private const val MIN_WORDS = 3

    // , ; : (not inside numbers like 1,000 or 10:30), dashes, and "..." / "…" inside a sentence
    private val BREAK = Regex("""(?<!\d)[,;:](?!\d)|\s*[—–]\s*|\s+-\s+|\.\.\.(?=\s)|…(?=\s)""")

    fun pauseFor(mark: String): Int = when (mark.trim()) {
        "," -> 200
        ";" -> 300
        ":" -> 320
        "...", "…" -> 380
        else -> 260 // dashes
    }

    fun split(text: String): List<Part> {
        val raw = ArrayList<Part>()
        var start = 0
        for (m in BREAK.findAll(text)) {
            val end = m.range.last + 1
            val mark = m.value.trim()
            // keep the comma/colon with its words (the model gives it a falling or rising end);
            // a dash is replaced by the pause
            val piece = (text.substring(start, m.range.first) + if (mark in setOf(",", ";", ":", "...", "…")) mark else "").trim()
            if (piece.isNotEmpty()) raw += Part(piece, pauseFor(mark))
            start = end
        }
        val tail = text.substring(start).trim()
        if (tail.isNotEmpty()) raw += Part(tail, 0)
        if (raw.isEmpty()) return listOf(Part(text.trim(), 0))
        // join parts that are too short to stand alone with the next one (keeps "Oh, dear" natural)
        val out = ArrayList<Part>()
        var carry: Part? = null
        for (p in raw) {
            val cur = carry?.let { Part(it.text + " " + p.text, p.pauseMs) } ?: p
            carry = if (words(cur.text) < MIN_WORDS && p !== raw.last()) cur else { out += cur; null }
        }
        carry?.let { out += it }
        return out.mapIndexed { i, p -> if (i == out.size - 1) p.copy(pauseMs = 0) else p }
    }

    private fun words(s: String) = s.split(' ').count { it.any(Char::isLetterOrDigit) }

    /** Removes the silence after the last sound, keeping 30 ms, with a 5 ms fade. */
    fun trimEnd(pcm: FloatArray, sampleRate: Int, threshold: Float = 0.004f): FloatArray {
        var last = pcm.size - 1
        while (last >= 0 && kotlin.math.abs(pcm[last]) < threshold) last--
        if (last < 0) return FloatArray(0)
        val to = (last + 1 + sampleRate * 30 / 1000).coerceAtMost(pcm.size)
        val out = if (to == pcm.size) pcm.copyOf() else pcm.copyOfRange(0, to)
        val fade = minOf(sampleRate / 200, out.size)
        for (i in 0 until fade) out[out.size - 1 - i] *= i.toFloat() / fade
        return out
    }
}