package com.teleplay.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TelePlayDao {

    // --- Tracks ---

    @Query("SELECT * FROM tracks WHERE downloadStatus != 'PREVIEW' ORDER BY addedAt DESC")
    fun observeAllTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isFavorite = 1 AND downloadStatus != 'PREVIEW' ORDER BY addedAt DESC")
    fun observeFavorites(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE TRIM(note) != '' AND downloadStatus != 'PREVIEW' ORDER BY noteUpdatedAt DESC, addedAt DESC")
    fun observeTracksWithNotes(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE lastPlayedAt > 0 AND downloadStatus != 'PREVIEW' ORDER BY lastPlayedAt DESC LIMIT 50")
    fun observeRecentlyPlayed(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE downloadStatus != 'PREVIEW'")
    suspend fun getAllTracks(): List<TrackEntity>

    @Query("UPDATE tracks SET localUri = :localUri, artworkPath = :artworkPath WHERE id = :trackId")
    suspend fun relinkTrack(trackId: Long, localUri: String?, artworkPath: String?)

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getTrackById(id: Long): TrackEntity?

    @Query("SELECT telegramUniqueId FROM tracks WHERE telegramUniqueId IS NOT NULL AND downloadStatus != 'PREVIEW'")
    suspend fun getAllTelegramUniqueIds(): List<String>

    @Query("SELECT * FROM tracks WHERE telegramUniqueId = :uniqueId LIMIT 1")
    suspend fun getTrackByTelegramUniqueId(uniqueId: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE localUri = :uri LIMIT 1")
    suspend fun getTrackByLocalUri(uri: String): TrackEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTrackIgnore(track: TrackEntity): Long

    @Update
    suspend fun updateTrack(track: TrackEntity)

    @Query("UPDATE tracks SET isFavorite = :favorite WHERE id = :trackId")
    suspend fun setFavorite(trackId: Long, favorite: Boolean)

    @Query("UPDATE tracks SET note = :note, noteUpdatedAt = :updatedAt WHERE id = :trackId")
    suspend fun updateNote(trackId: Long, note: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE tracks SET lastPlayedAt = :timestamp, playCount = playCount + 1 WHERE id = :trackId")
    suspend fun markPlayed(trackId: Long, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE tracks SET downloadStatus = :status, localUri = :localUri WHERE id = :trackId AND downloadStatus != 'PREVIEW'")
    suspend fun updateDownloadState(trackId: Long, status: String, localUri: String?)

    @Query("UPDATE tracks SET fileSize = :fileSize WHERE id = :trackId")
    suspend fun updateFileSize(trackId: Long, fileSize: Long)

    /** Downloads that were running when the app was closed. */
    @Query("UPDATE tracks SET downloadStatus = 'STREAM_ONLY' WHERE source = 'YOUTUBE' AND downloadStatus = 'DOWNLOADING'")
    suspend fun resetInterruptedYouTubeDownloads()

    @Query("UPDATE tracks SET telegramFileId = :fileId WHERE id = :trackId")
    suspend fun updateTelegramFileId(trackId: Long, fileId: Int)

    @Query("UPDATE tracks SET artworkPath = :artworkPath WHERE id = :trackId")
    suspend fun updateArtworkPath(trackId: Long, artworkPath: String?)

    /** Turns a Search preview into a normal library track. */
    @Query("UPDATE tracks SET downloadStatus = 'STREAM_ONLY', addedAt = :now WHERE telegramUniqueId = :uniqueId AND downloadStatus = 'PREVIEW'")
    suspend fun promotePreview(uniqueId: String, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM tracks WHERE downloadStatus = 'PREVIEW'")
    suspend fun deletePreviews()

    @Query("DELETE FROM tracks WHERE id = :trackId")
    suspend fun deleteTrack(trackId: Long)

    // --- Playlists ---

    @Query(
        """
        SELECT p.id, p.name, p.createdAt, COUNT(pt.trackId) AS trackCount
        FROM playlists p
        LEFT JOIN playlist_tracks pt ON p.id = pt.playlistId
        GROUP BY p.id
        ORDER BY p.createdAt DESC
        """
    )
    fun observePlaylistsWithCount(): Flow<List<PlaylistWithCount>>

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.id = pt.trackId
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position ASC, pt.addedAt ASC
        """
    )
    fun observeTracksInPlaylist(playlistId: Long): Flow<List<TrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: Long)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getMaxPlaylistPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistTrack(crossRef: PlaylistTrackCrossRef)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: Long)

    @Query("UPDATE playlist_tracks SET position = :position WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun updatePlaylistTrackPosition(playlistId: Long, trackId: Long, position: Int)

    // --- Synced Channels ---

    @Query("SELECT * FROM synced_channels ORDER BY lastSyncedAt DESC")
    fun observeSyncedChannels(): Flow<List<SyncedChannelEntity>>

    @Query("SELECT * FROM synced_channels WHERE chatId = :chatId LIMIT 1")
    suspend fun getSyncedChannel(chatId: Long): SyncedChannelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncedChannel(channel: SyncedChannelEntity)
}
