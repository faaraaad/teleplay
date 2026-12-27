package com.teleplay.app.youtube

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.net.Uri
import android.text.format.DateUtils
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.teleplay.app.data.AppSettings
import com.teleplay.app.data.DownloadStatus
import com.teleplay.app.data.ProxyType
import com.teleplay.app.data.PublicMusicStorage
import com.teleplay.app.data.TelePlayDao
import com.teleplay.app.data.TrackEntity
import com.teleplay.app.data.TrackSource
import com.teleplay.app.telegram.BotResult
import com.teleplay.app.telegram.DiscoveredAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.File
import java.io.IOException
import java.net.Authenticator
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

private const val ID_PREFIX = "yt:"
private const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

/** Searches YouTube Music, streams its audio through a cache, and saves library songs to Music/TelePlay. */
@OptIn(UnstableApi::class)
class YouTubeManager(
    private val context: Context,
    private val settings: AppSettings,
    private val dao: TelePlayDao,
    private val publicStorage: PublicMusicStorage
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val found = ConcurrentHashMap<String, DiscoveredAudio>()
    private val streamUrls = ConcurrentHashMap<String, String>()
    private val downloads = ConcurrentHashMap<Long, Job>()

    private val _activeTrackDownloads = MutableStateFlow<Map<Long, Float>>(emptyMap())
    val activeTrackDownloads: StateFlow<Map<Long, Float>> = _activeTrackDownloads.asStateFlow()

    private val cache by lazy {
        SimpleCache(
            File(context.cacheDir, "youtube"),
            LeastRecentlyUsedCacheEvictor(200L * 1024 * 1024),
            StandaloneDatabaseProvider(context)
        )
    }

    init {
        // Java has no per-connection proxy login, so this answers for the configured proxy only.
        Authenticator.setDefault(object : Authenticator() {
            override fun getPasswordAuthentication(): PasswordAuthentication? {
                val p = settings.state.value.proxy
                return if (p.username.isNotBlank() && requestingHost == p.host && requestingPort == p.port)
                    PasswordAuthentication(p.username, p.password.toCharArray()) else null
            }
        })
        NewPipe.init(object : Downloader() {
            override fun execute(request: Request): Response = this@YouTubeManager.execute(request)
        })
        scope.launch {
            dao.resetInterruptedYouTubeDownloads()
            fetchMissingArtwork()
        }
    }

    // --- Network ---

    /** Uses the app's SOCKS5/HTTP proxy when one is set; MTProto can only carry Telegram. */
    fun connect(url: String): HttpURLConnection {
        val p = settings.state.value.proxy
        val type = when (p.type) {
            ProxyType.SOCKS5 -> Proxy.Type.SOCKS
            ProxyType.HTTP -> Proxy.Type.HTTP
            else -> null
        }
        val conn = if (type != null && p.isConfigured) URL(url).openConnection(Proxy(type, InetSocketAddress(p.host, p.port)))
        else URL(url).openConnection()
        return (conn as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
        }
    }

    private fun execute(request: Request): Response {
        val conn = connect(request.url())
        try {
            conn.requestMethod = request.httpMethod()
            conn.setRequestProperty("User-Agent", BROWSER)
            request.headers().forEach { (name, values) -> conn.setRequestProperty(name, values.joinToString(", ")) }
            request.dataToSend()?.let { data ->
                conn.doOutput = true
                conn.outputStream.use { it.write(data) }
            }
            val code = conn.responseCode
            val body = (if (code >= 400) conn.errorStream else conn.inputStream)?.use { it.readBytes().decodeToString() }
            @Suppress("UNNECESSARY_SAFE_CALL") // the status line comes with a null name
            val headers = conn.headerFields.filterKeys { it?.isNotEmpty() == true }
            return Response(code, conn.responseMessage, headers, body.orEmpty(), conn.url.toString())
        } finally {
            conn.disconnect()
        }
    }

    // --- Search ---

    /** Songs first, then music videos. [BotResult.command] is the video id. */
    suspend fun search(query: String): List<BotResult> = withContext(Dispatchers.IO) {
        val songs = async { find(query, YoutubeSearchQueryHandlerFactory.MUSIC_SONGS, "Song") }
        val videos = async { find(query, YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS, "Video") }
        (songs.await() + videos.await())
            // YouTube Music sends empty lists to countries where it is not offered, e.g. Iran without a VPN.
            .ifEmpty { find(query, YoutubeSearchQueryHandlerFactory.VIDEOS, "Video") }
            .distinctBy { it.command }
    }

    private fun find(query: String, filter: String, kind: String): List<BotResult> = runCatching {
        val extractor = ServiceList.YouTube.getSearchExtractor(query.trim(), listOf(filter), "")
        extractor.fetchPage()
        extractor.initialPage.items.filterIsInstance<StreamInfoItem>()
            .filter { it.duration > 0 } // live streams have none
            .map { item ->
                val id = ServiceList.YouTube.streamLHFactory.getId(item.url)
                val artist = item.uploaderName.orEmpty().removeSuffix(" - Topic")
                // On plain YouTube the uploader is a channel, often not the artist.
                val name = if (filter == YoutubeSearchQueryHandlerFactory.VIDEOS) item.name else youTubeDisplayName(item.name, artist)
                found[id] = DiscoveredAudio(
                    chatId = 0L,
                    chatTitle = "YouTube Music",
                    messageId = 0L,
                    fileId = 0,
                    // Kept with the track, so covers can be fetched again after a backup is restored.
                    remoteId = item.thumbnails.maxByOrNull { it.width }?.url.orEmpty().let(::largeCover),
                    uniqueId = ID_PREFIX + id,
                    displayName = name,
                    title = item.name,
                    artist = artist,
                    fileName = "$name.m4a",
                    mimeType = "audio/mp4",
                    durationSec = item.duration.toInt(),
                    fileSize = 0L
                )
                BotResult(name, listOf(kind, artist, DateUtils.formatElapsedTime(item.duration)).filter { it.isNotBlank() }.joinToString(" · "), id)
            }
    }.onFailure { Log.w("YouTube", "Search failed ($filter)", it) }.getOrDefault(emptyList())

    /** Resolves a search result so that it can start playing at once. Null if YouTube does not hand it out. */
    suspend fun fetch(videoId: String): DiscoveredAudio? = withContext(Dispatchers.IO) {
        val audio = found[videoId] ?: return@withContext null
        val url = runCatching { streamUrl(videoId) }
            .onFailure { Log.w("YouTube", "No stream for $videoId", it) }.getOrNull() ?: return@withContext null
        audio.copy(
            fileSize = queryParam(url, "clen")?.toLongOrNull() ?: 0L,
            thumbnailPath = saveArtwork(videoId, audio.remoteId)
        )
    }

    // --- Streaming ---

    /** The M4A link of a video. Links expire after a few hours and are bound to the IP address. */
    fun streamUrl(videoId: String, refresh: Boolean = false): String {
        val known = streamUrls[videoId]
        val expires = known?.let { queryParam(it, "expire") }?.toLongOrNull() ?: 0L
        if (!refresh && known != null && expires > System.currentTimeMillis() / 1000 + 60) return known
        try {
            val extractor = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$videoId")
            extractor.fetchPage()
            val best = extractor.audioStreams
                .filter { it.format == MediaFormat.M4A && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl }
                .maxByOrNull { it.averageBitrate } ?: throw IOException("No M4A audio for $videoId")
            return best.content.also { streamUrls[videoId] = it }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) { // extractor errors: removed, private or age-restricted videos
            throw IOException("YouTube did not provide $videoId", e)
        }
    }

    /** YouTube refuses the audio if the request does not look like the client the link was made for. */
    fun userAgentFor(url: String): String =
        if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) YoutubeParsingHelper.getVisionOsUserAgent(null) else BROWSER

    fun uriOf(track: TrackEntity): Uri =
        Uri.parse("yt://track/" + track.telegramUniqueId.orEmpty().removePrefix(ID_PREFIX))

    fun createDataSource(): DataSource = CacheDataSource.Factory()
        .setCache(cache)
        .setUpstreamDataSourceFactory { YouTubeDataSource(this) }
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        .createDataSource()

    // --- Saving ---

    /** Saves a library track to Music/TelePlay, reusing what was streamed. Previews are left alone. */
    fun startDownload(trackId: Long) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                save(trackId)
            } finally {
                _activeTrackDownloads.update { it - trackId }
                downloads.remove(trackId)
            }
        }
        if (downloads.putIfAbsent(trackId, job) == null) job.start() else job.cancel()
    }

    /** For replacing the library: a running download must not write into the new one. */
    suspend fun stopDownloads() = downloads.values.toList().forEach { it.cancelAndJoin() }

    private suspend fun save(trackId: Long) {
        if (publicStorage.adoptLocalCopy(dao, trackId) != null) return
        val track = dao.getTrackById(trackId) ?: return
        if (track.downloadStatus == DownloadStatus.PREVIEW) return
        val raw = File(context.cacheDir, "yt_$trackId.m4a")
        val clean = File(context.cacheDir, "yt_${trackId}_clean.m4a")
        var savedUri: String? = null
        try {
            dao.updateDownloadState(trackId, DownloadStatus.DOWNLOADING, null)
            copyAudio(track, raw)
            val source = if (rewrap(raw, clean)) clean else raw
            if (dao.getTrackById(trackId) == null) return // removed from the library meanwhile
            savedUri = publicStorage.saveToPublicMusic(
                sourceFile = source,
                displayName = track.displayName,
                artist = track.artist,
                title = track.title,
                originalFileName = track.fileName,
                mimeType = track.mimeType
            )
            if (savedUri != null) dao.updateFileSize(trackId, source.length())
        } catch (e: IOException) {
            Log.w("YouTube", "Download failed for track $trackId", e)
        } finally {
            withContext(NonCancellable) {
                val status = if (savedUri != null) DownloadStatus.DOWNLOADED else DownloadStatus.STREAM_ONLY
                dao.updateDownloadState(trackId, status, savedUri)
            }
            raw.delete()
            clean.delete()
        }
    }

    private suspend fun copyAudio(track: TrackEntity, target: File) {
        val source = createDataSource()
        try {
            val total = source.open(DataSpec(uriOf(track)))
            val buffer = ByteArray(64 * 1024)
            var done = 0L
            var percent = -1
            target.outputStream().use { out ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = source.read(buffer, 0, buffer.size)
                    if (n == C.RESULT_END_OF_INPUT) break
                    out.write(buffer, 0, n)
                    done += n
                    val now = if (total > 0) (done * 100 / total).toInt() else 0
                    if (now != percent) {
                        percent = now
                        _activeTrackDownloads.update { it + (track.id to now / 100f) }
                    }
                }
            }
        } finally {
            source.close()
        }
    }

    /** YouTube's M4A is fragmented, which many car stereos and older players cannot open. No re-encoding. */
    private fun rewrap(from: File, to: File): Boolean = runCatching {
        val extractor = MediaExtractor()
        val muxer = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            extractor.setDataSource(from.path)
            extractor.selectTrack(0)
            val out = muxer.addTrack(extractor.getTrackFormat(0))
            muxer.start()
            val buffer = ByteBuffer.allocate(256 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.set(0, size, extractor.sampleTime, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                muxer.writeSampleData(out, buffer, info)
                extractor.advance()
            }
            muxer.stop()
        } finally {
            extractor.release()
            muxer.release()
        }
    }.onFailure { Log.w("YouTube", "Rewrap failed, keeping the original file", it) }.isSuccess

    // --- Covers ---

    private suspend fun fetchMissingArtwork() {
        val tried = mutableSetOf<Long>()
        dao.observeAllTracks().collect { tracks ->
            tracks.filter {
                it.source == TrackSource.YOUTUBE &&
                    (it.artworkPath.isNullOrBlank() || !File(it.artworkPath).exists()) &&
                    tried.add(it.id)
            }.forEach { track ->
                val path = saveArtwork(track.telegramUniqueId.orEmpty().removePrefix(ID_PREFIX), track.telegramRemoteId.orEmpty())
                if (path != null) dao.updateArtworkPath(track.id, path)
            }
        }
    }

    private fun saveArtwork(videoId: String, url: String): String? {
        val file = File(File(context.filesDir, "yt_art").apply { mkdirs() }, "$videoId.jpg")
        if (file.exists()) return file.path
        if (url.isBlank()) return null
        return runCatching {
            val conn = connect(url)
            try {
                file.writeBytes(conn.inputStream.use { it.readBytes() })
            } finally {
                conn.disconnect()
            }
            file.path
        }.getOrNull()
    }
}

/** "Artist - Title", unless the title of a video already reads like that. */
fun youTubeDisplayName(title: String, artist: String): String =
    if (artist.isBlank() || " - " in title || title.contains(artist, ignoreCase = true)) title else "$artist - $title"

/** Album covers are listed as tiny thumbnails; the size is part of the address. */
fun largeCover(url: String): String = url.replace(Regex("=w\\d+-h\\d+"), "=w544-h544")

fun queryParam(url: String, name: String): String? = Regex("[?&]$name=([^&]*)").find(url)?.groupValues?.get(1)
