package com.audiobook.reader.tts

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/**
 * Evens out the loudness of TTS clips (one sentence each) for an audiobook:
 * - loudness is measured as in ITU-R BS.1770 / EBU R128 (K-weighting, gated 400 ms blocks);
 * - each clip is brought towards [TARGET_LUFS] (ACX asks for -18..-23), keeping up to about ±1 dB
 *   of its natural difference from the clips before it, so questions and exclamations still stand out;
 * - a look-ahead peak limiter keeps samples under [CEILING] (-3 dBFS), as ACX requires.
 * One instance per book or listening session (it remembers the running average). Not thread-safe.
 */
class Loudness(private val sampleRate: Int) {
    private var average = Double.NaN

    fun process(pcm: FloatArray): FloatArray {
        if (pcm.isEmpty()) return pcm
        val l = measure(pcm, sampleRate)
        if (l.isNaN() || l < -60) return pcm
        average = if (average.isNaN()) l else average * 0.9 + l * 0.1
        val dev = average - l // > 0: this clip is quieter than usual
        val correction = dev - 0.5 * dev.coerceIn(-2.0, 2.0)
        val gainDb = (TARGET_LUFS - average + correction).coerceIn(-12.0, 15.0)
        val gain = 10.0.pow(gainDb / 20).toFloat()
        for (i in pcm.indices) pcm[i] *= gain
        limit(pcm, sampleRate)
        return pcm
    }

    companion object {
        const val TARGET_LUFS = -20.0
        const val CEILING = 0.708f // -3 dBFS

        /** Integrated loudness in LUFS (mono); NaN for silence. Clips shorter than one block are measured whole. */
        fun measure(pcm: FloatArray, sr: Int): Double {
            val z = kWeightedSquares(pcm, sr)
            val block = (sr * 0.4).toInt()
            val step = (sr * 0.1).toInt()
            if (z.size < block) {
                val ms = z.average()
                return if (ms <= 0) Double.NaN else -0.691 + 10 * log10(ms)
            }
            // Prefix sums make each block's mean O(1).
            val prefix = DoubleArray(z.size + 1)
            for (i in z.indices) prefix[i + 1] = prefix[i] + z[i]
            val blocks = ArrayList<Double>()
            var s = 0
            while (s + block <= z.size) {
                blocks += (prefix[s + block] - prefix[s]) / block
                s += step
            }
            val absGate = 10.0.pow((-70 + 0.691) / 10)
            val loud = blocks.filter { it > absGate }
            if (loud.isEmpty()) return Double.NaN
            val relGate = loud.average() * 10.0.pow(-10.0 / 10)
            val kept = loud.filter { it > relGate }
            return -0.691 + 10 * log10(kept.average())
        }

        /** Squared samples after the BS.1770 K-weighting filter (shelf + high-pass), for any sample rate. */
        private fun kWeightedSquares(x: FloatArray, sr: Int): DoubleArray {
            // Coefficients as derived in libebur128.
            var f0 = 1681.974450955533
            val g = 3.999843853973347
            var q = 0.7071752369554196
            var k = tan(PI * f0 / sr)
            val vh = 10.0.pow(g / 20)
            val vb = vh.pow(0.4996667741545416)
            var a0 = 1 + k / q + k * k
            val b = doubleArrayOf((vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0)
            val a = doubleArrayOf(2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)
            f0 = 38.13547087602444
            q = 0.5003270373238773
            k = tan(PI * f0 / sr)
            a0 = 1 + k / q + k * k
            val ra = doubleArrayOf(2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)

            val out = DoubleArray(x.size)
            var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0 // stage 1
            var z1 = 0.0; var z2 = 0.0                             // stage 2 (b = 1, -2, 1)
            for (i in x.indices) {
                val xi = x[i].toDouble()
                val y = b[0] * xi + b[1] * x1 + b[2] * x2 - a[0] * y1 - a[1] * y2
                x2 = x1; x1 = xi; y2 = y1; y1 = y
                val w = y - ra[0] * z1 - ra[1] * z2
                val o = w - 2 * z1 + z2
                z2 = z1; z1 = w
                out[i] = o * o
            }
            return out
        }

        /**
         * Look-ahead limiter: gain falls linearly over 5 ms before a peak above [CEILING] and recovers over
         * 80 ms, so no sample ends up above the ceiling and nothing clicks.
         */
        fun limit(pcm: FloatArray, sr: Int) {
            var peak = 0f
            for (v in pcm) peak = max(peak, abs(v))
            if (peak <= CEILING) return
            val attack = (sr * 0.005).toInt().coerceAtLeast(1)
            val release = (sr * 0.08).toInt().coerceAtLeast(1)
            val h = FloatArray(pcm.size)
            var next = 1f
            for (i in pcm.indices.reversed()) {
                val need = if (abs(pcm[i]) > CEILING) CEILING / abs(pcm[i]) else 1f
                next = min(need, next + 1f / attack)
                h[i] = next
            }
            var g = 1f
            for (i in pcm.indices) {
                g = min(h[i], g + 1f / release)
                pcm[i] *= g
            }
        }
    }
}
