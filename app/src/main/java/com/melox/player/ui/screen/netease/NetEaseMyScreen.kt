package com.melox.player.ui.screen.netease

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.melox.player.R
import com.melox.player.data.netease.NetEasePlaylist
import com.melox.player.data.netease.NetEaseProfile
import com.melox.player.data.netease.NetEaseSong
import com.melox.player.ui.PlayerPage
import com.melox.player.ui.component.Icon
import com.melox.player.ui.component.LazyVerticalGrid
import com.melox.player.ui.component.PageCard
import com.melox.player.ui.component.PreferenceArrow
import com.melox.player.ui.component.adjustPadding
import com.melox.player.ui.component.overScrollVertical
import com.melox.player.ui.viewmodel.GuestHome
import com.melox.player.ui.viewmodel.MeloxViewModel
import com.melox.player.ui.viewmodel.NetEaseUiState
import com.melox.player.ui.viewmodel.NetEaseViewModel
import kotlin.math.floor
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.RefreshState
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class MyPlaylistOwnership { CREATED, COLLECTED, UNKNOWN }

internal data class MyPlaylistItem(
    val playlist: NetEasePlaylist,
    val ownership: MyPlaylistOwnership,
)

internal fun myExtraPreviewCount(size: Int): Int = (size - 3).coerceIn(0, 2)

internal fun myLikedSongs(songs: List<NetEaseSong>): List<NetEaseSong> =
    songs.filter { it.id > 0L }.distinctBy { it.id }

internal fun myOrdinaryPlaylists(state: NetEaseUiState): List<MyPlaylistItem> {
    val likedId = state.likedPlaylist?.id
    val userId = state.profile?.userId
    val seen = mutableSetOf<Long>()
    return buildList {
        for (playlist in state.userPlaylists) {
            if (playlist.id <= 0L || playlist.specialType == 5) continue
            if (playlist.id == likedId) continue
            if (!seen.add(playlist.id)) continue
            val ownership = when {
                userId == null || userId <= 0L -> MyPlaylistOwnership.UNKNOWN
                playlist.specialType != 0 -> MyPlaylistOwnership.UNKNOWN
                playlist.ownerId == userId -> MyPlaylistOwnership.CREATED
                playlist.ownerId > 0L -> MyPlaylistOwnership.COLLECTED
                else -> MyPlaylistOwnership.UNKNOWN
            }
            add(MyPlaylistItem(playlist, ownership))
        }
    }
}

internal fun myGuestPlaylists(guest: GuestHome): List<NetEasePlaylist> =
    guest.playlists
        .filter { it.id > 0L }
        .distinctBy { it.id }
        .let { list -> list.filter { !it.coverUrl.isNullOrBlank() } + list.filter { it.coverUrl.isNullOrBlank() } }

internal fun myAlbumColumnCount(availableWidthDp: Float, fontScale: Float = 1f): Int {
    val minimumUnit = if (fontScale >= 1.3f) 168f else 140f
    return floor((availableWidthDp + 12f) / (minimumUnit + 12f)).toInt().coerceIn(1, 4)
}

