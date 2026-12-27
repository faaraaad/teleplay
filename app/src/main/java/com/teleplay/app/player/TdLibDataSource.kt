package com.teleplay.app.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import com.teleplay.app.data.PublicMusicStorage
import com.teleplay.app.data.TelePlayDao
import com.teleplay.app.data.TrackSource
import com.teleplay.app.telegram.FileDownloadState
import com.teleplay.app.telegram.TdLibManager
import com.teleplay.app.youtube.YouTubeManager
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import kotlin.math.min

/**
 * Custom Media3 DataSource for `tdlib://track/<trackId>` URIs: the device copy, else Telegram or YouTube.
 * Handles progressive streaming, safe cancellation (converting InterruptedException to
 * InterruptedIOException), and protects TDLib's temp file from deletion while streaming.
 */
@OptIn(UnstableApi::class)
class TdLibDataSource(
    private val context: Context,
    private val dao: TelePlayDao,
    private val tdLib: TdLibManager,
    private val publicStorage: PublicMusicStorage,
    private val youTube: YouTubeManager
) : BaseDataSource(/* isNetwork = */ true) {

    private var currentUri: Uri? = null
    private var fileId: Int = 0
    private var localPath: String = ""
    private var totalLength: Long = C.LENGTH_UNSET.toLong()
    private var readPosition: Long = 0L
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var raf: RandomAccessFile? = null
    private var fallbackDelegate: DataSource? = null
    private var youTubeTrackId = 0L
    private var opened = false

    private inline fun <T> runBlockingSafe(crossinline block: suspend () -> T): T {
        return try {
            runBlocking { block() }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Stream load cancelled").apply { initCause(e) }
        }
    }

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        currentUri = uri
        transferInitializing(dataSpec)

        val trackId = uri.lastPathSegment?.toLongOrNull()
            ?: throw IOException("Invalid tdlib URI: $uri")

        val track = runBlockingSafe { dao.getTrackById(trackId) }
            ?: throw IOException("Track not found: $trackId")

        // A copy on the device always wins over streaming.
        val verifiedLocalUri = runBlockingSafe { publicStorage.adoptLocalCopy(dao, trackId) }
        if (!verifiedLocalUri.isNullOrBlank()) {
            val delegate = DefaultDataSource.Factory(context).createDataSource()
            fallbackDelegate = delegate
            val localSpec = dataSpec.buildUpon().setUri(Uri.parse(verifiedLocalUri)).build()
            val len = delegate.open(localSpec)
            opened = true
            transferStarted(dataSpec)
            return len
        }

        if (track.source == TrackSource.YOUTUBE) {
            val delegate = youTube.createDataSource()
            fallbackDelegate = delegate
            val len = delegate.open(dataSpec.buildUpon().setUri(youTube.uriOf(track)).build())
            youTubeTrackId = trackId
            opened = true
            transferStarted(dataSpec)
            return len
        }

        readPosition = dataSpec.position.coerceAtLeast(0L)
        val initialState = runBlockingSafe { tdLib.requestStreamChunk(track, readPosition) }
            ?: throw IOException("Telegram client not ready or file unavailable for track $trackId")

        fileId = initialState.fileId
        tdLib.markFileStreaming(fileId, true)
        totalLength = if (initialState.expectedSize > 0L) initialState.expectedSize else C.LENGTH_UNSET.toLong()

        val readyState = waitUntilBytesReady(readPosition, minBytes = 32 * 1024L)
            ?: throw IOException("Timed out waiting for Telegram stream data")

        localPath = readyState.localPath
        if (readyState.expectedSize > 0L) {
            totalLength = readyState.expectedSize
        }

        val file = File(localPath)
        if (!file.exists()) {
            throw IOException("TDLib local file does not exist: $localPath")
        }

        raf = RandomAccessFile(file, "r").apply {
            seek(readPosition)
        }

        bytesRemaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            totalLength != C.LENGTH_UNSET.toLong() -> (totalLength - readPosition).coerceAtLeast(0L)
            else -> C.LENGTH_UNSET.toLong()
        }

        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        fallbackDelegate?.let { return it.read(buffer, offset, length) }
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val toRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            min(length.toLong(), bytesRemaining).toInt()
        }
        if (toRead <= 0) return C.RESULT_END_OF_INPUT

        val ready = waitUntilBytesReady(readPosition, minBytes = min(toRead.toLong(), 16 * 1024L))
            ?: return C.RESULT_END_OF_INPUT

        val accessFile = raf ?: run {
            val f = File(ready.localPath)
            RandomAccessFile(f, "r").also {
                it.seek(readPosition)
                raf = it
            }
        }

        val bytesRead = accessFile.read(buffer, offset, toRead)
        if (bytesRead == -1) {
            return C.RESULT_END_OF_INPUT
        }
        readPosition += bytesRead
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= bytesRead
        }
        bytesTransferred(bytesRead)
        return bytesRead
    }

    private fun waitUntilBytesReady(offset: Long, minBytes: Long): FileDownloadState? {
        val deadline = System.currentTimeMillis() + 30_000L
        while (System.currentTimeMillis() < deadline) {
            if (Thread.currentThread().isInterrupted) {
                throw InterruptedIOException("Stream load cancelled")
            }
            val st = tdLib.fileStates.value[fileId]
            if (st != null && st.localPath.isNotBlank()) {
                val f = File(st.localPath)
                if (st.isDownloadingCompleted && f.exists()) {
                    return st
                }
                if (f.exists()) {
                    val prefixRes = runBlockingSafe {
                        tdLib.send(TdApi.GetFileDownloadedPrefixSize(fileId, offset))
                    }
                    val prefixCount = (prefixRes as? TdApi.FileDownloadedPrefixSize)?.size ?: 0L
                    val expectedEnd = if (st.expectedSize > 0) (st.expectedSize - offset).coerceAtLeast(0L) else minBytes
                    val needed = min(minBytes, expectedEnd)
                    if (prefixCount >= needed && (prefixCount > 0L || expectedEnd == 0L)) {
                        return st
                    }
                }
            }
            try {
                Thread.sleep(100L)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Stream load cancelled").apply { initCause(e) }
            }
        }
        return null
    }

    override fun getUri(): Uri? = currentUri

    override fun close() {
        fallbackDelegate?.close()
        fallbackDelegate = null
        // Whatever the player did not load is fetched now, so a played library song is always saved.
        if (youTubeTrackId > 0L) youTube.startDownload(youTubeTrackId)
        youTubeTrackId = 0L
        runCatching { raf?.close() }
        raf = null
        val activeFileId = fileId
        fileId = 0
        if (activeFileId > 0) {
            tdLib.ensureFullDownloadAfterStream(activeFileId)
            tdLib.markFileStreaming(activeFileId, false)
        }
        currentUri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory(
        private val context: Context,
        private val dao: TelePlayDao,
        private val tdLib: TdLibManager,
        private val publicStorage: PublicMusicStorage,
        private val youTube: YouTubeManager
    ) : DataSource.Factory {
        private val defaultFactory = DefaultDataSource.Factory(context)

        override fun createDataSource(): DataSource {
            return RoutingDataSource(
                tdLibDataSource = TdLibDataSource(context, dao, tdLib, publicStorage, youTube),
                defaultDataSource = defaultFactory.createDataSource()
            )
        }
    }
}

@OptIn(UnstableApi::class)
private class RoutingDataSource(
    private val tdLibDataSource: TdLibDataSource,
    private val defaultDataSource: DataSource
) : DataSource {
    private var active: DataSource? = null

    override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
        tdLibDataSource.addTransferListener(transferListener)
        defaultDataSource.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        active = if (dataSpec.uri.scheme == "tdlib") tdLibDataSource else defaultDataSource
        return active!!.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        return active?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
    }

    override fun getUri(): Uri? = active?.uri

    override fun close() {
        active?.close()
        active = null
    }
}
