package com.teleplay.app.ui.screens

import kotlinx.coroutines.flow.StateFlow
import com.teleplay.app.player.PlaybackPosition
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import com.teleplay.app.data.matches
import com.teleplay.app.ui.components.SearchField
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import com.teleplay.app.ui.components.ConfirmDialog
import com.teleplay.app.ui.components.ReorderableTrackList
import com.teleplay.app.ui.components.TrackRow
import com.teleplay.app.ui.components.blockTouchesBehind
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.teleplay.app.data.DownloadStatus
import com.teleplay.app.data.TrackEntity
import com.teleplay.app.data.TrackSource
import com.teleplay.app.player.PlaybackUiState
import com.teleplay.app.player.RepeatOption
import com.teleplay.app.ui.components.TrackArtwork
import com.teleplay.app.ui.components.TrackStatusBadge
import com.teleplay.app.ui.components.formatDurationMs
import com.teleplay.app.ui.theme.extractAccentColor

@Composable
fun NowPlayingScreen(
    playback: PlaybackUiState,
    position: StateFlow<PlaybackPosition>,
    activeDownloads: Map<Long, Float>,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onEditNote: (TrackEntity) -> Unit,
    onDownloadTrack: (TrackEntity) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onJumpQueue: (Int) -> Unit,
    onMoveQueue: (Int, Int) -> Unit,
    onRemoveQueue: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onSaveQueue: () -> Unit
) {
    val track = playback.currentTrack ?: return
    BackHandler { onDismiss() }
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    var accentColor by remember(track.id) { mutableStateOf(Color(0xFF1F2B38)) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }

    LaunchedEffect(track.artworkPath) {
        accentColor = extractAccentColor(track.artworkPath, Color(0xFF1F2B38))
    }

    // Subtle Apple Music / Tidal pause-scale animation on artwork
    val artworkScale by animateFloatAsState(
        targetValue = if (playback.isPlaying) 1.0f else 0.88f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "artworkScale"
    )

    val bgBrush = Brush.verticalGradient(
        colorStops = arrayOf(
            0.0f to accentColor.copy(alpha = 0.38f),
            0.48f to accentColor.copy(alpha = 0.10f),
            0.82f to Color.Black,
            1.0f to Color.Black
        )
    )

    val pos by position.collectAsState()
    var draggingFraction by remember { mutableStateOf<Float?>(null) }
    val duration = pos.durationMs.coerceAtLeast(1L)
    val currentFraction = draggingFraction
        ?: (pos.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    val bufferedFraction = (pos.bufferedPositionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .background(bgBrush)
            .blockTouchesBehind()
            .pointerInput(Unit) {
                var pulled = 0f
                detectVerticalDragGestures(
                    onDragStart = { pulled = 0f },
                    onDragEnd = { if (pulled > 100.dp.toPx()) latestOnDismiss() }
                ) { _, delta -> pulled += delta }
            }
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Close player",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("NOW PLAYING", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f))
                    Text(
                        "${playback.currentIndex + 1} of ${playback.queue.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
                // Balances the close button so the title stays centred.
                Spacer(Modifier.size(48.dp))
            }

            // Artwork takes whatever height is left, so controls never get pushed off small screens.
            BoxWithConstraints(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                val side = minOf(maxWidth, maxHeight, 420.dp)
                TrackArtwork(
                    artworkPath = track.artworkPath,
                    seedText = track.displayName,
                    size = side,
                    cornerRadius = 24.dp,
                    modifier = Modifier
                        .scale(artworkScale)
                        .shadow(24.dp, RoundedCornerShape(24.dp))
                )
            }

            // Track title + artist + favorite/download
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title.ifBlank { track.displayName },
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        TrackStatusBadge(track = track, downloadProgress = activeDownloads[track.id])
                        Text(
                            text = track.artist.ifBlank {
                                track.chatTitle.ifBlank {
                                    if (track.source == TrackSource.LOCAL) "Device" else "Telegram"
                                }
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.62f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (track.source != TrackSource.LOCAL && track.downloadStatus == DownloadStatus.STREAM_ONLY) {
                    IconButton(onClick = { onDownloadTrack(track) }) {
                        Icon(
                            Icons.Rounded.CloudDownload,
                            contentDescription = "Download",
                            tint = Color.White.copy(alpha = 0.72f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                IconButton(onClick = { onEditNote(track) }) {
                    Icon(
                        imageVector = Icons.Rounded.EditNote,
                        contentDescription = "Note",
                        tint = if (track.note.isNotBlank()) MaterialTheme.colorScheme.secondary
                        else Color.White.copy(alpha = 0.65f),
                        modifier = Modifier.size(23.dp)
                    )
                }
                IconButton(onClick = { onToggleFavorite(track) }) {
                    Icon(
                        imageVector = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (track.isFavorite) Color(0xFFFF453A) else Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(Modifier.height(22.dp))

            // Razor-thin Noir Glass scrub bar
            var barWidthPx by remember { mutableStateOf(1f) }
            val barHeight = if (draggingFraction != null) 8.dp else 5.dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .onSizeChanged { barWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                    .pointerInput(duration) {
                        detectTapGestures { offset ->
                            val frac = (offset.x / barWidthPx).coerceIn(0f, 1f)
                            onSeek((frac * duration).toLong())
                        }
                    }
                    .pointerInput(duration) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                draggingFraction = (offset.x / barWidthPx).coerceIn(0f, 1f)
                            },
                            onHorizontalDrag = { change, _ ->
                                draggingFraction = (change.position.x / barWidthPx).coerceIn(0f, 1f)
                            },
                            onDragEnd = {
                                draggingFraction?.let { onSeek((it * duration).toLong()) }
                                draggingFraction = null
                            },
                            onDragCancel = { draggingFraction = null }
                        )
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(barHeight)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(bufferedFraction)
                            .height(barHeight)
                            .background(Color.White.copy(alpha = 0.24f))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(currentFraction)
                            .height(barHeight)
                            .background(Color.White)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    formatDurationMs((currentFraction * duration).toLong()),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.50f)
                )
                Text(
                    formatDurationMs(pos.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.50f)
                )
            }

            Spacer(Modifier.height(18.dp))

            // Clean monochrome transport controls (no heavy colored circle)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                IconButton(onClick = onPrevious, modifier = Modifier.size(56.dp)) {
                    Icon(
                        Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous",
                        tint = Color.White,
                        modifier = Modifier.size(38.dp)
                    )
                }
                FilledIconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(76.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = Color.White,
                        contentColor = Color.Black
                    )
                ) {
                    if (playback.isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            color = Color.Black,
                            strokeWidth = 3.dp
                        )
                    } else {
                        Icon(
                            imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playback.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(44.dp)
                        )
                    }
                }
                IconButton(onClick = onNext, modifier = Modifier.size(56.dp)) {
                    Icon(
                        Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        tint = Color.White,
                        modifier = Modifier.size(38.dp)
                    )
                }
            }

            Spacer(Modifier.height(22.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                PlayerAction(
                    icon = Icons.Rounded.Shuffle,
                    label = "Shuffle",
                    active = playback.shuffleEnabled,
                    onClick = onToggleShuffle
                )
                PlayerAction(
                    icon = if (playback.repeatOption == RepeatOption.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    label = when (playback.repeatOption) {
                        RepeatOption.OFF -> "Repeat"
                        RepeatOption.ALL -> "Repeat all"
                        RepeatOption.ONE -> "Repeat one"
                    },
                    active = playback.repeatOption != RepeatOption.OFF,
                    onClick = onCycleRepeat
                )
                PlayerAction(
                    icon = Icons.Rounded.Speed,
                    label = if (playback.playbackSpeed != 1.0f) "${playback.playbackSpeed}x" else "Speed",
                    active = playback.playbackSpeed != 1.0f,
                    onClick = { showSpeedDialog = true }
                )
                PlayerAction(
                    icon = Icons.Rounded.Bedtime,
                    label = if (playback.sleepTimerRemainingMs > 0L) formatDurationMs(playback.sleepTimerRemainingMs) else "Sleep",
                    active = playback.sleepTimerRemainingMs > 0L,
                    onClick = { showSleepDialog = true }
                )
                PlayerAction(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    label = "Queue",
                    active = false,
                    onClick = { showQueueSheet = true }
                )
            }
        }
    }

    if (showQueueSheet) {
        QueueSheet(
            playback = playback,
            activeDownloads = activeDownloads,
            onDismiss = { showQueueSheet = false },
            onToggleShuffle = onToggleShuffle,
            onJumpQueue = onJumpQueue,
            onMoveQueue = onMoveQueue,
            onRemoveQueue = onRemoveQueue,
            onSaveQueue = onSaveQueue,
            onClearQueue = {
                showQueueSheet = false
                onDismiss()
                onClearQueue()
            }
        )
    }

    if (showSpeedDialog) {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text("Playback Speed") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    speeds.forEach { spd ->
                        TextButton(
                            onClick = { onSetSpeed(spd); showSpeedDialog = false },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (spd == playback.playbackSpeed) "✓  ${spd}x" else "${spd}x",
                                color = if (spd == playback.playbackSpeed) MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSpeedDialog = false }) { Text("Close") } }
        )
    }

    if (showSleepDialog) {
        val options = listOf(0 to "Off", 10 to "10 min", 15 to "15 min", 30 to "30 min", 45 to "45 min", 60 to "60 min")
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("Sleep Timer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    options.forEach { (mins, label) ->
                        TextButton(
                            onClick = { onSetSleepTimer(mins); showSleepDialog = false },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(label) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSleepDialog = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun RowScope.PlayerAction(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    val tint = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.72f)
    Column(
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) tint.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(
    playback: PlaybackUiState,
    activeDownloads: Map<Long, Float>,
    onDismiss: () -> Unit,
    onToggleShuffle: () -> Unit,
    onJumpQueue: (Int) -> Unit,
    onMoveQueue: (Int, Int) -> Unit,
    onRemoveQueue: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onSaveQueue: () -> Unit
) {
    var confirmClear by remember { mutableStateOf(false) }
    // null while the search field is closed.
    var query by remember { mutableStateOf<String?>(null) }
    val search = query.orEmpty()
    // Opens with the playing track at the top.
    val listState = rememberLazyListState(playback.currentIndex.coerceAtLeast(0))

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Queue", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${playback.queue.size} tracks · drag the handle to reorder",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { query = if (query == null) "" else null }) {
                    Icon(
                        if (query == null) Icons.Rounded.Search else Icons.Rounded.SearchOff,
                        contentDescription = if (query == null) "Search queue" else "Close search"
                    )
                }
                IconButton(onClick = onSaveQueue) {
                    Icon(Icons.Rounded.LibraryAdd, contentDescription = "Save queue as playlist")
                }
                TextButton(onClick = { confirmClear = true }) {
                    Icon(Icons.Rounded.DeleteSweep, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Clear")
                }
            }
            if (playback.shuffleEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Shuffle is on, so this order is not followed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onToggleShuffle) { Text("Turn off") }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (query != null) SearchField(search, { query = it }, "Search the queue")
            val queueRow: @Composable (Int, TrackEntity, @Composable () -> Unit) -> Unit = { index, item, dragHandle ->
                TrackRow(
                    track = item,
                    subtitle = item.artist.ifBlank { item.chatTitle.ifBlank { "TelePlay" } },
                    // Matched by id as well, because positions shift while a row is being dragged.
                    isCurrent = item.id == playback.currentTrack?.id,
                    downloadProgress = activeDownloads[item.id],
                    onClick = { onJumpQueue(index) }
                ) {
                    IconButton(onClick = { onRemoveQueue(index) }) {
                        Icon(
                            Icons.Rounded.Close,
                            "Remove from queue",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    dragHandle()
                }
            }
            if (search.isNotBlank()) {
                // Results keep their real queue position; dragging needs the whole queue, so it is off.
                val found = playback.queue.withIndex().filter { it.value.matches(search) }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(found, key = { it.index }) { (index, item) -> queueRow(index, item) {} }
                }
            } else ReorderableTrackList(
                tracks = playback.queue,
                onMove = onMoveQueue,
                listState = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
                row = queueRow
            )
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = "Clear queue?",
            message = "Playback stops and all ${playback.queue.size} tracks leave the queue.",
            confirmLabel = "Clear",
            onConfirm = onClearQueue,
            onDismiss = { confirmClear = false }
        )
    }
}
