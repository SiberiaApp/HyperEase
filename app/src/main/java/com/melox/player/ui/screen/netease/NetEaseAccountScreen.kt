package com.melox.player.ui.screen.netease

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.melox.player.ui.component.adjustPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.melox.player.R
import com.melox.player.data.netease.NetEaseProfile
import com.melox.player.ui.PlayerPage
import com.melox.player.ui.component.Icon
import com.melox.player.ui.component.LazyColumn
import com.melox.player.ui.component.OverlayDialog
import com.melox.player.ui.component.OverlayDialogActions
import com.melox.player.ui.component.PageCard
import com.melox.player.ui.component.navigationBackIcon
import com.melox.player.ui.component.overScrollVertical
import com.melox.player.ui.viewmodel.NetEaseUiState
import com.melox.player.ui.viewmodel.NetEaseViewModel
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun NetEaseLoginScreen(
    state: NetEaseUiState,
    outerPadding: PaddingValues,
    netEaseViewModel: NetEaseViewModel,
    useSmallTopAppBar: Boolean = false,
    onBack: () -> Unit,
) {
    DisposableEffect(Unit) {
        onDispose { netEaseViewModel.cancelQrLogin() }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.surface),
    ) {
        NetEaseWebLoginContent(
            state = state,
            netEaseViewModel = netEaseViewModel,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        )
    }
}

@Composable
internal fun NetEaseAccountScreen(
    state: NetEaseUiState,
    outerPadding: PaddingValues,
    netEaseViewModel: NetEaseViewModel,
    useSmallTopAppBar: Boolean = false,
    onBack: () -> Unit,
    onLoggedOut: () -> Unit,
) {
    val profile = state.profile
    if (profile == null) {
        // The host removes this route when the account goes away. Keep the exit animation safe.
        Spacer(Modifier.fillMaxSize())
        return
    }
    var showSignOut by remember { mutableStateOf(false) }
    var signOutUid by remember { mutableStateOf<Long?>(null) }
    var signingOut by remember { mutableStateOf(false) }
    var refreshMessage by remember { mutableStateOf<String?>(null) }
    var wasRefreshing by remember { mutableStateOf(state.libraryRefreshing) }
    val refreshFailedText = stringResource(R.string.my_library_refresh_failed)
    val refreshedText = stringResource(R.string.my_library_refreshed)
    LaunchedEffect(state.libraryRefreshing) {
        if (wasRefreshing && !state.libraryRefreshing) {
            refreshMessage = if (state.playlistsFailed || state.albumsFailed || state.likedSongsFailed) {
                refreshFailedText
            } else {
                refreshedText
            }
        }
        wasRefreshing = state.libraryRefreshing
    }
    PlayerPage(
        title = stringResource(R.string.my_account_manage),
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .overScrollVertical(scrollBehavior = behavior)
                .nestedScroll(behavior.nestedScrollConnection),
            overscrollEffect = null,
            contentPadding = padding.adjustPadding(
                start = { it + 12.dp }, end = { it + 12.dp },
                top = { it + 8.dp }, bottom = { it + 24.dp },
            ),
        ) {
            item(key = "account:identity") {
                MyAccountProfileCard(profile)
            }
            item(key = "account:data:title") {
                SmallTitle(text = stringResource(R.string.my_account_data_section), insideMargin = PaddingValues(start = 4.dp, top = 20.dp, bottom = 8.dp))
            }
            item(key = "account:data") {
                PageCard(
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(0.dp),
                ) {
                    BasicComponent(
                        title = stringResource(R.string.my_library_refresh),
                        summary = when {
                            state.libraryRefreshing -> stringResource(R.string.my_library_refreshing)
                            refreshMessage != null -> refreshMessage
                            else -> stringResource(R.string.my_library_refresh_summary)
                        },
                        endActions = {
                            if (state.libraryRefreshing) {
                                InfiniteProgressIndicator(
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                        onClick = if (state.libraryRefreshing) null else netEaseViewModel::refreshLibrary,
                    )
                }
            }
            item(key = "account:signout") {
                PageCard(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    insideMargin = PaddingValues(0.dp),
                ) {
                    BasicComponent(
                        title = stringResource(R.string.my_signout),
                        titleColor = BasicComponentDefaults.titleColor(
                            color = MiuixTheme.colorScheme.error,
                        ),
                        onClick = {
                            signOutUid = profile.userId
                            showSignOut = true
                        },
                    )
                }
            }
        }
    }
    OverlayDialog(
        show = showSignOut,
        title = stringResource(R.string.my_signout_title),
        summary = stringResource(R.string.my_signout_summary),
        onDismissRequest = { showSignOut = false },
        onDismissFinished = {
            if (signingOut) {
                signingOut = false
                netEaseViewModel.logout()
                onLoggedOut()
            }
            signOutUid = null
        },
    ) {
        OverlayDialogActions(
            dismissText = stringResource(R.string.my_signout_cancel),
            confirmText = stringResource(R.string.my_signout_confirm),
            onDismiss = { showSignOut = false },
            onConfirm = {
                val expected = signOutUid
                val current = state.profile?.userId
                if (expected != null && expected == current) {
                    signingOut = true
                    showSignOut = false
                } else {
                    showSignOut = false
                }
            },
        )
    }
}

@Composable
private fun MyAccountProfileCard(profile: NetEaseProfile) {
    PageCard(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MyAvatar(profile, size = 64.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = profile.nickname.trim().ifBlank { stringResource(R.string.my_account_unknown_name) },
                    style = MiuixTheme.textStyles.title3,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.my_account_service),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                if (profile.userId > 0L) {
                    Text(
                        text = stringResource(R.string.my_account_uid, profile.userId.toString()),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}
