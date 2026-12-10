package app.ownapps.speech

import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsPocketModelConfig
import java.io.File

/**
 * Kyutai Pocket TTS (sherpa-onnx export) from [dir]: a larger, slower model that clones the voice of a
 * short reference recording ([reference] mono PCM at [referenceRate]). The storyteller voice of Ф5.
 */
class PocketEngine(
    val dir: File,
    val threads: Int,
    private val reference: FloatArray,
    private val referenceRate: Int,
) : SpeechEngine {
    private val tts: OfflineTts

    init {
        fun f(name: String) = File(dir, name).absolutePath
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                pocket = OfflineTtsPocketModelConfig(
                    lmFlow = f(file(dir, "lm_flow")),
                    lmMain = f(file(dir, "lm_main")),
                    encoder = f("encoder.onnx"),
                    decoder = f(file(dir, "decoder")),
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

    override fun release() = tts.release()

    companion object {
        /** Files a Pocket TTS folder must have. */
        val REQUIRED = listOf(
            "lm_flow.onnx", "lm_main.onnx", "encoder.onnx", "decoder.onnx",
            "text_conditioner.onnx", "vocab.json", "token_scores.json",
        )

        /** Uses the int8 build of a component when it is present (smaller), else full precision. */
        fun file(dir: File, base: String) = if (File(dir, "$base.int8.onnx").isFile) "$base.int8.onnx" else "$base.onnx"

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
}
