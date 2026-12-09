package com.audiobook.reader.tts

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** The Kokoro v1.0 builds offered by the app. Both contain the same 28 English voices. */
enum class ModelVariant(
    val key: String,
    val label: String,
    val description: String,
    val repo: String,
    val modelFile: String,
    val approxMb: Int,
) {
    HQ(
        key = "kokoro-fp32",
        label = "Kokoro HQ",
        description = "Best quality, recommended",
        repo = "csukuangfj/kokoro-multi-lang-v1_0",
        modelFile = "model.onnx",
        approxMb = 354,
    ),
    FAST(
        key = "kokoro-int8",
        label = "Kokoro Fast",
        description = "Smaller download, slightly lower quality (not faster on every phone)",
        repo = "csukuangfj/kokoro-int8-multi-lang-v1_0",
        modelFile = "model.int8.onnx",
        approxMb = 142,
    );

    /** Needed to speak at all. */
    val coreFiles: List<String> get() = listOf(modelFile, "voices.bin", "tokens.txt")

    /** Pronunciation lexicons for the misaki-style front end (US and UK English). */
    val lexiconFiles: List<String> get() = listOf("lexicon-us-en.txt", "lexicon-gb-en.txt")

    val files: List<String> get() = coreFiles + lexiconFiles

    fun url(file: String) = "https://huggingface.co/$repo/resolve/main/$file"

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: HQ
    }
}

sealed interface ModelStatus {
    data object NotInstalled : ModelStatus
    data class Downloading(val progress: Float, val doneMb: Int, val totalMb: Int) : ModelStatus
    data object Installed : ModelStatus
    data class Failed(val message: String) : ModelStatus
}

object ModelManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val statuses = mutableMapOf<ModelVariant, MutableStateFlow<ModelStatus>>()
    private val jobs = mutableMapOf<ModelVariant, Job>()
    private lateinit var appContext: Context

    fun init(context: Context) {
        appContext = context.applicationContext
        for (v in ModelVariant.entries) {
            statuses[v] = MutableStateFlow(if (isInstalled(v)) ModelStatus.Installed else ModelStatus.NotInstalled)
            // Models installed before lexicons existed: fetch the missing 12 MB quietly.
            if (isInstalled(v) && !hasLexicons(v)) download(v, quiet = true)
        }
    }

    fun status(v: ModelVariant): StateFlow<ModelStatus> = statuses.getValue(v)

    /** App-specific external storage: no permission needed, and reachable with `adb push`. */
    fun dir(v: ModelVariant): File {
        val base = appContext.getExternalFilesDir("models") ?: File(appContext.filesDir, "models")
        return File(base, v.key)
    }

    fun isInstalled(v: ModelVariant): Boolean {
        val d = dir(v)
        return v.coreFiles.all { File(d, it).let { f -> f.isFile && f.length() > 0 } } &&
            !v.coreFiles.any { File(d, "$it.part").exists() }
    }

    fun hasLexicons(v: ModelVariant) = v.lexiconFiles.all { File(dir(v), it).isFile }

    fun refresh(v: ModelVariant) {
        if (jobs[v]?.isActive == true) return
        statuses.getValue(v).value = if (isInstalled(v)) ModelStatus.Installed else ModelStatus.NotInstalled
    }

    fun delete(v: ModelVariant) {
        jobs[v]?.cancel()
        dir(v).deleteRecursively()
        statuses.getValue(v).value = ModelStatus.NotInstalled
    }

    fun download(v: ModelVariant, quiet: Boolean = false) {
        if (jobs[v]?.isActive == true) return
        val real = statuses.getValue(v)
        // A quiet download (lexicons only) must not hide an installed model from the UI.
        val state = if (quiet) MutableStateFlow<ModelStatus>(ModelStatus.Installed) else real
        jobs[v] = scope.launch {
            try {
                val d = dir(v).apply { mkdirs() }
                // Ask the server for every size first so the progress bar covers the whole download.
                val sizes = v.files.associateWith { contentLength(v.url(it)) }
                val total = sizes.values.sum().coerceAtLeast(1)
                var done = 0L
                for (name in v.files) {
                    val target = File(d, name)
                    val expected = sizes.getValue(name)
                    if (target.isFile && (expected <= 0 || target.length() == expected)) {
                        done += target.length()
                        continue
                    }
                    val part = File(d, "$name.part")
                    downloadFile(v.url(name), part) { fileBytes ->
                        val now = done + fileBytes
                        state.value = ModelStatus.Downloading(
                            progress = now.toFloat() / total,
                            doneMb = (now / 1_048_576).toInt(),
                            totalMb = (total / 1_048_576).toInt(),
                        )
                    }
                    if (expected > 0 && part.length() != expected) {
                        throw IllegalStateException("$name: got ${part.length()} of $expected bytes")
                    }
                    target.delete()
                    if (!part.renameTo(target)) throw IllegalStateException("Cannot write $name")
                    done += target.length()
                }
                state.value = ModelStatus.Installed
                real.value = if (isInstalled(v)) ModelStatus.Installed else ModelStatus.NotInstalled
            } catch (e: Exception) {
                if (!isActive) return@launch
                if (!quiet) state.value = ModelStatus.Failed(e.message ?: e.toString())
            }
        }
    }

    private fun open(url: String, rangeFrom: Long = 0): HttpURLConnection {
        var current = URL(url)
        repeat(8) {
            val c = current.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "AutoBook/1.0")
            if (rangeFrom > 0) c.setRequestProperty("Range", "bytes=$rangeFrom-")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw IllegalStateException("Redirect without location")
                current = URL(current, loc)
                c.disconnect()
            } else {
                return c
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    internal fun contentLength(url: String): Long {
        val c = open(url)
        return try {
            if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode} for $url")
            c.contentLengthLong
        } finally {
            c.disconnect()
        }
    }

    /** Downloads into [part], resuming a previous partial download when the server allows it. */
    internal suspend fun downloadFile(url: String, part: File, onProgress: (Long) -> Unit) {
        val existing = if (part.exists()) part.length() else 0L
        val c = open(url, existing)
        try {
            val append = when (c.responseCode) {
                206 -> true
                200 -> false
                416 -> return // already complete
                else -> throw IllegalStateException("HTTP ${c.responseCode}")
            }
            var written = if (append) existing else 0L
            c.inputStream.use { input ->
                FileOutputStream(part, append).use { out ->
                    val buf = ByteArray(256 * 1024)
                    var lastReport = 0L
                    while (true) {
                        if (!currentCoroutineContext().isActive) return
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        written += n
                        if (written - lastReport > 1_000_000) {
                            lastReport = written
                            onProgress(written)
                        }
                    }
                }
            }
            onProgress(written)
        } finally {
            c.disconnect()
        }
    }
}
