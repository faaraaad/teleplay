package com.teleplay.app.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.teleplay.app.data.AppSettings
import com.teleplay.app.data.TrackEntity
import com.teleplay.app.data.TrackSource
import com.teleplay.app.telegram.TdLibManager
import com.teleplay.app.youtube.YouTubeManager

/**
 * Automatically prefetches upcoming stream-only tracks in the active playlist/queue
 * before the current track ends, respecting user settings (count 1-3 & Wi-Fi only toggle).
 */
class PrefetchManager(
    private val context: Context,
    private val settings: AppSettings,
    private val tdLib: TdLibManager,
    private val youTube: YouTubeManager
) {
    fun prefetchUpcoming(queue: List<TrackEntity>, currentIndex: Int) {
        if (queue.isEmpty() || currentIndex < 0) return
        val s = settings.state.value
        if (s.prefetchWifiOnly && !isOnWifi()) return

        val count = s.prefetchCount.coerceIn(1, 3)
        for (offset in 1..count) {
            val idx = currentIndex + offset
            if (idx >= queue.size) break
            val nextTrack = queue[idx]
            if (nextTrack.source == TrackSource.YOUTUBE) youTube.startDownload(nextTrack.id)
            if (nextTrack.source != TrackSource.TELEGRAM) continue
            // Trigger background download with priority slightly below active playback (32)
            tdLib.startFullDownload(nextTrack, priority = (20 - offset).coerceAtLeast(10))
        }
    }

    private fun isOnWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
}
