package com.teleplay.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.teleplay.app.data.TrackEntity
import com.teleplay.app.data.matches
import com.teleplay.app.ui.components.EmptyState
import com.teleplay.app.ui.components.SearchField
import com.teleplay.app.ui.components.TrackRow
import com.teleplay.app.ui.components.formatDuration

/**
 * Browses the library to choose a playlist's songs. Songs already in the playlist start checked.
 * [onSave] receives only the changes; added songs are in the order they were checked.
 */
@Composable
fun SongPicker(
    title: String,
    tracks: List<TrackEntity>,
    initialIds: List<Long>,
    isNew: Boolean,
    onCancel: () -> Unit,
    onSave: (added: List<Long>, removed: List<Long>) -> Unit,
    bottomPadding: Dp
) {
    val initial = remember { initialIds.toSet() }
    val selected = remember { mutableStateListOf<Long>().apply { addAll(initialIds) } }
    var query by remember { mutableStateOf("") }
    val shown = remember(tracks, query) { tracks.filter { it.matches(query) } }
    val selectedSet = selected.toSet()

    BackHandler { if (query.isEmpty()) onCancel() else query = "" }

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
            IconButton(onClick = onCancel) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Cancel")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${selected.size} selected",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = { onSave(selected.filterNot { it in initial }, initialIds.filterNot { it in selectedSet }) }
            ) { Text(if (isNew) "Create" else "Save") }
        }

        SearchField(query, { query = it }, "Title, artist, channel, file, note", autoFocus = false)

        val allShownSelected = shown.isNotEmpty() && shown.all { it.id in selectedSet }
        FilterChip(
            selected = allShownSelected,
            enabled = shown.isNotEmpty(),
            onClick = {
                val shownIds = shown.map { it.id }
                if (allShownSelected) selected.removeAll(shownIds.toSet())
                else selected.addAll(shownIds.filterNot { it in selectedSet })
            },
            label = { Text("Select all (${shown.size})") }
        )

        if (shown.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.MusicNote,
                title = if (tracks.isEmpty()) "No music yet" else "Nothing found",
                message = if (tracks.isEmpty()) "Import from Telegram or scan your device." else "Try another search.",
                modifier = Modifier.fillMaxSize().padding(bottom = bottomPadding)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding + 12.dp)
            ) {
                items(shown, key = { it.id }) { track ->
                    val checked = track.id in selectedSet
                    val toggle = { if (!selected.remove(track.id)) selected.add(track.id) }
                    TrackRow(
                        track = track,
                        subtitle = listOf(
                            track.artist,
                            track.chatTitle,
                            if (track.durationSec > 0) formatDuration(track.durationSec) else ""
                        ).filter { it.isNotBlank() }.joinToString(" · "),
                        isCurrent = false,
                        downloadProgress = null,
                        onClick = { toggle() }
                    ) {
                        Checkbox(checked = checked, onCheckedChange = { toggle() })
                    }
                }
            }
        }
    }
}
