package com.audiobook.reader.player

import app.ownapps.speech.*

import android.content.Context
import com.audiobook.reader.tts.ModelVariant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class AppSettings(
    val voiceId: Int = DEFAULT_VOICE_ID,
    val speed: Float = 1.0f,
    val variant: ModelVariant = ModelVariant.HQ,
    val threads: Int = 4,
    val textScale: Float = 1.0f,
    /** A fast voice (Piper/Kitten, core/speech LIGHT_VOICES) by key; null = a Kokoro voice ([voiceId]). */
    val lightVoiceKey: String? = null,
) {
    val voice get() = VOICES.getOrElse(voiceId) { VOICES[DEFAULT_VOICE_ID] }
    val lightVoice get() = lightVoice(lightVoiceKey)
}

object Settings {
    private lateinit var ctx: Context
    private val prefs by lazy { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    private val _state = MutableStateFlow(AppSettings())
    val state: StateFlow<AppSettings> = _state
    val value: AppSettings get() = _state.value

    fun init(context: Context) {
        ctx = context.applicationContext
        val cores = Runtime.getRuntime().availableProcessors()
        _state.value = AppSettings(
            voiceId = offeredKokoroVoice(prefs.getInt("voice", DEFAULT_VOICE_ID)),
            speed = prefs.getFloat("speed", 1.0f),
            variant = ModelVariant.fromKey(prefs.getString("variant", null)),
            // Measured on an 8-core phone: 6 threads ~1.5x real time, 4 threads ~0.9x.
            threads = prefs.getInt("threads", if (cores >= 8) 6 else (cores - 1).coerceAtLeast(2)),
            textScale = prefs.getFloat("textScale", 1.0f),
            // a voice that is no longer offered (e.g. "aru-02") falls back to Kokoro
            lightVoiceKey = prefs.getString("lightVoice", null)?.takeIf { app.ownapps.speech.lightVoice(it) != null },
        )
    }

    /** False until the user has gone through the first-run voice chooser (or skipped it). */
    var voiceChosen: Boolean
        get() = prefs.getBoolean("voiceChosen", false)
        set(v) = prefs.edit().putBoolean("voiceChosen", v).apply()

    /** Seconds of work per second of speech measured on this phone for a voice; null = not measured. */
    fun measuredRtf(voiceKey: String): Float? = prefs.getFloat("rtf:$voiceKey", -1f).takeIf { it > 0 }

    fun setMeasuredRtf(voiceKey: String, rtf: Float) = prefs.edit().putFloat("rtf:$voiceKey", rtf).apply()

    fun update(transform: (AppSettings) -> AppSettings) {
        val s = transform(_state.value)
        _state.value = s
        prefs.edit()
            .putInt("voice", s.voiceId)
            .putFloat("speed", s.speed)
            .putString("variant", s.variant.key)
            .putInt("threads", s.threads)
            .putFloat("textScale", s.textScale)
            .putString("lightVoice", s.lightVoiceKey)
            .apply()
    }
}
