package com.audiobook.reader.export

import android.content.ContentValues
import android.content.Context
import kotlinx.coroutines.Dispatchers
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import com.audiobook.reader.book.BookRepository
import com.audiobook.reader.book.LoadedBook
import com.audiobook.reader.player.PlayerController
import com.audiobook.reader.player.Settings
import com.audiobook.reader.tts.KokoroEngine
import com.audiobook.reader.tts.ModelManager
import com.audiobook.reader.tts.PocketEngine
import com.audiobook.reader.tts.PocketModel
import com.audiobook.reader.tts.SpeechEngine
import com.audiobook.reader.tts.VOICES
import com.audiobook.reader.tts.Wav
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.Executors

enum class ExportEngine(val label: String) { KOKORO("Kokoro"), POCKET("Pocket TTS") }

enum class ExportState { QUEUED, RUNNING, DONE, FAILED, CANCELLED }

data class ExportFile(val title: String, val uri: String)

data class ExportJob(
    val id: String,
    val bookId: String,
    val title: String,
    val author: String,
    val engine: ExportEngine,
    val kokoroVoice: Int,
    val pocketVoice: String?,
    val speed: Float,
    val kbps: Int,
    val createdAt: Long,
    val state: ExportState = ExportState.QUEUED,
    val chaptersDone: Int = 0,
    val chaptersTotal: Int = 0,
    val segmentsDone: Int = 0,
    val segmentsTotal: Int = 0,
    val audioSeconds: Double = 0.0,
    val folder: String = "",
    val firstUri: String? = null,
    /** Published chapter files, in order. */
    val files: List<ExportFile> = emptyList(),
    /** Folder under Audiobooks/ (jobs made before the rename used "AI Audiobook"). */
    val root: String = ExportManager.OUTPUT_ROOT,
    val error: String? = null,
    val finishedAt: Long = 0,
    // Live only, not saved:
    val status: String? = null,
    val etaSeconds: Long = -1,
    val realtimeFactor: Float = 0f,
) {
    val progress: Float get() = if (segmentsTotal > 0) segmentsDone.toFloat() / segmentsTotal else 0f
    val voiceLabel: String
        get() = when (engine) {
            ExportEngine.KOKORO -> VOICES.getOrNull(kokoroVoice)?.name ?: "?"
            ExportEngine.POCKET -> PocketModel.voice(pocketVoice)?.name ?: "?"
        }

    fun toJson() = JSONObject().apply {
        put("id", id); put("bookId", bookId); put("title", title); put("author", author)
        put("engine", engine.name); put("kokoroVoice", kokoroVoice); put("pocketVoice", pocketVoice ?: "")
        put("speed", speed.toDouble()); put("kbps", kbps); put("createdAt", createdAt); put("state", state.name)
        put("chaptersDone", chaptersDone); put("chaptersTotal", chaptersTotal)
        put("segmentsDone", segmentsDone); put("segmentsTotal", segmentsTotal); put("audioSeconds", audioSeconds)
        put("files", org.json.JSONArray().apply { files.forEach { f -> put(JSONObject().put("t", f.title).put("u", f.uri)) } })
        put("root", root)
        put("folder", folder); put("firstUri", firstUri ?: ""); put("error", error ?: ""); put("finishedAt", finishedAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = ExportJob(
            id = o.getString("id"), bookId = o.getString("bookId"), title = o.optString("title"),
            author = o.optString("author"), engine = ExportEngine.valueOf(o.optString("engine", "KOKORO")),
            kokoroVoice = o.optInt("kokoroVoice"), pocketVoice = o.optString("pocketVoice").ifEmpty { null },
            speed = o.optDouble("speed", 1.0).toFloat(), kbps = o.optInt("kbps", 64), createdAt = o.optLong("createdAt"),
            state = ExportState.valueOf(o.optString("state", "QUEUED")), chaptersDone = o.optInt("chaptersDone"),
            chaptersTotal = o.optInt("chaptersTotal"), segmentsDone = o.optInt("segmentsDone"),
            segmentsTotal = o.optInt("segmentsTotal"), audioSeconds = o.optDouble("audioSeconds"),
            root = o.optString("root", "AI Audiobook"),
            folder = o.optString("folder"), firstUri = o.optString("firstUri").ifEmpty { null },
            error = o.optString("error").ifEmpty { null }, finishedAt = o.optLong("finishedAt"),
            files = o.optJSONArray("files")?.let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { ExportFile(it.getString("t"), it.getString("u")) } } } ?: emptyList(),
        )
    }
}

