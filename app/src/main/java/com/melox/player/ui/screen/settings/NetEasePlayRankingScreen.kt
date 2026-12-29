package com.melox.player.ui.screen.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.melox.player.MeloxApplication
import com.melox.player.R
import com.melox.player.data.netease.NetEasePlayRankEntry
import com.melox.player.data.netease.NetEasePlayRankPeriod
import com.melox.player.data.netease.NetEaseSong
import com.melox.player.ui.component.Icon
import com.melox.player.ui.component.IconButton
import com.melox.player.ui.component.PageCard
import com.melox.player.ui.component.PageScaffold
import com.melox.player.ui.component.TopAppBar
import com.melox.player.ui.component.TopBarBackdrop
import com.melox.player.ui.component.adjustPadding
import com.melox.player.ui.component.library.MusicTrackRow
import com.melox.player.ui.component.miuixBarColor
import com.melox.player.ui.component.navigationBackIcon
import com.melox.player.ui.component.overScrollVertical
import com.melox.player.ui.component.rememberBlurBackdrop
import com.melox.player.ui.component.topBarIconSize
import com.melox.player.ui.glass.GlassTopAppBarDefaults
import com.melox.player.ui.screen.netease.NetEaseCover
import com.melox.player.ui.screen.netease.toDisplayTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.text.NumberFormat

