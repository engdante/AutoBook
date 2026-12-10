package com.audiobook.reader.tts

import android.content.Context
import app.ownapps.speech.LightVoice
import app.ownapps.speech.Voice

/** A voice the user can pick: one of the Kokoro voices or a fast voice. */
sealed interface VoiceChoice {
    val key: String
    val name: String
    val detail: String
    /** Catalog id of the model it needs. */
    val modelId: String

    data class Kokoro(val voice: Voice) : VoiceChoice {
        override val key get() = VoiceSamples.key(voice)
        override val name get() = voice.name
        override val detail get() = "${voice.accent} ${voice.gender}"
        override val modelId get() = ModelVariant.HQ.key
    }

    data class Fast(val voice: LightVoice) : VoiceChoice {
        override val key get() = VoiceSamples.key(voice)
        override val name get() = voice.name
        override val detail get() = "${voice.accent} ${voice.gender}"
        override val modelId get() = voice.modelId
    }
}

/**
 * How fast this phone speaks a voice: loads its model, speaks a short sentence to warm up, then a
 * longer one, and returns seconds of work per second of speech (below 1 = faster than real time).
 */
object VoiceTest {
    private const val WARM_UP = "Hello there."
    private const val TEXT = "The little boat with the red sail rocked gently on the dark and quiet water, far from the shore."

    fun measure(context: Context, choice: VoiceChoice, kokoroThreads: Int): Double {
        when (choice) {
            is VoiceChoice.Kokoro -> {
                val k = kokoro(context, ModelVariant.HQ, kokoroThreads)
                try {
                    k.synthesize(WARM_UP, choice.voice, 1f)
                    return time(k.sampleRate) { k.synthesize(TEXT, choice.voice, 1f) }
                } finally { k.release() }
            }
            is VoiceChoice.Fast -> {
                val e = lightEngine(context, choice.voice)
                try {
                    e.synthesize(WARM_UP, choice.voice, 1f)
                    return time(e.sampleRate) { e.synthesize(TEXT, choice.voice, 1f) }
                } finally { e.release() }
            }
        }
    }

    private inline fun time(sr: Int, synth: () -> FloatArray): Double {
        val t0 = System.nanoTime()
        val pcm = synth()
        val sec = (System.nanoTime() - t0) / 1e9
        return if (pcm.isEmpty()) Double.NaN else sec / (pcm.size.toDouble() / sr)
    }
}
