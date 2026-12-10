package com.audiobook.reader.tts

import app.ownapps.speech.*

import android.content.Context
import app.ownapps.models.Http
import app.ownapps.models.ModelState
import app.ownapps.models.ModelStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * The Kokoro v1.0 builds offered by the app. Both contain the same 28 English voices.
 * Files, sizes and checksums are in assets/models.json (core/model-manager catalog, id = [key]).
 */
enum class ModelVariant(
    val key: String,
    val label: String,
    val description: String,
    val modelFile: String,
) {
    HQ("kokoro-fp32", "Kokoro HQ", "Best quality, recommended", "model.onnx"),
    FAST("kokoro-int8", "Kokoro Fast", "Smaller download, slightly lower quality (not faster on every phone)", "model.int8.onnx");

    /** Download size from the catalog. */
    val approxMb: Int get() = ModelManager.sizeMb(this)

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: HQ
    }
}

sealed interface ModelStatus {
    data object NotInstalled : ModelStatus
    /** [unpacking]: downloaded, now taking the files out of the archive ([progress] is of that step). */
    data class Downloading(val progress: Float, val doneMb: Int, val totalMb: Int, val unpacking: Boolean = false) : ModelStatus {
        /** "Downloading <what>: 12 of 160 MB" or "Unpacking <what>: 40%". */
        fun describe(what: String) =
            if (unpacking) "Download complete. Now unpacking $what: ${(progress * 100).toInt()}%\n" +
                "This may take a few minutes. Please don't close the app."
            else "Downloading $what: $doneMb of $totalMb MB"
    }
    data object Installed : ModelStatus
    data class Failed(val message: String) : ModelStatus
}

/** Kokoro models through the shared OwnApps model-manager (resume, sha256, free-space check). */
object ModelManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** Every model of assets/models.json by id (Kokoro variants by [ModelVariant.key], Moonshine, ...). */
    private val statuses = mutableMapOf<String, MutableStateFlow<ModelStatus>>()
    private lateinit var store: ModelStore
    private val http = Http("AutoBook/1.1")

    fun init(context: Context) {
        store = ModelStore.fromAssets(context, userAgent = "AutoBook/1.1")
        for (e in store.catalog) {
            val out = MutableStateFlow(map(store.state(e.id).value))
            statuses[e.id] = out
            scope.launch { store.state(e.id).collect { out.value = map(it) } }
            // Installed before the optional files existed (Kokoro lexicons): fetch them quietly.
            if (store.isInstalled(e.id) && !store.isComplete(e.id)) store.download(e.id, quiet = true)
        }
    }

    fun status(id: String): StateFlow<ModelStatus> = statuses.getValue(id)
    fun dir(id: String): File = store.dir(id)
    fun isInstalled(id: String): Boolean = store.isInstalled(id)
    fun download(id: String) = store.download(id)
    fun delete(id: String) = store.delete(id)
    fun sizeMb(id: String): Int = (store.entry(id).totalBytes / 1_048_576).toInt()

    private fun map(s: ModelState): ModelStatus = when (s) {
        is ModelState.NotInstalled -> ModelStatus.NotInstalled
        is ModelState.Downloading -> ModelStatus.Downloading(s.progress, s.doneMb, s.totalMb, s.unpacking)
        is ModelState.Installed -> ModelStatus.Installed
        is ModelState.Failed -> ModelStatus.Failed(s.message)
    }

    fun status(v: ModelVariant): StateFlow<ModelStatus> = status(v.key)

    fun sizeMb(v: ModelVariant): Int = sizeMb(v.key)

    /** App-specific external storage: no permission needed, and reachable with `adb push`. */
    fun dir(v: ModelVariant): File = store.dir(v.key)

    fun isInstalled(v: ModelVariant): Boolean = store.isInstalled(v.key)

    fun refresh(v: ModelVariant) = store.refresh(v.key)

    fun delete(v: ModelVariant) = store.delete(v.key)

    fun download(v: ModelVariant) = store.download(v.key)

    // Plain downloads for the other models (Pocket TTS, speech check), which are not in the catalog yet.
    internal fun contentLength(url: String): Long = http.contentLength(url)

    /** Downloads into [part], resuming a previous partial download when the server allows it. */
    internal suspend fun downloadFile(url: String, part: File, onProgress: (Long) -> Unit) {
        var lastReport = 0L
        val written = try {
            http.downloadTo(url, part) { _, _, w ->
                if (w - lastReport > 1_000_000) {
                    lastReport = w
                    onProgress(w)
                }
            }
        } catch (_: CancellationException) {
            return // as before: a cancelled download just stops, the caller checks isActive
        }
        onProgress(written)
    }
}
