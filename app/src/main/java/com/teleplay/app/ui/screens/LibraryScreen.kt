package com.teleplay.app.ui.screens

import androidx.compose.material3.Surface
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.rounded.LibraryAdd
import com.teleplay.app.data.matches
import com.teleplay.app.ui.components.QueueButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreVert
import com.teleplay.app.ui.components.SearchField
import com.teleplay.app.ui.components.PlayShuffleButtons
import com.teleplay.app.ui.components.TrackRow
import com.teleplay.app.ui.components.EmptyState
import com.teleplay.app.ui.components.ConfirmDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.filter
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.teleplay.app.data.DownloadStatus
import com.teleplay.app.data.PlaylistWithCount
import com.teleplay.app.data.TrackEntity
import com.teleplay.app.data.TrackSource
import com.teleplay.app.ui.components.formatDuration

private enum class LibraryFilter(val label: String) {
    ALL("All"),
    DOWNLOADED("Offline"),
    STREAM("Cloud"),
    LOCAL("Device")
}

private enum class SortOption(val label: String) {
    RECENT("Recently Added"),
    TITLE("Title A–Z"),
    ARTIST("Artist A–Z"),
    DURATION("Duration")
}

@Composable
fun LibraryScreen(
    tracks: List<TrackEntity>,
    playlists: List<PlaylistWithCount>,
    activeDownloads: Map<Long, Float>,
    currentTrackId: Long?,
    onPlayTracks: (List<TrackEntity>, Int) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onEditNote: (TrackEntity) -> Unit,
    onDownloadTrack: (TrackEntity) -> Unit,
    onRemoveLocalFile: (TrackEntity) -> Unit,
    onDeleteTrack: (TrackEntity) -> Unit,
    onAddTrackToPlaylist: (Long, Long) -> Unit,
    onCreatePlaylistAndAdd: (String, Long) -> Unit,
    onScanLocalMusic: () -> Unit,
    onOpenTelegramTab: () -> Unit,
    onOpenSettings: () -> Unit,
    bottomPadding: Dp
) {
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var selectedChannel by remember { mutableStateOf<String?>(null) }
    var sortOption by remember { mutableStateOf(SortOption.RECENT) }
    var showSortMenu by remember { mutableStateOf(false) }
    var playlistDialogTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<TrackEntity?>(null) }

    BackHandler(enabled = searchQuery.isNotEmpty()) { searchQuery = "" }

    val channels = remember(tracks) {
        tracks.mapNotNull { it.chatTitle.takeIf { title -> title.isNotBlank() } }.distinct().sorted()
    }

    val filtered = remember(tracks, searchQuery, filter, selectedChannel, sortOption) {
        tracks.filter { t ->
            val matchesFilter = when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.DOWNLOADED -> t.downloadStatus == DownloadStatus.DOWNLOADED
                LibraryFilter.STREAM -> t.source != TrackSource.LOCAL && t.downloadStatus != DownloadStatus.DOWNLOADED
                LibraryFilter.LOCAL -> t.source == TrackSource.LOCAL
            }
            val matchesChannel = selectedChannel == null || t.chatTitle == selectedChannel
            val matchesQuery = t.matches(searchQuery)
            matchesFilter && matchesChannel && matchesQuery
        }.let { list ->
            when (sortOption) {
                SortOption.RECENT -> list.sortedByDescending { it.addedAt }
                SortOption.TITLE -> list.sortedBy { it.title.lowercase() }
                SortOption.ARTIST -> list.sortedBy { it.artist.lowercase().ifBlank { "zzz" } }
                SortOption.DURATION -> list.sortedByDescending { it.durationSec }
            }
        }
    }

    val toolsPanel: @Composable () -> Unit = {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.97f),
            shadowElevation = 14.dp,
            modifier = Modifier.padding(vertical = 8.dp)
        ) {
            Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // No auto focus, so the keyboard doesn't open every time the library is shown.
            SearchField(
                searchQuery, { searchQuery = it }, "Search ${tracks.size} songs",
                autoFocus = false, modifier = Modifier.weight(1f)
            )
            Box {
                IconButton(onClick = { showSortMenu = true }) {
                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort")
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false }
                ) {
                    SortOption.entries.forEach { opt ->
                        DropdownMenuItem(
                            text = { Text(opt.label) },
                            trailingIcon = if (opt == sortOption) {
                                { Icon(Icons.Rounded.Check, "Selected") }
                            } else null,
                            onClick = {
                                sortOption = opt
                                showSortMenu = false
                            }
                        )
                    }
                }
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Rounded.Settings, contentDescription = "Settings")
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LibraryFilter.entries.forEach { f ->
                FilterChip(
                    selected = filter == f && selectedChannel == null,
                    onClick = {
                        filter = f
                        selectedChannel = null
                    },
                    label = { Text(f.label) }
                )
            }
            channels.forEach { ch ->
                FilterChip(
                    selected = selectedChannel == ch,
                    onClick = {
                        selectedChannel = if (selectedChannel == ch) null else ch
                        filter = LibraryFilter.ALL
                    },
                    label = { Text(ch, maxLines = 1) }
                )
            }
        }

            }
        }
    }

    // The search panel is the first list item, scrolled out of sight at start: pulling down at the top
    // reveals it with the list's own scrolling, and it snaps fully open or closed when the finger lifts.
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = 1)
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.filter { !it }.collect {
            if (listState.firstVisibleItemIndex == 0) {
                val height = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
                listState.animateScrollToItem(if (listState.firstVisibleItemScrollOffset > height / 2) 1 else 0)
            }
        }
    }
    // With no list to scroll, the panel sits above the message; keep it open when the list comes back.
    LaunchedEffect(filtered.isEmpty()) { if (filtered.isEmpty()) listState.scrollToItem(0) }

    Box(Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
    ) {
        if (filtered.isEmpty()) {
            toolsPanel()
            EmptyState(
                icon = Icons.Rounded.MusicNote,
                title = if (tracks.isEmpty()) "No music yet" else "Nothing found",
                message = if (tracks.isEmpty()) "Import from Telegram or scan your device."
                else "Try another search or filter.",
                modifier = Modifier.fillMaxSize().padding(bottom = bottomPadding)
            ) {
                if (tracks.isEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = onOpenTelegramTab) { Text("Open Telegram") }
                        OutlinedButton(onClick = onScanLocalMusic) { Text("Scan Device") }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomPadding + 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                item(key = "tools") { toolsPanel() }
                item(key = "play_all") {
                    PlayShuffleButtons(
                        onPlay = { onPlayTracks(filtered, 0) },
                        onShuffle = { onPlayTracks(filtered.shuffled(), 0) },
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                itemsIndexed(filtered, key = { _, item -> item.id }) { index, track ->
                    LibraryTrackRow(
                        track = track,
                        isCurrent = track.id == currentTrackId,
                        downloadProgress = activeDownloads[track.id],
                        onClick = { onPlayTracks(filtered, index) },
                        onAddToQueue = { onAddToQueue(track) },
                        onAddToPlaylist = { playlistDialogTrack = track },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onEditNote = { onEditNote(track) },
                        onDownload = { onDownloadTrack(track) },
                        onRemoveLocalFile = { onRemoveLocalFile(track) },
                        onDelete = { deleteTarget = track }
                    )
                }
            }
        }
    }

    }

    deleteTarget?.let { track ->
        ConfirmDialog(
            title = "Remove from library?",
            message = "\"${track.displayName}\" and its note will be removed. Audio files on your device are kept.",
            confirmLabel = "Remove",
            onConfirm = { onDeleteTrack(track) },
            onDismiss = { deleteTarget = null }
        )
    }

    playlistDialogTrack?.let { track ->
        AddToPlaylistDialog(
            title = "Add to Playlist",
            subtitle = track.displayName,
            playlists = playlists,
            onDismiss = { playlistDialogTrack = null },
            onSelectPlaylist = { pid ->
                onAddTrackToPlaylist(pid, track.id)
                playlistDialogTrack = null
            },
            onCreateAndAdd = { name ->
                onCreatePlaylistAndAdd(name, track.id)
                playlistDialogTrack = null
            }
        )
    }
}

