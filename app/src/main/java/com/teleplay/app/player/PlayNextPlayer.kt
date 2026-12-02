package com.teleplay.app.player

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder

/** Moves the [added] items to directly after [current] in a shuffle [order]. */
fun orderPlayingNext(order: List<Int>, current: Int, added: IntRange): IntArray {
    val rest = order.filterNot { it in added }
    val at = rest.indexOf(current) + 1
    return (rest.take(at) + added + rest.drop(at)).toIntArray()
}

/**
 * With shuffle on, ExoPlayer places inserted items at random. Items inserted right after the
 * current one must still play next.
 */
@OptIn(UnstableApi::class)
class PlayNextPlayer(private val exo: ExoPlayer) : ForwardingPlayer(exo) {

    override fun addMediaItem(index: Int, mediaItem: MediaItem) = addMediaItems(index, mutableListOf(mediaItem))

    override fun addMediaItems(index: Int, mediaItems: MutableList<MediaItem>) {
        val afterCurrent = index == exo.currentMediaItemIndex + 1
        super.addMediaItems(index, mediaItems)
        if (!afterCurrent || !exo.shuffleModeEnabled) return
        val timeline = exo.currentTimeline
        val order = generateSequence(timeline.getFirstWindowIndex(true).takeIf { it >= 0 }) { window ->
            timeline.getNextWindowIndex(window, Player.REPEAT_MODE_OFF, true).takeIf { it >= 0 }
        }.toList()
        val next = orderPlayingNext(order, exo.currentMediaItemIndex, index until index + mediaItems.size)
        exo.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(next, System.nanoTime()))
    }
}
