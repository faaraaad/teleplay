package com.teleplay.app.ui.components

import kotlinx.coroutines.flow.StateFlow
import com.teleplay.app.player.PlaybackPosition
import androidx.compose.runtime.collectAsState
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.teleplay.app.data.DownloadStatus
import com.teleplay.app.data.TrackEntity
import com.teleplay.app.data.TrackSource
import com.teleplay.app.ui.theme.TeleAccent
import java.io.File
import kotlin.math.abs

fun formatDuration(seconds: Int): String {
    if (seconds <= 0) return "0:00"
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatDurationMs(ms: Long): String = formatDuration((ms / 1000L).toInt())

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return when {
        mb >= 1.0 -> "%.1f MB".format(mb)
        kb >= 1.0 -> "%.0f KB".format(kb)
        else -> "$bytes B"
    }
}

private val SubtleGradients = listOf(
    Color(0xFF23293A) to Color(0xFF10131C),
    Color(0xFF2C2338) to Color(0xFF14101B),
    Color(0xFF1D3232) to Color(0xFF0E191A),
    Color(0xFF362420) to Color(0xFF181110),
    Color(0xFF1E2D3D) to Color(0xFF0E151E),
    Color(0xFF332128) to Color(0xFF171014)
)

@Composable
fun TrackArtwork(
    artworkPath: String?,
    seedText: String,
    size: Dp = 48.dp,
    cornerRadius: Dp = 8.dp,
    modifier: Modifier = Modifier
) {
    val pair = SubtleGradients[abs(seedText.hashCode()) % SubtleGradients.size]
    // No File.exists() here: a disk check per row on the main thread made scrolling stutter. Coil fails quietly on a missing file.
    val model: Any? = when {
        artworkPath.isNullOrBlank() -> null
        artworkPath.startsWith("content://") || artworkPath.startsWith("http") -> artworkPath
        else -> File(artworkPath)
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(Brush.linearGradient(listOf(pair.first, pair.second))),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.28f),
            modifier = Modifier.size(size * 0.4f)
        )
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/** Where the audio will come from: on this device, downloading now, or streamed. */
@Composable
fun TrackStatusBadge(
    track: TrackEntity,
    downloadProgress: Float? = null,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.size(14.dp), contentAlignment = Alignment.Center) {
        val onDevice = track.source == TrackSource.LOCAL || track.downloadStatus == DownloadStatus.DOWNLOADED
        when {
            !onDevice && (track.downloadStatus == DownloadStatus.DOWNLOADING || downloadProgress != null) -> {
                CircularProgressIndicator(
                    progress = { (downloadProgress ?: 0.2f).coerceIn(0.05f, 1f) },
                    modifier = Modifier
                        .size(12.dp)
                        .semantics { contentDescription = "Downloading" },
                    strokeWidth = 1.5.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            else -> Icon(
                imageVector = if (onDevice) Icons.Rounded.DownloadDone else Icons.Rounded.CloudQueue,
                contentDescription = when {
                    onDevice -> "On this device"
                    track.source == TrackSource.YOUTUBE -> "On YouTube Music"
                    else -> "In Telegram cloud"
                },
                tint = when {
                    !onDevice -> MaterialTheme.colorScheme.onSurfaceVariant
                    // Darker green on light backgrounds keeps the icon legible.
                    MaterialTheme.colorScheme.surface.luminance() > 0.5f -> Color(0xFF1B7F3B)
                    else -> TeleAccent
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/** Floating mini-player card above the navigation bar. */
@Composable
fun MiniPlayerBar(
    track: TrackEntity,
    isPlaying: Boolean,
    position: StateFlow<PlaybackPosition>,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Dragging the card away (sideways or down) dismisses it.
    var drag by remember { mutableStateOf(Offset.Zero) }
    val farEnough = with(LocalDensity.current) { 96.dp.toPx() }
    val pos by position.collectAsState()
    val progress = if (pos.durationMs > 0L) (pos.positionMs.toFloat() / pos.durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .offset { IntOffset(drag.x.roundToInt(), drag.y.coerceAtLeast(0f).roundToInt()) }
            .graphicsLayer { alpha = 1f - (maxOf(abs(drag.x), drag.y) / (farEnough * 2f)).coerceIn(0f, 0.7f) }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = {
                        if (abs(drag.x) > farEnough || drag.y > farEnough) onDismiss() else drag = Offset.Zero
                    },
                    onDragCancel = { drag = Offset.Zero },
                    onDrag = { change, amount -> change.consume(); drag += amount }
                )
            },
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 12.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TrackArtwork(
                    artworkPath = track.artworkPath,
                    seedText = track.displayName,
                    size = 44.dp,
                    cornerRadius = 10.dp
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title.ifBlank { track.displayName },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist.ifBlank { track.chatTitle.ifBlank { "TelePlay" } },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onTogglePlay) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(30.dp)
                    )
                }
                IconButton(onClick = onNext) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(2.dp)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
}