@Composable
internal fun NetEasePlayRankingScreen(
    userId: Long?,
    sessionEpoch: Long,
    currentTrackId: Long?,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onPlay: (NetEaseSong, List<NetEaseSong>) -> Unit,
) {
    val context = LocalContext.current
    val repository = remember(context) {
        (context.applicationContext as MeloxApplication).netEase
    }
    val locale = LocalConfiguration.current.locales[0]
    val numbers = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val contentUnderTopBar by remember(listState, scrollBehavior) {
        derivedStateOf {
            listState.canScrollBackward || scrollBehavior.state.overscrollOffset < -1f
        }
    }
    var captureCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val backdrop = rememberBlurBackdrop(captureCoordinates = { captureCoordinates })

    var period by rememberSaveable { mutableStateOf(NetEasePlayRankPeriod.WEEK) }
    var entries by remember { mutableStateOf(emptyList<NetEasePlayRankEntry>()) }
    var totalSongs by remember { mutableStateOf<Long?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var loadedOwner by remember { mutableStateOf<Pair<Long, Long>?>(null) }

    LaunchedEffect(userId, sessionEpoch, period, refreshNonce) {
        val owner = userId?.let { it to sessionEpoch }
        if (owner != loadedOwner) {
            entries = emptyList()
            totalSongs = null
            loadedOwner = owner
        }
        if (userId == null) {
            entries = emptyList()
            totalSongs = null
            loading = false
            failed = false
            return@LaunchedEffect
        }
        loading = true
        failed = false
        val summaryResult = async { loadRanking { repository.listeningAccountSummary(userId) } }
        val rankingResult = loadRanking { repository.playRanking(userId, period) }
        summaryResult.await().onSuccess { totalSongs = it.listenSongs }
        rankingResult.onSuccess { entries = it }.onFailure { failed = true }
        loading = false
    }

    val subtitle = totalSongs?.let {
        stringResource(R.string.listening_statistics_ranking_total_songs, numbers.format(it))
    }.orEmpty()

    PageScaffold(
        topBar = {
            TopBarBackdrop(backdrop = backdrop) {
                TopAppBar(
                    title = stringResource(R.string.listening_statistics_ranking_subtitle),
                    subtitle = subtitle,
                    color = backdrop.miuixBarColor(),
                    scrollBehavior = scrollBehavior,
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(navigationBackIcon(), stringResource(R.string.back))
                        }
                    },
                    actions = {
                        if (loading && entries.isNotEmpty()) {
                            Box(
                                modifier = Modifier.size(48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                InfiniteProgressIndicator(
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        } else {
                            IconButton(onClick = { refreshNonce++ }, enabled = !loading) {
                                Icon(
                                    MiuixIcons.Symbol.Refresh.toImageVector(),
                                    stringResource(R.string.listening_statistics_refresh),
                                    Modifier.topBarIconSize(),
                                )
                            }
                        }
                    },
                    bottomContent = {
                        GlassSegmentedTabRow(
                            tabs = listOf(
                                stringResource(R.string.listening_statistics_ranking_week),
                                stringResource(R.string.listening_statistics_ranking_all),
                            ),
                            selectedIndex = period.ordinal,
                            onSelect = { index ->
                                val next = NetEasePlayRankPeriod.entries[index]
                                if (next != period) {
                                    period = next
                                    entries = emptyList()
                                }
                            },
                            backdrop = backdrop ?: rememberLayerBackdrop(),
                            shadow = if (backdrop != null) GlassShadows.Float else null,
                            surfaceAlpha = if (backdrop != null && contentUnderTopBar) 1f else 0f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = GlassTopAppBarDefaults.HorizontalPadding)
                                .padding(top = 6.dp, bottom = 12.dp),
                        )
                    },
                )
            }
        },
    ) { padding ->
        Box(
            Modifier.fillMaxSize().then(
                backdrop?.let { Modifier.onGloballyPositioned { captureCoordinates = it }.layerBackdrop(it) }
                    ?: Modifier,
            ),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .overScrollVertical(scrollBehavior = scrollBehavior)
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = padding.adjustPadding(
                    bottom = { maxOf(it, bottomContentPadding) + 16.dp },
                ),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                if (userId == null) {
                    item(key = "ranking-login") {
                        RankingMessageCard(stringResource(R.string.listening_statistics_ranking_login_required))
                    }
                    return@LazyColumn
                }
                when {
                    loading && entries.isEmpty() -> item(key = "ranking-loading") {
                        Box(
                            modifier = Modifier.fillMaxWidth().height(240.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            InfiniteProgressIndicator(color = MiuixTheme.colorScheme.onSurface)
                        }
                    }

                    entries.isNotEmpty() -> items(
                        count = entries.size,
                        key = { index -> "ranking-${period.name}-${entries[index].song.id}" },
                    ) { index ->
                        val entry = entries[index]
                        PageCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp).padding(bottom = 12.dp),
                            insideMargin = PaddingValues(0.dp),
                        ) {
                            MusicTrackRow(
                                track = remember(entry.song) { entry.song.toDisplayTrack() },
                                isCurrent = entry.song.id == currentTrackId,
                                onClick = { onPlay(entry.song, entries.map { it.song }) },
                                onMoreClick = null,
                                titleStyle = MiuixTheme.textStyles.body1,
                                descriptionOverride = entry.song.artist,
                                trailingText = entry.playCount?.let {
                                    stringResource(
                                        R.string.listening_statistics_ranking_plays,
                                        numbers.format(it),
                                    )
                                } ?: stringResource(R.string.listening_statistics_ranking_plays_unknown),
                                contentPadding = PaddingValues(
                                    start = 8.dp,
                                    top = 8.dp,
                                    end = 12.dp,
                                    bottom = 8.dp,
                                ),
                                artworkContent = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = (index + 1).toString(),
                                            modifier = Modifier.width(36.dp),
                                            textAlign = TextAlign.Center,
                                            style = MiuixTheme.textStyles.body1,
                                            fontWeight = FontWeight.Bold,
                                            color = MiuixTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                        )
                                        NetEaseCover(
                                            url = entry.song.coverUrl,
                                            modifier = Modifier.size(40.dp),
                                            shape = RoundedCornerShape(8.dp),
                                        )
                                    }
                                },
                            )
                        }
                    }

                    !loading && !failed -> item(key = "ranking-empty") {
                        RankingMessageCard(stringResource(R.string.listening_statistics_ranking_empty))
                    }
                }
                if (failed) {
                    item(key = "ranking-error") {
                        PageCard(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                            insideMargin = PaddingValues(18.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = stringResource(R.string.listening_statistics_ranking_error),
                                    style = MiuixTheme.textStyles.title4,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Button(
                                    onClick = { refreshNonce++ },
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                ) {
                                    Text(stringResource(R.string.listening_statistics_retry))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun <T> loadRanking(block: () -> T): Result<T> = try {
    Result.success(withContext(Dispatchers.IO) { block() })
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    Result.failure(error)
}

@Composable
private fun RankingMessageCard(message: String) {
    PageCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
        insideMargin = PaddingValues(20.dp),
    ) {
        Text(
            text = message,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}
