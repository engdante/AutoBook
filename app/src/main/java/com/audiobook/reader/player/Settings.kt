package com.audiobook.reader.player

import android.content.Context
import com.audiobook.reader.tts.DEFAULT_VOICE_ID
import com.audiobook.reader.tts.ModelVariant
import com.audiobook.reader.tts.VOICES
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class AppSettings(
    val voiceId: Int = DEFAULT_VOICE_ID,
    val speed: Float = 1.0f,
    val variant: ModelVariant = ModelVariant.HQ,
    val threads: Int = 4,
    val textScale: Float = 1.0f,
) {
    val voice get() = VOICES.getOrElse(voiceId) { VOICES[DEFAULT_VOICE_ID] }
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
            voiceId = prefs.getInt("voice", DEFAULT_VOICE_ID),
            speed = prefs.getFloat("speed", 1.0f),
            variant = ModelVariant.fromKey(prefs.getString("variant", null)),
            // Measured on an 8-core phone: 6 threads ~1.5x real time, 4 threads ~0.9x.
            threads = prefs.getInt("threads", if (cores >= 8) 6 else (cores - 1).coerceAtLeast(2)),
            textScale = prefs.getFloat("textScale", 1.0f),
        )
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val s = transform(_state.value)
        _state.value = s
        prefs.edit()
            .putInt("voice", s.voiceId)
            .putFloat("speed", s.speed)
            .putString("variant", s.variant.key)
            .putInt("threads", s.threads)
            .putFloat("textScale", s.textScale)
            .apply()
    }
}
