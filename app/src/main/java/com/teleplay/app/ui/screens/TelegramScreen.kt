package com.teleplay.app.ui.screens

import com.teleplay.app.data.matchesQuery
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.FilterChip
import coil.compose.AsyncImage
import java.io.File
import androidx.compose.ui.layout.ContentScale
import com.teleplay.app.ui.components.ScreenHeader
import com.teleplay.app.ui.components.SearchField
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.teleplay.app.data.PlaylistWithCount
import com.teleplay.app.data.SyncedChannelEntity
import com.teleplay.app.telegram.DiscoveredAudio
import com.teleplay.app.telegram.TdAuthState
import com.teleplay.app.telegram.TdLibManager
import com.teleplay.app.telegram.TelegramChat
import com.teleplay.app.telegram.TelegramChatKind
import com.teleplay.app.ui.components.TrackArtwork
import com.teleplay.app.ui.components.formatDuration
import com.teleplay.app.ui.components.formatFileSize
import kotlinx.coroutines.launch

@Composable
fun TelegramScreen(
    tdLib: TdLibManager,
    authState: TdAuthState,
    savedApiId: Int,
    savedApiHash: String,
    syncedChannels: List<SyncedChannelEntity>,
    playlists: List<PlaylistWithCount>,
    playingUniqueId: String?,
    isPlaying: Boolean,
    onPlayAudio: (DiscoveredAudio) -> Unit,
    onOpenProxyDialog: () -> Unit,
    onOpenSettings: () -> Unit,
    onImportAudio: (
        items: List<DiscoveredAudio>,
        downloadNow: Boolean,
        targetPlaylistId: Long?,
        newPlaylistName: String?
    ) -> Unit,
    onCheckNewMusic: (SyncedChannelEntity, (String) -> Unit) -> Unit,
    bottomPadding: Dp
) {
    val scope = rememberCoroutineScope()

    if (authState !is TdAuthState.Ready) {
        TelegramLoginView(
            authState = authState,
            savedApiId = savedApiId,
            savedApiHash = savedApiHash,
            onSubmitApi = { id, hash -> tdLib.submitApiCredentials(id, hash) },
            onSubmitPhone = { phone, onErr ->
                scope.launch { tdLib.submitPhoneNumber(phone)?.let(onErr) }
            },
            onSubmitCode = { code, onErr ->
                scope.launch { tdLib.submitAuthCode(code)?.let(onErr) }
            },
            onSubmitPassword = { pass, onErr ->
                scope.launch { tdLib.submitPassword(pass)?.let(onErr) }
            },
            onResetAuth = { clearApi ->
                scope.launch { tdLib.resetAuth(clearApiCredentials = clearApi) }
            },
            onOpenProxyDialog = onOpenProxyDialog,
            bottomPadding = bottomPadding
        )
        return
    }

    var chats by remember { mutableStateOf<List<TelegramChat>>(emptyList()) }
    var loadingChats by remember { mutableStateOf(false) }
    var selectedChat by remember { mutableStateOf<TelegramChat?>(null) }
    var syncStatusMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(authState) {
        loadingChats = true
        chats = tdLib.loadGroupsAndChannels()
        loadingChats = false
    }

    val activeChat = selectedChat
    if (activeChat != null) {
        BackHandler { selectedChat = null }
        ChannelAudioScannerView(
            tdLib = tdLib,
            chat = activeChat,
            playlists = playlists,
            playingUniqueId = playingUniqueId,
            isPlaying = isPlaying,
            onPlayAudio = onPlayAudio,
            onBack = { selectedChat = null },
            onImportAudio = { items, downloadNow, pid, newPlName ->
                onImportAudio(items, downloadNow, pid, newPlName)
                selectedChat = null
            },
            bottomPadding = bottomPadding
        )
        return
    }

    var searchOpen by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }

    BackHandler(enabled = searchOpen) {
        searchOpen = false
        search = ""
    }
    val filteredChats = remember(chats, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) chats else chats.filter { it.title.lowercase().contains(q) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        ScreenHeader(title = "Telegram", subtitle = authState.userName) {
            IconButton(
                onClick = {
                    searchOpen = !searchOpen
                    if (!searchOpen) search = ""
                }
            ) {
                Icon(
                    if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = "Search"
                )
            }
            IconButton(
                onClick = {
                    scope.launch {
                        loadingChats = true
                        chats = tdLib.loadGroupsAndChannels()
                        loadingChats = false
                    }
                }
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Rounded.Settings, contentDescription = "Settings")
            }
        }

        AnimatedVisibility(visible = searchOpen) {
            SearchField(search, { search = it }, "Search groups & channels")
        }

        syncStatusMessage?.let { msg ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { syncStatusMessage = null }) { Text("OK") }
                }
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))

        if (loadingChats && chats.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(strokeWidth = 2.dp)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding + 20.dp)
            ) {
                if (syncedChannels.isNotEmpty()) {
                    item {
                        Text(
                            "SYNCED",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                    items(syncedChannels, key = { "sync_${it.chatId}" }) { ch ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ch.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${ch.importedCount} imported",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(
                                onClick = {
                                    syncStatusMessage = "Checking ${ch.title}..."
                                    onCheckNewMusic(ch) { status -> syncStatusMessage = status }
                                }
                            ) {
                                Icon(Icons.Rounded.Sync, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Check New")
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                    }
                    item {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "ALL CHATS (${filteredChats.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                }

                items(filteredChats, key = { it.chatId }) { chat ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedChat = chat }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier.size(48.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (chat.kind == TelegramChatKind.CHANNEL)
                                        Icons.Rounded.Campaign else Icons.Rounded.Group,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                chat.photoPath?.let {
                                    AsyncImage(
                                        model = File(it),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                chat.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when (chat.kind) {
                                    TelegramChatKind.CHANNEL -> "Channel"
                                    TelegramChatKind.SUPERGROUP -> "Supergroup"
                                    TelegramChatKind.BASIC_GROUP -> "Group"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 56.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelAudioScannerView(
    tdLib: TdLibManager,
    chat: TelegramChat,
    playlists: List<PlaylistWithCount>,
    playingUniqueId: String?,
    isPlaying: Boolean,
    onPlayAudio: (DiscoveredAudio) -> Unit,
    onBack: () -> Unit,
    onImportAudio: (List<DiscoveredAudio>, Boolean, Long?, String?) -> Unit,
    bottomPadding: Dp
) {
    var scanning by remember { mutableStateOf(true) }
    var scannedCount by remember { mutableStateOf(0) }
    var items by remember { mutableStateOf<List<DiscoveredAudio>>(emptyList()) }
    var hideAdded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf<String?>(null) }
    val search = query.orEmpty()
    BackHandler(enabled = query != null) { query = null }
    val selectedIds = remember { mutableStateListOf<String>() }
    var pendingImportDownloadNow by remember { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(chat.chatId) {
        scanning = true
        items = tdLib.scanChannelMusic(chat.chatId, chat.title) { count ->
            scannedCount = count
        }
        scanning = false
    }

    val visibleItems = remember(items, hideAdded, search) {
        items.filter {
            (!hideAdded || !it.alreadyInLibrary) &&
                matchesQuery(search, it.displayName, it.title, it.artist, it.fileName)
        }
    }
    val selectableItems = remember(visibleItems) {
        visibleItems.filter { !it.alreadyInLibrary }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    chat.title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (scanning) "Scanning… ($scannedCount found)"
                    else "${items.size} tracks · ${selectedIds.size} selected",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!scanning && items.isNotEmpty()) {
                IconButton(onClick = { query = if (query == null) "" else null }) {
                    Icon(
                        if (query == null) Icons.Rounded.Search else Icons.Rounded.Close,
                        contentDescription = if (query == null) "Search songs" else "Close search"
                    )
                }
            }
        }

        if (query != null) SearchField(search, { query = it }, "Title, artist, file name")

        if (!scanning && items.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = hideAdded,
                    onClick = { hideAdded = !hideAdded },
                    label = { Text("New only") }
                )
                val allSelected = selectableItems.isNotEmpty() && selectableItems.all { it.uniqueId in selectedIds }
                FilterChip(
                    selected = allSelected,
                    enabled = selectableItems.isNotEmpty(),
                    onClick = {
                        // Acts on the songs shown, so a selection survives changing the search.
                        val shownIds = selectableItems.map { it.uniqueId }.toSet()
                        selectedIds.removeAll(shownIds)
                        if (!allSelected) selectedIds.addAll(shownIds)
                    },
                    label = { Text("Select all new (${selectableItems.size})") }
                )
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))

        if (scanning) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                    Spacer(Modifier.height(12.dp))
                    Text("Scanning music…", style = MaterialTheme.typography.bodyMedium)
                    if (scannedCount > 0) {
                        Text(
                            "$scannedCount found",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else if (visibleItems.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    when {
                        items.isEmpty() -> "No music found in this chat."
                        search.isNotBlank() -> "Nothing matches your search."
                        else -> "All tracks are already in your library."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(top = 6.dp, bottom = 12.dp)
            ) {
                items(visibleItems, key = { it.uniqueId }) { audio ->
                    val checked = audio.uniqueId in selectedIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !audio.alreadyInLibrary) {
                                if (checked) selectedIds.remove(audio.uniqueId)
                                else selectedIds.add(audio.uniqueId)
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (audio.alreadyInLibrary) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = "Already added",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(horizontal = 10.dp).size(20.dp)
                            )
                        } else {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    if (isChecked) {
                                        if (audio.uniqueId !in selectedIds) selectedIds.add(audio.uniqueId)
                                    } else {
                                        selectedIds.remove(audio.uniqueId)
                                    }
                                }
                            )
                        }
                        TrackArtwork(audio.thumbnailPath, audio.displayName, size = 42.dp, cornerRadius = 8.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = audio.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    if (audio.durationSec > 0) append(formatDuration(audio.durationSec))
                                    val sz = formatFileSize(audio.fileSize)
                                    if (sz.isNotBlank()) {
                                        if (isNotEmpty()) append(" · ")
                                        append(sz)
                                    }
                                    if (audio.alreadyInLibrary) {
                                        if (isNotEmpty()) append(" · ")
                                        append("Added")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val playingThis = audio.uniqueId == playingUniqueId
                        IconButton(onClick = { onPlayAudio(audio) }) {
                            Icon(
                                if (playingThis && isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playingThis && isPlaying) "Pause" else "Play",
                                tint = if (playingThis) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 52.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                    )
                }
            }
        }

        if (selectedIds.isNotEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = bottomPadding + 10.dp, top = 6.dp),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { pendingImportDownloadNow = false },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.CloudQueue, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add (${selectedIds.size})")
                    }
                    Button(
                        onClick = { pendingImportDownloadNow = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.CloudDownload, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Download (${selectedIds.size})")
                    }
                }
            }
        } else {
            Spacer(Modifier.height(bottomPadding))
        }
    }

    pendingImportDownloadNow?.let { downloadNow ->
        val chosenItems = items.filter { it.uniqueId in selectedIds && !it.alreadyInLibrary }
        ImportPlaylistOptionDialog(
            count = chosenItems.size,
            downloadNow = downloadNow,
            playlists = playlists,
            defaultNewName = chat.title,
            onDismiss = { pendingImportDownloadNow = null },
            onConfirm = { playlistId, newPlaylistName ->
                pendingImportDownloadNow = null
                onImportAudio(chosenItems, downloadNow, playlistId, newPlaylistName)
            }
        )
    }
}

@Composable
private fun ImportPlaylistOptionDialog(
    count: Int,
    downloadNow: Boolean,
    playlists: List<PlaylistWithCount>,
    defaultNewName: String,
    onDismiss: () -> Unit,
    onConfirm: (playlistId: Long?, newPlaylistName: String?) -> Unit
) {
    var mode by remember { mutableStateOf(0) }
    var newName by remember { mutableStateOf(defaultNewName) }
    var chosenPlaylistId by remember { mutableStateOf(playlists.firstOrNull()?.id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (downloadNow) "Download $count Tracks" else "Add $count Tracks") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { mode = 0 }
                ) {
                    RadioButton(selected = mode == 0, onClick = { mode = 0 })
                    Text("Library only")
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { mode = 1 }
                ) {
                    RadioButton(selected = mode == 1, onClick = { mode = 1 })
                    Text("Also create new playlist")
                }
                if (mode == 1) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Playlist name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (playlists.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { mode = 2 }
                    ) {
                        RadioButton(selected = mode == 2, onClick = { mode = 2 })
                        Text("Also add to existing playlist")
                    }
                    if (mode == 2) {
                        playlists.forEach { pl ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp)
                                    .clickable { chosenPlaylistId = pl.id }
                            ) {
                                RadioButton(
                                    selected = chosenPlaylistId == pl.id,
                                    onClick = { chosenPlaylistId = pl.id }
                                )
                                Text("${pl.name} (${pl.trackCount})")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when (mode) {
                        1 -> onConfirm(null, newName.trim().ifBlank { defaultNewName })
                        2 -> onConfirm(chosenPlaylistId, null)
                        else -> onConfirm(null, null)
                    }
                }
            ) {
                Text(if (downloadNow) "Import & Download" else "Import")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun TelegramLoginView(
    authState: TdAuthState,
    savedApiId: Int,
    savedApiHash: String,
    onSubmitApi: (Int, String) -> Unit,
    onSubmitPhone: (String, (String) -> Unit) -> Unit,
    onSubmitCode: (String, (String) -> Unit) -> Unit,
    onSubmitPassword: (String, (String) -> Unit) -> Unit,
    onResetAuth: (clearApi: Boolean) -> Unit,
    onOpenProxyDialog: () -> Unit,
    bottomPadding: Dp
) {
    var apiIdText by remember { mutableStateOf(if (savedApiId > 0) savedApiId.toString() else "") }
    var apiHashText by remember { mutableStateOf(savedApiHash) }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(authState) {
        errorMsg = (authState as? TdAuthState.Error)?.message
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(top = 24.dp, bottom = bottomPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Telegram", style = MaterialTheme.typography.displaySmall)
            TextButton(onClick = onOpenProxyDialog) {
                Icon(Icons.Rounded.VpnKey, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Proxy")
            }
        }

        errorMsg?.let { err ->
            Surface(
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = err,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        when (authState) {
            is TdAuthState.Idle, is TdAuthState.NeedsApiCredentials, is TdAuthState.Error -> {
                Text(
                    "Sign in with your API credentials from my.telegram.org.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = apiIdText,
                    onValueChange = { apiIdText = it.filter(Char::isDigit) },
                    label = { Text("API ID") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiHashText,
                    onValueChange = { apiHashText = it },
                    label = { Text("API Hash") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        errorMsg = null
                        onSubmitApi(apiIdText.toIntOrNull() ?: 0, apiHashText)
                    },
                    enabled = apiIdText.isNotBlank() && apiHashText.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Continue")
                }
            }

            is TdAuthState.Connecting -> {
                Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                }
            }

            is TdAuthState.WaitingPhoneNumber -> {
                Text(
                    "Enter your phone number in international format (e.g. +98912…).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone Number") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        errorMsg = null
                        onSubmitPhone(phone) { errorMsg = it }
                    },
                    enabled = phone.length >= 6,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Send Code")
                }
                TextButton(
                    onClick = { errorMsg = null; onResetAuth(true) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Change API Credentials")
                }
            }

            is TdAuthState.WaitingCode -> {
                Text(
                    "Enter the verification code sent to Telegram (${authState.phoneHint}).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter(Char::isDigit) },
                    label = { Text("Code") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        errorMsg = null
                        onSubmitCode(code) { errorMsg = it }
                    },
                    enabled = code.length >= 4,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Verify")
                }
                OutlinedButton(
                    onClick = { errorMsg = null; code = ""; onResetAuth(false) },
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Back / Use Different Phone Number")
                }
            }

            is TdAuthState.WaitingPassword -> {
                Text(
                    "Two-Step Verification password.${if (authState.passwordHint.isNotBlank()) " Hint: ${authState.passwordHint}" else ""}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("2FA Password") },
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Toggle visibility"
                            )
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        errorMsg = null
                        onSubmitPassword(password) { errorMsg = it }
                    },
                    enabled = password.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Unlock Account")
                }
                OutlinedButton(
                    onClick = { errorMsg = null; password = ""; onResetAuth(false) },
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Back / Add Different Account")
                }
                TextButton(
                    onClick = { errorMsg = null; password = ""; onResetAuth(true) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Change API Credentials")
                }
            }

            is TdAuthState.Ready -> Unit
        }
    }
}
