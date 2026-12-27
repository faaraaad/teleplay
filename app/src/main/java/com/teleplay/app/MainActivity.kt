package com.teleplay.app

import androidx.room.withTransaction
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.teleplay.app.data.ThemeMode
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.teleplay.app.data.DownloadStatus
import com.teleplay.app.data.PlaylistEntity
import com.teleplay.app.data.PlaylistTrackCrossRef
import com.teleplay.app.data.SyncedChannelEntity
import com.teleplay.app.data.TrackEntity
import com.teleplay.app.data.TrackSource
import com.teleplay.app.telegram.DiscoveredAudio
import com.teleplay.app.ui.components.MiniPlayerBar
import com.teleplay.app.ui.screens.AddToPlaylistDialog
import com.teleplay.app.ui.screens.LibraryScreen
import com.teleplay.app.ui.screens.NoteEditorDialog
import com.teleplay.app.ui.screens.NotesScreen
import com.teleplay.app.ui.screens.NowPlayingScreen
import com.teleplay.app.ui.screens.PlaylistsScreen
import com.teleplay.app.ui.screens.ProxyConfigDialog
import com.teleplay.app.ui.screens.SearchScreen
import com.teleplay.app.ui.screens.YouTubeScreen
import com.teleplay.app.ui.screens.SettingsScreen
import com.teleplay.app.ui.screens.TelegramScreen
import com.teleplay.app.ui.theme.TelePlayTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class NavTab { LIBRARY, PLAYLISTS, NOTES, TELEGRAM, SEARCH, YOUTUBE }

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as TelePlayApp
        app.playerController.connect()
        app.tdLibManager.startIfCredentialsPresent()

        setContent {
            TelePlayRoot(app = app)
        }
    }
}

