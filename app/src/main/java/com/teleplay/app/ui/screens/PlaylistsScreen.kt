package com.teleplay.app.ui.screens

import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import com.teleplay.app.data.matches
import com.teleplay.app.ui.components.SearchField
import com.teleplay.app.ui.components.QueueButton
import androidx.compose.material.icons.rounded.MoreVert
import com.teleplay.app.ui.components.ScreenHeader
import com.teleplay.app.ui.components.PlayShuffleButtons
import com.teleplay.app.ui.components.TrackRow
import com.teleplay.app.ui.components.EmptyState
import com.teleplay.app.ui.components.ConfirmDialog
import com.teleplay.app.ui.components.ReorderableTrackList
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.teleplay.app.data.PlaylistWithCount
import com.teleplay.app.data.TelePlayDao
import com.teleplay.app.data.TrackEntity
import com.teleplay.app.ui.components.formatDuration

private sealed class SelectedCollection {
    data object Favorites : SelectedCollection()
    data object RecentlyPlayed : SelectedCollection()
    data class UserPlaylist(val id: Long, val name: String) : SelectedCollection()
}

/** The playlist whose songs are being picked; a null [playlistId] is one not created yet. */
private data class PickTarget(val playlistId: Long?, val name: String, val songIds: List<Long>)

