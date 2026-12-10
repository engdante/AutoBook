package com.audiobook.reader.tts

import android.content.Context
import app.ownapps.speech.SpeechChecker
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Moonshine Tiny (English, int8, ~120 MB) speech recognition, used to listen back to what the TTS
 * produced and catch skipped, repeated or garbled words. Downloaded on demand through model-manager
 * (catalog id [ID] in assets/models.json); the recogniser itself is core/speech [SpeechChecker].
 */
object AsrModel {
    const val ID = "moonshine-tiny-en"

    val APPROX_MB: Int get() = ModelManager.sizeMb(ID)

    @Suppress("UNUSED_PARAMETER")
    fun init(context: Context) = Unit // ModelManager.init does the work

    val status: StateFlow<ModelStatus> get() = ModelManager.status(ID)
    val dir: File get() = ModelManager.dir(ID)

    fun isInstalled() = ModelManager.isInstalled(ID)
    fun download() = ModelManager.download(ID)

    fun checker(threads: Int = 2): SpeechChecker {
        val t0 = System.currentTimeMillis()
        return SpeechChecker(dir, threads).also {
            android.util.Log.i("AsrModel", "Moonshine loaded in ${System.currentTimeMillis() - t0} ms")
        }
    }
}
