package com.melox.player.ui.screen.netease

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.melox.player.R
import com.melox.player.data.netease.NetEaseArtistRef
import com.melox.player.data.netease.NetEaseArtworkRegistry
import com.melox.player.data.netease.NetEaseEntityDetail
import com.melox.player.data.netease.NetEaseEntityKind
import com.melox.player.data.netease.NetEasePlaylist
import com.melox.player.data.netease.NetEaseSong
import com.melox.player.data.netease.asTrack
import com.melox.player.model.MusicTrack
import com.melox.player.model.QueueInsertion
import com.melox.player.ui.PlayerPage
import com.melox.player.ui.component.Icon
import com.melox.player.ui.component.IconButton
import com.melox.player.ui.component.LazyColumn
import com.melox.player.ui.component.LocalGlassSearchPage
import com.melox.player.ui.component.LocalGlassSearchQuery
import com.melox.player.ui.component.OverlayIconDropdownMenu
import com.melox.player.ui.component.OverlayDialog
import com.melox.player.ui.component.OverlayDialogActions
import com.melox.player.ui.component.showToast
import com.melox.player.ui.component.PageCard
import com.melox.player.ui.component.adjustPadding
import com.melox.player.ui.component.library.LibrarySearchBar
import com.melox.player.ui.component.library.LibrarySearchButton
import com.melox.player.ui.component.library.MusicTrackRow
import com.melox.player.ui.component.library.SearchTopBarScrollBehavior
import com.melox.player.ui.component.library.TrackActionsOverlay
import com.melox.player.ui.component.navigationBackIcon
import com.melox.player.ui.component.overScrollVertical
import com.melox.player.ui.component.topBarIconSize
import com.melox.player.ui.isMiuixWideLayout
import com.melox.player.ui.screen.playback.CloudTrackActions
import com.melox.player.ui.screen.playback.DownloadQualityDialog
import com.melox.player.ui.viewmodel.NetEaseViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.FavoritesFill
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun NetEaseEntityPage(
    detail: NetEaseEntityDetail,
    outerPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    isTop: Boolean,
    currentTrackUri: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onMoreAlbums: () -> Unit,
    onAlbum: (Long) -> Unit,
    onArtist: (Long) -> Unit,
    onPlay: (NetEaseSong, List<NetEaseSong>) -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onQueue: (List<MusicTrack>, QueueInsertion, () -> Unit) -> Unit,
    onToggleSubscription: () -> Unit,
    netEase: NetEaseViewModel,
) {
    val title = detail.title.ifBlank { detail.kind.defaultTitle() }
    val netEaseState by netEase.state.collectAsStateWithLifecycle()
    val currentUserId = netEaseState.profile?.userId
    val context = LocalContext.current
    val shareLabel = when (detail.kind) {
        NetEaseEntityKind.PLAYLIST -> "分享歌单链接"
        NetEaseEntityKind.ALBUM -> "分享专辑链接"
        NetEaseEntityKind.ARTIST -> "分享艺人链接"
    }
    val shareLink = when (detail.kind) {
        NetEaseEntityKind.PLAYLIST -> "https://music.163.com/playlist?id=${detail.id}"
        NetEaseEntityKind.ALBUM -> "https://music.163.com/album?id=${detail.id}"
        NetEaseEntityKind.ARTIST -> "https://music.163.com/artist?id=${detail.id}"
    }
    val shareEntity: () -> Unit = {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "${detail.title}\n$shareLink")
        }
        runCatching {
            context.startActivity(Intent.createChooser(send, shareLabel))
        }.onFailure {
            showToast(context, R.string.ncm_failed, Toast.LENGTH_SHORT)
        }
    }
    val searchDraft = remember(detail.kind, detail.id) { TextFieldState() }
    var searchVisible by rememberSaveable(detail.kind, detail.id) { mutableStateOf(false) }
    var searchFocused by rememberSaveable(detail.kind, detail.id) { mutableStateOf(false) }
    val toggleSearch = {
        searchVisible = !searchVisible
        searchFocused = searchVisible
    }
    val searchVisibleState = rememberUpdatedState(searchVisible)
    val activeScrollBehavior = remember(scrollBehavior) {
        SearchTopBarScrollBehavior(scrollBehavior) { searchVisibleState.value }
    }
    val searchLabel = if (detail.kind == NetEaseEntityKind.ARTIST) "搜索歌曲或专辑" else "搜索歌曲"
    var selectedSong by remember(detail.kind, detail.id) { mutableStateOf<NetEaseSong?>(null) }
    var showSubscriptionCancelConfirm by rememberSaveable(detail.kind, detail.id) { mutableStateOf(false) }
    var showBatchDownloadDialog by rememberSaveable(detail.kind, detail.id) { mutableStateOf(false) }
    val batchDownloadLabel = when (detail.kind) {
        NetEaseEntityKind.PLAYLIST -> "下载歌单内全部歌曲"
        NetEaseEntityKind.ALBUM -> "下载专辑内全部歌曲"
        NetEaseEntityKind.ARTIST -> null
    }
    val batchSampleSong = detail.songs.firstOrNull()
    val handleSubscription: () -> Unit = {
        if (detail.subscribed == true) {
            showSubscriptionCancelConfirm = true
        } else {
            onToggleSubscription()
        }
    }
    val detailListState = rememberLazyListState()
    val queueSongs = detail.allSongs.ifEmpty { detail.songs }
    val queueTracks = remember(queueSongs) { queueSongs.map(NetEaseSong::asTrack) }
    val selectedTrack = remember(selectedSong) { selectedSong?.asTrack() }
    val albumInfo = remember(detail) {
        if (detail.kind == NetEaseEntityKind.ALBUM) albumInfoRows(detail) else emptyList()
    }
    val latestAlbum = remember(detail.relatedAlbums) {
        detail.relatedAlbums.maxByOrNull { it.publishTime ?: 0L }
            ?: detail.relatedAlbums.firstOrNull()
    }
    val enqueueAll: (QueueInsertion) -> Unit = { insertion ->
        onQueue(queueTracks, insertion) {}
    }

    PlayerPage(
        title = title,
        outerPadding = outerPadding,
        scrollBehavior = activeScrollBehavior,
        useSmallTopAppBar = false,
        expandableTopBar = false,
        isRootPage = false,
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(navigationBackIcon(), "返回")
            }
        },
        actions = {
            LibrarySearchButton(
                visible = searchVisible,
                contentDescription = searchLabel,
                onClick = toggleSearch,
            )
            OverlayIconDropdownMenu(
                entries = listOf(
                    DropdownEntry(
                        items = buildList {
                            add(DropdownItem(text = shareLabel, onClick = shareEntity))
                            if (batchDownloadLabel != null && batchSampleSong != null) {
                                add(
                                    DropdownItem(
                                        text = batchDownloadLabel,
                                        onClick = { showBatchDownloadDialog = true },
                                    ),
                                )
                            }
                            add(DropdownItem(text = "刷新详情", onClick = onRetry))
                        },
                    ),
                ),
                collapseOnSelection = true,
            ) {
                Icon(
                    imageVector = MiuixIcons.Symbol.More.toImageVector(),
                    contentDescription = "更多操作",
                    modifier = Modifier.topBarIconSize(),
                )
            }
        },
        bottomContent = {
            LibrarySearchBar(
                visible = searchVisible,
                focused = searchFocused,
                queryState = searchDraft,
                label = searchLabel,
                onFocusedChange = { searchFocused = it },
                onVisibleChange = { visible ->
                    searchVisible = visible
                    if (!visible) searchFocused = false
                },
            )
        },
    ) { padding, behavior ->
        // PageScaffold provides this query inside its GlassSearchOverlay content pass.
        val searchQuery = LocalGlassSearchQuery.current
        val searchActive = searchQuery != null
        val normalizedQuery = searchQuery.orEmpty().trim()
        val searchTerms = remember(normalizedQuery) {
            normalizedQuery.split(Regex("\\s+")).filter(String::isNotEmpty)
        }
        val searchSource = if (detail.kind == NetEaseEntityKind.PLAYLIST && detail.allSongs.isNotEmpty()) {
            detail.allSongs
        } else {
            detail.songs
        }
        val searchInProgress = detail.kind == NetEaseEntityKind.PLAYLIST && detail.allSongsLoading
        val displaySongs = remember(searchSource, searchActive, searchTerms) {
            if (!searchActive) detail.songs
            else if (searchTerms.isEmpty()) emptyList()
            else searchSource.filter { song ->
                searchTerms.all { term ->
                    song.name.contains(term, ignoreCase = true) ||
                        song.artist.contains(term, ignoreCase = true) ||
                        song.album.contains(term, ignoreCase = true)
                }
            }
        }
        val displayAlbums = remember(detail.relatedAlbums, searchActive, normalizedQuery) {
            if (!searchActive) detail.relatedAlbums
            else if (normalizedQuery.isBlank()) emptyList()
            else detail.relatedAlbums.filter { album ->
                album.name.contains(normalizedQuery, ignoreCase = true)
            }
        }
        val contentListState = if (!searchActive) detailListState else rememberLazyListState()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wideLayout = isMiuixWideLayout(maxWidth, maxHeight)
            LazyColumn(
                state = contentListState,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (isTop) {
                            Modifier
                                .overScrollVertical(behavior)
                                .nestedScroll(behavior.nestedScrollConnection)
                        } else {
                            Modifier
                        },
                    ),
                contentPadding = padding.adjustPadding(
                    start = { it + 12.dp },
                    end = { it + 12.dp },
                    top = { it + 8.dp },
                    bottom = { it + 24.dp },
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    detail.loading && detail.songs.isEmpty() && detail.relatedAlbums.isEmpty() -> {
                        item("loading") { EntityLoadingCard() }
                    }
                    detail.failed && detail.songs.isEmpty() && detail.relatedAlbums.isEmpty() -> {
                        item("failed") {
                            EntityStatusCard(
                                title = "详情加载失败",
                                summary = "点击重试",
                                onClick = onRetry,
                            )
                        }
                    }
                    else -> {
                        if (detail.failed) {
                            item("partial-failed") {
                                EntityStatusCard(
                                    title = "刷新失败 · 点击重试",
                                    onClick = onRetry,
                                )
                            }
                        }
                        if (searchActive) {
                            if (normalizedQuery.isBlank()) {
                                item("search-hint") {
                                    EntityStatusCard(
                                        title = "输入关键词搜索歌曲或专辑",
                                        enabled = false,
                                    )
                                }
                            } else {
                                if (searchInProgress) {
                                    item("search-loading") {
                                        EntityStatusCard(
                                            title = "正在加载完整歌单…",
                                            enabled = false,
                                        )
                                    }
                                }
                                when (detail.kind) {
                                    NetEaseEntityKind.PLAYLIST, NetEaseEntityKind.ALBUM -> {
                                        item("search-songs") {
                                            SongsSection(
                                                title = "搜索结果",
                                                songs = displaySongs,
                                                detail = detail,
                                                currentTrackUri = currentTrackUri,
                                                onPlay = { song -> onPlay(song, displaySongs) },
                                                onSongMore = { selectedSong = it },
                                                onLoadMore = onLoadMore,
                                                showPagination = false,
                                                emptyText = if (searchInProgress) {
                                                    "正在加载完整歌单…"
                                                } else {
                                                    "没有找到匹配的歌曲"
                                                },
                                            )
                                        }
                                    }
                                    NetEaseEntityKind.ARTIST -> {
                                        item("artist-search-songs") {
                                            SongsSection(
                                                title = "歌曲",
                                                songs = displaySongs,
                                                detail = detail,
                                                currentTrackUri = currentTrackUri,
                                                onPlay = { song -> onPlay(song, displaySongs) },
                                                onSongMore = { selectedSong = it },
                                                onLoadMore = onLoadMore,
                                                showPagination = false,
                                                emptyText = "没有找到匹配的歌曲",
                                            )
                                        }
                                        item("artist-search-albums") {
                                            AlbumSection(
                                                title = "专辑",
                                                albums = displayAlbums,
                                                detail = detail,
                                                onAlbum = onAlbum,
                                                onMoreAlbums = onMoreAlbums,
                                                showPagination = false,
                                                emptyText = "没有找到匹配的专辑",
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            item("header") {
                                NetEaseDetailHeader(
                                    detail = detail,
                                    currentUserId = currentUserId,
                                    onPlayAll = onPlayAll,
                                    onShuffle = onShuffle,
                                    onToggleSubscription = handleSubscription,
                                    onQueueAll = enqueueAll,
                                )
                            }
                            when (detail.kind) {
                                NetEaseEntityKind.PLAYLIST, NetEaseEntityKind.ALBUM -> {
                                    if (!detail.description.isNullOrBlank() ||
                                        !detail.metadata["tags"].isNullOrBlank()
                                    ) {
                                        item("description") {
                                            CollectionInfoCard(detail)
                                        }
                                    }
                                    if (detail.kind == NetEaseEntityKind.ALBUM && detail.artists.isNotEmpty()) {
                                        item("artists") {
                                            Column {
                                                NetEaseSectionTitle("艺人")
                                                AlbumArtistsCard(detail.artists, onArtist)
                                            }
                                        }
                                    }
                                    if (albumInfo.isNotEmpty()) {
                                        item("album-info") { EntityInfoCard(albumInfo) }
                                    }
                                    item("songs") {
                                        SongsSection(
                                            title = if (detail.kind == NetEaseEntityKind.PLAYLIST) "歌曲" else "专辑曲目",
                                            songs = detail.songs,
                                            detail = detail,
                                            currentTrackUri = currentTrackUri,
                                            onPlay = { song -> onPlay(song, queueSongs) },
                                            onSongMore = { selectedSong = it },
                                            onLoadMore = onLoadMore,
                                            showPagination = true,
                                            emptyText = "暂无歌曲",
                                        )
                                    }
                                }
                                NetEaseEntityKind.ARTIST -> {
                                    if (!detail.description.isNullOrBlank()) {
                                        item("description") {
                                            EntityDescriptionCard(
                                                title = "简介",
                                                text = detail.description,
                                            )
                                        }
                                    }
                                    val hotSongs: @Composable () -> Unit = {
                                        SongsSection(
                                            title = "热门歌曲",
                                            songs = detail.songs,
                                            detail = detail,
                                            currentTrackUri = currentTrackUri,
                                            onPlay = { song -> onPlay(song, queueSongs) },
                                            onSongMore = { selectedSong = it },
                                            onLoadMore = onLoadMore,
                                            showPagination = true,
                                            emptyText = "暂无热门歌曲",
                                        )
                                    }
                                    if (latestAlbum != null) {
                                        item("latest-album") {
                                            LatestAlbumSection(latestAlbum, onAlbum)
                                        }
                                    }
                                    item("artist-albums") {
                                        AlbumSection(
                                            title = "专辑",
                                            albums = detail.relatedAlbums,
                                            detail = detail,
                                            onAlbum = onAlbum,
                                            onMoreAlbums = onMoreAlbums,
                                            showPagination = true,
                                            emptyText = "暂无专辑",
                                        )
                                    }
                                    item("hot-songs") { hotSongs() }
                                }
                            }
                        }
                    }
                }
            }
            val searchOverlayExpanded = LocalGlassSearchPage.current?.isExpanded == true
            if (isTop && !searchActive && !searchOverlayExpanded && !detail.loading) {
                when (detail.kind) {
                    NetEaseEntityKind.PLAYLIST, NetEaseEntityKind.ALBUM -> {
                        AutoLoadMoreEffect(
                            listState = contentListState,
                            itemKeys = setOf("songs"),
                            enabled = detail.nextOffset != null && !detail.loadingMore && !detail.moreFailed,
                            loadKey = detail.nextOffset,
                            onLoad = onLoadMore,
                        )
                    }
                    NetEaseEntityKind.ARTIST -> {
                        AutoLoadMoreEffect(
                            listState = contentListState,
                            itemKeys = setOf("hot-songs"),
                            enabled = detail.nextOffset != null && !detail.loadingMore && !detail.moreFailed,
                            loadKey = detail.nextOffset,
                            onLoad = onLoadMore,
                        )
                        AutoLoadMoreEffect(
                            listState = contentListState,
                            itemKeys = setOf("artist-albums"),
                            enabled = detail.relatedAlbumsNextOffset != null &&
                                !detail.albumsLoadingMore && !detail.albumsMoreFailed,
                            loadKey = detail.relatedAlbumsNextOffset,
                            onLoad = onMoreAlbums,
                        )
                    }
                }
            }
        }
    }

    TrackActionsOverlay(
        track = selectedTrack,
        onDismiss = { selectedSong = null },
        onAddToQueue = onQueue,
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

    if (batchDownloadLabel != null && batchSampleSong != null) {
        DownloadQualityDialog(
            show = showBatchDownloadDialog,
            model = netEase,
            songId = batchSampleSong.id,
            showSizes = false,
            onDismiss = { showBatchDownloadDialog = false },
            onConfirm = { quality ->
                showBatchDownloadDialog = false
                netEase.downloadEntitySongsToLocal(
                    kind = detail.kind,
                    entityId = detail.id,
                    title = detail.title,
                    quality = quality,
                )
            },
        )
    }

    val cancelSubscriptionAction = when (detail.kind) {
        NetEaseEntityKind.ARTIST -> "取消关注"
        else -> "取消收藏"
    }
    val cancelSubscriptionTitle = when (detail.kind) {
        NetEaseEntityKind.ARTIST -> "取消关注 ${detail.title}？"
        NetEaseEntityKind.ALBUM -> "取消收藏专辑 ${detail.title}？"
        NetEaseEntityKind.PLAYLIST -> "取消收藏歌单 ${detail.title}？"
    }
    val cancelSubscriptionSummary = when (detail.kind) {
        NetEaseEntityKind.ARTIST -> "取消关注后，将不再在关注列表中找到这位艺人。"
        NetEaseEntityKind.ALBUM -> "取消收藏后，将不再在收藏专辑列表中找到该专辑。"
        NetEaseEntityKind.PLAYLIST -> "取消收藏后，将不再在歌单列表中找到该歌单。"
    }
    OverlayDialog(
        show = showSubscriptionCancelConfirm,
        title = cancelSubscriptionTitle,
        summary = cancelSubscriptionSummary,
        onDismissRequest = { showSubscriptionCancelConfirm = false },
    ) {
        OverlayDialogActions(
            dismissText = "取消",
            confirmText = cancelSubscriptionAction,
            onDismiss = { showSubscriptionCancelConfirm = false },
            onConfirm = {
                showSubscriptionCancelConfirm = false
                if (detail.subscribed == true) {
                    onToggleSubscription()
                }
            },
        )
    }
}

@Composable
private fun NetEaseDetailHeader(
    detail: NetEaseEntityDetail,
    currentUserId: Long?,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onToggleSubscription: () -> Unit,
    onQueueAll: (QueueInsertion) -> Unit,
) {
    val canPlay = detail.songs.isNotEmpty()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wideHeader = maxWidth >= 520.dp
        PageCard(
            modifier = Modifier.fillMaxWidth(),
            insideMargin = PaddingValues(16.dp),
        ) {
            if (wideHeader) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NetEaseCover(
                        url = detail.coverUrl,
                        modifier = Modifier.size(128.dp),
                        shape = RoundedCornerShape(16.dp),
                        fallbackText = detail.title.take(1).ifBlank { "♪" },
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        HeroInfo(detail, centered = false)
                        Spacer(Modifier.height(4.dp))
                        HeroActions(
                            detail = detail,
                            currentUserId = currentUserId,
                            canPlay = canPlay,
                            onPlayAll = onPlayAll,
                            onShuffle = onShuffle,
                            onToggleSubscription = onToggleSubscription,
                            onQueueAll = onQueueAll,
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    NetEaseCover(
                        url = detail.coverUrl,
                        modifier = Modifier.size(128.dp),
                        shape = RoundedCornerShape(16.dp),
                        fallbackText = detail.title.take(1).ifBlank { "♪" },
                    )
                    Spacer(Modifier.height(12.dp))
                    HeroInfo(detail, centered = true)
                    Spacer(Modifier.height(14.dp))
                    HeroActions(
                        detail = detail,
                        currentUserId = currentUserId,
                        canPlay = canPlay,
                        onPlayAll = onPlayAll,
                        onShuffle = onShuffle,
                        onToggleSubscription = onToggleSubscription,
                        onQueueAll = onQueueAll,
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroInfo(
    detail: NetEaseEntityDetail,
    centered: Boolean,
) {
    val horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    val textAlign = if (centered) TextAlign.Center else TextAlign.Start
    Column(
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = detail.title.ifBlank { detail.kind.defaultTitle() },
            style = MiuixTheme.textStyles.title2,
            fontWeight = FontWeight.SemiBold,
            textAlign = textAlign,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        val subtitle = detail.subtitle.ifBlank { detail.kind.defaultSubtitle() }
        Text(
            text = subtitle,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = textAlign,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val summary = remember(detail) { entitySummaryLine(detail) }
        if (summary.isNotBlank()) {
            Text(
                text = summary,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = textAlign,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HeroActions(
    detail: NetEaseEntityDetail,
    currentUserId: Long?,
    canPlay: Boolean,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onToggleSubscription: () -> Unit,
    onQueueAll: (QueueInsertion) -> Unit,
) {
    val subscribed = detail.subscribed == true
    val subscriptionLabel = when (detail.kind) {
        NetEaseEntityKind.ARTIST -> if (subscribed) "已关注，点击取消关注" else "关注"
        else -> if (subscribed) "已收藏，点击取消收藏" else "收藏"
    }
    val creatorId = detail.metadata["creatorId"]?.toLongOrNull()
    val isOwnPlaylist = detail.kind == NetEaseEntityKind.PLAYLIST &&
        currentUserId != null && creatorId == currentUserId
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = onPlayAll,
            enabled = canPlay,
            modifier = Modifier.weight(1f),
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_player_play),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (detail.kind == NetEaseEntityKind.ARTIST) "播放热门歌曲" else "播放全部",
                style = MiuixTheme.textStyles.button,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (detail.kind != NetEaseEntityKind.ARTIST) {
            IconButton(
                onClick = onShuffle,
                enabled = canPlay,
                minHeight = 44.dp,
                minWidth = 44.dp,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_player_shuffle),
                    contentDescription = "随机播放",
                )
            }
        }
        if (!isOwnPlaylist) {
            IconButton(
                onClick = onToggleSubscription,
                enabled = !detail.subscribing,
                minHeight = 44.dp,
                minWidth = 44.dp,
            ) {
                Icon(
                    imageVector = if (subscribed) {
                        MiuixIcons.Symbol.FavoritesFill.toImageVector()
                    } else {
                        MiuixIcons.Symbol.Favorites.toImageVector()
                    },
                    contentDescription = subscriptionLabel,
                    tint = if (subscribed) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantActions
                    },
                )
            }
        }
        OverlayIconDropdownMenu(
            entries = listOf(
                DropdownEntry(
                    items = listOf(
                        DropdownItem(
                            text = "下一首播放",
                            enabled = canPlay,
                            onClick = { onQueueAll(QueueInsertion.AFTER_CURRENT) },
                        ),
                        DropdownItem(
                            text = "添加到播放队列",
                            enabled = canPlay,
                            onClick = { onQueueAll(QueueInsertion.END) },
                        ),
                    ),
                ),
            ),
            collapseOnSelection = true,
        ) {
            Icon(
                imageVector = MiuixIcons.Symbol.More.toImageVector(),
                contentDescription = "更多操作",
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        }
    }
}

@Composable
private fun EntityDescriptionCard(title: String, text: String) {
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    val canExpand = text.length > 120
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(16.dp),
        onClick = if (canExpand) {
            { expanded = !expanded }
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier.animateContentSize(
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 520f),
            ),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.title4,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = text,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = if (expanded) Int.MAX_VALUE else 5,
                overflow = TextOverflow.Ellipsis,
            )
            if (canExpand) {
                Crossfade(targetState = expanded, label = "descriptionExpandLabel") { isExpanded ->
                    Text(
                        text = if (isExpanded) "收起" else "展开全文",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun CollectionInfoCard(detail: NetEaseEntityDetail) {
    val description = detail.description.orEmpty()
    val tags = detail.metadata["tags"].orEmpty()
    var expanded by rememberSaveable(detail.kind, detail.id) { mutableStateOf(false) }
    val canExpand = description.length > 120
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(16.dp),
        onClick = if (canExpand) {
            { expanded = !expanded }
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier.animateContentSize(
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 520f),
            ),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (description.isNotBlank()) {
                Text(
                    text = "简介",
                    style = MiuixTheme.textStyles.title4,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = description,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = if (expanded) Int.MAX_VALUE else 5,
                    overflow = TextOverflow.Ellipsis,
                )
                if (canExpand) {
                    Crossfade(targetState = expanded, label = "collectionExpandLabel") { isExpanded ->
                        Text(
                            text = if (isExpanded) "收起" else "展开全文",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.primary,
                        )
                    }
                }
            }
            if (tags.isNotBlank()) {
                Text(
                    text = "标签",
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Text(
                    text = tags,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

private fun albumInfoRows(detail: NetEaseEntityDetail): List<Pair<String, String>> = buildList {
    detail.metadata["company"]?.takeIf(String::isNotBlank)?.let { add("发行公司" to it) }
    detail.publishTime?.let { add("发行时间" to formatDate(it)) }
    detail.trackCount?.let { add("歌曲数量" to "$it 首") }
    detail.mvCount?.takeIf { it > 0 }?.let { add("MV 数量" to "$it 个") }
    detail.metadata["type"]?.takeIf(String::isNotBlank)?.let { add("专辑类型" to it) }
    detail.metadata["language"]?.takeIf(String::isNotBlank)?.let { add("语言" to it) }
}

@Composable
private fun EntityInfoCard(rows: List<Pair<String, String>>) {
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp),
    ) {
        Column {
            rows.forEachIndexed { index, (label, value) ->
                BasicComponent(
                    title = label,
                    summary = value,
                )
                if (index != rows.lastIndex) {
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                }
            }
        }
    }
}

@Composable
private fun AlbumArtistsCard(
    artists: List<NetEaseArtistRef>,
    onArtist: (Long) -> Unit,
) {
    val uniqueArtists = remember(artists) { artists.distinctBy { it.id } }
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp),
    ) {
        Column {
            uniqueArtists.forEachIndexed { index, artist ->
                BasicComponent(
                    title = artist.name.ifBlank { "未知艺人" },
                    summary = artist.aliases.joinToString(" · "),
                    startAction = {
                        NetEaseCover(
                            url = artist.coverUrl,
                            modifier = Modifier.size(44.dp),
                            shape = RoundedCornerShape(50),
                            fallbackText = artist.name.take(1).ifBlank { "♪" },
                        )
                    },
                    onClick = if (artist.id > 0L) {
                        { onArtist(artist.id) }
                    } else {
                        null
                    },
                )
                if (index != uniqueArtists.lastIndex) {
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                }
            }
        }
    }
}

@Composable
private fun SongsSection(
    title: String,
    songs: List<NetEaseSong>,
    detail: NetEaseEntityDetail,
    currentTrackUri: String?,
    onPlay: (NetEaseSong) -> Unit,
    onSongMore: (NetEaseSong) -> Unit,
    onLoadMore: () -> Unit,
    showPagination: Boolean,
    emptyText: String,
) {
    val tracks = remember(songs) { songs.map(NetEaseSong::asTrack) }
    Column(Modifier.fillMaxWidth()) {
        NetEaseSectionTitle(title)
        if (songs.isNotEmpty()) {
            PageCard(
                modifier = Modifier.fillMaxWidth(),
                insideMargin = PaddingValues(0.dp),
            ) {
                Column {
                    songs.forEachIndexed { index, song ->
                        val track = tracks[index]
                        MusicTrackRow(
                            track = track,
                            isCurrent = currentTrackUri == track.contentUri,
                            onClick = { onPlay(song) },
                            onMoreClick = { onSongMore(song) },
                            artworkContent = {
                                NetEaseCover(
                                    url = NetEaseArtworkRegistry.coverUrlFor(track.contentUri)
                                        ?: song.coverUrl,
                                    modifier = Modifier.size(48.dp),
                                    shape = RoundedCornerShape(6.dp),
                                )
                            },
                        )
                        if (index != songs.lastIndex) {
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        }
                    }
                }
            }
        } else if (!detail.loading) {
            EntityStatusCard(title = emptyText, enabled = false)
        }
        if (showPagination) {
            when {
                detail.loadingMore -> EntityLoadMoreIndicator("正在加载更多歌曲…")
                detail.moreFailed -> EntityLoadMoreRetry("加载失败，点击重试", onLoadMore)
                songs.isNotEmpty() && detail.nextOffset == null -> EntityEndHint("没有更多歌曲")
            }
        }
    }
}

@Composable
private fun LatestAlbumSection(
    album: NetEasePlaylist,
    onAlbum: (Long) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        NetEaseSectionTitle("最新专辑")
        PageCard(
            modifier = Modifier.fillMaxWidth(),
            insideMargin = PaddingValues(0.dp),
            onClick = if (album.id > 0L) {
                { onAlbum(album.id) }
            } else {
                null
            },
        ) {
            BasicComponent(
                title = album.name,
                summary = albumMetaLine(album),
                startAction = {
                    NetEaseCover(
                        url = album.coverUrl,
                        modifier = Modifier.size(64.dp),
                        shape = RoundedCornerShape(10.dp),
                    )
                },
            )
        }
    }
}

@Composable
private fun AlbumSection(
    title: String,
    albums: List<NetEasePlaylist>,
    detail: NetEaseEntityDetail,
    onAlbum: (Long) -> Unit,
    onMoreAlbums: () -> Unit,
    showPagination: Boolean,
    emptyText: String,
) {
    val uniqueAlbums = remember(albums) { albums.distinctBy { it.id } }
    Column(Modifier.fillMaxWidth()) {
        NetEaseSectionTitle(title)
        if (uniqueAlbums.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(uniqueAlbums, key = { it.id }) { album ->
                    EntityAlbumCard(album) {
                        if (album.id > 0L) onAlbum(album.id)
                    }
                }
            }
        } else if (!detail.loading && !detail.albumsLoadingMore) {
            EntityStatusCard(title = emptyText, enabled = false)
        }
        if (showPagination) {
            when {
                detail.albumsLoadingMore -> EntityLoadMoreIndicator("正在加载更多专辑…")
                detail.albumsMoreFailed -> EntityLoadMoreRetry("加载失败，点击重试", onMoreAlbums)
            }
        }
    }
}

@Composable
private fun EntityAlbumCard(
    album: NetEasePlaylist,
    onClick: () -> Unit,
) {
    PageCard(
        modifier = Modifier.width(152.dp),
        insideMargin = PaddingValues(8.dp),
        onClick = onClick,
    ) {
        NetEaseCover(
            url = album.coverUrl,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            shape = RoundedCornerShape(12.dp),
        )
        Text(
            text = album.name,
            modifier = Modifier.padding(start = 6.dp, top = 10.dp),
            style = MiuixTheme.textStyles.body2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = albumMetaLine(album),
            modifier = Modifier.padding(start = 6.dp, top = 3.dp, bottom = 5.dp),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EntityLoadingCard() {
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InfiniteProgressIndicator(color = MiuixTheme.colorScheme.onSurface)
            Text(
                text = "正在加载网易云详情…",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
internal fun EntityStatusCard(
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp),
    ) {
        BasicComponent(
            title = title,
            summary = summary,
            enabled = enabled,
            onClick = onClick,
        )
    }
}

@Composable
internal fun EntityEndHint(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
internal fun EntityLoadMoreIndicator(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InfiniteProgressIndicator(
            size = 16.dp,
            strokeWidth = 1.5.dp,
            orbitingDotSize = 1.5.dp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
internal fun EntityLoadMoreRetry(text: String, onRetry: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextButton(
            text = text,
            onClick = onRetry,
            colors = ButtonDefaults.textButtonColorsPrimary(),
            textStyle = MiuixTheme.textStyles.footnote1,
        )
    }
}

@Composable
internal fun NetEaseSectionTitle(title: String) {
    SmallTitle(
        text = title,
        insideMargin = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
    )
}

@Composable
internal fun AutoLoadMoreEffect(
    listState: LazyListState,
    itemKeys: Set<String>,
    enabled: Boolean,
    loadKey: Any?,
    onLoad: () -> Unit,
) {
    val threshold = with(LocalDensity.current) { 200.dp.toPx() }
    val currentOnLoad by rememberUpdatedState(onLoad)
    LaunchedEffect(listState, itemKeys, enabled, loadKey, threshold) {
        if (!enabled) return@LaunchedEffect
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val viewportEnd = layoutInfo.viewportEndOffset + threshold.toInt()
            layoutInfo.visibleItemsInfo.any { item ->
                item.key in itemKeys && item.offset + item.size <= viewportEnd
            }
        }
            .distinctUntilChanged()
            .collectLatest { nearEnd ->
                if (nearEnd) currentOnLoad()
            }
    }
}

private fun NetEaseEntityKind.defaultTitle(): String = when (this) {
    NetEaseEntityKind.PLAYLIST -> "歌单"
    NetEaseEntityKind.ALBUM -> "专辑"
    NetEaseEntityKind.ARTIST -> "歌手"
}

private fun NetEaseEntityKind.defaultSubtitle(): String = when (this) {
    NetEaseEntityKind.PLAYLIST -> "网易云歌单"
    NetEaseEntityKind.ALBUM -> "网易云专辑"
    NetEaseEntityKind.ARTIST -> "网易云歌手"
}

private fun entitySummaryLine(detail: NetEaseEntityDetail): String {
    val parts = mutableListOf<String>()
    when (detail.kind) {
        NetEaseEntityKind.PLAYLIST -> {
            (detail.trackCount ?: detail.songs.size.takeIf { it > 0 })?.let { parts += "$it 首歌曲" }
            detail.playCount?.let { parts += "${formatCompactCount(it)} 播放" }
            detail.subscribedCount?.let { parts += "${formatCompactCount(it)} 收藏" }
        }
        NetEaseEntityKind.ALBUM -> {
            (detail.trackCount ?: detail.songs.size.takeIf { it > 0 })?.let { parts += "$it 首歌曲" }
            detail.publishTime?.let { parts += formatDate(it) }
            detail.metadata["company"]?.takeIf(String::isNotBlank)?.let { parts += it }
        }
        NetEaseEntityKind.ARTIST -> {
            (detail.trackCount ?: detail.songs.size.takeIf { it > 0 })?.let { parts += "$it 首歌曲" }
            detail.albumCount?.takeIf { it > 0 }?.let { parts += "$it 张专辑" }
            detail.mvCount?.takeIf { it > 0 }?.let { parts += "$it 个 MV" }
        }
    }
    return parts.joinToString(" · ")
}

private fun albumMetaLine(album: NetEasePlaylist): String {
    val parts = mutableListOf<String>()
    album.publishTime?.let { parts += formatDate(it).take(4) }
    if (album.trackCount > 0) parts += "${album.trackCount} 首歌曲"
    return parts.joinToString(" · ")
}

private fun formatCompactCount(value: Long): String = when {
    value >= 100_000_000L -> String.format(Locale.CHINA, "%.1f亿", value / 100_000_000.0)
    value >= 10_000L -> String.format(Locale.CHINA, "%.1f万", value / 10_000.0)
    else -> value.toString()
}

private fun formatDate(value: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(value))

