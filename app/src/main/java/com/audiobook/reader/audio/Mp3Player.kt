package com.audiobook.reader.audio

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.audiobook.reader.export.ExportJob
import com.audiobook.reader.export.ExportManager
import com.audiobook.reader.player.PlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class Mp3State(
    val jobId: String? = null,
    val title: String = "",
    val chapters: List<String> = emptyList(),
    val index: Int = 0,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val speed: Float = 1f,
) {
    val chapterTitle: String get() = chapters.getOrNull(index) ?: ""
}

/**
 * In-app player for exported audiobooks (MP3 per chapter, or M4B played chapter by chapter). The ExoPlayer lives here (application scope);
 * [Mp3PlaybackService] wraps it in a MediaSession for the notification, lock screen and headset buttons.
 */
object Mp3Player {
    lateinit var player: ExoPlayer
        private set
    private lateinit var ctx: Context
    private lateinit var prefs: SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(Mp3State())
    val state: StateFlow<Mp3State> = _state

    fun init(context: Context) {
        ctx = context.applicationContext
        prefs = ctx.getSharedPreferences("mp3_positions", Context.MODE_PRIVATE)
        player = ExoPlayer.Builder(ctx)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(30_000)
            .setSeekForwardIncrementMs(30_000)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && PlayerController.state.value.playing) PlayerController.pause()
                if (!isPlaying) save()
                refresh()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { save(); refresh() }
            override fun onPlaybackParametersChanged(p: PlaybackParameters) { refresh() }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    _state.value.jobId?.let { prefs.edit().remove(it).apply() }
                }
                refresh()
            }
        })
        scope.launch {
            var n = 0
            while (true) {
                delay(500)
                if (player.isPlaying) {
                    refresh()
                    if (++n % 10 == 0) save()
                }
            }
        }
    }

    /** Opens an exported book; continues where it was left unless [chapter] is given. */
    fun open(job: ExportJob, chapter: Int? = null) {
        val files = ExportManager.files(job)
        if (files.isEmpty()) return
        if (_state.value.jobId == job.id && player.mediaItemCount == files.size) {
            if (chapter != null) player.seekTo(chapter, 0)
            play()
            return
        }
        save()
        val items = files.mapIndexed { i, f ->
            MediaItem.Builder()
                .setMediaId("${job.id}#$i")
                .setUri(Uri.parse(f.uri))
                .apply {
                    // M4B: every chapter is a span of the same file.
                    if (f.startMs >= 0) setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(f.startMs)
                            .apply { if (i < files.lastIndex && f.endMs > f.startMs) setEndPositionMs(f.endMs) }
                            .build()
                    )
                }
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(f.title)
                        .setAlbumTitle(job.title)
                        .setArtist(job.author.ifEmpty { job.title })
                        .setTrackNumber(i + 1)
                        .setTotalTrackCount(files.size)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER)
                        .build()
                )
                .build()
        }
        val saved = prefs.getString(job.id, null)?.split(':')
        val startIndex = chapter ?: saved?.getOrNull(0)?.toIntOrNull()?.coerceIn(0, files.size - 1) ?: 0
        val startPos = if (chapter == null) saved?.getOrNull(1)?.toLongOrNull() ?: 0L else 0L
        val speed = prefs.getFloat("speed", 1f)
        _state.value = Mp3State(jobId = job.id, title = job.title, chapters = files.map { it.title }, index = startIndex, speed = speed)
        player.setMediaItems(items, startIndex, startPos)
        player.setPlaybackSpeed(speed)
        player.prepare()
        play()
    }

    fun play() {
        if (player.mediaItemCount == 0) return
        // The service keeps playback alive in the background and shows the media notification.
        // From the background (e.g. an adb intent while the screen is locked) Android refuses to start it;
        // playback still works, and Media3 starts the service once a controller connects.
        try {
            ctx.startService(Intent(ctx, Mp3PlaybackService::class.java))
        } catch (e: IllegalStateException) {
            android.util.Log.w("Mp3Player", "cannot start the playback service now", e)
        }
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0, 0)
        player.play()
    }

    fun pause() {
        if (::player.isInitialized) player.pause()
    }

    fun toggle() = if (player.isPlaying) pause() else play()
    fun seekTo(ms: Long) { player.seekTo(ms); refresh() }
    fun skip(seconds: Int) { if (seconds < 0) player.seekBack() else player.seekForward(); refresh() }
    fun chapter(i: Int) { player.seekTo(i, 0); refresh() }
    fun next() { if (player.hasNextMediaItem()) player.seekToNextMediaItem(); refresh() }

    /** Back to the start of the chapter, or to the previous chapter when already near its start. */
    fun previous() {
        if (player.currentPosition > 5_000 || !player.hasPreviousMediaItem()) player.seekTo(0) else player.seekToPreviousMediaItem()
        refresh()
    }

    fun setSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
        prefs.edit().putFloat("speed", speed).apply()
    }

    /** Stops playback and forgets the loaded book (the saved position is kept). */
    fun close() {
        save()
        player.stop()
        player.clearMediaItems()
        _state.value = Mp3State()
        ctx.stopService(Intent(ctx, Mp3PlaybackService::class.java))
    }

    private fun save() {
        val id = _state.value.jobId ?: return
        if (player.mediaItemCount == 0) return
        prefs.edit().putString(id, "${player.currentMediaItemIndex}:${player.currentPosition}").apply()
    }

    private fun refresh() {
        val s = _state.value
        if (s.jobId == null) return
        _state.value = s.copy(
            index = player.currentMediaItemIndex,
            playing = player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING),
            positionMs = player.currentPosition.coerceAtLeast(0),
            durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0,
            speed = player.playbackParameters.speed,
        )
    }

    fun forget(jobId: String) = prefs.edit().remove(jobId).apply()

    /** Saved chapter of an exported book, for showing "Continue chapter N" in the library. */
    fun savedChapter(jobId: String): Int? = prefs.getString(jobId, null)?.substringBefore(':')?.toIntOrNull()
}