@Composable
private fun TelePlayRoot(app: TelePlayApp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = app.database.dao()

    val settings by app.settings.state.collectAsState()
    val authState by app.tdLibManager.authState.collectAsState()
    val telegramDownloads by app.tdLibManager.activeTrackDownloads.collectAsState()
    val youTubeDownloads by app.youTubeManager.activeTrackDownloads.collectAsState()
    val activeDownloads = telegramDownloads + youTubeDownloads
    val playback by app.playerController.state.collectAsState()

    val allTracks by dao.observeAllTracks().collectAsState(initial = emptyList())
    val favorites by dao.observeFavorites().collectAsState(initial = emptyList())
    val notedTracks by dao.observeTracksWithNotes().collectAsState(initial = emptyList())
    val recentlyPlayed by dao.observeRecentlyPlayed().collectAsState(initial = emptyList())
    val playlists by dao.observePlaylistsWithCount().collectAsState(initial = emptyList())
    val syncedChannels by dao.observeSyncedChannels().collectAsState(initial = emptyList())

    var activeTab by remember { mutableStateOf(NavTab.LIBRARY) }
    var showSettings by remember { mutableStateOf(false) }
    var showNowPlaying by remember { mutableStateOf(false) }
    var showProxyDialog by remember { mutableStateOf(false) }
    var noteDialogTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var queueToSave by remember { mutableStateOf<List<TrackEntity>?>(null) }
    var lastBackPressMs by remember { mutableStateOf(0L) }

    LifecycleResumeEffect(Unit) {
        app.resumes.value++
        onPauseOrDispose {}
    }

    LaunchedEffect(allTracks) { app.playerController.syncTracks(allTracks) }
    // So the player does not reopen by itself the next time something plays after the queue was cleared.
    LaunchedEffect(playback.currentTrack == null) {
        if (playback.currentTrack == null) showNowPlaying = false
    }

    // Root BackHandler: step back to Library tab, or double-press Back on Library root to minimize
    BackHandler {
        if (activeTab != NavTab.LIBRARY) {
            activeTab = NavTab.LIBRARY
        } else {
            val now = System.currentTimeMillis()
            if (now - lastBackPressMs < 2_000L) {
                (context as? Activity)?.moveTaskToBack(true)
            } else {
                lastBackPressMs = now
                Toast.makeText(context, "Press back again to minimize", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun addToQueue(track: TrackEntity) {
        val message = if (app.playerController.addToQueue(track)) "Added to queue, plays next" else "Already playing"
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun downloadTrack(track: TrackEntity, priority: Int) {
        if (track.source == TrackSource.YOUTUBE) app.youTubeManager.startDownload(track.id)
        else app.tdLibManager.startFullDownload(track, priority)
    }

    fun scanDeviceMusicNow() {
        scope.launch(Dispatchers.IO) {
            val found = app.publicStorage.scanDeviceAudio()
            app.publicStorage.relinkDeviceFiles(dao, found)
            var added = 0
            for (t in found) {
                val uri = t.localUri ?: continue
                if (dao.getTrackByLocalUri(uri) == null) {
                    val id = dao.insertTrackIgnore(t)
                    if (id > 0L) added++
                }
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    if (added > 0) "Added $added local tracks" else "Device audio up to date",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val audioPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val audioGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            grants[Manifest.permission.READ_MEDIA_AUDIO] == true
        } else {
            grants[Manifest.permission.READ_EXTERNAL_STORAGE] == true
        }
        if (audioGranted) {
            scanDeviceMusicNow()
        } else {
            Toast.makeText(context, "Audio permission needed to scan device", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestPermissionsAndScanLocal() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.READ_MEDIA_AUDIO)
                add(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                    add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            scanDeviceMusicNow()
        } else {
            audioPermLauncher.launch(missing.toTypedArray())
        }
    }

    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { dao.deletePreviews() } }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                audioPermLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
        }
    }

    fun DiscoveredAudio.toTrack(status: String) = TrackEntity(
        telegramUniqueId = uniqueId,
        telegramRemoteId = remoteId,
        telegramFileId = fileId,
        chatId = chatId,
        chatTitle = chatTitle,
        messageId = messageId,
        displayName = displayName,
        title = title,
        artist = artist,
        fileName = fileName,
        mimeType = mimeType,
        durationSec = durationSec,
        fileSize = fileSize,
        source = if (uniqueId.startsWith("yt:")) TrackSource.YOUTUBE else TrackSource.TELEGRAM,
        downloadStatus = status,
        artworkPath = thumbnailPath
    )

    // The player needs a library entry, so playing from a chat adds the song. The channel's sync
    // position is left alone, so "Check New" still finds the other new songs.
    fun playDiscoveredAudio(audio: DiscoveredAudio) {
        if (playback.currentTrack?.telegramUniqueId == audio.uniqueId) {
            app.playerController.togglePlayPause()
            return
        }
        scope.launch {
            val track = withContext(Dispatchers.IO) {
                dao.insertTrackIgnore(audio.toTrack(DownloadStatus.STREAM_ONLY))
                dao.getTrackByTelegramUniqueId(audio.uniqueId)
            } ?: return@launch
            app.playerController.playTracks(listOf(track))
        }
    }

    // Search results play as hidden previews; Add and Play next promote them into the library.
    fun playPreview(audio: DiscoveredAudio) {
        if (playback.currentTrack?.telegramUniqueId == audio.uniqueId) {
            app.playerController.togglePlayPause()
            return
        }
        scope.launch {
            val track = withContext(Dispatchers.IO) {
                dao.insertTrackIgnore(audio.toTrack(DownloadStatus.PREVIEW))
                dao.getTrackByTelegramUniqueId(audio.uniqueId)
            } ?: return@launch
            app.playerController.playTracks(listOf(track))
        }
    }

    fun playNextFromSearch(audio: DiscoveredAudio) {
        scope.launch {
            val track = withContext(Dispatchers.IO) {
                dao.insertTrackIgnore(audio.toTrack(DownloadStatus.STREAM_ONLY))
                dao.promotePreview(audio.uniqueId)
                dao.getTrackByTelegramUniqueId(audio.uniqueId)
            }
            if (track != null) addToQueue(track)
        }
    }

    fun importDiscoveredAudio(
        items: List<DiscoveredAudio>,
        downloadNow: Boolean,
        targetPlaylistId: Long?,
        newPlaylistName: String?
    ) {
        if (items.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            val playlistId = when {
                !newPlaylistName.isNullOrBlank() -> dao.insertPlaylist(PlaylistEntity(name = newPlaylistName))
                targetPlaylistId != null -> targetPlaylistId
                else -> null
            }
            var nextPos = if (playlistId != null) dao.getMaxPlaylistPosition(playlistId) + 1 else 0
            var imported = 0
            var skipped = 0
            var maxMessageId = 0L

            for (a in items) {
                if (a.messageId > maxMessageId) maxMessageId = a.messageId
                dao.promotePreview(a.uniqueId)
                val existing = dao.getTrackByTelegramUniqueId(a.uniqueId)
                val trackId: Long
                if (existing != null) {
                    skipped++
                    trackId = existing.id
                    // A song added by playing it stays selectable, so Download must cover it too.
                    if (downloadNow) app.tdLibManager.startFullDownload(existing, priority = 16)
                } else {
                    val entity = a.toTrack(
                        if (downloadNow) DownloadStatus.DOWNLOADING else DownloadStatus.STREAM_ONLY
                    )
                    trackId = dao.insertTrackIgnore(entity)
                    if (trackId > 0L) {
                        imported++
                        if (downloadNow) {
                            app.tdLibManager.startFullDownload(entity.copy(id = trackId), priority = 16)
                        }
                    } else {
                        skipped++
                    }
                }
                if (playlistId != null && trackId > 0L) {
                    dao.insertPlaylistTrack(
                        PlaylistTrackCrossRef(
                            playlistId = playlistId,
                            trackId = trackId,
                            position = nextPos++
                        )
                    )
                }
            }

            val first = items.first()
            if (first.chatId != 0L) { // YouTube results belong to no chat
                val prevSync = dao.getSyncedChannel(first.chatId)
                dao.upsertSyncedChannel(
                    SyncedChannelEntity(
                        chatId = first.chatId,
                        title = first.chatTitle,
                        lastSyncedMessageId = maxOf(maxMessageId, prevSync?.lastSyncedMessageId ?: 0L),
                        lastSyncedAt = System.currentTimeMillis(),
                        importedCount = (prevSync?.importedCount ?: 0) + imported
                    )
                )
            }

            withContext(Dispatchers.Main) {
                val msg = buildString {
                    append("Added $imported track${if (imported == 1) "" else "s"}")
                    if (skipped > 0) append(" ($skipped skipped)")
                    if (downloadNow && imported > 0) append(" · Downloading")
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    val navItems = remember {
        listOf(
            "Library" to Icons.Rounded.LibraryMusic,
            "Playlists" to Icons.AutoMirrored.Rounded.QueueMusic,
            "Notes" to Icons.Rounded.EditNote,
            "Telegram" to Icons.AutoMirrored.Rounded.Send,
            "Search" to Icons.Rounded.Search,
            "YouTube Music" to Icons.Rounded.SmartDisplay
        )
    }

    TelePlayTheme(themeMode = settings.themeMode) {
        // Status bar icons follow the app theme, not the system one. The player is always dark.
        val lightBars = MaterialTheme.colorScheme.background.luminance() > 0.5f && !showNowPlaying
        val view = LocalView.current
        SideEffect {
            val window = (context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
            }
        }
        var chromeHeight by remember { mutableStateOf(0.dp) }
        val density = LocalDensity.current

        Surface(color = MaterialTheme.colorScheme.background) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
            ) {
                // Measured, so lists always end exactly above the mini player and navigation bar.
                val floatingChromeSpace = chromeHeight

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                ) {
                    when (activeTab) {
                        NavTab.LIBRARY -> {
                            LibraryScreen(
                                tracks = allTracks,
                                playlists = playlists,
                                activeDownloads = activeDownloads,
                                currentTrackId = playback.currentTrack?.id,
                                onPlayTracks = { list, idx -> app.playerController.playTracks(list, idx) },
                            onAddToQueue = ::addToQueue,
                                onToggleFavorite = { t ->
                                    scope.launch(Dispatchers.IO) { dao.setFavorite(t.id, !t.isFavorite) }
                                },
                                onEditNote = { t -> noteDialogTrack = t },
                                onDownloadTrack = { t ->
                                    downloadTrack(t, priority = 20)
                                    Toast.makeText(context, "Downloading to Music/TelePlay", Toast.LENGTH_SHORT).show()
                                },
                                onRemoveLocalFile = { t ->
                                    scope.launch(Dispatchers.IO) {
                                        app.publicStorage.deleteLocalFile(t.localUri)
                                        dao.updateDownloadState(t.id, DownloadStatus.STREAM_ONLY, null)
                                    }
                                },
                                onDeleteTrack = { t ->
                                    app.playerController.removeTrack(t.id)
                                    scope.launch(Dispatchers.IO) { dao.deleteTrack(t.id) }
                                },
                                onAddTrackToPlaylist = { pid, tid ->
                                    scope.launch(Dispatchers.IO) {
                                        val pos = dao.getMaxPlaylistPosition(pid) + 1
                                        dao.insertPlaylistTrack(PlaylistTrackCrossRef(pid, tid, pos))
                                    }
                                    Toast.makeText(context, "Added to playlist", Toast.LENGTH_SHORT).show()
                                },
                                onCreatePlaylistAndAdd = { name, tid ->
                                    scope.launch(Dispatchers.IO) {
                                        val pid = dao.insertPlaylist(PlaylistEntity(name = name))
                                        dao.insertPlaylistTrack(PlaylistTrackCrossRef(pid, tid, 0))
                                    }
                                    Toast.makeText(context, "Created \"$name\"", Toast.LENGTH_SHORT).show()
                                },
                                onScanLocalMusic = { requestPermissionsAndScanLocal() },
                                onOpenTelegramTab = { activeTab = NavTab.TELEGRAM },
                                onOpenSettings = { showSettings = true },
                                bottomPadding = floatingChromeSpace
                            )
                        }

                        NavTab.PLAYLISTS -> {
                            PlaylistsScreen(
                                dao = dao,
                                allTracks = allTracks,
                                playlists = playlists,
                                favorites = favorites,
                                recentlyPlayed = recentlyPlayed,
                                activeDownloads = activeDownloads,
                                currentTrackId = playback.currentTrack?.id,
                                onSavePlaylistSongs = { pid, newName, added, removed ->
                                    scope.launch(Dispatchers.IO) {
                                        app.database.withTransaction {
                                            val id = pid ?: dao.insertPlaylist(PlaylistEntity(name = newName))
                                            removed.forEach { dao.removeTrackFromPlaylist(id, it) }
                                            var position = dao.getMaxPlaylistPosition(id) + 1
                                            added.forEach {
                                                dao.insertPlaylistTrack(PlaylistTrackCrossRef(id, it, position++))
                                            }
                                        }
                                    }
                                },
                                onRenamePlaylist = { pid, name ->
                                    scope.launch(Dispatchers.IO) { dao.renamePlaylist(pid, name) }
                                },
                                onDeletePlaylist = { pid ->
                                    scope.launch(Dispatchers.IO) {
                                        dao.clearPlaylistTracks(pid)
                                        dao.deletePlaylist(pid)
                                    }
                                },
                                onRemoveFromPlaylist = { pid, tid ->
                                    scope.launch(Dispatchers.IO) { dao.removeTrackFromPlaylist(pid, tid) }
                                },
                                onReorderPlaylist = { pid, ordered ->
                                    scope.launch(Dispatchers.IO) {
                                        // One transaction, so the list never shows a half-applied order.
                                        app.database.withTransaction {
                                            ordered.forEachIndexed { idx, track ->
                                                dao.updatePlaylistTrackPosition(pid, track.id, idx)
                                            }
                                        }
                                    }
                                },
                                onPlayTracks = { list, idx -> app.playerController.playTracks(list, idx) },
                                onAddToQueue = ::addToQueue,
                                onEditNote = { t -> noteDialogTrack = t },
                                onOpenSettings = { showSettings = true },
                                bottomPadding = floatingChromeSpace
                            )
                        }

                        NavTab.NOTES -> {
                            NotesScreen(
                                notedTracks = notedTracks,
                                activeDownloads = activeDownloads,
                                currentTrackId = playback.currentTrack?.id,
                                onPlayTracks = { list, idx -> app.playerController.playTracks(list, idx) },
                                onAddToQueue = ::addToQueue,
                                onEditNote = { t -> noteDialogTrack = t },
                                onOpenSettings = { showSettings = true },
                                bottomPadding = floatingChromeSpace
                            )
                        }

                        NavTab.SEARCH -> {
                            SearchScreen(
                                tdLib = app.tdLibManager,
                                authState = authState,
                                settings = settings,
                                onSaveTarget = { id, t, b -> app.settings.setSearchTarget(id, t, b) },
                                playingUniqueId = playback.currentTrack?.telegramUniqueId,
                                isPlaying = playback.isPlaying,
                                onPlayAudio = ::playPreview,
                                onPlayNext = ::playNextFromSearch,
                                onAddAudio = { importDiscoveredAudio(listOf(it), false, null, null) },
                                bottomPadding = floatingChromeSpace
                            )
                        }

                        NavTab.YOUTUBE -> {
                            YouTubeScreen(
                                youTube = app.youTubeManager,
                                playingUniqueId = playback.currentTrack?.telegramUniqueId,
                                isPlaying = playback.isPlaying,
                                onPlayAudio = ::playPreview,
                                onPlayNext = ::playNextFromSearch,
                                onAddAudio = { importDiscoveredAudio(listOf(it), false, null, null) },
                                bottomPadding = floatingChromeSpace
                            )
                        }

                        NavTab.TELEGRAM -> {
                            TelegramScreen(
                                tdLib = app.tdLibManager,
                                authState = authState,
                                syncedChannels = syncedChannels,
                                playlists = playlists,
                                playingUniqueId = playback.currentTrack?.telegramUniqueId,
                                isPlaying = playback.isPlaying,
                                onPlayAudio = ::playDiscoveredAudio,
                                onOpenProxyDialog = { showProxyDialog = true },
                                onOpenSettings = { showSettings = true },
                                onImportAudio = { items, downloadNow, pid, newPl ->
                                    importDiscoveredAudio(items, downloadNow, pid, newPl)
                                },
                                onCheckNewMusic = { synced, onStatus ->
                                    scope.launch(Dispatchers.IO) {
                                        val discovered = app.tdLibManager.scanChannelMusic(
                                            chatId = synced.chatId,
                                            chatTitle = synced.title,
                                            stopAtMessageId = synced.lastSyncedMessageId
                                        )
                                        val newItems = discovered.filter { !it.alreadyInLibrary }
                                        if (newItems.isEmpty()) {
                                            withContext(Dispatchers.Main) {
                                                onStatus("No new music in ${synced.title}.")
                                            }
                                        } else {
                                            importDiscoveredAudio(newItems, downloadNow = false, null, null)
                                            withContext(Dispatchers.Main) {
                                                onStatus("Imported ${newItems.size} new track(s) from ${synced.title}.")
                                            }
                                        }
                                    }
                                },
                                bottomPadding = floatingChromeSpace
                            )
                        }
                    }
                }

                // Light fade so the icons stay readable over the list.
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(chromeHeight + 24.dp)
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(Color.Transparent, MaterialTheme.colorScheme.background.copy(alpha = 0.35f), MaterialTheme.colorScheme.background.copy(alpha = 0.6f))
                            )
                        )
                )

                // Bottom chrome: mini player above the icon bar
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .onSizeChanged { chromeHeight = with(density) { it.height.toDp() } },
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    playback.currentTrack?.let { currentTrack ->
                        MiniPlayerBar(
                            track = currentTrack,
                            isPlaying = playback.isPlaying,
                            position = app.playerController.position,
                            onTogglePlay = { app.playerController.togglePlayPause() },
                            onNext = { app.playerController.skipNext() },
                            onClick = { showNowPlaying = true },
                            onDismiss = { app.playerController.clearQueue() }
                        )
                    }
                    // Icon-only tab bar on a translucent pill, so the icons don't blend into song names.
                    Row(
                        Modifier
                            .navigationBarsPadding()
                            .padding(start = 20.dp, end = 20.dp, bottom = 8.dp)
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f)),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        navItems.forEachIndexed { idx, (label, icon) ->
                            val on = activeTab.ordinal == idx
                            Box(
                                Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .selectable(on, role = Role.Tab) { activeTab = NavTab.entries[idx] },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    icon, label,
                                    tint = if (on) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                    modifier = Modifier.size(27.dp)
                                )
                                if (on) Box(
                                    Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 3.dp)
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                            }
                        }
                    }
                }

                // Settings full-screen slide-in overlay
                AnimatedVisibility(
                    visible = showSettings,
                    enter = slideInHorizontally(initialOffsetX = { it }),
                    exit = slideOutHorizontally(targetOffsetX = { it })
                ) {
                    SettingsScreen(
                        settings = settings,
                        authState = authState,
                        onBack = { showSettings = false },
                        onOpenProxyDialog = { showProxyDialog = true },
                        onSetPrefetchCount = { app.settings.setPrefetchCount(it) },
                        onSetPrefetchWifiOnly = { app.settings.setPrefetchWifiOnly(it) },
                        onSetThemeMode = { app.settings.setThemeMode(it) },
                        onSetVoice = { app.settings.setVoice(it) },
                        onScanLocalMusic = { requestPermissionsAndScanLocal() },
                        onExportData = { uri, password -> app.backupManager.export(uri, password) },
                        onImportData = { uri, password ->
                            app.backupManager.import(uri, password) { app.playerController.clearQueue() }
                            app.playerController.setPlaybackSpeed(app.settings.state.value.playbackSpeed)
                        },
                        onDataImported = {
                            scope.launch(Dispatchers.IO) {
                                app.publicStorage.relinkDeviceFiles(dao, app.publicStorage.scanDeviceAudio())
                            }
                        },
                        onLogoutTelegram = {
                            scope.launch { app.tdLibManager.logout() }
                        },
                        onJoinChat = { input ->
                            app.tdLibManager.joinChat(input).also { error ->
                                // The new chat shows up in the Telegram tab's list.
                                if (error == null) Toast.makeText(context, "Joined", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }

                // Full-screen Now Playing overlay
                AnimatedVisibility(
                    visible = showNowPlaying && playback.currentTrack != null,
                    enter = slideInVertically(initialOffsetY = { it }),
                    exit = slideOutVertically(targetOffsetY = { it }),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    TelePlayTheme(themeMode = ThemeMode.DARK) {
                        NowPlayingScreen(
                            playback = playback,
                            position = app.playerController.position,
                            activeDownloads = activeDownloads,
                            onDismiss = { showNowPlaying = false },
                            onTogglePlayPause = { app.playerController.togglePlayPause() },
                            onNext = { app.playerController.skipNext() },
                            onPrevious = { app.playerController.skipPrevious() },
                            onSeek = { app.playerController.seekTo(it) },
                            onToggleShuffle = { app.playerController.toggleShuffle() },
                            onCycleRepeat = { app.playerController.cycleRepeatMode() },
                            onToggleFavorite = { t ->
                                scope.launch(Dispatchers.IO) { dao.setFavorite(t.id, !t.isFavorite) }
                            },
                            onEditNote = { t -> noteDialogTrack = t },
                            onDownloadTrack = { t ->
                                downloadTrack(t, priority = 24)
                            },
                            onSetSpeed = { app.playerController.setPlaybackSpeed(it) },
                            onSetSleepTimer = { app.playerController.setSleepTimerMinutes(it) },
                            onJumpQueue = { app.playerController.jumpToQueueIndex(it) },
                            onMoveQueue = { from, to -> app.playerController.moveQueueItem(from, to) },
                            onRemoveQueue = { app.playerController.removeQueueItem(it) },
                            onClearQueue = { app.playerController.clearQueue() },
                            onSaveQueue = { queueToSave = playback.queue }
                        )
                    }
                }

                queueToSave?.let { queue ->
                    // Appends in queue order; songs already in the playlist are ignored by the insert.
                    fun save(existingId: Long?, newName: String) {
                        queueToSave = null
                        scope.launch(Dispatchers.IO) {
                            val pid = existingId ?: dao.insertPlaylist(PlaylistEntity(name = newName))
                            var pos = dao.getMaxPlaylistPosition(pid) + 1
                            queue.forEach { t ->
                                // Search previews are deleted later, so saved ones join the library.
                                t.telegramUniqueId?.let { dao.promotePreview(it) }
                                dao.insertPlaylistTrack(PlaylistTrackCrossRef(pid, t.id, pos++))
                            }
                        }
                        Toast.makeText(context, "Queue saved to playlist", Toast.LENGTH_SHORT).show()
                    }
                    AddToPlaylistDialog(
                        title = "Save queue",
                        subtitle = "${queue.size} tracks",
                        playlists = playlists,
                        onDismiss = { queueToSave = null },
                        onSelectPlaylist = { save(it, "") },
                        onCreateAndAdd = { save(null, it) }
                    )
                }

                noteDialogTrack?.let { track ->
                    NoteEditorDialog(
                        track = track,
                        onDismiss = { noteDialogTrack = null },
                        onSave = { newNote ->
                            noteDialogTrack = null
                            val now = if (newNote.isNotBlank()) System.currentTimeMillis() else 0L
                            scope.launch(Dispatchers.IO) { dao.updateNote(track.id, newNote, now) }
                        }
                    )
                }

                if (showProxyDialog) {
                    ProxyConfigDialog(
                        initial = settings.proxy,
                        onDismiss = { showProxyDialog = false },
                        onSave = { cfg ->
                            showProxyDialog = false
                            scope.launch {
                                val err = app.tdLibManager.applyProxy(cfg)
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(
                                        context,
                                        err ?: if (cfg.isConfigured) "Proxy enabled (${cfg.type.name})" else "Proxy disabled",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}
