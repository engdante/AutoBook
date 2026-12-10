package app.ownapps.speech

import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import java.io.File

/** Moonshine Tiny (English, int8, sherpa-onnx export) speech recognition from a model folder. */
object Moonshine {
    /** Files of csukuangfj/sherpa-onnx-moonshine-tiny-en-int8. */
    val FILES = listOf("preprocess.onnx", "encode.int8.onnx", "uncached_decode.int8.onnx", "cached_decode.int8.onnx", "tokens.txt")

    fun recognizer(dir: File, threads: Int): OfflineRecognizer {
        fun f(name: String) = File(dir, name).absolutePath
        val config = OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                moonshine = OfflineMoonshineModelConfig(
                    preprocessor = f("preprocess.onnx"),
                    encoder = f("encode.int8.onnx"),
                    uncachedDecoder = f("uncached_decode.int8.onnx"),
                    cachedDecoder = f("cached_decode.int8.onnx"),
                ),
                tokens = f("tokens.txt"),
                numThreads = threads,
                debug = false,
                provider = "cpu",
            ),
        )
        return OfflineRecognizer(null, config)
    }
}

/** What the recogniser heard compared with what should have been said. */
data class CheckResult(val heard: String, val words: Int, val errors: Int, val seconds: Double) {
    val wer: Double get() = if (words == 0) 0.0 else errors.toDouble() / words
    /** Seconds per expected word; normal narration is about 0.3–0.5. */
    val pace: Double get() = if (words == 0) 0.0 else seconds / words

    /**
     * A clip is redone when several words are wrong or missing, or when its length makes no sense for
     * the text (babbling on, long silences, or racing through it).
     */
    val bad: Boolean
        get() = (errors >= 2 && wer > 0.15) || (words >= 4 && (pace > 1.1 || pace < 0.14))

    /** Lower is better, for choosing among attempts. */
    val score: Double get() = wer + (if (words >= 4 && (pace > 1.1 || pace < 0.14)) 1.0 else 0.0)
}

/** Listens to synthesised clips with Moonshine from [dir]. Not thread-safe; use from one thread. */
class SpeechChecker(dir: File, threads: Int = 2) : AutoCloseable {
    private val recognizer = Moonshine.recognizer(dir, threads)

    fun check(expected: String, pcm: FloatArray, sampleRate: Int): CheckResult {
        val stream = recognizer.createStream()
        val heard = try {
            stream.acceptWaveform(pcm, sampleRate)
            recognizer.decode(stream)
            recognizer.getResult(stream).text
        } finally {
            stream.release()
        }
        val ref = words(expected)
        val hyp = words(heard)
        return CheckResult(heard, ref.size, editDistance(ref, hyp), pcm.size.toDouble() / sampleRate)
    }

    override fun close() = recognizer.release()

    companion object {
        private val NUMBER_WORDS = setOf(
            "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
            "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty", "thirty", "forty",
            "fifty", "sixty", "seventy", "eighty", "ninety", "hundred", "thousand", "million", "and", "oh",
            "first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth",
        )
        private val SAME = mapOf(
            "mister" to "mr", "missus" to "mrs", "misses" to "mrs", "ok" to "okay", "doctor" to "dr", "saint" to "st",
            "till" to "til", "until" to "til", "grey" to "gray", "colour" to "color", "favour" to "favor", "honour" to "honor",
        )

        /**
         * Lower-case words without punctuation. Numbers are left out on both sides (a recogniser may
         * write "1867" or "eighteen sixty-seven"), and common spelling variants are merged.
         */
        fun words(text: String): List<String> =
            text.lowercase()
                .replace('’', '\'').replace('‘', '\'')
                .replace(Regex("[^a-z0-9' ]"), " ")
                .split(' ')
                .map { it.trim('\'') }
                .filter { it.isNotEmpty() && !it.any(Char::isDigit) && it !in NUMBER_WORDS }
                .map { w -> SAME[w] ?: w.removeSuffix("'s") }

        /** Word-level Levenshtein distance (substitutions + deletions + insertions). */
        fun editDistance(a: List<String>, b: List<String>): Int {
            if (a.isEmpty()) return b.size
            if (b.isEmpty()) return a.size
            var prev = IntArray(b.size + 1) { it }
            var cur = IntArray(b.size + 1)
            for (i in 1..a.size) {
                cur[0] = i
                for (j in 1..b.size) {
                    cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                }
                val t = prev; prev = cur; cur = t
            }
            return prev[b.size]
        }

        fun log(si: Int, attempt: Int, r: CheckResult) =
            Log.d("SpeechCheck", "#$si try $attempt: ${r.errors}/${r.words} wrong, %.2f s/word, heard \"${r.heard.trim()}\"".format(r.pace))
    }
}
