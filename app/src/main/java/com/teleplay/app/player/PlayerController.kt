package com.teleplay.app.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import com.teleplay.app.data.AppSettings
import com.teleplay.app.data.TelePlayDao
import com.teleplay.app.data.TrackEntity
import com.teleplay.app.data.TrackSource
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

enum class RepeatOption { OFF, ALL, ONE }

data class PlaybackPosition(
    val positionMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val durationMs: Long = 0L
)

data class PlaybackUiState(
    val queue: List<TrackEntity> = emptyList(),
    val currentIndex: Int = -1,
    val currentTrack: TrackEntity? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatOption: RepeatOption = RepeatOption.OFF,
    val playbackSpeed: Float = 1.0f,
    val sleepTimerRemainingMs: Long = 0L
)

class PlayerController(
    private val context: Context,
    private val dao: TelePlayDao,
    private val settings: AppSettings,
    private val prefetchManager: PrefetchManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private var positionJob: Job? = null
    private var sleepTimerJob: Job? = null

    private val _state = MutableStateFlow(
        PlaybackUiState(playbackSpeed = settings.state.value.playbackSpeed)
    )
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    // Ticks every 400ms, so it lives apart from `state`: collecting `state` must not recompose the whole app.
    private val _position = MutableStateFlow(PlaybackPosition())
    val position: StateFlow<PlaybackPosition> = _position.asStateFlow()

    fun connect() {
        if (controller != null) return
        val sessionToken = SessionToken(context, ComponentName(context, TelePlayMediaService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        future.addListener(
            {
                runCatching {
                    val mc = future.get()
                    controller = mc
                    mc.setPlaybackParameters(PlaybackParameters(settings.state.value.playbackSpeed))
                    mc.addListener(playerListener)
                    syncStateFromPlayer(mc)
                    startPositionTicker()
                }
            },
            MoreExecutors.directExecutor()
        )
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
            controller?.let { mc -> _position.update { it.copy(durationMs = mc.duration.coerceAtLeast(0L)) } }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val mc = controller ?: return
            val idx = mc.currentMediaItemIndex
            val queue = _state.value.queue
            val track = queue.getOrNull(idx)
            _state.update {
                it.copy(
                    currentIndex = idx,
                    currentTrack = track
                )
            }
            _position.value = PlaybackPosition(durationMs = mc.duration.coerceAtLeast(0L))
            if (track != null) {
                scope.launch(Dispatchers.IO) {
                    dao.markPlayed(track.id)
                }
                prefetchManager.prefetchUpcoming(queue, idx)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Toast.makeText(
                context,
                if (_state.value.currentTrack?.source == TrackSource.YOUTUBE) "Couldn't play this track. Check that YouTube opens on this connection."
                else "Couldn't play this track. Check connection and Telegram sign-in.",
                Toast.LENGTH_LONG
            ).show()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _state.update { it.copy(shuffleEnabled = shuffleModeEnabled) }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            val opt = when (repeatMode) {
                Player.REPEAT_MODE_ALL -> RepeatOption.ALL
                Player.REPEAT_MODE_ONE -> RepeatOption.ONE
                else -> RepeatOption.OFF
            }
            _state.update { it.copy(repeatOption = opt) }
        }
    }

    private fun startPositionTicker() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (true) {
                val mc = controller
                if (mc != null && mc.mediaItemCount > 0) {
                    _position.value = PlaybackPosition(
                        positionMs = mc.currentPosition.coerceAtLeast(0L),
                        bufferedPositionMs = mc.bufferedPosition.coerceAtLeast(0L),
                        durationMs = mc.duration.coerceAtLeast(0L)
                    )
                }
                delay(400L)
            }
        }
    }

    private fun syncStateFromPlayer(mc: MediaController) {
        _state.update {
            it.copy(
                isPlaying = mc.isPlaying,
                isBuffering = mc.playbackState == Player.STATE_BUFFERING,
                shuffleEnabled = mc.shuffleModeEnabled,
                repeatOption = when (mc.repeatMode) {
                    Player.REPEAT_MODE_ALL -> RepeatOption.ALL
                    Player.REPEAT_MODE_ONE -> RepeatOption.ONE
                    else -> RepeatOption.OFF
                }
            )
        }
        _position.value = PlaybackPosition(
            positionMs = mc.currentPosition.coerceAtLeast(0L),
            durationMs = mc.duration.coerceAtLeast(0L)
        )
    }

    private fun buildMediaItem(track: TrackEntity): MediaItem {
        // Telegram and YouTube tracks are resolved at load time by TdLibDataSource: device copy first, else stream.
        val uri: Uri = if (track.source == TrackSource.LOCAL && !track.localUri.isNullOrBlank()) {
            Uri.parse(track.localUri)
        } else {
            Uri.parse("tdlib://track/${track.id}")
        }

        val extras = Bundle().apply { putLong("trackId", track.id) }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title.ifBlank { track.displayName })
            .setArtist(track.artist.ifBlank { track.chatTitle.ifBlank { "TelePlay" } })
            .setExtras(extras)
            .apply {
                if (!track.artworkPath.isNullOrBlank()) {
                    val artUri = if (track.artworkPath.startsWith("content://")) {
                        Uri.parse(track.artworkPath)
                    } else {
                        Uri.fromFile(java.io.File(track.artworkPath))
                    }
                    setArtworkUri(artUri)
                }
            }
            .build()

        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(uri)
            .setMediaMetadata(metadata)
            .build()
    }

    fun playTracks(tracks: List<TrackEntity>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val mc = controller ?: return
        val safeIdx = startIndex.coerceIn(0, tracks.lastIndex)
        val items = tracks.map { buildMediaItem(it) }
        _state.update {
            it.copy(
                queue = tracks,
                currentIndex = safeIdx,
                currentTrack = tracks[safeIdx]
            )
        }
        mc.setMediaItems(items, safeIdx, 0L)
        mc.prepare()
        mc.play()
        scope.launch(Dispatchers.IO) {
            dao.markPlayed(tracks[safeIdx].id)
        }
        prefetchManager.prefetchUpcoming(tracks, safeIdx)
    }

    /**
     * Puts the track directly after the playing one; a copy queued elsewhere is moved there.
     * Returns false if it is the playing track itself.
     */
    fun addToQueue(track: TrackEntity): Boolean {
        val mc = controller ?: return false
        if (_state.value.queue.isEmpty()) {
            playTracks(listOf(track), 0)
            return true
        }
        if (track.id == _state.value.currentTrack?.id) return false
        removeTrack(track.id)
        val queue = _state.value.queue.toMutableList()
        val insertIndex = (mc.currentMediaItemIndex + 1).coerceIn(0, queue.size)
        queue.add(insertIndex, track)
        _state.update { it.copy(queue = queue) }
        mc.addMediaItem(insertIndex, buildMediaItem(track))
        prefetchManager.prefetchUpcoming(queue, mc.currentMediaItemIndex)
        return true
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val mc = controller ?: return
        val currentQueue = _state.value.queue.toMutableList()
        if (fromIndex !in currentQueue.indices || toIndex !in currentQueue.indices || fromIndex == toIndex) return
        val item = currentQueue.removeAt(fromIndex)
        currentQueue.add(toIndex, item)
        _state.update { it.copy(queue = currentQueue) }
        mc.moveMediaItem(fromIndex, toIndex)
        val newCurrentIdx = mc.currentMediaItemIndex
        _state.update {
            it.copy(
                currentIndex = newCurrentIdx,
                currentTrack = currentQueue.getOrNull(newCurrentIdx)
            )
        }
        prefetchManager.prefetchUpcoming(currentQueue, newCurrentIdx)
    }

    fun removeQueueItem(index: Int) {
        val mc = controller ?: return
        val currentQueue = _state.value.queue.toMutableList()
        if (index !in currentQueue.indices) return
        currentQueue.removeAt(index)
        _state.update { it.copy(queue = currentQueue) }
        mc.removeMediaItem(index)
        val newIdx = mc.currentMediaItemIndex
        _state.update {
            it.copy(
                currentIndex = if (currentQueue.isEmpty()) -1 else newIdx,
                currentTrack = currentQueue.getOrNull(newIdx)
            )
        }
        prefetchManager.prefetchUpcoming(currentQueue, newIdx)
    }

    fun removeTrack(trackId: Long) {
        val queue = _state.value.queue
        // From the end, so earlier positions stay valid.
        queue.indices.reversed().filter { queue[it].id == trackId }.forEach(::removeQueueItem)
    }

    fun jumpToQueueIndex(index: Int) {
        val mc = controller ?: return
        val queue = _state.value.queue
        if (index !in queue.indices) return
        mc.seekTo(index, 0L)
        mc.prepare()
        mc.play()
    }

    fun clearQueue() {
        val mc = controller ?: return
        mc.clearMediaItems()
        _state.update {
            it.copy(
                queue = emptyList(),
                currentIndex = -1,
                currentTrack = null,
                isPlaying = false
            )
        }
        _position.value = PlaybackPosition()
    }

    fun togglePlayPause() {
        val mc = controller ?: return
        if (mc.isPlaying) {
            mc.pause()
        } else {
            // After an error the player is idle and has to be prepared again before it can play.
            if (mc.playbackState == Player.STATE_IDLE) mc.prepare()
            mc.play()
        }
    }

    fun skipNext() {
        controller?.seekToNextMediaItem()
    }

    fun skipPrevious() {
        val mc = controller ?: return
        if (mc.currentPosition > 3_000L) {
            mc.seekTo(0L)
        } else {
            mc.seekToPreviousMediaItem()
        }
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun toggleShuffle() {
        val mc = controller ?: return
        mc.shuffleModeEnabled = !mc.shuffleModeEnabled
    }

    fun cycleRepeatMode() {
        val mc = controller ?: return
        mc.repeatMode = when (mc.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        settings.setPlaybackSpeed(clamped)
        controller?.setPlaybackParameters(PlaybackParameters(clamped))
        _state.update { it.copy(playbackSpeed = clamped) }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _state.update { it.copy(sleepTimerRemainingMs = 0L) }
            return
        }
        val endTime = System.currentTimeMillis() + minutes * 60_000L
        sleepTimerJob = scope.launch {
            while (true) {
                val remaining = (endTime - System.currentTimeMillis()).coerceAtLeast(0L)
                _state.update { it.copy(sleepTimerRemainingMs = remaining) }
                if (remaining == 0L) {
                    controller?.pause()
                    break
                }
                delay(1000L)
            }
        }
    }

    /** Keeps queued tracks current (download state, favorite, note) with the database. */
    fun syncTracks(latest: List<TrackEntity>) {
        val byId = latest.associateBy { it.id }
        _state.update { st ->
            st.copy(
                queue = st.queue.map { byId[it.id] ?: it },
                currentTrack = st.currentTrack?.let { byId[it.id] ?: it }
            )
        }
    }
}
