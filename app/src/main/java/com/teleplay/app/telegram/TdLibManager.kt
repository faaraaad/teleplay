package com.teleplay.app.telegram

import com.teleplay.app.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

import android.content.Context
import android.os.Build
import com.teleplay.app.data.AppSettings
import com.teleplay.app.data.DownloadStatus
import com.teleplay.app.data.ProxyConfig
import com.teleplay.app.data.ProxyType
import com.teleplay.app.data.PublicMusicStorage
import com.teleplay.app.data.TelePlayDao
import com.teleplay.app.data.TrackEntity
import com.teleplay.app.data.TrackSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class TdLibManager(
    private val context: Context,
    private val settings: AppSettings,
    private val dao: TelePlayDao,
    private val publicStorage: PublicMusicStorage
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var client: Client? = null

    private val _authState = MutableStateFlow<TdAuthState>(TdAuthState.Idle)
    val authState: StateFlow<TdAuthState> = _authState.asStateFlow()

    private val _fileStates = MutableStateFlow<Map<Int, FileDownloadState>>(emptyMap())
    val fileStates: StateFlow<Map<Int, FileDownloadState>> = _fileStates.asStateFlow()

    private val _activeTrackDownloads = MutableStateFlow<Map<Long, Float>>(emptyMap())
    val activeTrackDownloads: StateFlow<Map<Long, Float>> = _activeTrackDownloads.asStateFlow()

    private val fileToTrackMap = ConcurrentHashMap<Int, Long>()
    private val exportingTracks = ConcurrentHashMap.newKeySet<Long>()
    private val activelyStreamingFileIds = ConcurrentHashMap.newKeySet<Int>()
    private val pendingDeleteFileIds = ConcurrentHashMap.newKeySet<Int>()
    private var lastPhoneNumber: String = ""
    private var artworkJob: Job? = null

    fun markFileStreaming(fileId: Int, streaming: Boolean) {
        if (streaming) {
            activelyStreamingFileIds.add(fileId)
        } else {
            activelyStreamingFileIds.remove(fileId)
            if (pendingDeleteFileIds.remove(fileId)) {
                scope.launch { send(TdApi.DeleteFile(fileId)) }
            }
        }
    }

    fun ensureFullDownloadAfterStream(fileId: Int) {
        scope.launch {
            val st = _fileStates.value[fileId]
            if (st != null && !st.isDownloadingCompleted) {
                send(TdApi.DownloadFile(fileId, 16, 0L, 0L, false))
            }
        }
    }

    companion object {
        private const val WINDOW = 5

        private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "flac", "ogg", "opus", "wav", "aac", "wma")
    }

    /** Starts Telegram. The api_id/api_hash come from the worker the first time and are cached afterwards. */
    fun startIfCredentialsPresent() {
        val s = settings.state.value
        if (s.apiId > 0 && s.apiHash.isNotBlank()) {
            initClient()
            return
        }
        _authState.value = TdAuthState.Connecting
        scope.launch(Dispatchers.IO) {
            val fetched = runCatching {
                val conn = (URL(BuildConfig.TG_CONFIG_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    setRequestProperty("X-TP-Token", BuildConfig.TG_CONFIG_TOKEN)
                }
                try {
                    check(conn.responseCode == 200) { "HTTP ${conn.responseCode}" }
                    JSONObject(conn.inputStream.bufferedReader().readText())
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
            val id = fetched?.optInt("apiId") ?: 0
            val hash = fetched?.optString("apiHash").orEmpty()
            if (id > 0 && hash.isNotBlank()) {
                settings.saveApiCredentials(id, hash)
                initClient()
            } else {
                _authState.value = TdAuthState.Error("Can't reach the TelePlay server. Check your connection and try again.")
            }
        }
    }

    @Synchronized
    private fun initClient() {
        if (client != null) return
        _authState.value = TdAuthState.Connecting
        runCatching {
            Client.execute(TdApi.SetLogVerbosityLevel(1))
        }
        client = Client.create(
            { obj -> handleUpdate(obj) },
            { e ->
                _authState.value = TdAuthState.Error(e?.message ?: "TDLib update error")
            },
            { e ->
                _authState.value = TdAuthState.Error(e?.message ?: "TDLib error")
            }
        )
        scope.launch {
            applyProxy(settings.state.value.proxy)
        }
    }

    private fun handleUpdate(obj: TdApi.Object) {
        when (obj) {
            is TdApi.UpdateAuthorizationState -> {
                handleAuthState(obj.authorizationState)
            }
            is TdApi.UpdateFile -> {
                handleFileUpdate(obj.file)
            }
        }
    }

    private fun handleAuthState(state: TdApi.AuthorizationState) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                val s = settings.state.value
                if (s.apiId <= 0 || s.apiHash.isBlank()) {
                    _authState.value = TdAuthState.NeedsApiCredentials
                    return
                }
                val tdDir = File(context.filesDir, "tdlib")
                val params = TdApi.SetTdlibParameters().apply {
                    useTestDc = false
                    databaseDirectory = File(tdDir, "db").absolutePath
                    filesDirectory = File(tdDir, "files").absolutePath
                    databaseEncryptionKey = ByteArray(0)
                    useFileDatabase = true
                    useChatInfoDatabase = true
                    useMessageDatabase = true
                    useSecretChats = false
                    apiId = s.apiId
                    apiHash = s.apiHash
                    systemLanguageCode = Locale.getDefault().language.ifBlank { "en" }
                    deviceModel = Build.MODEL ?: "Android"
                    systemVersion = Build.VERSION.RELEASE ?: "13"
                    applicationVersion = "1.0.0"
                }
                scope.launch {
                    val res = send(params)
                    if (res is TdApi.Error) {
                        _authState.value = TdAuthState.Error(res.message)
                    }
                }
            }
            is TdApi.AuthorizationStateWaitPhoneNumber -> {
                _authState.value = TdAuthState.WaitingPhoneNumber
            }
            is TdApi.AuthorizationStateWaitCode -> {
                _authState.value = TdAuthState.WaitingCode(lastPhoneNumber)
            }
            is TdApi.AuthorizationStateWaitPassword -> {
                _authState.value = TdAuthState.WaitingPassword(state.passwordHint ?: "")
            }
            is TdApi.AuthorizationStateReady -> {
                fetchMissingArtwork()
                scope.launch {
                    val me = send(TdApi.GetMe()) as? TdApi.User
                    val name = listOfNotNull(me?.firstName, me?.lastName)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                        .ifBlank { "Telegram User" }
                    val phone = me?.phoneNumber ?: ""
                    _authState.value = TdAuthState.Ready(userName = name, userPhone = phone)
                }
            }
            is TdApi.AuthorizationStateLoggingOut -> {
                _authState.value = TdAuthState.Connecting
            }
            is TdApi.AuthorizationStateClosed -> {
                client = null
                _authState.value = TdAuthState.NeedsApiCredentials
            }
            else -> Unit
        }
    }

    /** Saves covers for library tracks that have none, including tracks imported while this runs. */
    private fun fetchMissingArtwork() {
        artworkJob?.cancel()
        artworkJob = scope.launch {
            // shortcut: a failed cover is retried only on the next app start; retry on reconnect if that is too rare.
            val tried = mutableSetOf<Long>()
            dao.observeAllTracks().collect { tracks ->
                tracks.filter {
                    it.source == TrackSource.TELEGRAM &&
                        (it.artworkPath.isNullOrBlank() || !File(it.artworkPath).exists()) &&
                        tried.add(it.id)
                }.forEach { track ->
                    val path = withTimeoutOrNull(30_000L) { downloadArtwork(track) }
                    if (path != null) dao.updateArtworkPath(track.id, path)
                }
            }
        }
    }

    private suspend fun downloadArtwork(track: TrackEntity): String? {
        val msg = send(TdApi.GetMessage(track.chatId, track.messageId)) as? TdApi.Message
        val thumbnail = when (val c = msg?.content) {
            is TdApi.MessageAudio -> c.audio.albumCoverThumbnail
                ?: c.audio.externalAlbumCovers?.lastOrNull()
            is TdApi.MessageDocument -> c.document.thumbnail
            else -> null
        } ?: return null
        val file = send(TdApi.DownloadFile(thumbnail.file.id, 1, 0L, 0L, true)) as? TdApi.File
        return file?.local?.takeIf { it.isDownloadingCompleted }?.path?.takeIf { it.isNotBlank() }
    }

    private fun handleFileUpdate(file: TdApi.File) {
        val state = FileDownloadState(
            fileId = file.id,
            downloadedSize = file.local.downloadedSize,
            expectedSize = if (file.size > 0) file.size else file.expectedSize,
            downloadedPrefixSize = file.local.downloadedPrefixSize,
            localPath = file.local.path ?: "",
            isDownloadingActive = file.local.isDownloadingActive,
            isDownloadingCompleted = file.local.isDownloadingCompleted
        )
        _fileStates.update { it + (file.id to state) }

        val trackId = fileToTrackMap[file.id] ?: return
        if (state.isDownloadingCompleted && state.localPath.isNotBlank()) {
            _activeTrackDownloads.update { it - trackId }
            exportCompletedDownload(trackId, file.id, state.localPath)
        } else if (state.isDownloadingActive) {
            _activeTrackDownloads.update { it + (trackId to state.progress) }
        }
    }

    private fun exportCompletedDownload(trackId: Long, fileId: Int, tdLocalPath: String) {
        if (!exportingTracks.add(trackId)) return
        scope.launch {
            try {
                val track = dao.getTrackById(trackId) ?: return@launch
                if (track.downloadStatus == DownloadStatus.PREVIEW) return@launch
                if (publicStorage.adoptLocalCopy(dao, trackId) != null) return@launch
                val src = File(tdLocalPath)
                if (!src.exists() || src.length() == 0L) return@launch
                val publicUri = publicStorage.saveToPublicMusic(
                    sourceFile = src,
                    displayName = track.displayName,
                    artist = track.artist,
                    title = track.title,
                    originalFileName = track.fileName,
                    mimeType = track.mimeType
                )
                if (publicUri != null) {
                    dao.updateDownloadState(trackId, DownloadStatus.DOWNLOADED, publicUri)
                    // Clean up TDLib's duplicate temp file only when not actively streaming from it
                    if (activelyStreamingFileIds.contains(fileId)) {
                        pendingDeleteFileIds.add(fileId)
                    } else {
                        send(TdApi.DeleteFile(fileId))
                    }
                    fileToTrackMap.remove(fileId)
                }
            } finally {
                exportingTracks.remove(trackId)
            }
        }
    }

    suspend fun send(function: TdApi.Function<*>): TdApi.Object? {
        val c = client ?: return null
        val deferred = CompletableDeferred<TdApi.Object>()
        c.send(function) { result ->
            deferred.complete(result)
        }
        return deferred.await()
    }

    suspend fun submitPhoneNumber(phone: String): String? {
        lastPhoneNumber = phone.trim()
        val res = send(TdApi.SetAuthenticationPhoneNumber(lastPhoneNumber, null))
        return (res as? TdApi.Error)?.message
    }

    suspend fun submitAuthCode(code: String): String? {
        val res = send(TdApi.CheckAuthenticationCode(code.trim()))
        return (res as? TdApi.Error)?.message
    }

    suspend fun submitPassword(password: String): String? {
        val res = send(TdApi.CheckAuthenticationPassword(password))
        return (res as? TdApi.Error)?.message
    }

    suspend fun logout() {
        send(TdApi.LogOut())
    }

    /**
     * Resets an in-progress or active Telegram login so the user can go back and
     * sign in with a different phone number .
     */
    suspend fun resetAuth() = withContext(Dispatchers.IO) {
        _authState.value = TdAuthState.Connecting
        runCatching { closeClient() }
        synchronized(this@TdLibManager) {
            client = null
        }
        // Wipe TDLib session db so the next client starts fresh at WaitPhoneNumber
        runCatching {
            File(context.filesDir, "tdlib/db").deleteRecursively()
        }
        lastPhoneNumber = ""
        initClient()
    }

    /**
     * Joins a public channel/group (@name, t.me/name) or a private one (t.me/+hash, t.me/joinchat/hash).
     * Returns null on success, otherwise a message to show.
     */
    suspend fun joinChat(input: String): String? {
        val raw = input.trim()
        if (raw.isEmpty()) return "Enter a channel or group name or link."
        if (authState.value !is TdAuthState.Ready) return "Sign in to Telegram first."
        val invite = Regex("""(?:t(?:elegram)?\.me/\+|joinchat/|^\+)([\w-]{10,})""", RegexOption.IGNORE_CASE).find(raw)
        val result = if (invite != null) {
            send(TdApi.JoinChatByInviteLink("https://t.me/+" + invite.groupValues[1]))
        } else {
            val name = raw.replace(Regex("^https?://", RegexOption.IGNORE_CASE), "")
                .replace(Regex("^(www\\.)?(t|telegram)\\.me/", RegexOption.IGNORE_CASE), "")
                .removePrefix("@").split('/', '?', '#').first()
            val chat = send(TdApi.SearchPublicChat(name)) as? TdApi.Chat
                ?: return "No channel or group with that name."
            send(TdApi.JoinChat(chat.id))
        }
        return when (result) {
            is TdApi.Error -> when {
                result.message.contains("already", true) -> "You are already a member."
                result.message.contains("INVITE_HASH", true) -> "This invite link is expired or not valid."
                else -> result.message
            }
            else -> null
        }
    }

    private suspend fun closeClient(): Boolean {
        if (client == null) return true
        _authState.value = TdAuthState.Connecting
        send(TdApi.Close())
        // Wait for TDLib to finish closing its database
        return withTimeoutOrNull(10_000L) {
            authState.first { it is TdAuthState.NeedsApiCredentials }
        } != null
    }

    private val sessionFile get() = File(context.filesDir, "tdlib/db/td.binlog")

    /** The Telegram sign-in (TDLib's key log), or null when not signed in. */
    fun readSession(): ByteArray? =
        if (authState.value is TdAuthState.Ready && sessionFile.exists()) sessionFile.readBytes() else null

    /** Replaces the sign-in. Only valid inside [whileStopped]. */
    fun writeSession(session: ByteArray) {
        check(client == null)
        val dir = File(context.filesDir, "tdlib/db")
        dir.deleteRecursively()
        check(dir.mkdirs()) { "Cannot restore the Telegram sign-in." }
        sessionFile.writeBytes(session)
    }

    /** Shuts Telegram down, runs [block], then starts it again. */
    suspend fun whileStopped(block: suspend () -> Unit) {
        check(closeClient()) { "Telegram did not shut down. Try again." }
        client = null
        fileToTrackMap.clear()
        _fileStates.value = emptyMap()
        _activeTrackDownloads.value = emptyMap()
        try {
            block()
        } finally {
            startIfCredentialsPresent()
        }
    }

    suspend fun applyProxy(config: ProxyConfig): String? {
        settings.saveProxy(config)
        if (client == null) return null
        if (!config.isConfigured) {
            send(TdApi.DisableProxy())
            return null
        }
        val tdProxyType: TdApi.ProxyType = when (config.type) {
            ProxyType.SOCKS5 -> TdApi.ProxyTypeSocks5(config.username, config.password)
            ProxyType.HTTP -> TdApi.ProxyTypeHttp(config.username, config.password, false)
            ProxyType.MTPROTO -> TdApi.ProxyTypeMtproto(config.secret)
            ProxyType.NONE -> {
                send(TdApi.DisableProxy())
                return null
            }
        }
        val tdProxy = TdApi.Proxy(config.host, config.port, tdProxyType)
        val res = send(TdApi.AddProxy(tdProxy, true, "TelePlay"))
        return (res as? TdApi.Error)?.message
    }

    /** Loads all joined groups and channels from the user's Telegram account. */
    private var botCache: Pair<String, Long>? = null

    private suspend fun sendText(chatId: Long, text: String): TdApi.Message? {
        val content = TdApi.InputMessageText().apply { this.text = TdApi.FormattedText(text, emptyArray()) }
        return send(TdApi.SendMessage(chatId, null, null, null, null, content)) as? TdApi.Message
    }

    /** Polls the newest [WINDOW] messages for up to 30s and returns the first one from the bot that [pick] accepts. */
    private suspend fun <T : Any> awaitBot(chatId: Long, botUsername: String, sentDate: Int, pick: (TdApi.Message) -> T?): T? {
        val name = botUsername.trim().removePrefix("@")
        val botId = botCache?.takeIf { it.first == name }?.second
            ?: ((send(TdApi.SearchPublicChat(name)) as? TdApi.Chat)?.type as? TdApi.ChatTypePrivate)?.userId
                ?.also { botCache = name to it } ?: return null
        return withTimeoutOrNull(30_000L) {
            while (true) {
                val msgs = (send(TdApi.GetChatHistory(chatId, 0, 0, WINDOW, false)) as? TdApi.Messages)?.messages.orEmpty()
                msgs.filter { it.date >= sentDate && (it.senderId as? TdApi.MessageSenderUser)?.userId == botId }
                    .firstNotNullOfOrNull(pick)?.let { return@withTimeoutOrNull it }
                kotlinx.coroutines.delay(1_500)
            }
            @Suppress("UNREACHABLE_CODE") null
        }
    }

    /** Sends "/query" to the group and returns the bot's parsed result list, or null on timeout / unknown format. */
    suspend fun searchViaBot(chatId: Long, botUsername: String, query: String): List<BotResult>? {
        val sent = sendText(chatId, "/" + query.trim().removePrefix("/")) ?: return null
        return awaitBot(chatId, botUsername, sent.date) { m ->
            (m.content as? TdApi.MessageText)?.text?.text?.let(::parseBotResults)?.takeIf { it.isNotEmpty() }
        }
    }

    /** Sends the result's /dl command to the bot and returns the audio it posts back. */
    suspend fun downloadViaBot(chatId: Long, chatTitle: String, botUsername: String, command: String): DiscoveredAudio? {
        val sent = sendText(chatId, "$command@${botUsername.trim().removePrefix("@")}") ?: return null
        val existing = dao.getAllTelegramUniqueIds().toHashSet()
        return awaitBot(chatId, botUsername, sent.date) { extractAudioFromMessage(it, chatId, chatTitle, existing) }
    }

    suspend fun loadGroupsAndChannels(): List<TelegramChat> = withContext(Dispatchers.IO) {
        send(TdApi.LoadChats(TdApi.ChatListMain(), 200))
        val chatsObj = send(TdApi.GetChats(TdApi.ChatListMain(), 200)) as? TdApi.Chats
            ?: return@withContext emptyList()
        val result = mutableListOf<TelegramChat>()
        for (chatId in chatsObj.chatIds) {
            val chat = send(TdApi.GetChat(chatId)) as? TdApi.Chat ?: continue
            val kind = when (val type = chat.type) {
                is TdApi.ChatTypeBasicGroup -> TelegramChatKind.BASIC_GROUP
                is TdApi.ChatTypeSupergroup -> {
                    if (type.isChannel) TelegramChatKind.CHANNEL else TelegramChatKind.SUPERGROUP
                }
                else -> null
            } ?: continue

            var photoPath: String? = null
            val smallPhoto = chat.photo?.small
            if (smallPhoto != null) {
                if (smallPhoto.local.isDownloadingCompleted && smallPhoto.local.path.isNotBlank()) {
                    photoPath = smallPhoto.local.path
                } else {
                    send(TdApi.DownloadFile(smallPhoto.id, 1, 0, 0, false))
                }
            }
            result.add(
                TelegramChat(
                    chatId = chat.id,
                    title = chat.title.ifBlank { "Untitled Chat" },
                    kind = kind,
                    photoPath = photoPath
                )
            )
        }
        result
    }

    /**
     * Scans a group or channel for all audio tracks (MessageAudio + audio MessageDocument, excluding voice notes).
     * Marks any track whose telegramUniqueId is already in Room as `alreadyInLibrary = true`.
     */
    suspend fun scanChannelMusic(
        chatId: Long,
        chatTitle: String,
        stopAtMessageId: Long = 0L,
        onProgress: (Int) -> Unit = {}
    ): List<DiscoveredAudio> = withContext(Dispatchers.IO) {
        val existingUniqueIds = dao.getAllTelegramUniqueIds().toHashSet()
        val seenInScan = HashSet<String>()
        val discovered = mutableListOf<DiscoveredAudio>()

        suspend fun scanWithFilter(filter: TdApi.SearchMessagesFilter) {
            var fromMessageId = 0L
            var safetyPages = 0
            while (safetyPages < 60) {
                safetyPages++
                val res = send(
                    TdApi.SearchChatMessages(
                        chatId,
                        null,
                        "",
                        null,
                        fromMessageId,
                        0,
                        100,
                        filter
                    )
                ) as? TdApi.FoundChatMessages ?: break

                val messages = res.messages
                if (messages.isEmpty()) break

                var hitStopBoundary = false
                for (msg in messages) {
                    if (stopAtMessageId > 0L && msg.id <= stopAtMessageId) {
                        hitStopBoundary = true
                        break
                    }
                    val item = extractAudioFromMessage(
                        msg = msg,
                        chatId = chatId,
                        chatTitle = chatTitle,
                        existingUniqueIds = existingUniqueIds
                    )
                    if (item != null && seenInScan.add(item.uniqueId)) {
                        discovered.add(item)
                        onProgress(discovered.size)
                    }
                }
                if (hitStopBoundary) break
                val nextId = res.nextFromMessageId
                if (nextId == 0L || nextId == fromMessageId) break
                fromMessageId = nextId
            }
        }

        scanWithFilter(TdApi.SearchMessagesFilterAudio())
        scanWithFilter(TdApi.SearchMessagesFilterDocument())

        discovered.sortByDescending { it.messageId }
        discovered
    }

    private fun extractAudioFromMessage(
        msg: TdApi.Message,
        chatId: Long,
        chatTitle: String,
        existingUniqueIds: Set<String>
    ): DiscoveredAudio? {
        return when (val content = msg.content) {
            is TdApi.MessageAudio -> {
                val audio = content.audio
                val file = audio.audio
                val uniqueId = file.remote.uniqueId.ifBlank { "${chatId}_${msg.id}" }
                val rawTitle = audio.title.orEmpty().trim()
                val rawArtist = audio.performer.orEmpty().trim()
                val fileName = audio.fileName.orEmpty().trim()
                val displayName = when {
                    rawArtist.isNotBlank() && rawTitle.isNotBlank() -> "$rawArtist - $rawTitle"
                    rawTitle.isNotBlank() -> rawTitle
                    fileName.isNotBlank() -> fileName.substringBeforeLast('.')
                    else -> "Audio #${msg.id}"
                }
                val thumbFile = audio.albumCoverThumbnail?.file
                var thumbPath: String? = null
                if (thumbFile != null) {
                    if (thumbFile.local.isDownloadingCompleted && thumbFile.local.path.isNotBlank()) {
                        thumbPath = thumbFile.local.path
                    } else {
                        scope.launch {
                            send(TdApi.DownloadFile(thumbFile.id, 2, 0, 0, false))
                        }
                    }
                }
                DiscoveredAudio(
                    chatId = chatId,
                    chatTitle = chatTitle,
                    messageId = msg.id,
                    fileId = file.id,
                    remoteId = file.remote.id,
                    uniqueId = uniqueId,
                    displayName = displayName,
                    title = rawTitle.ifBlank { displayName },
                    artist = rawArtist,
                    fileName = fileName.ifBlank { "$displayName.mp3" },
                    mimeType = audio.mimeType.orEmpty().ifBlank { "audio/mpeg" },
                    durationSec = audio.duration,
                    fileSize = if (file.size > 0) file.size else file.expectedSize,
                    thumbnailFileId = thumbFile?.id ?: 0,
                    thumbnailPath = thumbPath,
                    alreadyInLibrary = uniqueId in existingUniqueIds
                )
            }
            is TdApi.MessageDocument -> {
                val doc = content.document
                val fileName = doc.fileName.orEmpty().trim()
                val ext = fileName.substringAfterLast('.', "").lowercase()
                val mime = doc.mimeType.orEmpty().lowercase()
                if (ext !in AUDIO_EXTENSIONS && !mime.startsWith("audio/")) return null

                val file = doc.document
                val uniqueId = file.remote.uniqueId.ifBlank { "${chatId}_${msg.id}" }
                val baseName = fileName.substringBeforeLast('.').ifBlank { "Audio #${msg.id}" }
                val parts = baseName.split(" - ", limit = 2)
                val artist = if (parts.size == 2) parts[0].trim() else ""
                val title = if (parts.size == 2) parts[1].trim() else baseName

                DiscoveredAudio(
                    chatId = chatId,
                    chatTitle = chatTitle,
                    messageId = msg.id,
                    fileId = file.id,
                    remoteId = file.remote.id,
                    uniqueId = uniqueId,
                    displayName = baseName,
                    title = title,
                    artist = artist,
                    fileName = fileName.ifBlank { "$baseName.mp3" },
                    mimeType = mime.ifBlank { "audio/mpeg" },
                    durationSec = 0,
                    fileSize = if (file.size > 0) file.size else file.expectedSize,
                    alreadyInLibrary = uniqueId in existingUniqueIds
                )
            }
            else -> null
        }
    }

    /** Resolves a live TDLib file object for a track (even across app restarts via remoteId). */
    suspend fun resolveTdFile(track: TrackEntity): TdApi.File? {
        if (track.telegramFileId > 0) {
            val f = send(TdApi.GetFile(track.telegramFileId)) as? TdApi.File
            if (f != null) return f
        }
        if (track.chatId != 0L && track.messageId != 0L) {
            val msg = send(TdApi.GetMessage(track.chatId, track.messageId)) as? TdApi.Message
            val f = when (val c = msg?.content) {
                is TdApi.MessageAudio -> c.audio.audio
                is TdApi.MessageDocument -> c.document.document
                else -> null
            }
            if (f != null) {
                dao.updateTelegramFileId(track.id, f.id)
                return f
            }
        }
        if (!track.telegramRemoteId.isNullOrBlank()) {
            val f = send(TdApi.GetRemoteFile(track.telegramRemoteId, null)) as? TdApi.File
            if (f != null) {
                dao.updateTelegramFileId(track.id, f.id)
                return f
            }
        }
        return null
    }

    /** Starts a full background download for a track and exports to public Music/TelePlay/ upon completion. */
    fun startFullDownload(track: TrackEntity, priority: Int = 16) {
        scope.launch {
            // Checked against the database, because the caller's copy of the track may be outdated.
            if (publicStorage.adoptLocalCopy(dao, track.id) != null) return@launch
            val tdFile = resolveTdFile(track) ?: return@launch
            fileToTrackMap[tdFile.id] = track.id

            if (tdFile.local.isDownloadingCompleted && tdFile.local.path.isNotBlank()) {
                exportCompletedDownload(track.id, tdFile.id, tdFile.local.path)
                return@launch
            }

            dao.updateDownloadState(track.id, DownloadStatus.DOWNLOADING, track.localUri)
            _activeTrackDownloads.update { it + (track.id to 0f) }
            send(TdApi.DownloadFile(tdFile.id, priority, 0L, 0L, false))
        }
    }

    /**
     * Begins progressive streaming download from `offset` (priority 32) while ensuring the full file
     * from byte 0 continues downloading in the background so it is always saved to Music/TelePlay/.
     */
    suspend fun requestStreamChunk(track: TrackEntity, offset: Long): FileDownloadState? {
        val tdFile = resolveTdFile(track) ?: return null
        fileToTrackMap[tdFile.id] = track.id

        if (!tdFile.local.isDownloadingCompleted) {
            if (track.downloadStatus != DownloadStatus.DOWNLOADING) {
                dao.updateDownloadState(track.id, DownloadStatus.DOWNLOADING, track.localUri)
            }
            if (offset <= 0L) {
                // Full-file progressive download from byte 0 at highest priority
                send(TdApi.DownloadFile(tdFile.id, 32, 0L, 0L, false))
            } else {
                // Fetch the sought range quickly AND keep full-file download from byte 0 alive
                send(TdApi.DownloadFile(tdFile.id, 32, offset, 0L, false))
                scope.launch {
                    send(TdApi.DownloadFile(tdFile.id, 24, 0L, 0L, false))
                }
            }
        } else if (tdFile.local.path.isNotBlank()) {
            exportCompletedDownload(track.id, tdFile.id, tdFile.local.path)
        }

        val current = FileDownloadState(
            fileId = tdFile.id,
            downloadedSize = tdFile.local.downloadedSize,
            expectedSize = if (tdFile.size > 0) tdFile.size else tdFile.expectedSize,
            downloadedPrefixSize = tdFile.local.downloadedPrefixSize,
            localPath = tdFile.local.path ?: "",
            isDownloadingActive = tdFile.local.isDownloadingActive,
            isDownloadingCompleted = tdFile.local.isDownloadingCompleted
        )
        _fileStates.update { it + (tdFile.id to current) }
        return current
    }

    /** Suspends until at least `targetEndOffset` bytes are available from `offset`, or file completes. */
    suspend fun awaitAvailableBytes(fileId: Int, offset: Long, minBytes: Long, timeoutMs: Long = 20_000L): FileDownloadState? {
        return withTimeoutOrNull(timeoutMs) {
            fileStates.first { map ->
                val st = map[fileId] ?: return@first false
                if (st.localPath.isBlank()) return@first false
                if (st.isDownloadingCompleted) return@first true
                val file = File(st.localPath)
                if (!file.exists()) return@first false
                // Check if downloaded prefix or file size covers offset + minBytes
                val availableFromStart = st.downloadedPrefixSize
                (offset + minBytes <= availableFromStart) ||
                    (st.expectedSize > 0 && offset + minBytes >= st.expectedSize && st.downloadedSize >= st.expectedSize)
            }[fileId]
        }
    }
}

/** One search result. [command] is the "/dl_xxxx" text to send back to the bot, or the YouTube video id. */
data class BotResult(val title: String, val meta: String, val command: String)

// shortcut: tied to moozikestan_bot's current format ("N. title" / meta line / "/dl_id"); update if the bot changes.
fun parseBotResults(text: String): List<BotResult> {
    val head = Regex("""^\W*\d+\.\s+(.+)$""")
    val cmd = Regex("""(/dl_\w+)""")
    val out = mutableListOf<BotResult>()
    var title: String? = null
    var meta = ""
    for (line in text.lines()) {
        val l = line.trim()
        val h = head.find(l)
        val c = cmd.find(l)
        when {
            h != null -> { title = h.groupValues[1]; meta = "" }
            c != null && title != null -> { out += BotResult(title, meta, c.groupValues[1]); title = null }
            title != null && Regex("""\d+:\d{2}""").containsMatchIn(l) ->
                meta = l.replace(Regex("""[^\w:.\s]"""), " ").replace(Regex("""\s+"""), " ").trim()
        }
    }
    return out
}
