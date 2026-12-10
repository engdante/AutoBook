package com.audiobook.reader.player

import app.ownapps.speech.*

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.audiobook.reader.book.BookRepository
import com.audiobook.reader.book.LoadedBook
import com.audiobook.reader.tts.ModelManager
import com.audiobook.reader.tts.Pauses
import com.audiobook.reader.tts.TtsEngine
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

enum class SleepMode(val label: String, val minutes: Int) {
    OFF("Off", 0), M15("15 min", 15), M30("30 min", 30), M45("45 min", 45), M60("60 min", 60),
    CHAPTER("End of chapter", 0),
}

data class PlayerState(
    val book: LoadedBook? = null,
    val current: Int = 0,
    /** The user wants audio to play. */
    val playing: Boolean = false,
    /** Playing, but waiting for the model to produce audio. */
    val buffering: Boolean = false,
    val status: String? = null,
    val error: String? = null,
    val sleepMode: SleepMode = SleepMode.OFF,
    val sleepEndsAt: Long = 0L,
    /** Seconds of audio generated per second of compute, for the last sentences (>1 means faster than real time). */
    val speedFactor: Float = 0f,
)

/**
 * Turns the open book into speech: a producer synthesises upcoming sentences on the TTS thread while a
 * consumer streams finished audio into an [AudioTrack]. The sentence being heard is found by comparing
 * the track's playback head with the frame where each sentence started.
 */
object PlayerController {
    private const val TAG = "Player"
    private const val PREFETCH = 8