@Composable
fun PlaylistsScreen(
    dao: TelePlayDao,
    allTracks: List<TrackEntity>,
    playlists: List<PlaylistWithCount>,
    favorites: List<TrackEntity>,
    recentlyPlayed: List<TrackEntity>,
    activeDownloads: Map<Long, Float>,
    currentTrackId: Long?,
    onSavePlaylistSongs: (playlistId: Long?, newName: String, added: List<Long>, removed: List<Long>) -> Unit,
    onRenamePlaylist: (Long, String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onRemoveFromPlaylist: (Long, Long) -> Unit,
    onReorderPlaylist: (Long, List<TrackEntity>) -> Unit,
    onPlayTracks: (List<TrackEntity>, Int) -> Unit,
    onEditNote: (TrackEntity) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    onOpenSettings: () -> Unit,
    bottomPadding: Dp
) {
    var selected by remember { mutableStateOf<SelectedCollection?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<PlaylistWithCount?>(null) }
    var deleteTarget by remember { mutableStateOf<PlaylistWithCount?>(null) }
    var picking by remember { mutableStateOf<PickTarget?>(null) }

    picking?.let { target ->
        SongPicker(
            title = target.name,
            tracks = allTracks,
            initialIds = target.songIds,
            isNew = target.playlistId == null,
            onCancel = { picking = null },
            onSave = { added, removed ->
                onSavePlaylistSongs(target.playlistId, target.name, added, removed)
                picking = null
            },
            bottomPadding = bottomPadding
        )
        return
    }

    val current = selected
    if (current != null) {
        BackHandler { selected = null }
        val tracks: List<TrackEntity> = when (current) {
            SelectedCollection.Favorites -> favorites
            SelectedCollection.RecentlyPlayed -> recentlyPlayed
            is SelectedCollection.UserPlaylist -> {
                remember(current.id) { dao.observeTracksInPlaylist(current.id) }
                    .collectAsState(initial = emptyList()).value
            }
        }
        // null while the search field is closed.
        var query by remember(current) { mutableStateOf<String?>(null) }
        BackHandler(enabled = query != null) { query = null }
        val search = query.orEmpty()
        val shown = tracks.filter { it.matches(search) }
        val title = when (current) {
            SelectedCollection.Favorites -> "Favorites"
            SelectedCollection.RecentlyPlayed -> "Recently Played"
            is SelectedCollection.UserPlaylist -> current.name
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
                IconButton(onClick = { selected = null }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "${tracks.size} tracks",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (current is SelectedCollection.UserPlaylist) {
                    IconButton(onClick = { picking = PickTarget(current.id, current.name, tracks.map { it.id }) }) {
                        Icon(Icons.Rounded.Add, "Add or remove songs")
                    }
                }
                IconButton(onClick = { query = if (query == null) "" else null }) {
                    Icon(
                        if (query == null) Icons.Rounded.Search else Icons.Rounded.Close,
                        contentDescription = if (query == null) "Search" else "Close search"
                    )
                }
            }

            if (query != null) SearchField(search, { query = it }, "Title, artist, channel, file, note")

            val listPadding = PaddingValues(top = 8.dp, bottom = bottomPadding + 12.dp)
            val subtitleOf = { track: TrackEntity ->
                listOf(track.artist, if (track.durationSec > 0) formatDuration(track.durationSec) else "")
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                    .ifBlank { track.chatTitle.ifBlank { "TelePlay" } }
            }
            val noteButton: @Composable (TrackEntity) -> Unit = { track ->
                if (track.note.isNotBlank()) {
                    IconButton(onClick = { onEditNote(track) }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Rounded.EditNote,
                            "Note",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (tracks.isEmpty()) {
                EmptyState(
                    icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    title = "No tracks yet",
                    message = when (current) {
                        SelectedCollection.Favorites -> "Songs you favorite appear here."
                        SelectedCollection.RecentlyPlayed -> "Songs you play appear here."
                        is SelectedCollection.UserPlaylist -> "Pick songs from your library."
                    },
                    modifier = Modifier.fillMaxSize().padding(bottom = bottomPadding)
                ) {
                    if (current is SelectedCollection.UserPlaylist) {
                        Button(onClick = { picking = PickTarget(current.id, current.name, emptyList()) }) {
                            Text("Add songs")
                        }
                    }
                }
            } else if (shown.isEmpty()) {
                EmptyState(
                    icon = Icons.Rounded.Search,
                    title = "Nothing found",
                    message = "Try another search.",
                    modifier = Modifier.fillMaxSize().padding(bottom = bottomPadding)
                )
            } else {
                PlayShuffleButtons(
                    onPlay = { onPlayTracks(shown, 0) },
                    onShuffle = { onPlayTracks(shown.shuffled(), 0) }
                )
                // Reordering needs the whole playlist, so it is off while searching.
                if (current is SelectedCollection.UserPlaylist && search.isBlank()) {
                    ReorderableTrackList(
                        tracks = tracks,
                        onMove = { from, to ->
                            if (from in tracks.indices && to in tracks.indices) {
                                val reordered = tracks.toMutableList()
                                reordered.add(to, reordered.removeAt(from))
                                onReorderPlaylist(current.id, reordered)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = listPadding
                    ) { idx, track, dragHandle ->
                        TrackRow(
                            track = track,
                            subtitle = subtitleOf(track),
                            isCurrent = track.id == currentTrackId,
                            downloadProgress = activeDownloads[track.id],
                            onClick = { onPlayTracks(tracks, idx) }
                        ) {
                            noteButton(track)
                            QueueButton { onAddToQueue(track) }
                            IconButton(
                                onClick = { onRemoveFromPlaylist(current.id, track.id) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.RemoveCircleOutline,
                                    "Remove from playlist",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            dragHandle()
                        }
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = listPadding) {
                        itemsIndexed(shown, key = { _, t -> t.id }) { idx, track ->
                            TrackRow(
                                track = track,
                                subtitle = subtitleOf(track),
                                isCurrent = track.id == currentTrackId,
                                downloadProgress = activeDownloads[track.id],
                                onClick = { onPlayTracks(shown, idx) }
                            ) {
                                noteButton(track)
                                QueueButton { onAddToQueue(track) }
                                if (current is SelectedCollection.UserPlaylist) {
                                    IconButton(
                                        onClick = { onRemoveFromPlaylist(current.id, track.id) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.RemoveCircleOutline,
                                            "Remove from playlist",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // Minimal Playlists Root
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = bottomPadding + 24.dp)
    ) {
        item {
            ScreenHeader(title = "Playlists") {
                IconButton(onClick = { showCreateDialog = true }) {
                    Icon(Icons.Rounded.Add, "New playlist", tint = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Rounded.Settings, "Settings")
                }
            }
        }

        item {
            MinimalCollectionRow(
                title = "Favorites",
                subtitle = "${favorites.size} songs",
                icon = Icons.Rounded.Favorite,
                iconTint = MaterialTheme.colorScheme.error,
                onClick = { selected = SelectedCollection.Favorites }
            )
            MinimalCollectionRow(
                title = "Recently Played",
                subtitle = "${recentlyPlayed.size} songs",
                icon = Icons.Rounded.History,
                iconTint = MaterialTheme.colorScheme.secondary,
                onClick = { selected = SelectedCollection.RecentlyPlayed }
            )
            Spacer(Modifier.height(16.dp))
        }

        if (playlists.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    title = "No playlists yet",
                    message = "Group your songs the way you like.",
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(onClick = { showCreateDialog = true }) { Text("New playlist") }
                }
            }
        } else {
            items(playlists, key = { it.id }) { pl ->
                var menuOpen by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selected = SelectedCollection.UserPlaylist(pl.id, pl.name) }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        modifier = Modifier.size(44.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.AutoMirrored.Rounded.PlaylistPlay,
                                null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(pl.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${pl.trackCount} tracks",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(
                                Icons.Rounded.MoreVert,
                                "Options",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                onClick = { menuOpen = false; renameTarget = pl }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error)
                                },
                                onClick = { menuOpen = false; deleteTarget = pl }
                            )
                        }
                    }
                }
            }
        }
    }

    deleteTarget?.let { target ->
        ConfirmDialog(
            title = "Delete playlist?",
            message = "\"${target.name}\" will be deleted. Its songs stay in your library.",
            confirmLabel = "Delete",
            onConfirm = { onDeletePlaylist(target.id) },
            onDismiss = { deleteTarget = null }
        )
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("New Playlist") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        picking = PickTarget(null, name.trim(), emptyList())
                        showCreateDialog = false
                    }
                ) { Text("Choose songs") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") }
            }
        )
    }

    renameTarget?.let { target ->
        var name by remember { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Playlist") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        onRenamePlaylist(target.id, name.trim())
                        renameTarget = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun MinimalCollectionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconTint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            modifier = Modifier.size(44.dp),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
