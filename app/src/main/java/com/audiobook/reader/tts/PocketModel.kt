package com.audiobook.reader.tts

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A voice for Pocket TTS: a reference recording whose voice is cloned. */
data class PocketVoice(val key: String, val name: String, val file: File, val builtIn: Boolean)

/** Kyutai Pocket TTS (sherpa-onnx export), downloaded as a .tar.bz2 package and unpacked on the phone. */
object PocketModel {
    const val PACKAGE = "sherpa-onnx-pocket-tts-2026-01-26"
    private const val URL_BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/"
    const val APPROX_MB = 160

    private lateinit var ctx: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val _status = MutableStateFlow<ModelStatus>(ModelStatus.NotInstalled)
    val status: StateFlow<ModelStatus> = _status
    private val _voices = MutableStateFlow<List<PocketVoice>>(emptyList())
    val voices: StateFlow<List<PocketVoice>> = _voices

    private val REQUIRED = listOf(
        "lm_flow.onnx", "lm_main.onnx", "encoder.onnx", "decoder.onnx",
        "text_conditioner.onnx", "vocab.json", "token_scores.json", "test_wavs/bria.wav",
    )

    fun init(context: Context) {
        ctx = context.applicationContext
        refresh()
    }

    val dir: File get() = File(ctx.getExternalFilesDir("models") ?: File(ctx.filesDir, "models"), "pocket-tts")
    private val customDir: File get() = File(ctx.filesDir, "voices").apply { mkdirs() }

    /** Uses the int8 build of a component when it is present (smaller), else full precision. */
    fun file(base: String) = if (File(dir, "$base.int8.onnx").isFile) "$base.int8.onnx" else "$base.onnx"

    fun isInstalled() = REQUIRED.all { File(dir, it).isFile } && !File(dir, ".partial").exists()

    fun refresh() {
        if (job?.isActive != true) _status.value = if (isInstalled()) ModelStatus.Installed else ModelStatus.NotInstalled
        val list = ArrayList<PocketVoice>()
        val bria = File(dir, "test_wavs/bria.wav")
        if (bria.isFile) list += PocketVoice("bria", "Bria (storyteller)", bria, true)
        customDir.listFiles { f -> f.extension == "wav" }?.sortedBy { it.name }?.forEach {
            list += PocketVoice("custom:" + it.nameWithoutExtension, it.nameWithoutExtension, it, false)
        }
        _voices.value = list
    }

    fun voice(key: String?): PocketVoice? = _voices.value.firstOrNull { it.key == key } ?: _voices.value.firstOrNull()

    fun delete() {
        job?.cancel()
        dir.deleteRecursively()
        refresh()
    }

    /** Streams the package from GitHub and unpacks only the files the app needs. */
    fun download() {
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                dir.deleteRecursively()
                dir.mkdirs()
                File(dir, ".partial").createNewFile()
                val c = openFollowingRedirects(URL_BASE + PACKAGE + ".tar.bz2")
                val total = c.contentLengthLong.coerceAtLeast(1)
                var read = 0L
                val counting = object : FilterInputStream(BufferedInputStream(c.inputStream, 1 shl 16)) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        val n = super.read(b, off, len)
                        if (n > 0) {
                            read += n
                            _status.value = ModelStatus.Downloading(read.toFloat() / total, (read shr 20).toInt(), (total shr 20).toInt())
                        }
                        return n
                    }
                }
                TarArchiveInputStream(BZip2CompressorInputStream(counting)).use { tar ->
                    while (true) {
                        val e = tar.nextTarEntry ?: break
                        if (e.isDirectory) continue
                        val rel = e.name.substringAfter('/') // strip the package folder
                        val wanted = rel in REQUIRED || (rel.endsWith(".onnx") && !rel.contains('/')) || rel == "LICENSE"
                        if (!wanted) continue
                        val out = File(dir, rel)
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { tar.copyTo(it, 1 shl 16) }
                    }
                }
                c.disconnect()
                File(dir, ".partial").delete()
                if (!isInstalled()) error("The package is missing files")
                _status.value = ModelStatus.Installed
                refresh()
            } catch (e: Exception) {
                _status.value = ModelStatus.Failed(e.message ?: e.toString())
            }
        }
    }

    private fun openFollowingRedirects(url: String): HttpURLConnection {
        var u = URL(url)
        repeat(8) {
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", "AutoBook/1.0")
            when (c.responseCode) {
                in 300..399 -> { u = URL(u, c.getHeaderField("Location")); c.disconnect() }
                in 200..299 -> return c
                else -> throw IllegalStateException("HTTP ${c.responseCode}")
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    // ---------------------------------------------------------------- voices

    /** Decodes any audio file Android can read, keeps up to 25 s of mono speech and saves it as a voice. */
    suspend fun addCustomVoice(uri: Uri, name: String): PocketVoice = withContext(Dispatchers.IO) {
        val (pcm, rate) = AudioDecoder.decodeMono(ctx, uri, maxSeconds = 25)
        require(pcm.size > rate * 3) { "The recording is too short: use 5–25 seconds of clear speech." }
        val safe = name.replace(Regex("""[^\p{L}\p{N} _-]"""), "").trim().ifEmpty { "My voice" }.take(40)
        val f = File(customDir, "$safe.wav")
        Wav.write(f, pcm, rate)
        refresh()
        voices.value.first { it.file == f }
    }

    fun removeCustomVoice(v: PocketVoice) {
        if (!v.builtIn) v.file.delete()
        refresh()
    }
}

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
