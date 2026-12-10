package com.audiobook.reader.tts

import app.ownapps.speech.*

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
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A voice for Pocket TTS: a reference recording whose voice is cloned. */
data class PocketVoice(val key: String, val name: String, val file: File, val builtIn: Boolean)

/**
 * Kyutai Pocket TTS (sherpa-onnx export). The .tar.bz2 package is a model-manager catalog entry
 * ([ID]): resumed after a stop, checked with sha256, only the needed files are unpacked.
 */
object PocketModel {
    const val ID = "pocket-tts"

    private lateinit var ctx: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _voices = MutableStateFlow<List<PocketVoice>>(emptyList())
    val voices: StateFlow<List<PocketVoice>> = _voices

    val status: StateFlow<ModelStatus> get() = ModelManager.status(ID)
    val approxMb: Int get() = ModelManager.sizeMb(ID)

    fun init(context: Context) {
        ctx = context.applicationContext
        migrateOldInstall()
        refresh()
        scope.launch { status.collect { refresh() } } // the built-in voice appears when the download ends
    }

    val dir: File get() = ModelManager.dir(ID)
    private val customDir: File get() = File(ctx.filesDir, "voices").apply { mkdirs() }

    /** Uses the int8 build of a component when it is present (smaller), else full precision. */
    fun file(base: String) = if (File(dir, "$base.int8.onnx").isFile) "$base.int8.onnx" else "$base.onnx"

    fun isInstalled() = ModelManager.isInstalled(ID)

    /** Before the catalog (app 1.1) the reference voice was in test_wavs/ and a stopped download left ".partial". */
    private fun migrateOldInstall() {
        val old = File(dir, "test_wavs/bria.wav")
        if (File(dir, ".partial").exists()) { dir.deleteRecursively(); return }
        if (old.isFile && !File(dir, "bria.wav").exists()) old.renameTo(File(dir, "bria.wav"))
        File(dir, "test_wavs").delete()
    }

    fun refresh() {
        val list = ArrayList<PocketVoice>()
        val bria = File(dir, "bria.wav")
        if (isInstalled() && bria.isFile) list += PocketVoice("bria", "Bria (storyteller)", bria, true)
        customDir.listFiles { f -> f.extension == "wav" }?.sortedBy { it.name }?.forEach {
            list += PocketVoice("custom:" + it.nameWithoutExtension, it.nameWithoutExtension, it, false)
        }
        _voices.value = list
    }

    fun voice(key: String?): PocketVoice? = _voices.value.firstOrNull { it.key == key } ?: _voices.value.firstOrNull()

    fun delete() = ModelManager.delete(ID)

    fun download() = ModelManager.download(ID)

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
