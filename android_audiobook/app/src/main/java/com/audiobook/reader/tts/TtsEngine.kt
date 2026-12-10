package com.audiobook.reader.tts

import android.content.Context
import app.ownapps.speech.KokoroEngine
import app.ownapps.speech.LightEngine
import app.ownapps.speech.LightVoice
import app.ownapps.speech.SpeechEngine
import com.audiobook.reader.player.AppSettings

// The engines (Kokoro, Piper/Kitten, Pocket, Moonshine, G2P, loudness) live in core/speech (app.ownapps.speech).

/** Kokoro for [v], from the folder model-manager installs it in. */
fun kokoro(context: Context, v: ModelVariant, threads: Int) =
    KokoroEngine(context, ModelManager.dir(v), v.modelFile, threads)

/** A fast voice's model, from the folder model-manager installs it in. */
fun lightEngine(context: Context, v: LightVoice, threads: Int = LightEngine.DEFAULT_THREADS) =
    LightEngine(context, ModelManager.dir(v.modelId), v.kind, v.modelFile, threads)

/**
 * The player's voice: Kokoro (any of its 28 voices) or a fast voice (Piper/Kitten).
 * Used from the player's TTS thread only.
 */
object TtsEngine {
    private var engine: SpeechEngine? = null
    /** What [engine] is: "kokoro:<variant>:<threads>" or "light:<model id>". */
    private var loadedKey: String? = null

    val sampleRate: Int get() = engine?.sampleRate ?: 24000

    private fun key(s: AppSettings) = s.lightVoice?.let { "light:${it.modelId}" } ?: "kokoro:${s.variant.key}:${s.threads}"

    /** The model of the chosen voice is downloaded. */
    fun modelReady(s: AppSettings) = s.lightVoice?.let { ModelManager.isInstalled(it.modelId) } ?: ModelManager.isInstalled(s.variant)

    fun isLoaded(s: AppSettings) = engine != null && loadedKey == key(s)

    fun load(context: Context, s: AppSettings) {
        if (isLoaded(s)) return
        release()
        val lv = s.lightVoice
        engine = if (lv != null) lightEngine(context, lv) else kokoro(context, s.variant, s.threads)
        loadedKey = key(s)
    }

    /** Loads the lexicon for the voice ahead of the first sentence. */
    fun warmUp(s: AppSettings) {
        (engine as? KokoroEngine)?.phonemes("Hello.", s.voice)
    }

    fun release() {
        engine?.release()
        engine = null
        loadedKey = null
    }

    fun synthesize(text: String, s: AppSettings): FloatArray {
        val e = engine ?: throw IllegalStateException("Voice model not loaded")
        val lv = s.lightVoice
        return if (lv != null) (e as LightEngine).synthesize(text, lv, s.speed)
        else (e as KokoroEngine).synthesize(text, s.voice, s.speed)
    }
}
