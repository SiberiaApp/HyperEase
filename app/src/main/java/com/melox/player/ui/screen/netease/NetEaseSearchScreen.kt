package com.melox.player.ui.screen.netease

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.melox.player.R
import com.melox.player.data.netease.LIVE_SEARCH_DEBOUNCE_MS
import com.melox.player.data.netease.NetEaseSearchType
import com.melox.player.data.netease.NetEaseSearchUiState
import com.melox.player.ui.PlayerPage
import com.melox.player.ui.component.Icon
import com.melox.player.ui.component.IconButton
import com.melox.player.ui.component.LazyColumn
import com.melox.player.ui.component.adjustPadding
import com.melox.player.ui.component.library.LibrarySearchBar
import com.melox.player.ui.component.library.LibrarySearchButton
import com.melox.player.ui.component.library.rememberSearchTopBarScrollBehavior
import com.melox.player.ui.component.navigationBackIcon
import com.melox.player.ui.component.overScrollVertical
import com.melox.player.ui.viewmodel.MeloxViewModel
import com.melox.player.ui.viewmodel.NetEaseViewModel
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NetEaseSearchScreen(
    state: NetEaseSearchUiState,
    currentTrackUri: String?,
    netEase: NetEaseViewModel,
    melox: MeloxViewModel,
    outerPadding: PaddingValues,
    focusRequest: Int,
    isTop: Boolean,
    onBack: () -> Unit,
    onSubmit: (String) -> Unit,
    onClearHistory: () -> Unit,
    onSelectType: (NetEaseSearchType) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onAlbum: (Long) -> Unit,
    onArtist: (Long) -> Unit,
    onPlaylist: (Long) -> Unit,
) {
    val queryState = rememberTextFieldState()
    var searchVisible by rememberSaveable { mutableStateOf(true) }
    var searchFocused by rememberSaveable { mutableStateOf(true) }
    var handledFocusRequest by remember { mutableIntStateOf(focusRequest) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchScrollBehavior = rememberSearchTopBarScrollBehavior(searchVisible)
    val toggleSearch = {
        searchVisible = !searchVisible
        searchFocused = searchVisible
    }
    LaunchedEffect(focusRequest, isTop) {
        if (focusRequest != handledFocusRequest) {
            handledFocusRequest = focusRequest
            if (isTop) {
                if (!searchVisible) {
                    searchVisible = true
                    searchFocused = true
                } else {
                    searchFocused = true
                    keyboardController?.show()
                }
            }
        }
    }
    val currentOnSubmit by rememberUpdatedState(onSubmit)
    val submit: (String) -> Unit = { raw ->
        val cleaned = raw.trim()
        if (cleaned.isNotEmpty()) {
            currentOnSubmit(cleaned)
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { queryState.text.toString().trim() }
            .distinctUntilChanged()
            .collectLatest { query ->
                if (query.isNotEmpty()) {
                    delay(LIVE_SEARCH_DEBOUNCE_MS)
                    submit(query)
                }
            }
    }

    PlayerPage(
        title = stringResource(R.string.netease_search_title),
        outerPadding = outerPadding,
        scrollBehavior = searchScrollBehavior,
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
                onClick = toggleSearch,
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
                    if (visible) {
                        searchVisible = true
                    } else {
                        searchFocused = false
                        onBack()
                    }
                },
            )
        },
    ) { padding, behavior ->
        val listState = rememberLazyListState()
        val contentPadding = padding.adjustPadding(
            start = { it + 12.dp },
            end = { it + 12.dp },
            top = { it + 8.dp },
            bottom = { it + 24.dp },
        )
        val listModifier = Modifier
            .fillMaxSize()
            .overScrollVertical(behavior)
            .nestedScroll(behavior.nestedScrollConnection)
        val query = queryState.text.toString().trim()
        if (query.isNotEmpty()) {
            NetEaseSearchResultsContent(
                state = state,
                listState = listState,
                contentPadding = contentPadding,
                modifier = listModifier,
                currentTrackUri = currentTrackUri,
                netEase = netEase,
                melox = melox,
                onSelectType = onSelectType,
                onLoadMore = onLoadMore,
                onRetry = onRetry,
                onAlbum = onAlbum,
                onArtist = onArtist,
                onPlaylist = onPlaylist,
                pendingQuery = query != state.submittedQuery.trim(),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = listModifier,
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("history-title") {
                    SmallTitle(
                        text = stringResource(R.string.netease_search_history),
                        modifier = Modifier.fillMaxWidth(),
                        insideMargin = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    )
                }
                if (state.history.isEmpty()) {
                    item("history-empty") {
                        EntityStatusCard(
                            title = stringResource(R.string.netease_search_history_empty),
                            enabled = false,
                        )
                    }
                } else {
                    item("history-chips") {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.history.forEach { keyword ->
                                TextButton(
                                    text = keyword,
                                    onClick = {
                                        queryState.setTextAndPlaceCursorAtEnd(keyword)
                                    },
                                    minWidth = 0.dp,
                                    minHeight = 36.dp,
                                    cornerRadius = 20.dp,
                                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    textStyle = MiuixTheme.textStyles.body2,
                                )
                            }
                        }
                    }
                    item("clear-history") {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            TextButton(
                                text = stringResource(R.string.netease_search_clear_history),
                                onClick = onClearHistory,
                                minWidth = 0.dp,
                                minHeight = 40.dp,
                                cornerRadius = 0.dp,
                                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                colors = ButtonDefaults.textButtonColors(
                                    color = Color.Transparent,
                                    disabledColor = Color.Transparent,
                                    textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    disabledTextColor = MiuixTheme.colorScheme.disabledOnSurface,
                                ),
                                textStyle = MiuixTheme.textStyles.footnote1,
                            )
                        }
                    }
                }
            }
        }
    }
}

