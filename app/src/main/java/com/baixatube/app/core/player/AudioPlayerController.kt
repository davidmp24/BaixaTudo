package com.baixatube.app.core.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

data class PlayerState(
    val currentTitle: String = "",
    val currentUri: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

@Singleton
class AudioPlayerController @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var progressJob: Job? = null
    private var loopRange: Pair<Long, Long>? = null

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private var _exoPlayer: ExoPlayer? = null

    private fun getOrCreatePlayer(): ExoPlayer {
        _exoPlayer?.let { return it }
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        return ExoPlayer.Builder(context)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        _state.update { it.copy(isPlaying = isPlaying) }
                        if (isPlaying) startProgressLoop() else stopProgressLoop()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) {
                            val dur = duration.coerceAtLeast(0L)
                            _state.update { it.copy(durationMs = dur) }
                        } else if (playbackState == Player.STATE_ENDED) {
                            loopRange?.let { (start, _) ->
                                seekTo(start)
                                play()
                            } ?: _state.update { it.copy(isPlaying = false, positionMs = 0L) }
                        }
                    }
                })
            }
            .also { _exoPlayer = it }
    }

    fun loadAndPlay(uri: Uri, title: String) {
        val player = getOrCreatePlayer()
        loopRange = null
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.playWhenReady = true
        _state.update {
            it.copy(
                currentTitle = title,
                currentUri = uri.toString(),
                positionMs = 0L
            )
        }
    }

    fun loadOnly(uri: Uri, title: String) {
        val player = getOrCreatePlayer()
        loopRange = null
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.playWhenReady = false
        _state.update {
            it.copy(
                currentTitle = title,
                currentUri = uri.toString(),
                positionMs = 0L
            )
        }
    }

    fun togglePlayPause() {
        val player = _exoPlayer ?: return
        if (player.isPlaying) {
            player.pause()
        } else {
            loopRange?.let { (start, end) ->
                if (player.currentPosition < start || player.currentPosition >= end) {
                    player.seekTo(start)
                }
            }
            player.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val player = _exoPlayer ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
    }

    fun setLoopRange(range: Pair<Long, Long>?) {
        loopRange = range
    }

    fun pauseIfPlaying() {
        if (_exoPlayer?.isPlaying == true) {
            _exoPlayer?.pause()
        }
    }

    fun stop() {
        stopProgressLoop()
        loopRange = null
        _exoPlayer?.stop()
        _state.update { PlayerState() }
    }

    fun release() {
        stopProgressLoop()
        loopRange = null
        _exoPlayer?.release()
        _exoPlayer = null
        _state.update { PlayerState() }
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (true) {
                val player = _exoPlayer ?: break
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.coerceAtLeast(0L)
                _state.update { it.copy(positionMs = pos, durationMs = dur) }

                loopRange?.let { (start, end) ->
                    if (pos >= end && end > start) {
                        player.seekTo(start)
                    }
                }
                delay(80L)
            }
        }
    }

    private fun stopProgressLoop() {
        progressJob?.cancel()
    }
}
