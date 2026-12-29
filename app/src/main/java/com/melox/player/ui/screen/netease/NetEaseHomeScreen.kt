package com.melox.player.ui.screen.netease

import android.graphics.Bitmap
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import com.melox.player.R
import com.melox.player.data.netease.NetEasePlaylist
import com.melox.player.data.netease.NetEaseSong
import com.melox.player.ui.PlayerPage
import com.melox.player.ui.component.LazyColumn
import com.melox.player.ui.component.PageCard
import com.melox.player.ui.component.adjustPadding
import com.melox.player.ui.component.home.HOME_RECOMMENDATION_ARTWORK_SIZE_PX
import com.melox.player.ui.component.library.rememberPlaceholderArtworkBitmap
import com.melox.player.ui.component.overScrollVertical
import com.melox.player.ui.component.playlist.PlaylistGridItem
import com.melox.player.ui.component.rememberHorizontalEdgeScroll
import com.melox.player.ui.screen.home.HomeRecommendationCard
import com.melox.player.ui.screen.home.HomeSectionTitle
import com.melox.player.ui.viewmodel.MeloxViewModel
import com.melox.player.ui.viewmodel.NetEaseUiState
import com.melox.player.ui.viewmodel.NetEaseViewModel
import kotlinx.coroutines.delay
import java.time.LocalTime
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.RefreshState
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

internal data class HomePicks(
    val featured: List<NetEaseSong>,
    val daily: List<List<NetEaseSong>>,
    val liked: List<List<NetEaseSong>>,
)

// Keep the server's order, but let the hero absorb the last incomplete column.
internal fun homePicks(daily: List<NetEaseSong>, liked: List<NetEaseSong>): HomePicks {
    val unique = daily.distinctBy { it.id }
    val count = if (unique.size < 6) unique.size else 3 + unique.size % 3
    val seen = unique.mapTo(mutableSetOf()) { it.id }
    return HomePicks(
        unique.take(count), unique.drop(count).chunked(3),
        liked.asSequence().filter { seen.add(it.id) }.take(12).toList().chunked(3),
    )
}

