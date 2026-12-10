package com.audiobook.reader.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import app.ownapps.speech.KOKORO_VOICES
import app.ownapps.speech.LIGHT_VOICES
import app.ownapps.speech.Loudness
import app.ownapps.speech.Voice
import app.ownapps.speech.LightVoice
import com.audiobook.reader.export.Mp3Encoder
import java.io.File
import java.io.FileOutputStream

/**
 * Short recordings of every voice, built into the app (assets/voice_samples/<key>.mp3), so a new
 * user can hear them all before downloading anything. Made on a phone with the app's own engines
 * by the debug action MAKE_SAMPLES ([make]) and copied into the assets.
 */
object VoiceSamples {
    /** Public domain (Lewis Carroll). */
    val SENTENCES = listOf(
        "Alice was beginning to get very tired of sitting by her sister on the bank, and of having nothing to do.",
        "Once or twice she had peeped into the book her sister was reading, but it had no pictures in it.",
    )

    fun key(v: Voice) = "kokoro-${v.code}"
    fun key(v: LightVoice) = v.key

    private var player: MediaPlayer? = null

    /** Plays the sample of [key]; [onEnd] when it finishes or is replaced. */
    fun play(context: Context, key: String, onEnd: () -> Unit) {
        stop()
        val afd = try { context.assets.openFd("voice_samples/$key.mp3") } catch (_: Exception) { onEnd(); return }
        player = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            setOnCompletionListener { onEnd(); stop() }
            prepare()
            start()
        }
    }

    fun stop() {
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
    }

    fun hasSample(context: Context, key: String) =
        runCatching { context.assets.openFd("voice_samples/$key.mp3").close(); true }.getOrDefault(false)

    /** Debug: writes files/voice_samples/<key>.mp3 for every voice whose model is installed. */
    fun make(context: Context) {
        val out = File(context.getExternalFilesDir(null), "voice_samples").apply { mkdirs() }
        if (ModelManager.isInstalled(ModelVariant.HQ)) {
            val k = kokoro(context, ModelVariant.HQ, 4)
            try {
                for (v in KOKORO_VOICES) write(File(out, key(v) + ".mp3"), k.sampleRate) { k.synthesize(it, v, 1f) }
            } finally { k.release() }
        }
        for (lv in LIGHT_VOICES) {
            if (!ModelManager.isInstalled(lv.modelId)) continue
            val e = lightEngine(context, lv)
            try { write(File(out, key(lv) + ".mp3"), e.sampleRate) { e.synthesize(it, lv, 1f) } } finally { e.release() }
        }
        Log.i("VoiceSamples", "written to $out: ${out.list()?.sorted()}")
    }

    private fun write(f: File, sr: Int, synth: (String) -> FloatArray) {
        val loud = Loudness(sr)
        val parts = ArrayList<FloatArray>()
        for ((i, s) in SENTENCES.withIndex()) {
            parts += loud.process(Pauses.trim(synth(s), sr))
            parts += FloatArray(sr * (if (i == SENTENCES.size - 1) 300 else 450) / 1000)
        }
        val pcm = FloatArray(parts.sumOf { it.size }).also { a -> var p = 0; parts.forEach { it.copyInto(a, p); p += it.size } }
        FileOutputStream(f).use { os ->
            Mp3Encoder(sr, 40).use { enc -> enc.encode(pcm, os); enc.finish(os) }
        }
    }

}