@Composable
internal fun NetEaseMyScreen(
    state: NetEaseUiState,
    outerPadding: PaddingValues,
    netEaseViewModel: NetEaseViewModel,
    meloxViewModel: MeloxViewModel,
    currentTrackId: Long?,
    title: String,
    listState: LazyGridState,
    scrollBehavior: ScrollBehavior,
    onShelfGesture: (Boolean) -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenPlaylists: () -> Unit,
    onOpenAlbums: () -> Unit,
    onOpenPlaylist: (NetEasePlaylist) -> Unit,
    onOpenAlbum: (NetEasePlaylist) -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    useSmallTopAppBar: Boolean = false,
) {
    val likedSongs = remember(state.likedSongs) { myLikedSongs(state.likedSongs) }
    val ordinaryPlaylists = remember(state.userPlaylists, state.likedPlaylist, state.profile) {
        myOrdinaryPlaylists(state)
    }
    val albums = remember(state.userAlbums) {
        state.userAlbums.filter { it.id > 0L }.distinctBy { it.id }
    }
    val guest = state.guestHome.takeUnless { state.loggedIn || state.restoring || state.restoreFailed }
    val refreshing = when {
        state.restoring || state.restoreFailed -> false
        state.loggedIn -> state.libraryRefreshing
        else -> state.guestHome.loading
    }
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
        val gridPadding = listPadding.adjustPadding(
            start = { 16.dp },
            end = { 16.dp },
        )
        val fullSpan: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan) = {
            GridItemSpan(maxLineSpan)
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding.adjustPadding(top = { 0.dp }, bottom = { 0.dp })),
        ) {
            val fontScale = LocalDensity.current.fontScale
            val columnWidth = (minOf(maxWidth.value, 760f) - 32f).coerceAtLeast(0f)
            val gridColumns = myAlbumColumnCount(columnWidth, fontScale)
            val list: @Composable () -> Unit = {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns),
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .overScrollVertical(scrollBehavior = behavior),
                    contentPadding = gridPadding,
                    overscrollEffect = null,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "my:identity", span = fullSpan) {
                        MyIdentityCard(
                            state = state,
                            onOpenLogin = onOpenLogin,
                            onOpenAccount = onOpenAccount,
                            onOpenSettings = onOpenSettings,
                            onRetryRestore = netEaseViewModel::retryRestore,
                        )
                    }
                    if (!state.restoring && !state.restoreFailed) {
                        if (state.loggedIn) {
                            item(key = "my:likes", span = fullSpan) {
                                MyLikedCard(
                                    state = state,
                                    songs = likedSongs,
                                    onOpenPlaylist = onOpenPlaylist,
                                    onRetry = netEaseViewModel::refreshLibrary,
                                )
                            }
                        }
                        item(key = "my:ranking", span = fullSpan) {
                            PageCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("my.ranking"),
                                insideMargin = PaddingValues(0.dp),
                            ) {
                                ArrowPreference(
                                    title = stringResource(R.string.listening_statistics_ranking_subtitle),
                                    onClick = onOpenStats,
                                )
                            }
                        }
                        if (state.loggedIn) {
                            val bothEmptyConfirmed = !state.playlistsLoading && !state.playlistsFailed &&
                                !state.albumsLoading && !state.albumsFailed &&
                                ordinaryPlaylists.isEmpty() && albums.isEmpty()
                            if (bothEmptyConfirmed) {
                                item(key = "my:collections:empty", span = fullSpan) {
                                    PageCard(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                                        BasicComponent(title = stringResource(R.string.my_collections_empty_combined))
                                    }
                                }
                            } else {
                                item(key = "my:playlists:heading", span = fullSpan) {
                                    MySectionHeader(title = stringResource(R.string.home_saved_playlists))
                                }
                                if (ordinaryPlaylists.isNotEmpty()) {
                                    item(key = "my:playlists", span = fullSpan) {
                                        NetEasePlaylistShelf(
                                            title = stringResource(R.string.home_saved_playlists),
                                            playlists = ordinaryPlaylists.map { it.playlist },
                                            wide = useSmallTopAppBar,
                                            onGesture = onShelfGesture,
                                            open = onOpenPlaylist,
                                            subtitle = { playlist ->
                                                playlist.creatorName?.takeIf(String::isNotBlank)
                                                    ?: playlist.artistName
                                            },
                                            showTitle = false,
                                            contentPadding = PaddingValues(horizontal = 0.dp),
                                        )
                                    }
                                    if (state.playlistsFailed) {
                                        item(key = "my:playlists:stale", span = fullSpan) {
                                            PageCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                                                MyStatusRow(stringResource(R.string.my_sync_stale))
                                            }
                                        }
                                    }
                                } else {
                                    item(key = "my:playlists:status", span = fullSpan) {
                                        MyStatusCard(
                                            text = when {
                                                state.playlistsLoading -> stringResource(R.string.my_loading)
                                                state.playlistsFailed -> stringResource(R.string.my_playlists_failed)
                                                else -> stringResource(R.string.my_playlists_empty)
                                            },
                                            retry = state.playlistsFailed && !state.playlistsLoading,
                                            onRetry = netEaseViewModel::refreshLibrary,
                                        )
                                    }
                                }
                                item(key = "my:albums:heading", span = fullSpan) {
                                    MySectionHeader(title = stringResource(R.string.home_my_albums))
                                }
                                if (albums.isNotEmpty()) {
                                    gridItems(
                                        items = albums,
                                        key = { "my:album:${it.id}" },
                                    ) { album ->
                                        val artist = album.artistName?.takeIf(String::isNotBlank)
                                            ?: album.creatorName?.takeIf(String::isNotBlank)
                                        MyAlbumTile(
                                            album = album,
                                            artist = artist,
                                            modifier = Modifier.fillMaxWidth(),
                                            onClick = { onOpenAlbum(album) },
                                        )
                                    }
                                    if (state.albumsFailed) {
                                        item(key = "my:albums:stale", span = fullSpan) {
                                            PageCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                                                MyStatusRow(stringResource(R.string.my_sync_stale))
                                            }
                                        }
                                    }
                                } else {
                                    item(key = "my:albums:status", span = fullSpan) {
                                        MyStatusCard(
                                            text = when {
                                                state.albumsLoading -> stringResource(R.string.my_loading)
                                                state.albumsFailed -> stringResource(R.string.my_albums_failed)
                                                else -> stringResource(R.string.my_albums_empty)
                                            },
                                            retry = state.albumsFailed && !state.albumsLoading,
                                            onRetry = netEaseViewModel::refreshLibrary,
                                        )
                                    }
                                }
                            }
                        } else if (guest != null) {
                            item(key = "my:curated:heading", span = fullSpan) {
                                MySectionHeader(title = stringResource(R.string.explore_curated))
                            }
                            item(key = "my:curated", span = fullSpan) {
                                MyCuratedSection(
                                    guest = guest,
                                    onOpenPlaylist = onOpenPlaylist,
                                    onRetry = netEaseViewModel::refresh,
                                )
                            }
                        }
                    }
                }
            }
            val refresh = rememberPullToRefreshState()
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                PullToRefresh(
                    isRefreshing = refreshing && refresh.refreshState != RefreshState.Idle,
                    onRefresh = {
                        if (state.loggedIn) netEaseViewModel.refreshLibrary()
                        else netEaseViewModel.refresh()
                    },
                    modifier = Modifier
                        .widthIn(max = 760.dp)
                        .fillMaxSize(),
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
}

