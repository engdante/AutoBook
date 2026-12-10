package app.ownapps.models

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class NotEnoughSpaceException(val neededBytes: Long, val freeBytes: Long) :
    IOException("Not enough free space: needs ${mb(neededBytes)} MB, ${mb(freeBytes)} MB free")

class ChecksumException(val file: String) :
    IOException("$file is damaged (checksum does not match), please download again")

internal fun mb(bytes: Long) = (bytes + 524_287) / 1_048_576

/**
 * Installs catalog models into `<baseDir>/<model id>/`. No Android here, so it is unit-tested on the JVM.
 *
 * - Each file is written to `<name>.part` and renamed only when complete and checked, so a
 *   half-written file is never loaded.
 * - A `.part` left by a stopped download is continued with an HTTP range.
 * - sha256 is computed while the bytes arrive (the part already on disk is hashed first), so a
 *   2.6 GB model is not read a second time.
 * - `.installed.json` records the catalog version, for "update available".
 */
class ModelInstaller(val baseDir: File, private val http: Http = Http()) {

    /** UNPACKING: taking the files out of a downloaded archive; the bytes are those of the archive. */
    enum class Phase { CHECKING, DOWNLOADING, UNPACKING }

    data class Progress(val doneBytes: Long, val totalBytes: Long, val phase: Phase) {
        val fraction: Float get() = if (totalBytes > 0) (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }

    fun dir(e: ModelEntry) = File(baseDir, e.id)

    /** Present with the catalog size. (The sha256 was checked when it was downloaded.) */
    fun isPresent(e: ModelEntry, f: ModelFile): Boolean {
        if (f.isArchive) return f.outputs.all { File(dir(e), it).let { t -> t.isFile && t.length() > 0 } }
        val t = File(dir(e), f.name)
        return t.isFile && t.length() > 0 && (f.size <= 0 || t.length() == f.size)
    }

    /** Usable: every required file is there. */
    fun isInstalled(e: ModelEntry) = e.required.all { isPresent(e, it) }

    /** Also the optional files are there. */
    fun isComplete(e: ModelEntry) = e.files.all { isPresent(e, it) }

    /** Bytes of unfinished `.part` files (a stopped download that can be continued). */
    fun partialBytes(e: ModelEntry) = e.files.sumOf { File(dir(e), it.name + PART).takeIf { p -> p.isFile }?.length() ?: 0L }

    /** Version written at install time; null for a model installed before the catalog existed. */
    fun installedVersion(e: ModelEntry): String? = try {
        JSONObject(File(dir(e), MANIFEST).readText()).optString("version").ifBlank { null }
    } catch (_: Exception) {
        null
    }

    fun updateAvailable(e: ModelEntry): Boolean {
        val v = installedVersion(e) ?: return false
        return isInstalled(e) && v != e.version
    }

    fun delete(e: ModelEntry) {
        dir(e).deleteRecursively()
    }

    /**
     * Downloads what is missing. [files] limits the work (e.g. only the optional ones);
     * by default every file of the entry. Throws on failure; cancellation keeps the `.part`.
     * A file with the wrong size (an older version) is downloaded again.
     */
    suspend fun install(
        e: ModelEntry,
        files: List<ModelFile> = e.files,
        onProgress: (Progress) -> Unit = {},
    ) {
        val d = dir(e).apply { mkdirs() }
        if (!d.isDirectory) throw IOException("Cannot create ${d.path}")
        val sizes = files.associateWith { if (it.size > 0) it.size else http.contentLength(it.url) }
        val total = sizes.values.sum()
        val todo = files.filter { !isPresent(e, it) }
        val needed = todo.sumOf { f ->
            val have = File(d, f.name + PART).takeIf { it.isFile }?.length() ?: 0L
            // an archive also needs room for what comes out of it (at most about its size again)
            (sizes.getValue(f) - have).coerceAtLeast(0) + if (f.isArchive) sizes.getValue(f) * 2 else 0
        }
        val free = d.usableSpace
        if (needed + SPACE_MARGIN > free) throw NotEnoughSpaceException(needed + SPACE_MARGIN, free)

        var done = files.filter { it !in todo }.sumOf { if (it.isArchive) sizes.getValue(it) else File(d, it.name).length() }
        onProgress(Progress(done, total, Phase.DOWNLOADING))
        for (f in todo) {
            currentCoroutineContext().ensureActive()
            val expected = sizes.getValue(f)
            // An archive that was downloaded and checked but not unpacked (the app was closed while
            // unpacking): unpack it again instead of downloading it again.
            val ready = File(d, f.name)
            if (f.isArchive && ready.isFile && (expected <= 0 || ready.length() == expected)) {
                onProgress(Progress(0, ready.length(), Phase.UNPACKING))
                Archives.extract(ready, d, f.extract!!) { r -> onProgress(Progress(r, ready.length(), Phase.UNPACKING)) }
                ready.delete()
                done += expected
                onProgress(Progress(done, total, Phase.DOWNLOADING))
                continue
            }
            val part = File(d, f.name + PART)
            if (expected > 0 && part.length() > expected) part.delete()
            val md = MessageDigest.getInstance("SHA-256")
            // hash what is already on disk, then continue
            if (part.isFile && part.length() > 0) {
                var read = 0L
                part.inputStream().use { input ->
                    val buf = ByteArray(1 shl 20)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        md.update(buf, 0, n)
                        read += n
                        onProgress(Progress(done + read, total, Phase.CHECKING))
                    }
                }
            }
            var lastReport = 0L
            val written = http.downloadTo(
                f.url, part,
                onRestart = { md.reset() },
                onBytes = { buf, n, w ->
                    md.update(buf, 0, n)
                    if (w - lastReport >= REPORT_STEP) {
                        lastReport = w
                        onProgress(Progress(done + w, total, Phase.DOWNLOADING))
                    }
                },
            )
            if (expected > 0 && written != expected) {
                throw IOException("${f.name}: got ${mb(written)} of ${mb(expected)} MB")
            }
            val sha = f.sha256
            if (sha != null && md.digest().toHex() != sha) {
                part.delete()
                throw ChecksumException(f.name)
            }
            val target = File(d, f.name)
            target.delete()
            if (!part.renameTo(target)) throw IOException("Cannot write ${f.name}")
            if (f.isArchive) {
                onProgress(Progress(0, written, Phase.UNPACKING))
                Archives.extract(target, d, f.extract!!) { r -> onProgress(Progress(r, written, Phase.UNPACKING)) }
                target.delete()
            }
            done += written
            onProgress(Progress(done, total, Phase.DOWNLOADING))
        }
        if (isInstalled(e)) writeManifest(e)
    }

    private fun writeManifest(e: ModelEntry) {
        val json = JSONObject()
            .put("id", e.id)
            .put("version", e.version)
            .put("files", JSONObject().apply { e.files.forEach { put(it.name, it.sha256 ?: "") } })
        File(dir(e), MANIFEST).writeText(json.toString(2))
    }

    companion object {
        const val PART = ".part"
        const val MANIFEST = ".installed.json"
        /** Kept free after the download so the phone does not run full. */
        const val SPACE_MARGIN = 100L * 1_048_576
        private const val REPORT_STEP = 1_000_000L

        fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    }
}
