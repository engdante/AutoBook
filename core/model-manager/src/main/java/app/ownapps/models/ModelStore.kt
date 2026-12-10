package app.ownapps.models

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

sealed interface ModelState {
    /** [partialBytes] > 0: a stopped download that "Download" continues. */
    data class NotInstalled(val partialBytes: Long = 0) : ModelState

    /** [unpacking]: the download is done and the files are being taken out of the archive (bytes of the archive). */
    data class Downloading(val doneBytes: Long, val totalBytes: Long, val checking: Boolean = false, val unpacking: Boolean = false) : ModelState {
        val progress: Float get() = if (totalBytes > 0) (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
        val doneMb: Int get() = (doneBytes / 1_048_576).toInt()
        val totalMb: Int get() = (totalBytes / 1_048_576).toInt()
    }

    data class Installed(val version: String?, val updateAvailable: Boolean = false) : ModelState

    data class Failed(val message: String, val notEnoughSpace: Boolean = false) : ModelState
}

/**
 * The models of one app: the built-in catalog, their state as flows for the UI, and downloads
 * that keep running while the app is open (in the process scope, not tied to a screen).
 *
 * Files live in app-specific external storage (`Android/data/<pkg>/files/<folder>/<id>`):
 * no permission needed, removed with the app, and reachable with `adb push` for tests.
 */
class ModelStore(
    context: Context,
    val catalog: List<ModelEntry>,
    folder: String = "models",
    userAgent: String = "OwnApps/1.0",
) {
    private val appContext = context.applicationContext
    val installer = ModelInstaller(
        appContext.getExternalFilesDir(folder) ?: File(appContext.filesDir, folder),
        Http(userAgent),
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val states = catalog.associate { it.id to MutableStateFlow(stateOnDisk(it)) }
    private val jobs = mutableMapOf<String, Job>()

    fun entry(id: String): ModelEntry = catalog.firstOrNull { it.id == id } ?: error("Unknown model $id")
    fun entries(kind: String) = catalog.filter { it.kind == kind }

    fun state(id: String): StateFlow<ModelState> = states.getValue(id)
    fun dir(id: String): File = installer.dir(entry(id))
    fun isInstalled(id: String) = installer.isInstalled(entry(id))
    fun isComplete(id: String) = installer.isComplete(entry(id))
    fun isBusy(id: String) = jobs[id]?.isActive == true

    /** "Will it run on this phone" from the RAM limits in the catalog. */
    fun fit(id: String): Fit = DeviceFit.of(entry(id), DeviceFit.totalRamMb(appContext))

    /** Re-reads the disk (after `adb push` or a delete elsewhere). */
    fun refresh(id: String) {
        if (isBusy(id)) return
        states.getValue(id).value = stateOnDisk(entry(id))
    }

    /**
     * Downloads what is missing. With [quiet] the state is not touched (for fetching
     * optional files of a model that is already usable), and failures are dropped.
     */
    fun download(id: String, quiet: Boolean = false, onDone: (Boolean) -> Unit = {}) {
        synchronized(jobs) {
            if (isBusy(id)) return
            val e = entry(id)
            val state = states.getValue(id)
            jobs[id] = scope.launch {
                try {
                    installer.install(e) { p ->
                        if (!quiet) state.value = ModelState.Downloading(
                            p.doneBytes, p.totalBytes, p.phase == ModelInstaller.Phase.CHECKING,
                            p.phase == ModelInstaller.Phase.UNPACKING,
                        )
                    }
                    state.value = stateOnDisk(e)
                    onDone(true)
                } catch (c: CancellationException) {
                    state.value = stateOnDisk(e)
                    throw c
                } catch (x: Exception) {
                    if (!quiet) state.value = ModelState.Failed(
                        x.message ?: x.toString(), notEnoughSpace = x is NotEnoughSpaceException,
                    ) else state.value = stateOnDisk(e)
                    onDone(false)
                }
            }
        }
    }

    /** Stops a download; the part already downloaded is kept and continued next time. */
    fun cancel(id: String) {
        jobs[id]?.cancel()
    }

    fun delete(id: String) {
        val job = jobs[id]
        scope.launch {
            job?.cancel()
            job?.join()
            installer.delete(entry(id))
            states.getValue(id).value = ModelState.NotInstalled()
        }
    }

    private fun stateOnDisk(e: ModelEntry): ModelState =
        if (installer.isInstalled(e)) ModelState.Installed(installer.installedVersion(e), installer.updateAvailable(e))
        else ModelState.NotInstalled(installer.partialBytes(e))

    companion object {
        /** Reads `assets/<asset>` (the app's built-in catalog). */
        fun fromAssets(
            context: Context,
            asset: String = "models.json",
            folder: String = "models",
            userAgent: String = "OwnApps/1.0",
        ): ModelStore {
            val json = context.assets.open(asset).bufferedReader().use { it.readText() }
            return ModelStore(context, Catalog.parse(json), folder, userAgent)
        }
    }
}
