package com.melox.player.ui.screen.netease

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.melox.player.R
import com.melox.player.data.netease.ExploreBody
import com.melox.player.data.netease.ExploreTarget
import com.melox.player.data.netease.ExploreTile
import com.melox.player.data.netease.NetEaseDiscoverySlot
import com.melox.player.data.netease.NetEaseEntityKind
import com.melox.player.data.netease.NetEaseEntityRef
import com.melox.player.data.netease.netEaseExploreSlotOrder
import com.melox.player.data.netease.selectExploreFocus
import com.melox.player.data.netease.targetKey
import com.melox.player.ui.PlayerPage
import com.melox.player.ui.component.LazyColumn
import com.melox.player.ui.component.PageCard
import com.melox.player.ui.component.adjustPadding
import com.melox.player.ui.component.library.rememberPlaceholderArtworkBitmap
import com.melox.player.ui.component.overScrollVertical
import com.melox.player.ui.component.playlist.PlaylistGridItem
import com.melox.player.ui.component.rememberHorizontalEdgeScroll
import com.melox.player.ui.screen.home.HomeSectionTitle
import com.melox.player.ui.viewmodel.ExploreSlotPhase
import com.melox.player.ui.viewmodel.ExploreSlotState
import com.melox.player.ui.viewmodel.MeloxViewModel
import com.melox.player.ui.viewmodel.NetEaseExploreUiState
import com.melox.player.ui.viewmodel.NetEaseExploreViewModel
import com.melox.player.ui.viewmodel.NetEaseUiState
import com.melox.player.ui.viewmodel.NetEaseViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.RefreshState
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
internal fun NetEaseExploreScreen(
    state: NetEaseExploreUiState,
    netEaseState: NetEaseUiState,
    active: Boolean,
    outerPadding: PaddingValues,
    meloxViewModel: MeloxViewModel,
    netEaseViewModel: NetEaseViewModel,
    exploreViewModel: NetEaseExploreViewModel,
    title: String,
    listState: androidx.compose.foundation.lazy.LazyListState,
    scrollBehavior: ScrollBehavior,
    currentTrackId: Long?,
    useSmallTopAppBar: Boolean,
    onShelfGesture: (Boolean) -> Unit,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
    onOpenEntity: (NetEaseEntityKind, Long) -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val visible = active && resumed

    LaunchedEffect(visible, state.ownerKey, state.sessionEpoch) {
        if (visible) exploreViewModel.ensureLoaded()
    }

    val focus = (state.slots[NetEaseDiscoverySlot.FOCUS.key]?.body as? ExploreBody.Focus)?.items.orEmpty()
    val fresh = (state.slots[NetEaseDiscoverySlot.FRESH_SONGS.key]?.body as? ExploreBody.Songs)?.columns.orEmpty()
    val charts = (state.slots[NetEaseDiscoverySlot.CHARTS.key]?.body as? ExploreBody.Covers)?.items.orEmpty()
    val albums = (state.slots[NetEaseDiscoverySlot.NEW_ALBUMS.key]?.body as? ExploreBody.Covers)?.items.orEmpty()
    val homePlaylistIds = remember(
        netEaseState.recommendPlaylists,
        netEaseState.userPlaylists,
        netEaseState.homeRadarPlaylists,
    ) {
        (netEaseState.recommendPlaylists + netEaseState.userPlaylists + netEaseState.homeRadarPlaylists)
            .mapTo(mutableSetOf()) { it.id }
    }
    val rawCurated = (state.slots[NetEaseDiscoverySlot.CURATED.key]?.body as? ExploreBody.Covers)?.items.orEmpty()
    val curated = rawCurated.filterNot { tile ->
        val id = (tile.target as? ExploreTarget.Detail)?.ref?.id
        id != null && id in homePlaylistIds
    }

    val focusSelection = selectExploreFocus(focus, albums, curated)
    val focusItems = focusSelection.focus
    val focusKeys = focusItems.map { it.targetKey() }.toSet()
    val shownAlbums = focusSelection.albums
    val shownCurated = focusSelection.curated
    val openExploreTile: (ExploreTile) -> Unit = { tile ->
        when (val target = tile.target) {
            is ExploreTarget.Detail -> onOpenEntity(target.ref.kind, target.ref.id)
            is ExploreTarget.Song -> {
                val queue = fresh.flatMap { it.songs }
                val song = queue.firstOrNull { it.id == target.id }
                if (song != null) {
                    netEaseViewModel.playSong(song, queue, meloxViewModel)
                } else {
                    coroutineScope.launch {
                        exploreViewModel.songById(target.id)?.let { resolved ->
                            netEaseViewModel.playSong(resolved, listOf(resolved), meloxViewModel)
                        }
                    }
                }
            }
            is ExploreTarget.Daily -> onOpenEntity(NetEaseEntityKind.PLAYLIST, target.id)
            is ExploreTarget.Genre -> Unit
        }
    }

    val freshTitle = stringResource(R.string.explore_fresh_songs)
    val chartsTitle = stringResource(R.string.explore_charts)
    val hasAnyBody = focus.isNotEmpty() || fresh.isNotEmpty() || charts.isNotEmpty() ||
        albums.isNotEmpty() || curated.isNotEmpty()
    val focusSlot = state.slots[NetEaseDiscoverySlot.FOCUS.key]
    val albumsSlot = state.slots[NetEaseDiscoverySlot.NEW_ALBUMS.key]
    val curatedSlot = state.slots[NetEaseDiscoverySlot.CURATED.key]
    val pendingFocus = focusSlot?.phase == null || focusSlot.phase == ExploreSlotPhase.IDLE ||
        focusSlot.phase == ExploreSlotPhase.LOADING
    val pendingAlbums = albumsSlot?.phase == null || albumsSlot.phase == ExploreSlotPhase.IDLE ||
        albumsSlot.phase == ExploreSlotPhase.LOADING
    val pendingCurated = curatedSlot?.phase == null || curatedSlot.phase == ExploreSlotPhase.IDLE ||
        curatedSlot.phase == ExploreSlotPhase.LOADING
    // Match the home feed guard: lower shelves must not render before the focus slot settles,
    // otherwise a late focus item is prepended and LazyColumn keeps the old item anchored.
    val waitingForFocus = !state.refreshing && focus.isEmpty() && (
        pendingFocus || pendingAlbums || (focus.isEmpty() && albums.isEmpty() && pendingCurated)
        )
    val initialLoading = state.slots.values.all { it.phase == ExploreSlotPhase.IDLE || it.phase == ExploreSlotPhase.LOADING } &&
        !hasAnyBody
    val allSettled = state.slots.isNotEmpty() && state.slots.values.none {
        it.phase == ExploreSlotPhase.IDLE || it.phase == ExploreSlotPhase.LOADING
    }
    val allFailed = allSettled && state.slots.values.any { it.phase == ExploreSlotPhase.FAILED } && !hasAnyBody
    val allEmpty = allSettled && !hasAnyBody && !allFailed

    PlayerPage(
        title = title,
        outerPadding = outerPadding,
        scrollBehavior = scrollBehavior,
        useSmallTopAppBar = useSmallTopAppBar,
        actions = actions,
    ) { padding, behavior ->
        val listPadding = padding.adjustPadding(
            start = { 0.dp },
            end = { 0.dp },
            top = { it + 8.dp },
            bottom = { it + 24.dp },
        )
        val list: @Composable () -> Unit = {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().scrollEndHaptic()
                    .overScrollVertical(scrollBehavior = behavior),
                contentPadding = listPadding,
                overscrollEffect = null,
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                if (initialLoading || waitingForFocus) {
                    item("explore:loading") { ExploreLoading(180.dp) }
                } else if (allFailed) {
                    item("explore:failed") {
                        Box(Modifier.padding(horizontal = 12.dp)) {
                            ExploreMessageCard(
                                title = stringResource(R.string.home_recommendation_unavailable_title),
                                summary = stringResource(R.string.explore_retry_section),
                                onClick = exploreViewModel::refresh,
                            )
                        }
                    }
                } else if (allEmpty) {
                    item("explore:empty") {
                        Box(Modifier.padding(horizontal = 12.dp)) {
                            ExploreMessageCard(
                                title = stringResource(R.string.home_recommendation_unavailable_title),
                                summary = stringResource(R.string.explore_retry_section),
                                onClick = exploreViewModel::refresh,
                            )
                        }
                    }
                }
                if (focusItems.isNotEmpty()) {
                    item("explore:focus") {
                        ExploreFocus(
                            items = focusItems,
                            showCaption = focus.isEmpty(),
                            active = visible,
                            onGesture = onShelfGesture,
                            onOpen = openExploreTile,
                        )
                    }
                }
                if (!initialLoading && !waitingForFocus && !allFailed && !allEmpty) {
                    slotSection(
                        state = state,
                        slot = NetEaseDiscoverySlot.FRESH_SONGS,
                        title = freshTitle,
                        content = { body ->
                            val columns = (body as? ExploreBody.Songs)?.columns.orEmpty()
                            NetEaseSongShelf(
                                title = freshTitle,
                                columns = columns,
                                currentId = currentTrackId,
                                wide = useSmallTopAppBar,
                                onGesture = onShelfGesture,
                                contentVerticalPadding = 6.dp,
                                play = { song, queue -> netEaseViewModel.playSong(song, queue, meloxViewModel) },
                            )
                        },
                        onRetry = { exploreViewModel.retryBlock(NetEaseDiscoverySlot.FRESH_SONGS) },
                    )
                    slotSection(
                        state = state,
                        slot = NetEaseDiscoverySlot.CHARTS,
                        title = chartsTitle,
                        content = { body ->
                            ExploreTileShelf(
                                title = stringResource(R.string.explore_charts),
                                tiles = (body as? ExploreBody.Covers)?.items.orEmpty(),
                                wide = useSmallTopAppBar,
                                onGesture = onShelfGesture,
                                onOpen = openExploreTile,
                                showLabels = false,
                            )
                        },
                        onRetry = { exploreViewModel.retryBlock(NetEaseDiscoverySlot.CHARTS) },
                    )
                    val albumsBody = state.slots[NetEaseDiscoverySlot.NEW_ALBUMS.key]
                    if (shownAlbums.isNotEmpty() || albumsBody?.phase == ExploreSlotPhase.LOADING && albumsBody.body == null ||
                        albumsBody?.phase == ExploreSlotPhase.FAILED && albumsBody.body == null
                    ) {
                        item("explore:new-albums") {
                            ExploreSlotContent(
                                state = albumsBody,
                                title = stringResource(R.string.explore_new_albums),
                                onRetry = { exploreViewModel.retryBlock(NetEaseDiscoverySlot.NEW_ALBUMS) },
                            ) { body ->
                                val items = (body as? ExploreBody.Covers)?.items.orEmpty()
                                    .filterNot { it.targetKey() in focusKeys }
                                if (items.isNotEmpty()) {
                                    ExploreTileShelf(
                                        title = stringResource(R.string.explore_new_albums),
                                        tiles = items,
                                        wide = useSmallTopAppBar,
                                        onGesture = { },
                                        onOpen = openExploreTile,
                                    )
                                }
                            }
                        }
                    }
                    val curatedBody = state.slots[NetEaseDiscoverySlot.CURATED.key]
                    if (shownCurated.isNotEmpty() || curatedBody?.phase == ExploreSlotPhase.LOADING && curatedBody.body == null ||
                        curatedBody?.phase == ExploreSlotPhase.FAILED && curatedBody.body == null
                    ) {
                        item("explore:curated") {
                            ExploreSlotContent(
                                state = curatedBody,
                                title = stringResource(R.string.explore_curated),
                                onRetry = { exploreViewModel.retryBlock(NetEaseDiscoverySlot.CURATED) },
                            ) { body ->
                                val items = (body as? ExploreBody.Covers)?.items.orEmpty()
                                    .filterNot { tile ->
                                        val id = (tile.target as? ExploreTarget.Detail)?.ref?.id
                                        tile.targetKey() in focusKeys || (id != null && id in homePlaylistIds)
                                    }
                                if (items.isNotEmpty()) {
                                    ExploreTileShelf(
                                        title = stringResource(R.string.explore_curated),
                                        tiles = items,
                                        wide = useSmallTopAppBar,
                                        onGesture = { },
                                        onOpen = openExploreTile,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize().padding(padding.adjustPadding(top = { 0.dp }, bottom = { 0.dp }))) {
            val refresh = rememberPullToRefreshState()
            PullToRefresh(
                isRefreshing = state.refreshing && refresh.refreshState != RefreshState.Idle,
                onRefresh = exploreViewModel::refresh,
                modifier = Modifier.fillMaxSize(),
                pullToRefreshState = refresh,
                contentPadding = listPadding,
                topAppBarScrollBehavior = behavior,
                refreshTexts = listOf(
                    stringResource(R.string.music_pull_to_refresh),
                    stringResource(R.string.music_release_to_refresh),
                    stringResource(R.string.music_refreshing),
                    stringResource(R.string.music_refresh_complete),
                ),
                content = list,
            )
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.slotSection(
    state: NetEaseExploreUiState,
    slot: NetEaseDiscoverySlot,
    title: String,
    content: @Composable (ExploreBody) -> Unit,
    onRetry: () -> Unit,
) {
    val slotState = state.slots[slot.key]
    if (slotState == null || slotState.phase == ExploreSlotPhase.IDLE || slotState.phase == ExploreSlotPhase.EMPTY) return
    item("explore:${slot.key}") {
        ExploreSlotContent(slotState, title, onRetry, content)
    }
}

@Composable
private fun ExploreSlotContent(
    state: ExploreSlotState?,
    title: String,
    onRetry: () -> Unit,
    content: @Composable (ExploreBody) -> Unit,
) {
    when {
        state?.body != null -> {
            content(state.body)
            if (state.phase == ExploreSlotPhase.FAILED) {
                SectionRetry(title, onRetry)
            }
        }
        state?.phase == ExploreSlotPhase.FAILED -> SectionRetry(title, onRetry)
        state?.phase == ExploreSlotPhase.LOADING -> {
            HomeSectionTitle(title)
            ExploreLoading(96.dp)
        }
    }
}

@Composable
private fun SectionRetry(title: String, onRetry: () -> Unit) {
    Box(Modifier.padding(horizontal = 12.dp)) {
        PageCard(
            modifier = Modifier.fillMaxWidth(),
            insideMargin = PaddingValues(0.dp),
            onClick = onRetry,
        ) {
            BasicComponent(
                title = title,
                summary = stringResource(R.string.explore_retry_section),
            )
        }
    }
}

@Composable
private fun ExploreTileShelf(
    title: String,
    tiles: List<ExploreTile>,
    wide: Boolean,
    onGesture: (Boolean) -> Unit,
    onOpen: (ExploreTile) -> Unit,
    showLabels: Boolean = true,
) {
    if (tiles.isEmpty()) return
    NetEaseShelf(title, tiles, { it.key }, wide, onGesture) { tile ->
        val posterWidth = if (wide) 189.dp else 146.dp
        if (showLabels) {
            PlaylistGridItem(
                name = tile.title,
                trackCount = tile.count ?: 0,
                subtitle = tile.subtitle,
                titleLines = 2,
                onClick = { onOpen(tile) },
                modifier = Modifier.width(posterWidth),
            ) {
                NetEaseCover(tile.coverUrl, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(12.dp))
            }
        } else {
            PageCard(
                modifier = Modifier.width(posterWidth).aspectRatio(1f),
                cornerRadius = 20.dp,
                insideMargin = PaddingValues(0.dp),
                onClick = { onOpen(tile) },
            ) {
                NetEaseCover(
                    tile.coverUrl,
                    Modifier.fillMaxSize(),
                    RoundedCornerShape(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ExploreFocus(
    items: List<ExploreTile>,
    showCaption: Boolean,
    active: Boolean,
    onGesture: (Boolean) -> Unit,
    onOpen: (ExploreTile) -> Unit,
) {
    if (items.isEmpty()) return
    val listState = rememberLazyListState()
    val snap = rememberSnapFlingBehavior(remember(listState) { SnapLayoutInfoProvider(listState, SnapPosition.Start) })
    val edge = rememberHorizontalEdgeScroll(listState, snap, canHandoff = false)
    val gesture by rememberUpdatedState(onGesture)
    LaunchedEffect(active, items.size) {
        if (!active || items.size <= 1) return@LaunchedEffect
        while (isActive) {
            delay(5_000)
            if (!listState.isScrollInProgress) {
                val next = (listState.firstVisibleItemIndex + 1) % items.size
                listState.animateScrollToItem(next)
            }
        }
    }
    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cardWidth = if (maxWidth < 600.dp) (maxWidth - 32.dp).coerceAtLeast(200.dp) else 520.dp
            LazyRow(
                state = listState,
                flingBehavior = edge.flingBehavior,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                overscrollEffect = null,
                modifier = Modifier.fillMaxWidth().then(edge.modifier).pointerInput(listState) {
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
                items(items, key = { it.key }) { tile ->
                    Box(
                        modifier = Modifier
                            .width(cardWidth)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(onClickLabel = tile.title) { onOpen(tile) },
                    ) {
                        NetEaseCover(
                            tile.coverUrl,
                            Modifier.fillMaxSize(),
                            RoundedCornerShape(20.dp),
                        )
                        // NetEase discovery banners already carry their own artwork text.
                        // Only promoted album/playlist covers need a readable caption overlay.
                        if (showCaption) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(112.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color.Transparent,
                                                Color.Black.copy(alpha = 0.72f),
                                            ),
                                        ),
                                    ),
                            )
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = tile.title,
                                    style = MiuixTheme.textStyles.body1,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                tile.subtitle?.takeIf(String::isNotBlank)?.let { subtitle ->
                                    Text(
                                        text = subtitle,
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = Color.White.copy(alpha = 0.62f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (items.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.indices.forEach { index ->
                    val selected = index == listState.firstVisibleItemIndex.coerceIn(items.indices)
                    Box(
                        Modifier.size(5.dp).background(
                            MiuixTheme.colorScheme.onSurface.copy(
                                alpha = if (selected) 0.8f else 0.2f,
                            ),
                            CircleShape,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun ExploreLoading(height: androidx.compose.ui.unit.Dp) {
    Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
        InfiniteProgressIndicator(color = MiuixTheme.colorScheme.onSurface)
    }
}

@Composable
private fun ExploreMessageCard(title: String, summary: String, onClick: () -> Unit) {
    PageCard(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp), onClick = onClick) {
        BasicComponent(title = title, summary = summary)
    }
}
