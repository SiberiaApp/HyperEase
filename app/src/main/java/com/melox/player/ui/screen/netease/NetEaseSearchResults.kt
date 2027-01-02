package com.melox.player.ui.screen.netease

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.melox.player.R
import com.melox.player.data.netease.LIVE_SEARCH_DEBOUNCE_MS
import com.melox.player.data.netease.NetEaseArtistRef
import com.melox.player.data.netease.NetEaseArtworkRegistry
import com.melox.player.data.netease.NetEasePlaylist
import com.melox.player.data.netease.NetEaseSearchType
import com.melox.player.data.netease.NetEaseSearchUiState
import com.melox.player.data.netease.NetEaseSong
import com.melox.player.data.netease.asTrack
import com.melox.player.ui.PlayerPage
import com.melox.player.ui.component.Icon
import com.melox.player.ui.component.IconButton
import com.melox.player.ui.component.LazyColumn
import com.melox.player.ui.component.PageCard
import com.melox.player.ui.component.adjustPadding
import com.melox.player.ui.component.library.MusicTrackRow
import com.melox.player.ui.component.library.TrackActionsOverlay
import com.melox.player.ui.component.library.LibrarySearchBar
import com.melox.player.ui.component.library.LibrarySearchButton
import com.melox.player.ui.component.library.SearchTopBarScrollBehavior
import com.melox.player.ui.component.navigationBackIcon
import com.melox.player.ui.component.overScrollVertical
import com.melox.player.ui.screen.playback.CloudTrackActions
import com.melox.player.ui.viewmodel.MeloxViewModel
import com.melox.player.ui.viewmodel.NetEaseViewModel
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
internal fun NetEaseSearchResultsScreen(
    state: NetEaseSearchUiState,
    routeKey: String,
    routeQuery: String,
    outerPadding: PaddingValues,
    focusRequest: Int,
    isTop: Boolean,
    currentTrackUri: String?,
    netEase: NetEaseViewModel,
    melox: MeloxViewModel,
    onBack: () -> Unit,
    onLiveQuery: (String) -> Unit,
    onSelectType: (NetEaseSearchType) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onAlbum: (Long) -> Unit,
    onArtist: (Long) -> Unit,
    onPlaylist: (Long) -> Unit,
) {
    val queryState = remember(routeKey) { TextFieldState(routeQuery) }
    var searchVisible by rememberSaveable(routeKey) { mutableStateOf(true) }
    var searchFocused by rememberSaveable(routeKey) { mutableStateOf(true) }
    var handledFocusRequest by remember { mutableIntStateOf(focusRequest) }
    val latestSubmittedQuery by rememberUpdatedState(state.submittedQuery)
    val currentOnLiveQuery by rememberUpdatedState(onLiveQuery)
    val searchVisibleState = rememberUpdatedState(searchVisible)
    val baseScrollBehavior = MiuixScrollBehavior()
    val scrollBehavior = remember(baseScrollBehavior) {
        SearchTopBarScrollBehavior(baseScrollBehavior) { searchVisibleState.value }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(focusRequest, isTop) {
        if (focusRequest != handledFocusRequest) {
            handledFocusRequest = focusRequest
            if (isTop) {
                searchVisible = true
                searchFocused = true
            }
        }
    }
    LaunchedEffect(searchVisible, routeKey) {
        if (searchVisible) {
            withFrameNanos { }
            if (searchVisible && queryState.text.isEmpty()) {
                val initialQuery = latestSubmittedQuery.ifBlank { routeQuery }
                if (initialQuery.isNotEmpty()) queryState.setTextAndPlaceCursorAtEnd(initialQuery)
            }
        }
    }
    LaunchedEffect(routeKey) {
        snapshotFlow { queryState.text.toString().trim() }
            .distinctUntilChanged()
            .collectLatest { query ->
                if (query.isNotEmpty()) {
                    delay(LIVE_SEARCH_DEBOUNCE_MS)
                    currentOnLiveQuery(query)
                }
            }
    }

    PlayerPage(
        title = stringResource(R.string.netease_search_results),
        outerPadding = outerPadding,
        scrollBehavior = scrollBehavior,
        useSmallTopAppBar = false,
        expandableTopBar = false,
        isRootPage = false,
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(navigationBackIcon(), stringResource(R.string.back))
            }
        },
        actions = {
            LibrarySearchButton(
                visible = searchVisible,
                contentDescription = stringResource(R.string.netease_search_title),
                onClick = {
                    searchVisible = !searchVisible
                    searchFocused = searchVisible
                },
            )
        },
        bottomContent = {
            LibrarySearchBar(
                visible = searchVisible,
                focused = searchFocused,
                queryState = queryState,
                label = stringResource(R.string.netease_search_hint),
                onFocusedChange = { searchFocused = it },
                onVisibleChange = { visible ->
                    searchVisible = visible
                    if (!visible) searchFocused = false
                },
            )
        },
    ) { padding, behavior ->
        NetEaseSearchResultsContent(
            state = state,
            listState = listState,
            contentPadding = padding.adjustPadding(
                start = { it + 12.dp },
                end = { it + 12.dp },
                top = { it + 8.dp },
                bottom = { it + 24.dp },
            ),
            modifier = Modifier
                .fillMaxSize()
                .overScrollVertical(behavior)
                .nestedScroll(behavior.nestedScrollConnection),
            currentTrackUri = currentTrackUri,
            netEase = netEase,
            melox = melox,
            onSelectType = onSelectType,
            onLoadMore = onLoadMore,
            onRetry = onRetry,
            onAlbum = onAlbum,
            onArtist = onArtist,
            onPlaylist = onPlaylist,
        )
    }
}

