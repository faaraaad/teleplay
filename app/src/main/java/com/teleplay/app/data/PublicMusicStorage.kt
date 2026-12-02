package com.teleplay.app.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Handles saving completed Telegram audio downloads into public `Music/TelePlay/`
 * named after the Telegram display name, verifying local availability, and scanning
 * local device audio files.
 */
class PublicMusicStorage(private val context: Context) {

    companion object {
        const val SUBFOLDER = "TelePlay"

        fun sanitizeFileName(rawName: String, extension: String): String {
            val cleanExt = extension.trim().lowercase().removePrefix(".").ifBlank { "mp3" }
            var base = rawName.trim()
            if (base.lowercase().endsWith(".$cleanExt")) {
                base = base.dropLast(cleanExt.length + 1)
            }
            // Keep Unicode letters (including Persian/Arabic), digits, spaces, dashes, dots, underscores, parentheses
            val sanitized = base
                .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(120)
                .ifBlank { "TelePlay_Audio_${System.currentTimeMillis()}" }
            return "$sanitized.$cleanExt"
        }

        fun inferExtension(fileName: String, mimeType: String): String {
            val fromName = fileName.substringAfterLast('.', "").lowercase()
            if (fromName in setOf("mp3", "m4a", "flac", "ogg", "opus", "wav", "aac", "wma")) {
                return fromName
            }
            return when (mimeType.lowercase()) {
                "audio/mpeg", "audio/mp3" -> "mp3"
                "audio/mp4", "audio/m4a", "audio/aac" -> "m4a"
                "audio/flac", "audio/x-flac" -> "flac"
                "audio/ogg", "audio/opus" -> "ogg"
                "audio/wav", "audio/x-wav" -> "wav"
                else -> "mp3"
            }
        }
    }