@Composable
private fun MyIdentityCard(
    state: NetEaseUiState,
    onOpenLogin: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetryRestore: () -> Unit,
) {
    val profile = state.profile
    val title: String
    val summary: String?
    val onClick: (() -> Unit)?
    when {
        state.restoring -> {
            title = stringResource(R.string.my_account_checking)
            summary = null
            onClick = null
        }
        state.restoreFailed -> {
            title = stringResource(R.string.my_account_unverified)
            summary = stringResource(R.string.my_account_tap_retry)
            onClick = onRetryRestore
        }
        profile != null -> {
            title = profile.nickname.trim().ifBlank { stringResource(R.string.my_account_unknown_name) }
            summary = stringResource(R.string.my_account_service)
            onClick = onOpenAccount
        }
        else -> {
            title = stringResource(R.string.my_account_login)
            summary = stringResource(R.string.my_account_guest_summary)
            onClick = onOpenLogin
        }
    }
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp),
    ) {
        Column {
            BasicComponent(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 80.dp)
                    .testTag("my.identity"),
                title = title,
                summary = summary,
                startAction = {
                    MyAvatar(profile.takeIf { !state.restoring && !state.restoreFailed })
                },
                endActions = {
                    when {
                        state.restoring -> InfiniteProgressIndicator(
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            modifier = Modifier.size(20.dp),
                        )
                        onClick != null -> PreferenceArrow(
                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    }
                },
                onClick = onClick,
                insideMargin = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
            )
            HorizontalDivider(modifier = Modifier.padding(start = 80.dp, end = 16.dp))
            BasicComponent(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .testTag("my.settings"),
                title = stringResource(R.string.navigation_settings),
                endActions = {
                    PreferenceArrow(tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                },
                onClick = onOpenSettings,
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
internal fun MyAvatar(profile: NetEaseProfile?, size: Dp = 52.dp) {
    val url = profile?.avatarUrl
    var failed by remember(url) { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MiuixTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (!url.isNullOrBlank() && !failed) {
            AsyncImage(
                model = url,
                contentScale = ContentScale.Crop,
                contentDescription = null,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        } else {
            val person: ImageVector = remember { MiuixIcons.Symbol.Profile.toImageVector() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = person,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}

@Composable
private fun MyLikedCard(
    state: NetEaseUiState,
    songs: List<NetEaseSong>,
    onOpenPlaylist: (NetEasePlaylist) -> Unit,
    onRetry: () -> Unit,
) {
    val liked = state.likedPlaylist
    val playlistId = liked?.id?.takeIf { it > 0L }
    val summary = when {
        liked != null && liked.trackCount > 0 ->
            pluralStringResource(R.plurals.short_song_count, liked.trackCount, liked.trackCount)
        songs.isNotEmpty() -> pluralStringResource(R.plurals.my_loaded_song_count, songs.size, songs.size)
        else -> null
    }
    val coverUrl = liked?.coverUrl?.takeIf(String::isNotBlank)
        ?: songs.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 88.dp)
                    .clickable(
                        enabled = playlistId != null,
                        role = Role.Button,
                        onClick = { liked?.let(onOpenPlaylist) },
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("my.likes.open"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MyLikedArtwork(coverUrl = coverUrl)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.my_liked_title),
                        style = MiuixTheme.textStyles.title3,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    summary?.let { value ->
                        Text(
                            text = value,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
                if (playlistId != null) {
                    PreferenceArrow(tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                }
            }
            if (songs.isEmpty()) {
                when {
                    state.likedSongsLoading || (state.playlistsLoading && !state.likedResolved) ->
                        MyStatusRow(text = stringResource(R.string.my_liked_finding))
                    state.likedSongsFailed ->
                        MyRetryRow(text = stringResource(R.string.my_liked_songs_failed), onRetry = onRetry)
                    !state.likedResolved && !state.playlistsFailed ->
                        MyStatusRow(text = stringResource(R.string.my_liked_finding))
                    !state.likedResolved && state.playlistsFailed ->
                        MyRetryRow(text = stringResource(R.string.my_liked_not_found), onRetry = onRetry)
                    state.likedSongsLoaded || state.likedResolved ->
                        MyStatusRow(text = stringResource(R.string.my_liked_empty))
                }
            }
        }
    }
}

@Composable
private fun MyLikedArtwork(coverUrl: String?) {
    var failed by remember(coverUrl) { mutableStateOf(false) }
    val hasImage = !coverUrl.isNullOrBlank() && !failed
    Box(modifier = Modifier.size(64.dp)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(MiuixTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (hasImage) {
                AsyncImage(
                    model = coverUrl,
                    contentScale = ContentScale.Crop,
                    contentDescription = null,
                    onError = { failed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                val heart: ImageVector = remember { MiuixIcons.Symbol.Favorites.toImageVector() }
                Icon(
                    imageVector = heart,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        if (hasImage) {
            val heart: ImageVector = remember { MiuixIcons.Symbol.Favorites.toImageVector() }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(MiuixTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = heart,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

@Composable
private fun MyStatusCard(
    text: String,
    retry: Boolean,
    onRetry: () -> Unit,
) {
    PageCard(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
        if (retry) MyRetryRow(text = text, onRetry = onRetry)
        else MyStatusRow(text = text)
    }
}

@Composable
private fun MyStatusRow(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}

@Composable
private fun MyRetryRow(text: String, onRetry: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        TextButton(
            text = stringResource(R.string.my_retry),
            onClick = onRetry,
            colors = ButtonDefaults.textButtonColorsPrimary(),
            textStyle = MiuixTheme.textStyles.body2,
        )
    }
}

@Composable
private fun MySectionHeader(
    title: String,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, top = 2.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MiuixTheme.textStyles.title4,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
        )
        if (action != null) {
            TextButton(
                text = action,
                onClick = onAction,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                textStyle = MiuixTheme.textStyles.body2,
            )
        }
    }
}

@Composable
private fun MyPlaylistCard(
    state: NetEaseUiState,
    playlists: List<MyPlaylistItem>,
    onOpenPlaylist: (NetEasePlaylist) -> Unit,
    onRetry: () -> Unit,
    emptyText: String,
) {
    val preview = playlists.take(3)
    when {
        preview.isNotEmpty() -> PageCard(
            modifier = Modifier.fillMaxWidth(),
            insideMargin = PaddingValues(0.dp),
        ) {
            Column {
                preview.forEachIndexed { index, item ->
                    MyPlaylistRow(item, onClick = { onOpenPlaylist(item.playlist) })
                    if (index != preview.lastIndex) {
                        HorizontalDivider(modifier = Modifier.padding(start = 72.dp, end = 16.dp))
                    }
                }
                if (state.playlistsFailed) {
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                    MyStatusRow(stringResource(R.string.my_sync_stale))
                }
            }
        }
        state.playlistsLoading -> PageCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            MyStatusRow(stringResource(R.string.my_loading))
        }
        state.playlistsFailed -> PageCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            MyRetryRow(stringResource(R.string.my_playlists_failed), onRetry)
        }
        else -> PageCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            MyStatusRow(emptyText)
        }
    }
}

@Composable
internal fun MyPlaylistRow(item: MyPlaylistItem, onClick: () -> Unit) {
    val playlist = item.playlist
    val count = playlist.trackCount.takeIf { it > 0 }
    val summary = when {
        item.ownership == MyPlaylistOwnership.CREATED && count != null ->
            stringResource(R.string.my_created_song_count, count)
        item.ownership == MyPlaylistOwnership.COLLECTED && count != null ->
            stringResource(R.string.my_collected_song_count, count)
        count != null -> pluralStringResource(R.plurals.short_song_count, count, count)
        else -> null
    }
    BasicComponent(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp),
        title = playlist.name,
        summary = summary,
        startAction = {
            NetEaseCover(
                url = playlist.coverUrl,
                modifier = Modifier.size(44.dp),
                shape = RoundedCornerShape(8.dp),
            )
        },
        endActions = {
            PreferenceArrow(tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
        },
        onClick = onClick,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun MyAlbumSection(
    state: NetEaseUiState,
    albums: List<NetEasePlaylist>,
    onOpenAlbum: (NetEasePlaylist) -> Unit,
    onRetry: () -> Unit,
) {
    when {
        albums.isNotEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MyAlbumGrid(albums = albums, onOpenAlbum = onOpenAlbum)
            if (state.albumsFailed) {
                PageCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                    MyStatusRow(stringResource(R.string.my_sync_stale))
                }
            }
        }
        state.albumsLoading -> PageCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            MyStatusRow(stringResource(R.string.my_loading))
        }
        state.albumsFailed -> PageCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            MyRetryRow(stringResource(R.string.my_albums_failed), onRetry)
        }
        else -> PageCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            MyStatusRow(stringResource(R.string.my_albums_empty))
        }
    }
}

@Composable
private fun MyAlbumGrid(
    albums: List<NetEasePlaylist>,
    onOpenAlbum: (NetEasePlaylist) -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = myAlbumColumnCount(maxWidth.value, fontScale)
        val cellWidth: Dp = (maxWidth - 12.dp * (columns - 1)) / columns
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val visible = albums.take(columns)
            visible.forEach { album ->
                val artist = album.artistName?.takeIf(String::isNotBlank)
                    ?: album.creatorName?.takeIf(String::isNotBlank)
                MyAlbumTile(
                    album = album,
                    artist = artist,
                    modifier = Modifier.width(cellWidth),
                    onClick = { onOpenAlbum(album) },
                )
            }
        }
    }
}

@Composable
internal fun MyAlbumTile(
    album: NetEasePlaylist,
    artist: String?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick, role = Role.Button)
            .padding(bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        NetEaseCover(
            album.coverUrl,
            Modifier.fillMaxWidth().aspectRatio(1f),
            RoundedCornerShape(16.dp),
            fallbackText = "♫",
        )
        Text(
            text = album.name,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        val subtitle = artist?.takeIf(String::isNotBlank)
            ?: album.trackCount.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.short_song_count, it, it) }
        subtitle?.let {
            Text(
                text = it,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun MyCuratedSection(
    guest: GuestHome,
    onOpenPlaylist: (NetEasePlaylist) -> Unit,
    onRetry: () -> Unit,
) {
    val playlists = remember(guest.playlists) { myGuestPlaylists(guest) }
    when {
        playlists.isNotEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MyAlbumGrid(albums = playlists, onOpenAlbum = onOpenPlaylist)
            if (guest.playlistsFailed) {
                PageCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                    MyStatusRow(stringResource(R.string.my_sync_stale))
                }
            }
        }
        guest.loading -> PageCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            MyStatusRow(stringResource(R.string.my_loading))
        }
        guest.playlistsFailed || guest.playlistsLoaded -> PageCard(
            Modifier.fillMaxWidth(),
            insideMargin = PaddingValues(0.dp),
        ) {
            if (guest.playlistsFailed) {
                MyRetryRow(stringResource(R.string.my_curated_offline), onRetry)
            } else {
                MyStatusRow(stringResource(R.string.my_curated_empty))
            }
        }
        else -> PageCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            MyStatusRow(stringResource(R.string.my_loading))
        }
    }
}