@Composable
internal fun NetEaseSearchResultsContent(
    state: NetEaseSearchUiState,
    listState: LazyListState,
    contentPadding: PaddingValues,
    modifier: Modifier,
    currentTrackUri: String?,
    netEase: NetEaseViewModel,
    melox: MeloxViewModel,
    onSelectType: (NetEaseSearchType) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onAlbum: (Long) -> Unit,
    onArtist: (Long) -> Unit,
    onPlaylist: (Long) -> Unit,
    pendingQuery: Boolean = false,
) {
    val tabBackdrop = rememberLayerBackdrop()
    var selectedSong by remember { mutableStateOf<NetEaseSong?>(null) }
    val selectedTrack = remember(selectedSong) { selectedSong?.asTrack() }
    val selectedType = state.selectedType
    val songTracks = remember(state.songs) { state.songs.map(NetEaseSong::asTrack) }
    val typeLabels = listOf(
        stringResource(R.string.netease_search_song),
        stringResource(R.string.netease_search_album),
        stringResource(R.string.netease_search_artist),
        stringResource(R.string.netease_search_playlist),
    )
    val hasResults = when (selectedType) {
        NetEaseSearchType.SONG -> state.songs.isNotEmpty()
        NetEaseSearchType.ALBUM -> state.albums.isNotEmpty()
        NetEaseSearchType.ARTIST -> state.artists.isNotEmpty()
        NetEaseSearchType.PLAYLIST -> state.playlists.isNotEmpty()
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("tabs") {
            GlassSegmentedTabRow(
                tabs = typeLabels,
                selectedIndex = selectedType.ordinal,
                onSelect = { index -> onSelectType(NetEaseSearchType.entries[index]) },
                backdrop = tabBackdrop,
                modifier = Modifier.fillMaxWidth(),
                surfaceAlpha = 0f,
                shadow = null,
            )
        }
        when {
            pendingQuery || state.loading -> item("loading") {
                SearchLoadingCard()
            }
            state.failed -> item("failed") {
                EntityStatusCard(
                    title = stringResource(R.string.netease_search_retry),
                    onClick = onRetry,
                )
            }
            !hasResults -> item("empty") {
                EntityStatusCard(
                    title = stringResource(R.string.netease_search_empty),
                    enabled = false,
                )
            }
            else -> {
                item("results") {
                    when (selectedType) {
                        NetEaseSearchType.SONG -> {
                            PageCard(
                                modifier = Modifier.fillMaxWidth(),
                                insideMargin = PaddingValues(0.dp),
                            ) {
                                Column {
                                    state.songs.forEachIndexed { index, song ->
                                        val track = songTracks[index]
                                        MusicTrackRow(
                                            track = track,
                                            isCurrent = currentTrackUri == track.contentUri,
                                            onClick = {
                                                netEase.playSong(song, state.songs, melox)
                                            },
                                            onMoreClick = { selectedSong = song },
                                            artworkContent = {
                                                NetEaseCover(
                                                    url = NetEaseArtworkRegistry.coverUrlFor(track.contentUri)
                                                        ?: song.coverUrl,
                                                    modifier = Modifier.size(48.dp),
                                                    shape = RoundedCornerShape(6.dp),
                                                )
                                            },
                                        )
                                        if (index != state.songs.lastIndex) {
                                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                                        }
                                    }
                                }
                            }
                        }
                        NetEaseSearchType.ALBUM -> {
                            PlaylistResultCard(
                                playlists = state.albums,
                                summary = { album ->
                                    listOfNotNull(
                                        album.artistName,
                                        if (album.trackCount > 0) {
                                            stringResource(R.string.netease_search_song_count, album.trackCount)
                                        } else {
                                            null
                                        },
                                    ).joinToString(" · ")
                                },
                                onClick = onAlbum,
                            )
                        }
                        NetEaseSearchType.ARTIST -> {
                            ArtistResultCard(
                                artists = state.artists,
                                onClick = onArtist,
                            )
                        }
                        NetEaseSearchType.PLAYLIST -> {
                            PlaylistResultCard(
                                playlists = state.playlists,
                                summary = { playlist ->
                                    listOfNotNull(
                                        playlist.creatorName,
                                        if (playlist.trackCount > 0) {
                                            stringResource(R.string.netease_search_song_count, playlist.trackCount)
                                        } else {
                                            null
                                        },
                                    ).joinToString(" · ")
                                },
                                onClick = onPlaylist,
                            )
                        }
                    }
                }
                item("footer") {
                    when {
                        state.loadingMore -> EntityLoadMoreIndicator(
                            stringResource(R.string.netease_search_loading_more),
                        )
                        state.moreFailed -> EntityLoadMoreRetry(
                            stringResource(R.string.netease_search_retry),
                            onRetry,
                        )
                        !state.hasMore -> EntityEndHint(
                            stringResource(R.string.netease_search_no_more),
                        )
                    }
                }
            }
        }
    }
    AutoLoadMoreEffect(
        listState = listState,
        itemKeys = setOf("results"),
        enabled = state.hasMore && !state.loading && !state.loadingMore && !state.moreFailed,
        loadKey = state.offset,
        onLoad = onLoadMore,
    )
    TrackActionsOverlay(
        track = selectedTrack,
        onDismiss = { selectedSong = null },
        onAddToQueue = { tracks, insertion, added -> melox.insertIntoQueue(tracks, insertion, added) },
        onAddToPlaylist = {},
        onGoToAlbum = null,
        artistGroups = emptyList(),
        onGoToArtist = null,
        onExternalEditReturned = {},
        showMusicTagEditor = false,
        showLyricoEditor = false,
        showLunaBeatEditor = false,
        showSaltAudioEditor = false,
        showSaltAudioAnalyzer = false,
        cloudActions = { track, info ->
            CloudTrackActions(
                model = netEase,
                track = track,
                info = info,
                openAlbum = onAlbum,
                openArtist = onArtist,
            ) { selectedSong = null }
        },
    )
}