@Composable
private fun LibraryTrackRow(
    track: TrackEntity,
    isCurrent: Boolean,
    downloadProgress: Float?,
    onClick: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onToggleFavorite: () -> Unit,
    onEditNote: () -> Unit,
    onDownload: () -> Unit,
    onRemoveLocalFile: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val subtitle = listOf(
        track.artist,
        track.chatTitle,
        if (track.durationSec > 0) formatDuration(track.durationSec) else ""
    ).filter { it.isNotBlank() }
        .joinToString(" · ")
        .ifBlank { if (track.source == TrackSource.LOCAL) "Device" else "Telegram" }

    TrackRow(track, subtitle, isCurrent, downloadProgress, onClick) {
        if (track.note.isNotBlank()) {
            IconButton(onClick = onEditNote, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Rounded.EditNote,
                    contentDescription = "View note",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        QueueButton(onAddToQueue)

        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(
                    Icons.Rounded.MoreVert,
                    contentDescription = "Options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Add to Playlist") },
                    leadingIcon = { Icon(Icons.Rounded.LibraryAdd, null) },
                    onClick = { menuExpanded = false; onAddToPlaylist() }
                )
                DropdownMenuItem(
                    text = { Text(if (track.note.isNotBlank()) "Edit Note" else "Add Note") },
                    leadingIcon = { Icon(Icons.Rounded.EditNote, null) },
                    onClick = { menuExpanded = false; onEditNote() }
                )
                DropdownMenuItem(
                    text = { Text(if (track.isFavorite) "Remove from Favorites" else "Favorite") },
                    leadingIcon = {
                        Icon(
                            if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            null
                        )
                    },
                    onClick = { menuExpanded = false; onToggleFavorite() }
                )
                if (track.source != TrackSource.LOCAL) {
                    if (track.downloadStatus != DownloadStatus.DOWNLOADED) {
                        DropdownMenuItem(
                            text = { Text("Download Offline") },
                            leadingIcon = { Icon(Icons.Rounded.CloudDownload, null) },
                            onClick = { menuExpanded = false; onDownload() }
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text("Remove local file") },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                            onClick = { menuExpanded = false; onRemoveLocalFile() }
                        )
                    }
                }
                DropdownMenuItem(
                    text = { Text("Remove from Library", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = {
                        Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error)
                    },
                    onClick = { menuExpanded = false; onDelete() }
                )
            }
        }
    }
}

@Composable
fun AddToPlaylistDialog(
    title: String,
    subtitle: String,
    playlists: List<PlaylistWithCount>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (Long) -> Unit,
    onCreateAndAdd: (String) -> Unit
) {
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("New playlist") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (newName.isNotBlank()) {
                    Button(
                        onClick = { onCreateAndAdd(newName.trim()) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Create & Add")
                    }
                }
                if (playlists.isNotEmpty()) {
                    playlists.forEach { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectPlaylist(pl.id) }
                                .padding(vertical = 10.dp, horizontal = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(pl.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${pl.trackCount}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