@Composable
internal fun NetEaseHomeScreen(
    state: NetEaseUiState,
    outerPadding: PaddingValues,
    meloxViewModel: MeloxViewModel,
    netEaseViewModel: NetEaseViewModel,
    title: String,
    listState: LazyListState,
    scrollBehavior: ScrollBehavior,
    currentTrackId: Long?,
    blurEnabled: Boolean,
    onShelfGesture: (Boolean) -> Unit,
    useSmallTopAppBar: Boolean,
    actions: @Composable RowScope.() -> Unit,
    onPlaylist: (NetEasePlaylist) -> Unit,
    onAlbum: (NetEasePlaylist) -> Unit,
) {
    val guest = state.guestHome.takeUnless { state.loggedIn }
    val songs = guest?.songs ?: state.dailySongs
    val loading = guest?.loading ?: state.loading
    val play: (NetEaseSong) -> Unit = { netEaseViewModel.playSong(it, songs, meloxViewModel) }
    val picks = remember(songs, state.likedSongs) { homePicks(songs, state.likedSongs) }
    val radar = remember(state.homeRadarPlaylists, state.recommendPlaylists) {
        (state.homeRadarPlaylists + state.recommendPlaylists.filter { it.name.contains("雷达") })
            .distinctBy { it.id }.take(8)
    }
    val radarIds = remember(radar) { radar.mapTo(mutableSetOf()) { it.id } }
    val recommended = guest?.playlists ?: remember(state.recommendPlaylists, radar) {
        state.recommendPlaylists.filter { it.id !in radarIds && it.name.contains("雷达").not() }.distinctBy { it.id }
    }
    val albums = guest?.albums ?: remember(state.homeRecentAlbums) { state.homeRecentAlbums.distinctBy { it.id }.take(10) }
    val dailyIds = remember(songs) { songs.mapTo(mutableSetOf()) { it.id } }
    val styleColumns = remember(state.homeStyleColumns, dailyIds) {
        val filtered = state.homeStyleColumns
            .map { column -> column.filterNot { it.id in dailyIds } }
            .filter { it.isNotEmpty() }
        com.melox.player.data.netease.songColumnsFromColumns("home-style", filtered, 3)
    }
    val saved = remember(state.userPlaylists, recommended, radar) {
        val ids = (recommended + radar).mapTo(mutableSetOf()) { it.id }
        state.userPlaylists.filter { it.specialType != 5 && ids.add(it.id) }
    }
    val myAlbums = remember(state.userAlbums) { state.userAlbums.distinctBy { it.id } }
    val songsLabel = stringResource(if (guest != null) R.string.explore_fresh_songs else R.string.home_daily_songs)
    val playlistsLabel = stringResource(if (guest != null) R.string.explore_curated else R.string.home_for_you_playlists)
    val albumsLabel = stringResource(if (guest != null) R.string.explore_new_albums else R.string.home_recent_albums)
    val privateRadarLabel = stringResource(R.string.home_private_radar)
    val dailyArtists = remember(songs) {
        songs.flatMap { song -> song.artist.split(" / ", "、", ",") }
            .map(String::trim).filter(String::isNotEmpty).distinct()
    }
    val entryCards = buildList {
        songs.firstOrNull()?.let { first ->
            add(HomeEntryCard(
                key = if (guest != null) "home-entry:fresh" else "home-entry:daily",
                coverUrl = first.coverUrl,
                overline = songsLabel,
                headline = artistCredit(dailyArtists),
                song = first,
                onClick = { play(first) },
            ))
        }
        if (guest != null) {
            guest.playlists.firstOrNull()?.let { playlist ->
                add(playlist.entryCard(playlistsLabel, playlist.name, onPlaylist))
            }
        } else state.homePrivateRadar?.let { radar ->
            val playlist = NetEasePlaylist(radar.playlistId, radar.name, radar.coverUrl, 0)
            add(playlist.entryCard(privateRadarLabel, artistCredit(radar.artists.ifEmpty { listOf(radar.name) }), onPlaylist))
        }
    }
    val empty = entryCards.isEmpty() && picks.liked.isEmpty() && recommended.isEmpty() &&
        saved.isEmpty() && myAlbums.isEmpty() && albums.isEmpty() && radar.isEmpty() && styleColumns.isEmpty()
    val hour by produceState(LocalTime.now().hour) {
        while (true) {
            val now = LocalTime.now()
            value = now.hour
            delay((3600L - now.toSecondOfDay() % 3600) * 1000L)
        }
    }
    val greeting = stringResource(
        when (hour) {
            in 5..10 -> R.string.home_greeting_morning
            in 11..12 -> R.string.home_greeting_noon
            in 13..17 -> R.string.home_greeting_afternoon
            in 18..22 -> R.string.home_greeting_evening
            else -> R.string.home_greeting_night
        },
    )
    val nickname = state.profile?.nickname?.takeIf { state.loggedIn && it.isNotBlank() }
    val homeLargeTitle = if (nickname != null) "$greeting，\n$nickname" else "$greeting，"
    // Personal-library sections can arrive before the home feed. Rendering them first and then
    // prepending featured/daily items makes LazyColumn keep the old visible item key, which
    // leaves the list anchored far down the page while the top bar is still expanded.
    val waitingForHomeFeed = state.loggedIn && loading &&
        state.dailySongs.isEmpty() && state.recommendPlaylists.isEmpty()
    PlayerPage(
        title = title,
        largeTitle = homeLargeTitle,
        outerPadding = outerPadding,
        scrollBehavior = scrollBehavior,
        useSmallTopAppBar = useSmallTopAppBar,
        actions = actions,
    ) { padding, behavior ->
        val listPadding = padding.adjustPadding(start = { 0.dp }, end = { 0.dp },
            top = { it + 8.dp }, bottom = { it + 24.dp })
        val list: @Composable () -> Unit = {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().scrollEndHaptic().overScrollVertical(scrollBehavior = behavior),
                contentPadding = listPadding,
                overscrollEffect = null,
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                if (state.error != null) item("error") {
                    Box(Modifier.padding(horizontal = 12.dp)) { NetEaseErrorCard(state.error, netEaseViewModel::clearError) }
                }
                when {
                    state.restoring || (loading && empty) || waitingForHomeFeed -> item("loading") { HomeLoading(260.dp) }
                    empty -> item("empty") {
                        PageCard(Modifier.padding(horizontal = 12.dp)) {
                            BasicComponent(title = stringResource(R.string.home_recommendation_unavailable_title),
                                summary = stringResource(R.string.home_retry), onClick = netEaseViewModel::refresh)
                        }
                    }
                    else -> {
                        if (entryCards.isNotEmpty()) item("featured") {
                            NetEaseShelf(
                                title = "",
                                values = entryCards,
                                key = { it.key },
                                wide = useSmallTopAppBar,
                                onGesture = onShelfGesture,
                                showTitle = false,
                            ) { entry ->
                                FeaturedEntry(entry, blurEnabled)
                            }
                        }
                        if (songs.isNotEmpty()) item("daily") {
                            val dailyColumns = remember(songs) {
                                com.melox.player.data.netease.songColumns("home-daily", songs.take(30), 3)
                            }
                            NetEaseSongShelf(
                                title = songsLabel,
                                columns = dailyColumns,
                                currentId = currentTrackId,
                                wide = useSmallTopAppBar,
                                onGesture = onShelfGesture,
                                play = { song, _ -> play(song) },
                            )
                        }
                        if (albums.isNotEmpty()) item("recent-albums") {
                            NetEasePlaylistShelf(
                                title = albumsLabel,
                                playlists = albums,
                                wide = useSmallTopAppBar,
                                onGesture = onShelfGesture,
                                open = onAlbum,
                                subtitle = { it.artistName ?: it.creatorName },
                            )
                        }
                        if (recommended.isNotEmpty()) item("recommended") {
                            NetEasePlaylistShelf(
                                title = playlistsLabel,
                                playlists = recommended,
                                wide = useSmallTopAppBar,
                                onGesture = onShelfGesture,
                                open = onPlaylist,
                            )
                        }
                        if (radar.isNotEmpty()) item("radar") {
                            NetEasePlaylistShelf(
                                title = stringResource(R.string.home_radar_playlists),
                                playlists = radar,
                                wide = useSmallTopAppBar,
                                onGesture = onShelfGesture,
                                open = onPlaylist,
                                subtitle = { it.artistName ?: it.creatorName },
                            )
                        }
                        if (styleColumns.isNotEmpty()) item("style-picks") {
                            NetEaseSongShelf(
                                title = stringResource(R.string.home_style_picks),
                                columns = styleColumns,
                                currentId = currentTrackId,
                                wide = useSmallTopAppBar,
                                onGesture = onShelfGesture,
                                play = { song, queue -> netEaseViewModel.playSong(song, queue, meloxViewModel) },
                            )
                        }
                        if (picks.liked.isNotEmpty()) item("liked") {
                            val likedColumns = remember(picks.liked) {
                                com.melox.player.data.netease.songColumnsFromColumns("home-liked", picks.liked, 3)
                            }
                            NetEaseSongShelf(
                                title = stringResource(R.string.home_saved_songs),
                                columns = likedColumns,
                                currentId = currentTrackId,
                                wide = useSmallTopAppBar,
                                onGesture = onShelfGesture,
                                play = { song, _ -> netEaseViewModel.playSong(song, state.likedSongs, meloxViewModel) },
                            )
                        }
                        if (saved.isNotEmpty()) item("saved") {
                            NetEasePlaylistShelf(
                                title = stringResource(R.string.home_saved_playlists),
                                playlists = saved,
                                wide = useSmallTopAppBar,
                                onGesture = onShelfGesture,
                                open = onPlaylist,
                            )
                        }
                        if (myAlbums.isNotEmpty()) item("my-albums") {
                            NetEasePlaylistShelf(
                                title = stringResource(R.string.home_my_albums),
                                playlists = myAlbums,
                                wide = useSmallTopAppBar,
                                onGesture = onShelfGesture,
                                open = onAlbum,
                                subtitle = { it.artistName ?: it.creatorName },
                            )
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize().padding(padding.adjustPadding(top = { 0.dp }, bottom = { 0.dp }))) {
            val refresh = rememberPullToRefreshState()
            PullToRefresh(
                isRefreshing = loading && refresh.refreshState != RefreshState.Idle,
                onRefresh = netEaseViewModel::refresh,
                modifier = Modifier.fillMaxSize(),
                pullToRefreshState = refresh,
                contentPadding = listPadding,
                topAppBarScrollBehavior = behavior,
                refreshTexts = listOf(stringResource(R.string.music_pull_to_refresh), stringResource(R.string.music_release_to_refresh),
                    stringResource(R.string.music_refreshing), stringResource(R.string.music_refresh_complete)),
                content = list,
            )
        }
    }
}

@Composable
private fun <T> HomeShelf(
    title: Int, values: List<T>, id: (T) -> Long, wide: Boolean,
    onGesture: (Boolean) -> Unit, content: @Composable (T) -> Unit,
) {
    val state = rememberLazyListState()
    val snap = rememberSnapFlingBehavior(remember(state) { SnapLayoutInfoProvider(state, SnapPosition.Start) })
    val edge = rememberHorizontalEdgeScroll(state, snap, canHandoff = false)
    val gesture by rememberUpdatedState(onGesture)
    Column(Modifier.fillMaxWidth()) {
        HomeSectionTitle(title)
        LazyRow(
            state = state,
            flingBehavior = edge.flingBehavior,
            horizontalArrangement = Arrangement.spacedBy(if (wide) 16.dp else 12.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            overscrollEffect = null,
            modifier = Modifier.fillMaxWidth().then(edge.modifier).pointerInput(state) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    gesture(true)
                    try {
                        while (awaitPointerEvent(PointerEventPass.Initial).changes.any { it.id == down.id && it.pressed }) Unit
                    } finally { gesture(false) }
                }
            },
        ) {
            items(values, key = { id(it) }) { content(it) }
        }
    }
}

private data class HomeEntryCard(
    val key: String,
    val coverUrl: String?,
    val overline: String,
    val headline: String,
    val song: NetEaseSong,
    val onClick: () -> Unit,
)

private fun NetEasePlaylist.entryCard(
    label: String,
    headline: String,
    onPlaylist: (NetEasePlaylist) -> Unit,
) = HomeEntryCard(
    key = "home-entry:playlist:$id",
    coverUrl = coverUrl,
    overline = label,
    headline = headline,
    song = NetEaseSong(-id, name, artistName.orEmpty(), "", coverUrl, 0L),
    onClick = { onPlaylist(this) },
)

private fun artistCredit(names: List<String>): String {
    val unique = names.map(String::trim).filter(String::isNotEmpty).distinct()
    if (unique.isEmpty()) return "暂无"
    return unique.take(4).joinToString("，") + "等"
}

@Composable
private fun FeaturedEntry(entry: HomeEntryCard, blur: Boolean) {
    val context = LocalContext.current.applicationContext
    val size = 216.dp
    val cover = entry.coverUrl
    val artwork by produceState<Bitmap?>(null, cover) {
        value = null
        if (!cover.isNullOrBlank()) {
            val request = ImageRequest.Builder(context).data(cover).size(HOME_RECOMMENDATION_ARTWORK_SIZE_PX)
                .allowHardware(false).build()
            value = context.imageLoader.execute(request).drawable?.toBitmap()
        }
    }
    val image = artwork ?: rememberPlaceholderArtworkBitmap(size)
    val track = remember(entry.key, entry.song, cover) {
        entry.song.toDisplayTrack().copy(contentUri = cover ?: "netease-entry:${entry.key}")
    }
    HomeRecommendationCard(
        track = track,
        artwork = image,
        hasArtwork = artwork != null,
        artworkSize = size,
        blurEnabled = blur,
        onClick = entry.onClick,
        overline = entry.overline,
        headline = entry.headline,
    )
}

@Composable
private fun SongShelf(
    title: Int, columns: List<List<NetEaseSong>>, currentId: Long?, wide: Boolean,
    onGesture: (Boolean) -> Unit, play: (NetEaseSong) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = minOf(if (wide) 394.dp else 304.dp, (maxWidth - 52.dp).coerceAtLeast(1.dp))
        HomeShelf(title, columns, { it.first().id }, wide, onGesture) { songs ->
            PageCard(Modifier.width(width), insideMargin = PaddingValues(0.dp)) {
                songs.forEach { song -> NetEaseTrackRow(song, currentId, play, compact = true) }
            }
        }
    }
}

@Composable
private fun PlaylistShelf(
    title: Int, playlists: List<NetEasePlaylist>, wide: Boolean,
    onGesture: (Boolean) -> Unit, open: (NetEasePlaylist) -> Unit,
) {
    HomeShelf(title, playlists, { it.id }, wide, onGesture) { playlist ->
        PlaylistGridItem(
            name = playlist.name, trackCount = playlist.trackCount, titleLines = 2,
            onClick = { open(playlist) }, modifier = Modifier.width(if (wide) 189.dp else 146.dp),
        ) {
            NetEaseCover(playlist.coverUrl, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(12.dp))
        }
    }
}

@Composable
private fun HomeLoading(height: Dp) {
    Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
        InfiniteProgressIndicator(color = MiuixTheme.colorScheme.onSurface)
    }
}