@Composable
private fun PlaylistResultCard(
    playlists: List<NetEasePlaylist>,
    summary: @Composable (NetEasePlaylist) -> String,
    onClick: (Long) -> Unit,
) {
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp),
    ) {
        Column {
            playlists.forEachIndexed { index, playlist ->
                BasicComponent(
                    title = playlist.name,
                    summary = summary(playlist),
                    startAction = {
                        NetEaseCover(
                            url = playlist.coverUrl,
                            modifier = Modifier.size(48.dp),
                            shape = RoundedCornerShape(8.dp),
                        )
                    },
                    onClick = if (playlist.id > 0L) {
                        { onClick(playlist.id) }
                    } else {
                        null
                    },
                )
                if (index != playlists.lastIndex) {
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                }
            }
        }
    }
}

@Composable
private fun ArtistResultCard(
    artists: List<NetEaseArtistRef>,
    onClick: (Long) -> Unit,
) {
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp),
    ) {
        Column {
            artists.forEachIndexed { index, artist ->
                BasicComponent(
                    title = artist.name.ifBlank { stringResource(R.string.netease_search_artist) },
                    summary = artist.aliases.joinToString(" · "),
                    startAction = {
                        NetEaseCover(
                            url = artist.coverUrl,
                            modifier = Modifier.size(48.dp),
                            shape = RoundedCornerShape(50),
                            fallbackText = artist.name.take(1).ifBlank { "♪" },
                        )
                    },
                    onClick = if (artist.id > 0L) {
                        { onClick(artist.id) }
                    } else {
                        null
                    },
                )
                if (index != artists.lastIndex) {
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                }
            }
        }
    }
}

@Composable
private fun SearchLoadingCard() {
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InfiniteProgressIndicator(
                size = 20.dp,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.netease_search_loading),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}
