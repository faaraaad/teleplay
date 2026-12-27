package com.teleplay.app.player

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.teleplay.app.voice.VoiceAction
import android.content.Intent
import android.content.pm.PackageManager
import androidx.media3.common.Player
import com.teleplay.app.voice.VoiceCommandService
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.teleplay.app.MainActivity
import com.teleplay.app.TelePlayApp

class TelePlayMediaService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private val scope = MainScope()
    private val playing = MutableStateFlow(false)
    private val voiceCommands = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val player = mediaSession?.player ?: return
            when (VoiceAction.entries.firstOrNull { it.name == intent.getStringExtra(VoiceCommandService.EXTRA_ACTION) }) {
                VoiceAction.PAUSE -> player.pause()
                VoiceAction.NEXT -> player.seekToNextMediaItem()
                VoiceAction.BACK -> player.seekToPreviousMediaItem()
                VoiceAction.SHUFFLE -> player.shuffleModeEnabled = !player.shuffleModeEnabled
                null -> Unit
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val app = application as TelePlayApp

        val dataSourceFactory = TdLibDataSource.Factory(
            context = this,
            dao = app.database.dao(),
            tdLib = app.tdLibManager,
            publicStorage = app.publicStorage,
            youTube = app.youTubeManager
        )

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            // SPEECH is how media3 pauses instead of ducking when another app plays a voice message.
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(object : Player.Listener {
            // Buffering between tracks counts as playing, so the mic is not reopened every song.
            override fun onEvents(p: Player, events: Player.Events) {
                playing.value = p.playWhenReady &&
                    p.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                    (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING)
            }
        })
        ContextCompat.registerReceiver(
            this, voiceCommands, IntentFilter(VoiceCommandService.ACTION_COMMAND), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        val voice = Intent(this, VoiceCommandService::class.java)
        scope.launch {
            combine(playing, app.settings.state.map { it.voice }.distinctUntilChanged(), app.micBusy, app.resumes) { on, config, busy, _ ->
                config.takeIf { on && it.enabled && !busy }
            }.collect { config ->
                val allowed = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                // runCatching: Android can refuse a service start from the background; playback must go on.
                runCatching {
                    if (config == null || !allowed || config.samples.values.none { it >= 2 }) stopService(voice)
                    else startService(
                        Intent(voice)
                            .putExtra(VoiceCommandService.EXTRA_SAMPLES, config.samples.toString())
                            .putExtra(VoiceCommandService.EXTRA_SENSITIVITY, config.sensitivity)
                    )
                }
            }
        }

        val activityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, PlayNextPlayer(player))
            .setSessionActivity(activityIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onDestroy() {
        scope.cancel()
        unregisterReceiver(voiceCommands)
        stopService(Intent(this, VoiceCommandService::class.java))
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
