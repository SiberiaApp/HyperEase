package com.melox.player.ui.screen.netease

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import com.melox.player.data.netease.NetEaseEntityDetail
import com.melox.player.data.netease.asTrack
import com.melox.player.ui.viewmodel.MeloxViewModel
import com.melox.player.ui.viewmodel.NetEaseViewModel
import top.yukonga.miuix.kmp.basic.ScrollBehavior

/** A normal miuix-nav entry, hosted below the existing mini player and playback overlays. */
@Composable
internal fun NetEaseEntityHost(
    detail: NetEaseEntityDetail,
    outerPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    isTop: Boolean,
    melox: MeloxViewModel,
    netEase: NetEaseViewModel,
    currentTrackUri: String?,
    onBack: () -> Unit,
    onLoadMore: () -> Unit,
    onAlbum: (Long) -> Unit,
    onArtist: (Long) -> Unit,
) {
    val queueSongs = detail.allSongs.ifEmpty { detail.songs }
    NetEaseEntityPage(
        detail = detail,
        outerPadding = outerPadding,
        scrollBehavior = scrollBehavior,
        isTop = isTop,
        currentTrackUri = currentTrackUri,
        onBack = onBack,
        onRetry = { netEase.retryEntity(detail) },
        onLoadMore = onLoadMore,
        onMoreAlbums = { netEase.loadMoreAlbums(detail) },
        onAlbum = onAlbum,
        onArtist = onArtist,
        onPlay = { song, queue -> netEase.playSong(song, queue, melox) },
        onPlayAll = { queueSongs.firstOrNull()?.let { netEase.playSong(it, queueSongs, melox) } },
        onShuffle = { melox.shuffleTracks(queueSongs.map { it.asTrack() }) },
        onQueue = { tracks, insertion, added -> melox.insertIntoQueue(tracks, insertion, added) },
        onToggleSubscription = { netEase.toggleSubscription(detail) },
        netEase = netEase,
    )
}
