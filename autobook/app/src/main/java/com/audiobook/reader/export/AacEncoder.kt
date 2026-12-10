package com.audiobook.reader.export

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Mono float PCM -> raw AAC-LC frames (1024 samples each) with Android's built-in encoder.
 * The frames go to [data]; their sizes to [sizes] (big-endian ints), which [M4bWriter] needs for the
 * sample table. One instance per chapter, so finished chapters survive a restart. Not thread-safe.
 */
class AacEncoder(private val sampleRate: Int, kbps: Int, data: File, sizes: File) : Closeable {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    private val dataOut = BufferedOutputStream(FileOutputStream(data), 1 shl 16)
    private val sizeOut = DataOutputStream(BufferedOutputStream(FileOutputStream(sizes), 1 shl 14))
    private val info = MediaCodec.BufferInfo()
    private var samplesIn = 0L
    private var eos = false
    var frames = 0
        private set

    init {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, kbps * 1000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
    }

    fun encode(pcm: FloatArray) {
        var off = 0
        while (off < pcm.size) {
            val index = codec.dequeueInputBuffer(10_000)
            if (index < 0) {
                drain(false)
                continue
            }
            val buf = codec.getInputBuffer(index)!!.order(ByteOrder.LITTLE_ENDIAN)
            buf.clear()
            val n = minOf(buf.remaining() / 2, pcm.size - off)
            for (i in 0 until n) {
                val v = (pcm[off + i] * 32767f).coerceIn(-32768f, 32767f)
                buf.putShort(v.toInt().toShort())
            }
            codec.queueInputBuffer(index, 0, n * 2, samplesIn * 1_000_000 / sampleRate, 0)
            samplesIn += n
            off += n
            drain(false)
        }
    }

    /** Flushes the encoder and closes the files. */
    fun finish() {
        while (true) {
            val index = codec.dequeueInputBuffer(10_000)
            if (index >= 0) {
                codec.queueInputBuffer(index, 0, 0, samplesIn * 1_000_000 / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                break
            }
            drain(false)
        }
        drain(true)
        dataOut.flush()
        sizeOut.flush()
    }

    private fun drain(untilEos: Boolean) {
        while (!eos) {
            val index = codec.dequeueOutputBuffer(info, if (untilEos) 10_000 else 0)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (untilEos) continue else return
            }
            if (index < 0) continue // format / buffers changed
            val out: ByteBuffer = codec.getOutputBuffer(index)!!
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val bytes = ByteArray(info.size)
                out.position(info.offset)
                out.get(bytes)
                dataOut.write(bytes)
                sizeOut.writeInt(bytes.size)
                frames++
            }
            codec.releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) eos = true
        }
    }

    private var closed = false

    override fun close() {
        if (closed) return
        closed = true
        runCatching { codec.stop() }
        codec.release()
        runCatching { dataOut.close() }
        runCatching { sizeOut.close() }
    }

    companion object {
        const val FRAME_SAMPLES = 1024
        private val RATES = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)

        /** AudioSpecificConfig for mono AAC-LC: what the encoder reports, but known in advance (and after a restart). */
        fun audioSpecificConfig(sampleRate: Int): ByteArray {
            val idx = RATES.indexOf(sampleRate).also { require(it >= 0) { "AAC does not support $sampleRate Hz" } }
            val objectType = 2 // AAC LC
            val channels = 1
            return byteArrayOf(((objectType shl 3) or (idx shr 1)).toByte(), (((idx and 1) shl 7) or (channels shl 3)).toByte())
        }

        fun readSizes(f: File): IntArray {
            val n = (f.length() / 4).toInt()
            return DataInputStream(f.inputStream().buffered()).use { s -> IntArray(n) { s.readInt() } }
        }
    }
}
