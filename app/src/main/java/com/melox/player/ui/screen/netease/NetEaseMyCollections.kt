package com.melox.player.ui.screen.netease

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import com.melox.player.ui.component.LazyVerticalGrid
import com.melox.player.ui.component.adjustPadding
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.melox.player.R
import com.melox.player.data.netease.NetEasePlaylist
import com.melox.player.ui.PlayerPage
import com.melox.player.ui.component.Icon
import com.melox.player.ui.component.LazyColumn
import com.melox.player.ui.component.PageCard
import com.melox.player.ui.component.overScrollVertical
import com.melox.player.ui.component.navigationBackIcon
import com.melox.player.ui.viewmodel.NetEaseUiState
import com.melox.player.ui.viewmodel.NetEaseViewModel
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.TabRow
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class MyPlaylistFilter(val label: Int) {
    ALL(R.string.my_filter_all),
    CREATED(R.string.my_created),
    COLLECTED(R.string.my_collected),
}

@Composable
internal fun NetEaseMyPlaylistsScreen(
    state: NetEaseUiState,
    outerPadding: PaddingValues,
    netEaseViewModel: NetEaseViewModel,
    useSmallTopAppBar: Boolean = false,
    onBack: () -> Unit,
    onOpenPlaylist: (NetEasePlaylist) -> Unit,
) {
    val all = remember(state.userPlaylists, state.likedPlaylist, state.profile) {
        myOrdinaryPlaylists(state)
    }
    var filterOrdinal by rememberSaveable { mutableIntStateOf(MyPlaylistFilter.ALL.ordinal) }
    val filter = MyPlaylistFilter.entries.getOrElse(filterOrdinal) { MyPlaylistFilter.ALL }
    val visible = when (filter) {
        MyPlaylistFilter.ALL -> all
        MyPlaylistFilter.CREATED -> all.filter { it.ownership == MyPlaylistOwnership.CREATED }
        MyPlaylistFilter.COLLECTED -> all.filter { it.ownership == MyPlaylistOwnership.COLLECTED }
    }
    PlayerPage(
        title = stringResource(R.string.home_saved_playlists),
        outerPadding = outerPadding,
        scrollBehavior = MiuixScrollBehavior(),
        useSmallTopAppBar = useSmallTopAppBar,
        isRootPage = false,
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(navigationBackIcon(), stringResource(R.string.back))
            }
        },
    ) { padding, behavior ->
        androidx.compose.foundation.layout.Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding.adjustPadding(bottom = { 0.dp })),
        ) {
            TabRow(
                tabs = MyPlaylistFilter.entries.map { stringResource(it.label) },
                selectedTabIndex = filter.ordinal,
                onTabSelected = { filterOrdinal = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            )
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .overScrollVertical(scrollBehavior = behavior)
                    .nestedScroll(behavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 12.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp,
                ),
            ) {
            item(key = "my:playlists:count") {
                Text(
                    text = pluralStringResource(R.plurals.my_loaded_playlist_count, visible.size, visible.size),
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            if (visible.isEmpty()) {
                item(key = "my:playlists:empty") {
                    PageCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                        MyCollectionMessage(
                            text = when {
                                state.playlistsLoading -> stringResource(R.string.my_loading)
                                state.playlistsFailed -> stringResource(R.string.my_playlists_failed)
                                all.isEmpty() -> stringResource(R.string.my_playlists_empty)
                                filter == MyPlaylistFilter.CREATED ->
                                    stringResource(R.string.my_loaded_empty_created)
                                filter == MyPlaylistFilter.COLLECTED ->
                                    stringResource(R.string.my_loaded_empty_collected)
                                else -> stringResource(R.string.my_playlists_empty)
                            },
                            retry = state.playlistsFailed && !state.playlistsLoading,
                            onRetry = netEaseViewModel::refreshLibrary,
                        )
                    }
                }
            } else {
                listItems(
                    items = visible,
                    key = { "my:playlist:${filter.name}:${it.playlist.id}" },
                ) { item ->
                    PageCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        insideMargin = PaddingValues(0.dp),
                    ) {
                        MyPlaylistRow(item) { onOpenPlaylist(item.playlist) }
                    }
                }
                }
            }
        }
    }
}

@Composable
internal fun NetEaseMyAlbumsScreen(
    state: NetEaseUiState,
    outerPadding: PaddingValues,
    netEaseViewModel: NetEaseViewModel,
    useSmallTopAppBar: Boolean = false,
    onBack: () -> Unit,
    onOpenAlbum: (NetEasePlaylist) -> Unit,
) {
    val albums = remember(state.userAlbums) {
        state.userAlbums.filter { it.id > 0L }.distinctBy { it.id }
    }
    val fontScale = LocalDensity.current.fontScale
    PlayerPage(
        title = stringResource(R.string.my_saved_albums),
        outerPadding = outerPadding,
        scrollBehavior = MiuixScrollBehavior(),
        useSmallTopAppBar = useSmallTopAppBar,
        isRootPage = false,
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(navigationBackIcon(), stringResource(R.string.back))
            }
        },
    ) { padding, behavior ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding.adjustPadding(top = { 0.dp }, bottom = { 0.dp }))) {
            val columns = myAlbumColumnCount((maxWidth - 24.dp).coerceAtLeast(0.dp).value, fontScale)
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier
                    .fillMaxSize()
                    .overScrollVertical(scrollBehavior = behavior)
                    .nestedScroll(behavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = padding.calculateTopPadding() + 12.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp,
                ),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
            ) {
                item(
                    key = "my:albums:count",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    Text(
                        text = pluralStringResource(R.plurals.my_loaded_album_count, albums.size, albums.size),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                if (albums.isEmpty()) {
                    item(
                        key = "my:albums:empty",
                        span = { GridItemSpan(maxLineSpan) },
                    ) {
                        PageCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 0.dp),
                            insideMargin = PaddingValues(0.dp),
                        ) {
                            MyCollectionMessage(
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
                } else {
                    gridItems(
                        items = albums,
                        key = { "my:album:${it.id}" },
                    ) { album ->
                        val artist = album.artistName?.takeIf(String::isNotBlank)
                            ?: album.creatorName?.takeIf(String::isNotBlank)
                        MyAlbumTile(album, artist, Modifier.fillMaxWidth()) { onOpenAlbum(album) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MyCollectionMessage(
    text: String,
    retry: Boolean,
    onRetry: () -> Unit,
) {
    Text(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
    if (retry) {
        TextButton(
            text = stringResource(R.string.my_retry),
            onClick = onRetry,
            colors = ButtonDefaults.textButtonColorsPrimary(),
            textStyle = MiuixTheme.textStyles.body2,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}
