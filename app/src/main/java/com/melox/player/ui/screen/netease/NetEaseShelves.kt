package com.melox.player.ui.screen.netease

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.melox.player.data.netease.NetEasePlaylist
import com.melox.player.data.netease.NetEaseSong
import com.melox.player.data.netease.SongColumn
import com.melox.player.ui.component.PageCard
import com.melox.player.ui.component.playlist.PlaylistGridItem
import com.melox.player.ui.component.rememberHorizontalEdgeScroll
import com.melox.player.ui.screen.home.HomeSectionTitle

@Composable
internal fun <T> NetEaseShelf(
    title: String,
    values: List<T>,
    key: (T) -> Any,
    wide: Boolean,
    onGesture: (Boolean) -> Unit,
    action: (@Composable () -> Unit)? = null,
    showTitle: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    content: @Composable (T) -> Unit,
) {
    if (values.isEmpty()) return
    val state = rememberLazyListState()
    val snap = rememberSnapFlingBehavior(remember(state) { SnapLayoutInfoProvider(state, SnapPosition.Start) })
    val edge = rememberHorizontalEdgeScroll(state, snap, canHandoff = false)
    val gesture by rememberUpdatedState(onGesture)
    Column(Modifier.fillMaxWidth()) {
        if (showTitle) {
            if (action == null) {
                HomeSectionTitle(title)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { HomeSectionTitle(title, endPadding = 0.dp) }
                    action()
                    Spacer(Modifier.width(16.dp))
                }
            }
        }
        LazyRow(
            state = state,
            flingBehavior = edge.flingBehavior,
            horizontalArrangement = Arrangement.spacedBy(if (wide) 16.dp else 12.dp),
            contentPadding = contentPadding,
            overscrollEffect = null,
            modifier = Modifier.fillMaxWidth().then(edge.modifier).pointerInput(state) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    gesture(true)
                    try {
                        while (awaitPointerEvent(PointerEventPass.Initial).changes.any { it.id == down.id && it.pressed }) Unit
                    } finally {
                        gesture(false)
                    }
                }
            },
        ) {
            items(values, key = key) { content(it) }
        }
    }
}

@Composable
internal fun NetEaseSongShelf(
    title: String,
    columns: List<SongColumn>,
    currentId: Long?,
    wide: Boolean,
    onGesture: (Boolean) -> Unit,
    action: (@Composable () -> Unit)? = null,
    contentVerticalPadding: Dp = 0.dp,
    play: (NetEaseSong, List<NetEaseSong>) -> Unit,
) {
    val queue = remember(columns) { columns.flatMap { it.songs }.distinctBy { it.id } }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = minOf(if (wide) 394.dp else 304.dp, (maxWidth - 52.dp).coerceAtLeast(1.dp))
        NetEaseShelf(title, columns, { it.key }, wide, onGesture, action) { column ->
            PageCard(
                Modifier.width(width),
                insideMargin = PaddingValues(vertical = contentVerticalPadding),
            ) {
                column.songs.forEach { song ->
                    NetEaseTrackRow(song, currentId, { selected -> play(selected, queue) }, compact = true)
                }
            }
        }
    }
}

@Composable
internal fun NetEasePlaylistShelf(
    title: String,
    playlists: List<NetEasePlaylist>,
    wide: Boolean,
    onGesture: (Boolean) -> Unit,
    open: (NetEasePlaylist) -> Unit,
    subtitle: (NetEasePlaylist) -> String? = { it.creatorName },
    showTitle: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
) {
    NetEaseShelf(
        title,
        playlists,
        { it.id },
        wide,
        onGesture,
        showTitle = showTitle,
        contentPadding = contentPadding,
    ) { playlist ->
        PlaylistGridItem(
            name = playlist.name,
            trackCount = playlist.trackCount,
            subtitle = subtitle(playlist),
            titleLines = 2,
            onClick = { open(playlist) },
            modifier = Modifier.width(if (wide) 189.dp else 146.dp),
        ) {
            NetEaseCover(playlist.coverUrl, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(12.dp))
        }
    }
}
