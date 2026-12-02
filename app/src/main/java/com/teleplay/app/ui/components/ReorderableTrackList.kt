package com.teleplay.app.ui.components

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import com.teleplay.app.data.TrackEntity

private data class Keyed(val key: String, val track: TrackEntity)

/** Stable keys even when the same track is in the list twice. */
private fun List<TrackEntity>.keyed(): List<Keyed> {
    val seen = HashMap<Long, Int>()
    return map { t ->
        val n = seen.merge(t.id, 1, Int::plus)
        Keyed("${t.id}#$n", t)
    }
}

/**
 * Track list that can be reordered by dragging each row's handle. [onMove] is called once, on drop.
 * All rows must have the same height.
 */
@Composable
fun ReorderableTrackList(
    tracks: List<TrackEntity>,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    row: @Composable (index: Int, track: TrackEntity, dragHandle: @Composable () -> Unit) -> Unit
) {
    var order by remember { mutableStateOf(tracks.keyed()) }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    // dragOffset: distance of the held row from its current slot. fingerTravel: movement since the drag began.
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var fingerTravel by remember { mutableFloatStateOf(0f) }
    val latestTracks by rememberUpdatedState(tracks)
    val latestOnMove by rememberUpdatedState(onMove)
    val haptics = LocalHapticFeedback.current

    // The on-screen order is not overwritten while a finger is holding a row.
    LaunchedEffect(tracks) { if (draggingKey == null) order = tracks.keyed() }

    fun draggedRow() = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == draggingKey }

    fun swapWhilePast() {
        val height = draggedRow()?.size?.toFloat() ?: return
        var index = order.indexOfFirst { it.key == draggingKey }
        if (index < 0) return
        val next = order.toMutableList()
        var moved = false
        while (true) {
            val step = when {
                dragOffset > height / 2 && index < next.lastIndex -> 1
                dragOffset < -height / 2 && index > 0 -> -1
                else -> break
            }
            // A slot outside the viewport has no layout, so wait for auto-scroll to reveal it.
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == index + step }) break
            next.add(index + step, next.removeAt(index))
            index += step
            dragOffset -= step * height
            moved = true
        }
        if (moved) {
            // Without this the list scrolls along whenever the first visible row changes place.
            listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
            order = next
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    fun drop() {
        val key = draggingKey ?: return
        val from = latestTracks.keyed().indexOfFirst { it.key == key }
        val to = order.indexOfFirst { it.key == key }
        draggingKey = null
        dragOffset = 0f
        if (from >= 0 && to >= 0 && from != to) latestOnMove(from, to) else order = latestTracks.keyed()
    }

    // Auto-scroll while the held row is pushed against the top or bottom edge.
    LaunchedEffect(draggingKey) {
        while (draggingKey != null) {
            withFrameNanos { }
            val item = draggedRow() ?: continue
            val info = listState.layoutInfo
            val top = item.offset + dragOffset
            val above = top - info.viewportStartOffset - info.beforeContentPadding
            val below = top + item.size - (info.viewportEndOffset - info.afterContentPadding)
            val push = when {
                above < 0 && fingerTravel < 0 -> above
                below > 0 && fingerTravel > 0 -> below
                else -> continue
            }
            dragOffset += listState.scrollBy((push * 0.15f).coerceIn(-30f, 30f))
            swapWhilePast()
        }
    }

    LazyColumn(modifier = modifier, state = listState, contentPadding = contentPadding) {
        itemsIndexed(order, key = { _, item -> item.key }) { index, item ->
            val dragging = item.key == draggingKey
            Surface(
                color = if (dragging) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(14.dp),
                shadowElevation = if (dragging) 8.dp else 0.dp,
                modifier = (if (dragging) Modifier else Modifier.animateItem())
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer { translationY = if (dragging) dragOffset else 0f }
                    .semantics {
                        customActions = buildList {
                            if (index > 0) add(CustomAccessibilityAction("Move up") {
                                latestOnMove(index, index - 1); true
                            })
                            if (index < order.lastIndex) add(CustomAccessibilityAction("Move down") {
                                latestOnMove(index, index + 1); true
                            })
                        }
                    }
            ) {
                row(index, item.track) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .semantics { contentDescription = "Drag to reorder" }
                            .pointerInput(item.key) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        draggingKey = item.key
                                        dragOffset = 0f
                                        fingerTravel = 0f
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onDragEnd = { drop() },
                                    onDragCancel = { drop() }
                                ) { change, delta ->
                                    change.consume()
                                    dragOffset += delta
                                    fingerTravel += delta
                                    swapWhilePast()
                                }
                            }
                    ) {
                        Icon(
                            Icons.Rounded.DragHandle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
