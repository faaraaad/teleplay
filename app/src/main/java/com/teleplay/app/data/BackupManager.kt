package com.teleplay.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Base64
import androidx.room.withTransaction
import com.teleplay.app.telegram.TdLibManager
import com.teleplay.app.youtube.YouTubeManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * Exports and imports everything the app knows (library, playlists, notes, settings, Telegram
 * credentials and sign-in) as one encrypted file. Audio and artwork files are not included.
 */
class BackupManager(
    private val context: Context,
    private val database: TelePlayDatabase,
    private val settings: AppSettings,
    private val tdLib: TdLibManager,
    private val youTube: YouTubeManager
) {
    private companion object {
        const val VERSION = 1
        const val MAX_BYTES = 64 * 1024 * 1024
        val TABLES = listOf("tracks", "playlists", "playlist_tracks", "synced_channels")
    }

    suspend fun export(target: Uri, password: String) = withContext(Dispatchers.IO) {
        val tables = JSONObject()
        database.withTransaction {
            val db = database.openHelper.writableDatabase
            TABLES.forEach { table ->
                tables.put(table, db.query("SELECT * FROM $table").use(::rowsToJson))
            }
        }
        val backup = JSONObject()
            .put("version", VERSION)
            .put("settings", settings.toJson())
            .put("tables", tables)
        tdLib.readSession()?.let { backup.put("telegramSession", Base64.encodeToString(it, Base64.NO_WRAP)) }

        val bytes = BackupCrypto.encrypt(backup.toString().toByteArray(), password)
        val out = context.contentResolver.openOutputStream(target, "wt") ?: error("Cannot write the file.")
        out.use { it.write(bytes) }
    }

    /** Replaces the app's data with the backup. Nothing is changed if the file cannot be read in full. */
    suspend fun import(
        source: Uri,
        password: String,
        beforeReplace: () -> Unit
    ) = withContext(Dispatchers.IO + NonCancellable) {
        val backup = JSONObject(String(BackupCrypto.decrypt(readLimited(source), password)))
        require(backup.optInt("version") == VERSION) { "This backup comes from a different app version." }
        val tables = backup.getJSONObject("tables")
        val rows = TABLES.associateWith { tables.getJSONArray(it) }
        val savedSettings = backup.getJSONObject("settings")
        val session = backup.optString("telegramSession").takeIf { it.isNotEmpty() }
            ?.let { Base64.decode(it, Base64.NO_WRAP) }

        withContext(Dispatchers.Main) { beforeReplace() }
        // Telegram and YouTube are stopped so that no running download writes into the replaced library.
        tdLib.whileStopped {
            youTube.stopDownloads()
            database.withTransaction {
                val db = database.openHelper.writableDatabase
                rows.forEach { (table, array) ->
                    val columns = db.query("SELECT * FROM $table LIMIT 0").use { it.columnNames.toSet() }
                    db.delete(table, null, null)
                    for (i in 0 until array.length()) {
                        val values = jsonToRow(array.getJSONObject(i), columns)
                        if (table == "tracks") dropDeviceReferences(values)
                        db.insert(table, SQLiteDatabase.CONFLICT_ABORT, values)
                    }
                }
            }
            settings.restore(savedSettings)
            if (session != null) tdLib.writeSession(session)
        }
    }

    /** File ids and paths only mean something on the device and install that created them. */
    private fun dropDeviceReferences(track: ContentValues) {
        track.put("telegramFileId", 0)
        track.putNull("localUri")
        track.putNull("artworkPath")
        if (track.getAsString("source") != TrackSource.LOCAL) {
            track.put("downloadStatus", DownloadStatus.STREAM_ONLY)
        }
    }

    private fun rowsToJson(cursor: Cursor): JSONArray {
        val array = JSONArray()
        while (cursor.moveToNext()) {
            val row = JSONObject()
            for (i in 0 until cursor.columnCount) {
                when (cursor.getType(i)) {
                    Cursor.FIELD_TYPE_INTEGER -> row.put(cursor.getColumnName(i), cursor.getLong(i))
                    Cursor.FIELD_TYPE_STRING -> row.put(cursor.getColumnName(i), cursor.getString(i))
                }
            }
            array.put(row)
        }
        return array
    }

    private fun jsonToRow(row: JSONObject, columns: Set<String>) = ContentValues().apply {
        // Only real column names reach SQL.
        row.keys().asSequence().filter { it in columns }.forEach { key ->
            when (val value = row.get(key)) {
                is String -> put(key, value)
                is Number -> put(key, value.toLong())
            }
        }
    }

    private fun readLimited(source: Uri): ByteArray {
        val input = context.contentResolver.openInputStream(source) ?: error("Cannot read the file.")
        return input.use {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                require(out.size() + n <= MAX_BYTES) { "This file is too large to be a backup." }
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
    }
}