    private lateinit var ctx: Context
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, e -> Log.e(TAG, "player coroutine failed", e) }
    )
    private val ttsDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "tts").apply { priority = Thread.MAX_PRIORITY }
    }.asCoroutineDispatcher()
    private val audioDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "audio").apply { priority = Thread.MAX_PRIORITY }
    }.asCoroutineDispatcher()

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state

    private var pipeline: Job? = null
    private var sleepJob: Job? = null
    private var sleepChapter = -1
    @Volatile private var track: AudioTrack? = null
    private val audioManager by lazy { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private var focusRequest: AudioFocusRequest? = null
    private var resumeOnFocusGain = false

    fun init(context: Context) {
        ctx = context.applicationContext
    }

    // ------------------------------------------------------------------ public API

    suspend fun open(bookId: String) {
        val cur = _state.value.book
        if (cur?.meta?.id == bookId) return
        stop()
        val book = BookRepository.load(bookId)
        BookRepository.touch(bookId)
        // A new book starts after its front matter (copyright, contents…); the reader can still scroll back.
        val saved = BookRepository.positions.value[bookId] ?: book.firstContentSegment
        val pos = saved.coerceIn(0, (book.segments.size - 1).coerceAtLeast(0))
        _state.value = PlayerState(book = book, current = pos)
    }

    fun toggle() = if (_state.value.playing) pause() else play()

    fun play() {
        val s = _state.value
        val book = s.book ?: return
        if (book.segments.isEmpty()) return
        val settings = Settings.value
        val ready = TtsEngine.modelReady(settings)
        Log.i(TAG, "play: book=${book.meta.title} at ${s.current}, voice=${settings.lightVoice?.key ?: settings.variant.key} installed=$ready")
        if (!ready) {
            _state.update {
                it.copy(error = if (settings.lightVoice != null) "Download the voice first (voice settings)."
                else "Download the voice model first (Library → voice model).")
            }
            return
        }
        if (s.current >= book.segments.size - 1 && s.status == "Finished") {
            _state.update { it.copy(current = 0) }
        }
        com.audiobook.reader.audio.Mp3Player.pause()
        requestFocus()
        startService()
        val t = track
        if (pipeline?.isActive == true && t != null) {
            t.play()
            _state.update { it.copy(playing = true, error = null, status = null) }
        } else {
            startPipeline(_state.value.current)
        }
    }

    fun pause() {
        track?.pause()
        resumeOnFocusGain = false
        _state.update { it.copy(playing = false, buffering = false) }
    }

    fun seekTo(index: Int) {
        val book = _state.value.book ?: return
        val i = index.coerceIn(0, book.segments.size - 1)
        _state.update { it.copy(current = i, status = null) }
        BookRepository.savePosition(book.meta.id, i)
        if (_state.value.playing) startPipeline(i) else stopPipeline()
    }

    fun next() = seekTo(_state.value.current + 1)

    fun previous() = seekTo(_state.value.current - 1)

    fun nextChapter() {
        val s = _state.value
        val book = s.book ?: return
        val ch = book.segments[s.current].chapter
        val target = book.chapterStarts.withIndex().firstOrNull { it.index > ch && it.value >= 0 }?.value ?: return
        seekTo(target)
    }

    fun previousChapter() {
        val s = _state.value
        val book = s.book ?: return
        val ch = book.segments[s.current].chapter
        val start = book.chapterStarts[ch]
        // Like a CD player: first go to the start of this chapter, then to the previous one.
        if (s.current - start > 3 || ch == 0) {
            seekTo(start)
        } else {
            val prev = book.chapterStarts.withIndex().lastOrNull { it.index < ch && it.value >= 0 }?.value ?: start
            seekTo(prev)
        }
    }

    /** Re-synthesise from the current sentence after the voice, speed or model changed. */
    fun settingsChanged() {
        if (_state.value.playing) startPipeline(_state.value.current) else stopPipeline()
    }

    fun setSleep(mode: SleepMode) {
        sleepJob?.cancel()
        sleepChapter = -1
        val s = _state.value
        when (mode) {
            SleepMode.OFF -> _state.update { it.copy(sleepMode = mode, sleepEndsAt = 0) }
            SleepMode.CHAPTER -> {
                sleepChapter = s.book?.segments?.getOrNull(s.current)?.chapter ?: -1
                _state.update { it.copy(sleepMode = mode, sleepEndsAt = 0) }
            }
            else -> {
                val ends = System.currentTimeMillis() + mode.minutes * 60_000L
                _state.update { it.copy(sleepMode = mode, sleepEndsAt = ends) }
                sleepJob = scope.launch {
                    delay(mode.minutes * 60_000L)
                    pause()
                    _state.update { it.copy(sleepMode = SleepMode.OFF, sleepEndsAt = 0) }
                }
            }
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    /** Stops audio and releases the notification; the book stays open. */
    fun stop() {
        pause()
        stopPipeline()
        abandonFocus()
        ctx.stopService(Intent(ctx, PlaybackService::class.java))
    }

    fun close() {
        stop()
        _state.value = PlayerState()
    }

    // ------------------------------------------------------------------ pipeline

    private class Chunk(val index: Int, val samples: FloatArray, val silenceFrames: Int)

    private fun stopPipeline() {
        pipeline?.cancel()
        pipeline = null
        track?.let { t ->
            track = null
            try {
                t.pause(); t.flush(); t.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun startPipeline(from: Int) {
        val book = _state.value.book ?: return
        val previous = pipeline
        stopPipeline()
        val settings = Settings.value
        _state.update { it.copy(playing = true, buffering = true, error = null, status = null, current = from) }

        pipeline = scope.launch {
            previous?.cancelAndJoin()
            try {
                if (!TtsEngine.isLoaded(settings)) {
                    _state.update { it.copy(status = "Loading voice model…") }
                }
                withContext(ttsDispatcher) {
                    TtsEngine.load(ctx, settings)
                    TtsEngine.warmUp(settings)
                }
                _state.update { it.copy(status = null) }
            } catch (e: Throwable) {
                Log.e(TAG, "model load failed", e)
                _state.update { it.copy(playing = false, buffering = false, status = null, error = "Cannot load the voice model: ${e.message}") }
                return@launch
            }

            val sr = TtsEngine.sampleRate
            val t = createTrack(sr)
            track = t
            val channel = Channel<Chunk>(PREFETCH)
            // Frame where each sentence starts, in playback-head units. Guarded by `markers`.
            val markers = ArrayList<LongArray>() // [startFrame, index]
            val written = AtomicLong(0)

            // Producer: synthesise ahead on the TTS thread.
            launch(ttsDispatcher) {
                var i = from
                var audioSec = 0.0
                var computeSec = 0.0
                val loudness = Loudness(sr)
                while (i < book.segments.size) {
                    currentCoroutineContext().ensureActive()
                    val seg = book.segments[i]
                    val t0 = SystemClock.elapsedRealtime()
                    val samples = try {
                        loudness.process(Pauses.trim(TtsEngine.synthesize(seg.text, settings), sr))
                    } catch (e: Exception) {
                        Log.e(TAG, "synthesis failed for #$i", e)
                        FloatArray(0)
                    }
                    val ms = SystemClock.elapsedRealtime() - t0
                    computeSec += ms / 1000.0
                    Log.d(TAG, "#$i: ${seg.text.length} chars -> ${"%.1f".format(samples.size.toDouble() / sr)} s audio in $ms ms")
                    audioSec += samples.size.toDouble() / sr
                    if (computeSec > 0) {
                        val f = (audioSec / computeSec).toFloat()
                        _state.update { it.copy(speedFactor = f) }
                    }
                    val pauseMs = Pauses.afterMs(seg, Pauses.isHeading(seg, book.chapterStarts[seg.chapter] == i))
                    channel.send(Chunk(i, samples, (sr * pauseMs / 1000.0 / settings.speed).toInt()))
                    i++
                }
                channel.close()
            }

            // Tracker: map the playback head to the sentence being heard.
            launch {
                while (isActive) {
                    val head = t.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                    var idx = -1
                    synchronized(markers) {
                        for (m in markers) if (m[0] <= head) idx = m[1].toInt() else break
                        while (markers.size > 2 && markers[1][0] <= head) markers.removeAt(0)
                    }
                    val st = _state.value
                    val starving = st.playing && head >= written.get() - sr / 20
                    if (idx >= 0 && idx != st.current) onSentenceStarted(book, idx)
                    if (st.buffering != starving && st.status != "Finished") _state.update { it.copy(buffering = starving) }
                    delay(40)
                }
            }

            // Consumer: stream audio into the track.
            withContext(audioDispatcher) {
                if (_state.value.playing) t.play()
                for (chunk in channel) {
                    synchronized(markers) { markers += longArrayOf(written.get(), chunk.index.toLong()) }
                    writeFully(t, chunk.samples)
                    written.addAndGet(chunk.samples.size.toLong())
                    writeSilence(t, chunk.silenceFrames)
                    written.addAndGet(chunk.silenceFrames.toLong())
                }
                // Let the tail play out.
                while ((t.playbackHeadPosition.toLong() and 0xFFFFFFFFL) < written.get()) {
                    currentCoroutineContext().ensureActive()
                    delay(50)
                }
            }
            _state.update { it.copy(playing = false, buffering = false, status = "Finished") }
            stopPipeline()
        }
    }

    private fun onSentenceStarted(book: LoadedBook, idx: Int) {
        val prevChapter = book.segments[_state.value.current].chapter
        val chapter = book.segments[idx].chapter
        _state.update { it.copy(current = idx) }
        BookRepository.savePosition(book.meta.id, idx)
        if (_state.value.sleepMode == SleepMode.CHAPTER && chapter != prevChapter && prevChapter == sleepChapter) {
            pause()
            _state.update { it.copy(sleepMode = SleepMode.OFF) }
            seekTo(idx)
        }
    }

    private fun createTrack(sampleRate: Int): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, sampleRate * 4 / 2)) // ~0.5 s
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private suspend fun writeFully(t: AudioTrack, data: FloatArray, length: Int = data.size) {
        var off = 0
        while (off < length) {
            currentCoroutineContext().ensureActive()
            val n = t.write(data, off, min(4096, length - off), AudioTrack.WRITE_NON_BLOCKING)
            when {
                n < 0 -> {
                    currentCoroutineContext().ensureActive() // track released by a seek
                    throw IllegalStateException("AudioTrack write error $n")
                }
                n == 0 -> delay(15)
                else -> off += n
            }
        }
    }

    private val silence = FloatArray(4096)

    private suspend fun writeSilence(t: AudioTrack, frames: Int) {
        var left = frames
        while (left > 0) {
            val n = min(left, silence.size)
            writeFully(t, silence, n)
            left -= n
        }
    }

    // ------------------------------------------------------------------ system integration

    private fun startService() {
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, PlaybackService::class.java))
        } catch (e: Exception) {
            Log.w(TAG, "cannot start playback service", e)
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        scope.launch {
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> pause()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (_state.value.playing) {
                    pause(); resumeOnFocusGain = true
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> track?.setVolume(0.3f)
                AudioManager.AUDIOFOCUS_GAIN -> {
                    track?.setVolume(1f)
                    if (resumeOnFocusGain) {
                        resumeOnFocusGain = false; play()
                    }
                }
            }
        }
    }

    private fun requestFocus() {
        if (focusRequest != null) return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        audioManager.requestAudioFocus(req)
        focusRequest = req
    }

    private fun abandonFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
    }
}