    /**
     * Copies a completed TDLib temporary audio file to public `Music/TelePlay/<displayName>.<ext>`
     * and returns the resulting playable URI string (`content://...` on Q+ or `file://...` on API 26-28).
     */
    suspend fun saveToPublicMusic(
        sourceFile: File,
        displayName: String,
        artist: String,
        title: String,
        originalFileName: String,
        mimeType: String
    ): String? = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || sourceFile.length() == 0L) return@withContext null
        val ext = inferExtension(originalFileName, mimeType)
        val safeFileName = sanitizeFileName(displayName, ext)
        val resolvedMime = mimeType.ifBlank { "audio/mpeg" }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, safeFileName)
                put(MediaStore.Audio.Media.MIME_TYPE, resolvedMime)
                put(MediaStore.Audio.Media.TITLE, title.ifBlank { displayName })
                if (artist.isNotBlank()) put(MediaStore.Audio.Media.ARTIST, artist)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$SUBFOLDER")
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                }
                val done = ContentValues().apply {
                    put(MediaStore.Audio.Media.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
                uri.toString()
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                null
            }
        } else {
            val musicDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                SUBFOLDER
            )
            if (!musicDir.exists()) musicDir.mkdirs()
            var target = File(musicDir, safeFileName)
            var counter = 1
            val base = safeFileName.substringBeforeLast('.')
            while (target.exists()) {
                target = File(musicDir, "${base}_($counter).$ext")
                counter++
            }
            try {
                FileInputStream(sourceFile).use { input ->
                    FileOutputStream(target).use { out ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                }
                Uri.fromFile(target).toString()
            } catch (_: Exception) {
                null
            }
        }
    }

    /**
     * Returns the playable URI of this track's copy on the device, or null if it has to come from
     * Telegram. Also corrects the stored download state, which may be stale in either direction.
     */
    suspend fun adoptLocalCopy(dao: TelePlayDao, trackId: Long): String? = withContext(Dispatchers.IO) {
        val track = dao.getTrackById(trackId) ?: return@withContext null
        val uri = track.localUri?.takeIf { existsLocally(it) }
            ?: findExistingInPublicMusic(track.displayName, track.fileName, track.mimeType, track.fileSize)
        if (uri != null) {
            if (uri != track.localUri || track.downloadStatus != DownloadStatus.DOWNLOADED) {
                dao.updateDownloadState(trackId, DownloadStatus.DOWNLOADED, uri)
            }
        } else if (track.downloadStatus == DownloadStatus.DOWNLOADED) {
            dao.updateDownloadState(trackId, DownloadStatus.STREAM_ONLY, null)
        }
        uri
    }

    /**
     * Reconnects library entries to audio that is already on this device: downloaded Telegram
     * tracks, and device tracks that lost their location (after importing a backup).
     */
    suspend fun relinkDeviceFiles(dao: TelePlayDao, found: List<TrackEntity>) {
        dao.getAllTracks().forEach { track ->
            if (track.source == TrackSource.TELEGRAM) {
                adoptLocalCopy(dao, track.id)
            } else if (track.localUri == null) {
                val match = found.firstOrNull {
                    it.fileName == track.fileName && it.fileSize == track.fileSize &&
                        dao.getTrackByLocalUri(it.localUri.orEmpty()) == null
                }
                if (match != null) dao.relinkTrack(track.id, match.localUri, match.artworkPath)
            }
        }
    }

    /** Checks whether a saved localUri still exists and is readable. */
    fun existsLocally(uriString: String?): Boolean {
        if (uriString.isNullOrBlank()) return false
        return try {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") {
                val f = File(uri.path ?: return false)
                f.exists() && f.length() > 0L
            } else {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    afd.length != 0L
                } ?: false
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Looks up an already-downloaded file in public `Music/TelePlay/` matching the track's
     * Telegram display name so we reuse downloaded files and never re-stream them.
     */
    fun findExistingInPublicMusic(
        displayName: String,
        originalFileName: String,
        mimeType: String,
        expectedSize: Long
    ): String? {
        val ext = inferExtension(originalFileName, mimeType)
        val safeFileName = sanitizeFileName(displayName, ext)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.SIZE)
                val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
                val args = arrayOf(safeFileName, "%${Environment.DIRECTORY_MUSIC}/$SUBFOLDER%")
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    args,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val size = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE))
                        // Size must match too, so a different song with the same name is not picked up.
                        if (size > 0L && (expectedSize <= 0L || size == expectedSize)) {
                            val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID))
                            ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString()
                        } else null
                    } else null
                }
            }.getOrNull()
        } else {
            val f = File(
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), SUBFOLDER),
                safeFileName
            )
            if (f.exists() && f.length() > 0L && (expectedSize <= 0L || f.length() == expectedSize)) {
                Uri.fromFile(f).toString()
            } else null
        }
    }

    /** Deletes a locally saved public file (used when user chooses "Remove local file"). */
    suspend fun deleteLocalFile(uriString: String?) = withContext(Dispatchers.IO) {
        if (uriString.isNullOrBlank()) return@withContext
        runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") {
                uri.path?.let { File(it).delete() }
            } else {
                context.contentResolver.delete(uri, null, null)
            }
        }
    }

    /** Scans local device audio files from MediaStore (excluding TelePlay's own downloads to avoid dupes). */
    suspend fun scanDeviceAudio(): List<TrackEntity> = withContext(Dispatchers.IO) {
        val result = mutableListOf<TrackEntity>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.ALBUM_ID
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 5000"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    val title = cursor.getString(titleCol).orEmpty().trim()
                    val rawArtist = cursor.getString(artistCol).orEmpty().trim()
                    val artist = if (rawArtist.equals("<unknown>", ignoreCase = true)) "" else rawArtist
                    val fileName = cursor.getString(nameCol).orEmpty()
                    val durationSec = (cursor.getLong(durCol) / 1000L).toInt()
                    val size = cursor.getLong(sizeCol)
                    val mime = cursor.getString(mimeCol).orEmpty().ifBlank { "audio/mpeg" }
                    val albumId = cursor.getLong(albumIdCol)
                    val albumArtUri = if (albumId > 0) {
                        ContentUris.withAppendedId(
                            Uri.parse("content://media/external/audio/albumart"),
                            albumId
                        ).toString()
                    } else null

                    val displayName = when {
                        artist.isNotBlank() && title.isNotBlank() -> "$artist - $title"
                        title.isNotBlank() -> title
                        else -> fileName.substringBeforeLast('.')
                    }

                    result.add(
                        TrackEntity(
                            telegramUniqueId = null,
                            displayName = displayName,
                            title = title.ifBlank { displayName },
                            artist = artist,
                            fileName = fileName,
                            mimeType = mime,
                            durationSec = durationSec,
                            fileSize = size,
                            source = TrackSource.LOCAL,
                            downloadStatus = DownloadStatus.DOWNLOADED,
                            localUri = contentUri.toString(),
                            artworkPath = albumArtUri
                        )
                    )
                }
            }
        }
        result
    }
}
