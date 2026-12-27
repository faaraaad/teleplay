package com.teleplay.app.voice

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.teleplay.app.R
import java.util.concurrent.Executors

/**
 * Holds the microphone while music plays. Separate from the media service because media3 only
 * declares the mediaPlayback foreground type, and background recording needs the microphone type.
 * Runs in its own process, so a native crash in the speech engine cannot stop the music.
 */
class VoiceCommandService : Service() {
    // One thread, so a new session only opens the mic after the old one has released it.
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var listener: VoiceListener? = null
    private var config: Pair<String, Float>? = null
    private var tone: ToneGenerator? = null

    companion object {
        const val ACTION_COMMAND = "com.teleplay.app.VOICE_COMMAND"
        const val EXTRA_ACTION = "action"
        const val EXTRA_SAMPLES = "samples"
        const val EXTRA_SENSITIVITY = "sensitivity"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Passed in by the media service: this process must not read the main process's preferences.
        val samples = intent?.getStringExtra(EXTRA_SAMPLES)
        if (samples == null || !enterForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val sensitivity = intent.getFloatExtra(EXTRA_SENSITIVITY, 0.5f)
        val next = samples to sensitivity
        if (next != config) {
            config = next
            listener?.stop()
            listener = VoiceListener(assets, VoiceSamples.dir(filesDir), sensitivity) { action ->
                main.post { perform(action) }
            }.also(worker::execute)
        }
        return START_NOT_STICKY
    }

    /** False when Android refuses the mic, which it does if the app has not been visible. */
    private fun enterForeground(): Boolean = try {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("voice", "Voice commands", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = NotificationCompat.Builder(this, "voice")
            .setSmallIcon(R.drawable.ic_launcher_teleplay)
            .setContentTitle("Listening for voice commands")
            .build()
        val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        ServiceCompat.startForeground(this, 7001, notification, type)
        true
    } catch (e: Exception) {
        Log.w("VoiceCommandService", "Microphone not allowed right now", e)
        false
    }

    private fun perform(action: VoiceAction) {
        if (listener == null) return
        sendBroadcast(Intent(ACTION_COMMAND).setPackage(packageName).putExtra(EXTRA_ACTION, action.name))
        // ToneGenerator throws when the audio system is out of tracks; the command already ran.
        runCatching {
            (tone ?: ToneGenerator(AudioManager.STREAM_MUSIC, 80).also { tone = it })
                .startTone(ToneGenerator.TONE_PROP_BEEP)
        }
    }

    override fun onDestroy() {
        listener?.stop()
        listener = null
        worker.shutdown()
        // Delayed so the beep for "pause" is not cut off by the service stopping.
        tone?.let { main.postDelayed(it::release, 500) }
        super.onDestroy()
    }
}