/**
 * Turns books into MP3 audiobooks, one file per chapter, in Audiobooks/Auto Book/<title>/.
 * Jobs run one at a time in [ExportService], survive restarts (finished chapters are kept) and wait
 * while the live player is speaking so the two never compete for the CPU.
 */
object ExportManager {
    const val OUTPUT_ROOT = "Auto Book"
    private const val TAG = "Export"
    private lateinit var ctx: Context
    private val _jobs = MutableStateFlow<List<ExportJob>>(emptyList())
    val jobs: StateFlow<List<ExportJob>> = _jobs
    private val file get() = File(ctx.filesDir, "exports.json")
    private val exportThread = Executors.newSingleThreadExecutor { r ->
        Thread(r, "export").apply { priority = Thread.NORM_PRIORITY - 1 }
    }.asCoroutineDispatcher()

    fun init(context: Context) {
        ctx = context.applicationContext
        _jobs.value = try {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).map { ExportJob.fromJson(arr.getJSONObject(it)) }
                .map { if (it.state == ExportState.RUNNING) it.copy(state = ExportState.QUEUED) else it }
        } catch (_: Exception) {
            emptyList()
        }
    }

    val hasPending get() = _jobs.value.any { it.state == ExportState.QUEUED || it.state == ExportState.RUNNING }

    @Synchronized
    private fun save() {
        val arr = JSONArray()
        _jobs.value.forEach { arr.put(it.toJson()) }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
    }

    private fun update(id: String, persist: Boolean = false, t: (ExportJob) -> ExportJob) {
        synchronized(this) { _jobs.value = _jobs.value.map { if (it.id == id) t(it) else it } }
        if (persist) save()
    }

    fun job(id: String) = _jobs.value.firstOrNull { it.id == id }

    fun enqueue(bookId: String, engine: ExportEngine, kokoroVoice: Int, pocketVoice: String?, speed: Float, kbps: Int) {
        val meta = BookRepository.books.value.first { it.id == bookId }
        val job = ExportJob(
            id = UUID.randomUUID().toString(), bookId = bookId, title = meta.title, author = meta.author,
            engine = engine, kokoroVoice = kokoroVoice, pocketVoice = pocketVoice, speed = speed, kbps = kbps,
            createdAt = System.currentTimeMillis(), segmentsTotal = meta.totalSegments,
        )
        synchronized(this) { _jobs.value = listOf(job) + _jobs.value }
        save()
        startService()
    }

    fun startService() {
        if (!hasPending) return
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, ExportService::class.java))
        } catch (e: Exception) {
            Log.w(TAG, "cannot start export service", e)
        }
    }

    fun cancel(id: String) {
        update(id, persist = true) {
            if (it.state == ExportState.QUEUED || it.state == ExportState.RUNNING) it.copy(state = ExportState.CANCELLED, status = null) else it
        }
    }

    fun retry(id: String) {
        update(id, persist = true) { it.copy(state = ExportState.QUEUED, error = null) }
        startService()
    }

    fun remove(id: String) {
        cancel(id)
        synchronized(this) { _jobs.value = _jobs.value.filterNot { it.id == id } }
        save()
        File(tmpRoot, id).deleteRecursively()
    }

    private val tmpRoot get() = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "export-tmp")

    // ------------------------------------------------------------------ worker

    /** Runs queued jobs until none are left. Called by [ExportService]. */
    suspend fun runQueue(onProgress: (ExportJob) -> Unit) {
        while (true) {
            val job = _jobs.value.lastOrNull { it.state == ExportState.QUEUED || it.state == ExportState.RUNNING } ?: return
            try {
                process(job.id, onProgress)
            } catch (e: CancellationException) {
                update(job.id, persist = true) { if (it.state == ExportState.RUNNING) it.copy(state = ExportState.QUEUED, status = null) else it }
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "export failed", e)
                update(job.id, persist = true) { it.copy(state = ExportState.FAILED, error = e.message ?: e.toString(), status = null) }
            }
        }
    }

    private class Cancelled : Exception()

    private suspend fun process(id: String, onProgress: (ExportJob) -> Unit) {
        val start = job(id) ?: return
        val book = BookRepository.load(start.bookId)
        val chapters = book.chapterStarts.indices.filter { book.chapterStarts[it] >= 0 }
        val folder = safeName(start.title).ifEmpty { "Book" }
        update(id, persist = true) {
            it.copy(state = ExportState.RUNNING, chaptersTotal = chapters.size, segmentsTotal = book.segments.size, folder = folder, status = "Loading voice model…")
        }
        onProgress(job(id)!!)

        val engine = withContext(exportThread) { createEngine(start) }
        try {
            val sr = engine.sampleRate
            val totalChars = book.segments.sumOf { it.text.length }.toLong()
            var doneChars = book.segments.take(book.chapterStarts[chapters.getOrElse(start.chaptersDone) { chapters.last() }])
                .sumOf { it.text.length }.toLong()
            var sessionChars = 0L
            var computeMs = 0L
            var audioSec = 0.0
            var lastUi = 0L

            for ((k, ci) in chapters.withIndex()) {
                if (k < (job(id)?.chaptersDone ?: 0)) continue
                val first = book.chapterStarts[ci]
                val end = chapters.getOrNull(k + 1)?.let { book.chapterStarts[it] } ?: book.segments.size
                val chTitle = book.content.chapters[ci].title
                val tmp = File(tmpRoot, "$id/$k.mp3").apply { parentFile?.mkdirs() }

                Mp3Encoder(sr, job(id)!!.kbps).use { enc ->
                    FileOutputStream(tmp).use { out ->
                        out.write(Id3.tag(chTitle, start.title, start.author.ifEmpty { start.title }, k + 1, chapters.size))
                        enc.encode(FloatArray(sr / 2), out)
                        var si = first - 1
                        while (++si < end) {
                            if (job(id)?.state != ExportState.RUNNING) throw Cancelled()
                            waitForPlayer(id, onProgress)
                            var seg = book.segments[si]
                            val pocket = engine is PocketEngine
                            var text = if (pocket) PocketEngine.normalize(seg.text) else seg.text
                            // Pocket TTS garbles very short inputs such as headings: read them together with what follows.
                            while (pocket && text.length < 40 && si + 1 < end) {
                                doneChars += seg.text.length; sessionChars += seg.text.length
                                seg = book.segments[++si]
                                text = text.trimEnd() + " " + PocketEngine.normalize(seg.text)
                            }
                            val t0 = SystemClock.elapsedRealtime()
                            val pcm = withContext(exportThread) { synthesize(engine, start, text) }
                            val took = SystemClock.elapsedRealtime() - t0
                            computeMs += took
                            Log.d(TAG, "#$si ${text.length} chars -> %.1f s audio in $took ms".format(pcm.size.toDouble() / sr))
                            enc.encode(pcm, out)
                            val pauseMs = when {
                                seg.endsChapter -> 1000
                                seg.endsParagraph -> 450
                                else -> 120
                            }
                            enc.encode(FloatArray(sr * pauseMs / 1000), out)
                            audioSec += pcm.size.toDouble() / sr
                            doneChars += seg.text.length
                            sessionChars += seg.text.length
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastUi > 1500 || si == end - 1) {
                                lastUi = now
                                val charsPerSec = sessionChars * 1000.0 / computeMs.coerceAtLeast(1)
                                val eta = ((totalChars - doneChars) / charsPerSec).toLong()
                                val rtf = (audioSec * 1000 / computeMs.coerceAtLeast(1)).toFloat()
                                update(id) {
                                    it.copy(
                                        segmentsDone = si + 1, etaSeconds = eta, realtimeFactor = rtf,
                                        status = "Chapter ${k + 1} of ${chapters.size}",
                                        audioSeconds = start.audioSeconds + audioSec,
                                    )
                                }
                                onProgress(job(id)!!)
                            }
                        }
                        enc.finish(out)
                    }
                }
                val name = "%0${chapters.size.toString().length.coerceAtLeast(2)}d - %s.mp3".format(k + 1, safeName(chTitle).take(80))
                val uri = publish(tmp, folder, name)
                tmp.delete()
                update(id, persist = true) { it.copy(chaptersDone = k + 1, firstUri = it.firstUri ?: uri.toString(), files = it.files + ExportFile(chTitle, uri.toString())) }
            }
            update(id, persist = true) {
                it.copy(state = ExportState.DONE, segmentsDone = it.segmentsTotal, status = null, finishedAt = System.currentTimeMillis())
            }
            File(tmpRoot, id).deleteRecursively()
            onProgress(job(id)!!)
        } catch (_: Cancelled) {
            File(tmpRoot, id).deleteRecursively()
            update(id, persist = true) { it.copy(status = null) }
        } finally {
            withContext(exportThread) { engine.release() }
        }
    }

    private suspend fun waitForPlayer(id: String, onProgress: (ExportJob) -> Unit) {
        if (!PlayerController.state.value.playing) return
        update(id) { it.copy(status = "Waiting while the player is speaking") }
        onProgress(job(id)!!)
        while (PlayerController.state.value.playing && job(id)?.state == ExportState.RUNNING) delay(1000)
    }

    private fun createEngine(job: ExportJob): SpeechEngine {
        val threads = Settings.value.threads
        return when (job.engine) {
            ExportEngine.KOKORO -> {
                val v = Settings.value.variant
                require(ModelManager.isInstalled(v)) { "The Kokoro voice model is not downloaded" }
                KokoroEngine(ctx, v, threads)
            }
            ExportEngine.POCKET -> {
                require(PocketModel.isInstalled()) { "The Pocket TTS model is not downloaded" }
                val voice = PocketModel.voice(job.pocketVoice) ?: error("No Pocket TTS voice")
                val (ref, rate) = Wav.read(voice.file)
                PocketEngine(threads, ref, rate)
            }
        }
    }

    private fun synthesize(engine: SpeechEngine, job: ExportJob, text: String): FloatArray = when (engine) {
        is KokoroEngine -> engine.synthesize(text, VOICES.getOrElse(job.kokoroVoice) { VOICES[3] }, job.speed)
        is PocketEngine -> engine.synthesize(text)
        else -> error("Unknown engine")
    }

    private fun safeName(s: String) = s.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").replace(Regex("""\s+"""), " ").trim().trimEnd('.')

    /** Moves a finished chapter into the shared Audiobooks folder so any player app can see it. */
    private fun publish(tmp: File, folder: String, name: String): Uri {
        if (Build.VERSION.SDK_INT < 29) {
            val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC), folder).apply { mkdirs() }
            val dest = File(dir, name)
            tmp.copyTo(dest, overwrite = true)
            return Uri.fromFile(dest)
        }
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
            put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_AUDIOBOOKS}/$OUTPUT_ROOT/$folder")
            put(MediaStore.Audio.Media.IS_AUDIOBOOK, 1)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: error("Cannot create $name")
        resolver.openOutputStream(uri)?.use { out -> tmp.inputStream().use { it.copyTo(out) } } ?: error("Cannot write $name")
        resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        return uri
    }

    /** The chapter files of a job; for jobs saved before the list was kept, found in MediaStore by folder. */
    fun files(job: ExportJob): List<ExportFile> {
        if (job.files.isNotEmpty() || Build.VERSION.SDK_INT < 29) return job.files
        val out = ArrayList<ExportFile>()
        val base = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        ctx.contentResolver.query(
            base, arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME),
            "${MediaStore.Audio.Media.RELATIVE_PATH} = ?", arrayOf("${Environment.DIRECTORY_AUDIOBOOKS}/${job.root}/${job.folder}/"),
            "${MediaStore.Audio.Media.DISPLAY_NAME} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val title = c.getString(1).removeSuffix(".mp3").substringAfter(" - ")
                out += ExportFile(title, android.content.ContentUris.withAppendedId(base, c.getLong(0)).toString())
            }
        }
        return out
    }

    fun outputLocation(job: ExportJob) = "${Environment.DIRECTORY_AUDIOBOOKS}/${job.root}/${job.folder}"

    /**
     * Deletes the MP3 files of a finished, stopped or failed job and then forgets the job.
     * Returns the files Android does not let the app delete on its own (e.g. made before a reinstall);
     * the UI then asks the user with [MediaStore.createDeleteRequest] and calls [remove] when allowed.
     */
    suspend fun deleteFiles(id: String): List<Uri> {
        val job = job(id) ?: return emptyList()
        if (com.audiobook.reader.audio.Mp3Player.state.value.jobId == id) com.audiobook.reader.audio.Mp3Player.close()
        com.audiobook.reader.audio.Mp3Player.forget(id)
        val denied = withContext(Dispatchers.IO) {
            val out = ArrayList<Uri>()
            for (f in files(job)) {
                val uri = Uri.parse(f.uri)
                try {
                    if (uri.scheme == "file") File(uri.path!!).delete() else ctx.contentResolver.delete(uri, null, null)
                } catch (_: SecurityException) {
                    out += uri
                }
            }
            // The now empty book folder (allowed only when nothing else is left in it).
            runCatching {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_AUDIOBOOKS), "${job.root}/${job.folder}")
                if (dir.list()?.isEmpty() == true) dir.delete()
            }
            out
        }
        if (denied.isEmpty()) remove(id)
        return denied
    }

    /** For the UI: [LoadedBook] chapters are needed to estimate a book's length before exporting. */
    fun estimateHours(book: LoadedBook): Double = book.segments.sumOf { it.text.length } / 15.0 / 3600.0
}
