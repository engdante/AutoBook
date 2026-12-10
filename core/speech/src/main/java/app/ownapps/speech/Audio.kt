package app.ownapps.speech

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
/** Minimal WAV reader/writer (PCM 16-bit or 32-bit float). */
object Wav {
    fun read(f: File): Pair<FloatArray, Int> {
        DataInputStream(BufferedInputStream(FileInputStream(f))).use { s ->
            val all = s.readBytes()
            val bb = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN)
            var pos = 12
            var channels = 1; var rate = 24000; var bits = 16; var format = 1
            while (pos + 8 <= all.size) {
                val id = String(all, pos, 4, Charsets.US_ASCII)
                val size = bb.getInt(pos + 4)
                val body = pos + 8
                if (id == "fmt ") {
                    format = bb.getShort(body).toInt(); channels = bb.getShort(body + 2).toInt()
                    rate = bb.getInt(body + 4); bits = bb.getShort(body + 14).toInt()
                } else if (id == "data") {
                    val len = minOf(size, all.size - body)
                    val bytesPer = bits / 8
                    val frames = len / (bytesPer * channels)
                    val out = FloatArray(frames)
                    for (i in 0 until frames) {
                        var acc = 0f
                        for (ch in 0 until channels) {
                            val p = body + (i * channels + ch) * bytesPer
                            acc += if (format == 3 && bits == 32) bb.getFloat(p) else bb.getShort(p) / 32768f
                        }
                        out[i] = acc / channels
                    }
                    return out to rate
                }
                pos = body + size + (size and 1)
            }
        }
        error("Unsupported WAV file ${f.name}")
    }

    fun write(f: File, pcm: FloatArray, rate: Int) {
        val data = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (x in pcm) data.putShort((x.coerceIn(-1f, 1f) * 32767).toInt().toShort())
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + pcm.size * 2).put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        h.put("data".toByteArray()).putInt(pcm.size * 2)
        FileOutputStream(f).use { it.write(h.array()); it.write(data.array()) }
    }
}

object AudioDecoder {
    fun decodeMono(ctx: Context, uri: Uri, maxSeconds: Int): Pair<FloatArray, Int> {
        val ex = MediaExtractor()
        ex.setDataSource(ctx, uri, null)
        val track = (0 until ex.trackCount).firstOrNull {
            ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: error("No audio in this file")
        ex.selectTrack(track)
        val fmt = ex.getTrackFormat(track)
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0)
        codec.start()
        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val out = ArrayList<Float>()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        try {
            while (out.size < rate * maxSeconds) {
                if (!inputDone) {
                    val ib = codec.dequeueInputBuffer(10_000)
                    if (ib >= 0) {
                        val n = ex.readSampleData(codec.getInputBuffer(ib)!!, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(ib, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true
                        } else {
                            codec.queueInputBuffer(ib, 0, n, ex.sampleTime, 0); ex.advance()
                        }
                    }
                }
                val ob = codec.dequeueOutputBuffer(info, 10_000)
                if (ob == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (ob >= 0) {
                    val buf = codec.getOutputBuffer(ob)!!.order(ByteOrder.LITTLE_ENDIAN)
                    val shorts = buf.asShortBuffer()
                    val frames = shorts.remaining() / channels
                    for (i in 0 until frames) {
                        var acc = 0f
                        for (c in 0 until channels) acc += shorts.get(i * channels + c) / 32768f
                        out += acc / channels
                    }
                    codec.releaseOutputBuffer(ob, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            codec.stop(); codec.release(); ex.release()
        }
        return out.toFloatArray() to rate
    }
}
