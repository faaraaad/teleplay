package com.teleplay.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object TrackSource {
    const val TELEGRAM = "TELEGRAM"
    const val LOCAL = "LOCAL"
    const val YOUTUBE = "YOUTUBE"
}

object DownloadStatus {
    const val STREAM_ONLY = "STREAM_ONLY"
    const val DOWNLOADING = "DOWNLOADING"
    const val DOWNLOADED = "DOWNLOADED"
    /** Played from Search but not added: hidden from every list and never downloaded or exported. */
    const val PREVIEW = "PREVIEW"
}

@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["telegramUniqueId"], unique = true),
        Index(value = ["chatId"]),
        Index(value = ["source"])
    ]
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    /** Global Telegram file unique ID, or "yt:<videoId>" (null for local device files). Enforces global deduplication. */
    val telegramUniqueId: String? = null,
    /** Persistent Telegram remote file ID used to re-resolve TDLib fileId across sessions; the cover URL for YouTube. */
    val telegramRemoteId: String? = null,
    /** Last known TDLib local integer fileId (ephemeral across DB resets, refreshed via remoteId). */
    val telegramFileId: Int = 0,
    val chatId: Long = 0L,
    val chatTitle: String = "",
    val messageId: Long = 0L,
    /** Display name as shown on Telegram (e.g. "Artist - Title" or filename). */
    val displayName: String,
    val title: String,
    val artist: String = "",
    val fileName: String = "",
    val mimeType: String = "audio/mpeg",
    val durationSec: Int = 0,
    val fileSize: Long = 0L,
    /** Source: TrackSource.TELEGRAM, LOCAL or YOUTUBE */
    val source: String = TrackSource.TELEGRAM,
    /** DownloadStatus: STREAM_ONLY, DOWNLOADING, DOWNLOADED */
    val downloadStatus: String = DownloadStatus.STREAM_ONLY,
    /** Public content:// URI or file path for downloaded/local audio. */
    val localUri: String? = null,
    /** Local cached artwork path or content URI. */
    val artworkPath: String? = null,
    val isFavorite: Boolean = false,
    val note: String = "",
    val noteUpdatedAt: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val lastPlayedAt: Long = 0L,
    val playCount: Int = 0
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    indices = [Index(value = ["playlistId"]), Index(value = ["trackId"])]
)
data class PlaylistTrackCrossRef(
    val playlistId: Long,
    val trackId: Long,
    val position: Int = 0,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "synced_channels")
data class SyncedChannelEntity(
    @PrimaryKey val chatId: Long,
    val title: String,
    val lastSyncedMessageId: Long = 0L,
    val lastSyncedAt: Long = System.currentTimeMillis(),
    val importedCount: Int = 0
)

data class PlaylistWithCount(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val trackCount: Int
)
