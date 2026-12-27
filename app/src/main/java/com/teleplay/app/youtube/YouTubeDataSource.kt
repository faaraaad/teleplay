package com.teleplay.app.youtube

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection

private const val CHUNK = 1024 * 1024L

/** Reads `yt://track/<videoId>` in chunks: YouTube answers 403 when asked for a whole file at once. */
@OptIn(UnstableApi::class)
class YouTubeDataSource(private val youTube: YouTubeManager) : BaseDataSource(/* isNetwork = */ true) {
    private var uri: Uri? = null
    private var conn: HttpURLConnection? = null
    private var input: InputStream? = null
    private var position = 0L
    private var chunkEnd = 0L
    private var end = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        position = dataSpec.position
        val total = openChunk()
        end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) total else minOf(total, position + dataSpec.length)
        opened = true
        transferStarted(dataSpec)
        return end - position
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (position >= end) return C.RESULT_END_OF_INPUT
        if (position >= chunkEnd) openChunk()
        val n = input!!.read(buffer, offset, minOf(length.toLong(), minOf(end, chunkEnd) - position).toInt())
        if (n < 0) throw EOFException("YouTube closed the stream early")
        position += n
        bytesTransferred(n)
        return n
    }

    /** Opens the chunk at [position] and returns the size of the whole file. */
    private fun openChunk(): Long {
        input?.close()
        var c = request(refresh = false)
        // The link expired, or the phone changed networks since it was made.
        if (c.responseCode == 403 || c.responseCode == 410) {
            c.disconnect()
            c = request(refresh = true)
        }
        if (c.responseCode == 416) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        val (last, total) = parseContentRange(c.getHeaderField("Content-Range"))
            ?: throw IOException("YouTube answered HTTP ${c.responseCode}")
        input = c.inputStream
        chunkEnd = last + 1
        return total
    }

    private fun request(refresh: Boolean): HttpURLConnection {
        val url = youTube.streamUrl(uri?.lastPathSegment.orEmpty(), refresh)
        return youTube.connect(url).also {
            conn = it
            it.setRequestProperty("User-Agent", youTube.userAgentFor(url))
            it.setRequestProperty("Range", "bytes=$position-${position + CHUNK - 1}")
        }
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        conn?.disconnect()
        conn = null
        input = null
        uri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }
}

/** "bytes 0-99/1000" -> last byte (99) and total size (1000). */
fun parseContentRange(header: String?): Pair<Long, Long>? =
    Regex("""bytes \d+-(\d+)/(\d+)""").find(header.orEmpty())?.destructured
        ?.let { (last, total) -> last.toLong() to total.toLong() }
