package com.melox.player.ui.screen.playback

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.melox.player.R
import com.melox.player.data.netease.NetEaseDownloadQuality
import com.melox.player.data.netease.NetEaseQuality
import com.melox.player.data.netease.NetEaseSong
import com.melox.player.data.netease.NetEaseArtworkRegistry
import com.melox.player.model.MusicTrack
import com.melox.player.ui.component.IconButton
import com.melox.player.ui.component.OverlayBottomSheet
import com.melox.player.ui.component.OverlayDialog
import com.melox.player.ui.component.OverlayDialogActions
import com.melox.player.ui.component.OverlayDropdownMenu
import com.melox.player.ui.component.library.TrackAction
import com.melox.player.ui.component.overScrollVertical
import com.melox.player.ui.component.showToast
import com.melox.player.ui.viewmodel.NetEaseViewModel
import kotlinx.coroutines.CancellationException
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale

@Composable
internal fun CloudQualityButton(model: NetEaseViewModel, id: Long, tint: Color, open: () -> Unit) {
    val streams by model.streams.collectAsStateWithLifecycle()
    val name = stringResource(streams[id]?.title ?: R.string.ncm_quality)
    val description = stringResource(R.string.ncm_select)
    IconButton(
        onClick = open, glassEnabled = false, minWidth = 52.dp, minHeight = 22.dp,
        backgroundColor = tint.copy(alpha = 0.12f), cornerRadius = 7.dp,
        modifier = Modifier.height(22.dp).widthIn(max = 108.dp).semantics { contentDescription = description },
    ) {
        Text(name, modifier = Modifier.padding(horizontal = 9.dp), style = MiuixTheme.textStyles.footnote2,
            fontWeight = FontWeight.Medium, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun CloudQualitySheet(
    show: Boolean, model: NetEaseViewModel, id: Long?, dismiss: () -> Unit,
    choose: (Long, NetEaseQuality) -> Unit,
) {
    val scroll = rememberScrollState()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var options by remember(id) { mutableStateOf<List<NetEaseQuality>?>(null) }
    LaunchedEffect(show, id) {
        if (show && id != null) {
            options = try { model.availableQualities(id) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { emptyList() }
        }
    }
    OverlayBottomSheet(
        show = show, title = stringResource(R.string.ncm_select), onDismissRequest = dismiss,
        onDismissFinished = { scroll.dispatchRawDelta(-scroll.value.toFloat()) },
        progressiveBlur = true, scrollOffset = { scroll.value.toFloat() },
    ) { header ->
        val streams by model.streams.collectAsStateWithLifecycle()
        val current = id?.let { streams[it] }
        val available = options
        Column(Modifier.fillMaxWidth().overScrollVertical(isEnabled = { scroll.maxValue > 0 })
            .verticalScroll(scroll, overscrollEffect = null).padding(header).padding(bottom = bottom + 16.dp)) {
            GlassCard(Modifier.fillMaxWidth()) {
                if (available == null) {
                    BasicComponent(title = stringResource(R.string.ncm_checking), enabled = false)
                } else {
                    if (available.isEmpty()) BasicComponent(title = stringResource(R.string.ncm_unverified), enabled = false)
                    NetEaseQuality.entries.filter { available.isEmpty() || it in available || it == current }.forEach { option ->
                        BasicComponent(
                            title = stringResource(option.title),
                            modifier = Modifier.semantics { selected = current == option; role = Role.RadioButton },
                            endActions = {
                                if (current == option) Icon(MiuixIcons.Symbol.Ok.toImageVector(), null,
                                    Modifier.size(22.dp), tint = MiuixTheme.colorScheme.primary)
                            },
                            onClick = {
                                if (id != null) choose(id, option)
                                dismiss()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DownloadQualityDialog(
    show: Boolean,
    model: NetEaseViewModel,
    songId: Long,
    showSizes: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (NetEaseQuality) -> Unit,
) {
    var qualities by remember(songId) { mutableStateOf<List<NetEaseDownloadQuality>?>(null) }
    var failed by remember(songId) { mutableStateOf(false) }
    var selectedQuality by remember(songId) { mutableStateOf<NetEaseQuality?>(null) }
    var reloadToken by remember(songId) { mutableIntStateOf(0) }

    LaunchedEffect(show, songId, reloadToken) {
        if (!show) return@LaunchedEffect
        failed = false
        qualities = null
        selectedQuality = null
        val list = try {
            if (showSizes) {
                model.availableDownloadQualities(songId)
            } else {
                model.availableQualities(songId).map {
                    NetEaseDownloadQuality(it, sizeBytes = null, bitrate = null)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        qualities = list
        if (list.isEmpty()) {
            failed = true
        } else {
            val preferred = model.streams.value[songId]
            selectedQuality = list.firstOrNull { it.quality == preferred }?.quality
                ?: list.last().quality
        }
    }

    OverlayDialog(
        show = show,
        title = "选择下载音质",
        summary = "保存到 Download/HyperEase",
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth()) {
            when {
                qualities == null -> {
                    BasicComponent(title = "正在获取音质和大小…", enabled = false)
                }
                failed || qualities.isNullOrEmpty() -> {
                    BasicComponent(
                        title = "获取音质失败",
                        summary = "点击重试",
                        onClick = { reloadToken++ },
                    )
                }
                else -> {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth()
                                .heightIn(max = 360.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            qualities.orEmpty().forEach { item ->
                                BasicComponent(
                                    title = stringResource(item.quality.title),
                                    summary = if (showSizes) formatDownloadSize(item.sizeBytes) else null,
                                    modifier = Modifier.semantics {
                                        selected = selectedQuality == item.quality
                                        role = Role.RadioButton
                                    },
                                    endActions = {
                                        if (selectedQuality == item.quality) {
                                            Icon(
                                                MiuixIcons.Symbol.Ok.toImageVector(),
                                                null,
                                                Modifier.size(22.dp),
                                                tint = MiuixTheme.colorScheme.primary,
                                            )
                                        }
                                    },
                                    onClick = { selectedQuality = item.quality },
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            OverlayDialogActions(
                dismissText = "取消",
                confirmText = "下载",
                onDismiss = onDismiss,
                onConfirm = { selectedQuality?.let(onConfirm) },
                confirmEnabled = qualities != null && !failed && selectedQuality != null,
            )
        }
    }
}

private fun formatDownloadSize(bytes: Long?): String =
    bytes?.takeIf { it > 0L }?.let { String.format(Locale.US, "%.1f MB", it / 1048576.0) } ?: "大小未知"

@Composable
internal fun CloudTrackActions(
    model: NetEaseViewModel, track: MusicTrack, info: () -> Unit,
    openAlbum: (Long) -> Unit, openArtist: (Long) -> Unit, dismiss: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val uid = state.profile?.userId
    val shareTitle = stringResource(R.string.music_share)
    val link = "https://music.163.com/song?id=${track.id}"
    val albumId = com.melox.player.data.netease.netEaseAlbumId(track.contentUri)
    val artistId = com.melox.player.data.netease.netEaseArtistId(track.contentUri)
    var showDownloadDialog by remember(track.id) { mutableStateOf(false) }
    val downloadPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        showDownloadDialog = true
    }
    if (albumId != null) TrackAction(
        icon = MiuixIcons.Symbol.Album2.toImageVector(), truncateText = true,
        text = stringResource(R.string.music_album_label, track.album.orEmpty()),
        onClick = { dismiss(); openAlbum(albumId) },
    )
    if (artistId != null) TrackAction(
        icon = MiuixIcons.Symbol.AccountsSync.toImageVector(), truncateText = true,
        text = stringResource(R.string.music_artist_label, track.artist.orEmpty().substringBefore(" / ")),
        onClick = { dismiss(); openArtist(artistId) },
    )
    val ready = !state.checkingLikes && !state.writingSong
    LaunchedEffect(uid, track.id) { if (uid != null) model.checkLikes() }
    if (uid != null) {
        val liked = state.likedIds?.contains(track.id)
        TrackAction(
            icon = MiuixIcons.Symbol.Favorites.toImageVector(),
            text = stringResource(when {
                state.checkingLikes -> R.string.ncm_like_check
                liked == null -> R.string.ncm_like_retry
                liked -> R.string.ncm_unlike
                else -> R.string.ncm_like
            }),
            enabled = ready,
            onClick = {
                if (liked == null) model.checkLikes() else {
                    model.toggleLiked(NetEaseSong(track.id, track.title.orEmpty(), track.artist.orEmpty(),
                        track.album.orEmpty(), NetEaseArtworkRegistry.coverUrlFor(track.contentUri), track.durationMs, albumId ?: 0L, artistId ?: 0L))
                }
            },
        )
        val targets = state.userPlaylists.filter { it.ownerId == uid && it.specialType == 0 && it.id != state.likedPlaylist?.id }
        if (targets.isNotEmpty()) {
            OverlayDropdownMenu(
                title = stringResource(R.string.playlist_add_to),
                startAction = {
                    Icon(MiuixIcons.Symbol.CopyEditPoint.toImageVector(), null, Modifier.size(24.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
                },
                entry = DropdownEntry(enabled = ready, items = targets.map { playlist ->
                    DropdownItem(text = playlist.name, onClick = { model.addToPlaylist(track.id, playlist) })
                }),
            )
        }
    }
    fun launch(intent: Intent) {
        try {
            context.startActivity(intent)
            dismiss()
        } catch (_: android.content.ActivityNotFoundException) {
            showToast(context, R.string.ncm_failed, Toast.LENGTH_SHORT)
        }
    }
    TrackAction(MiuixIcons.Symbol.Music1.toImageVector(), stringResource(R.string.ncm_open), onClick = {
        val app = Intent(Intent.ACTION_VIEW, Uri.parse("orpheus://song/${track.id}")).setPackage("com.netease.cloudmusic")
        try { context.startActivity(app); dismiss() }
        catch (_: android.content.ActivityNotFoundException) { launch(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
    })
    TrackAction(MiuixIcons.Symbol.Share.toImageVector(), shareTitle, onClick = {
        val share = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "${track.title.orEmpty()} — ${track.artist.orEmpty()}\n$link")
        launch(Intent.createChooser(share, shareTitle))
    })
    TrackAction(MiuixIcons.Symbol.Download.toImageVector(), "下载歌曲到本地", onClick = {
        val needsNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        if (needsNotificationPermission) {
            downloadPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            showDownloadDialog = true
        }
    })
    TrackAction(MiuixIcons.Symbol.Info.toImageVector(), stringResource(R.string.music_song_info), onClick = info)

    DownloadQualityDialog(
        show = showDownloadDialog,
        model = model,
        songId = track.id,
        showSizes = true,
        onDismiss = { showDownloadDialog = false },
        onConfirm = { quality ->
            showDownloadDialog = false
            dismiss()
            val song = NetEaseSong(
                id = track.id,
                name = track.title.orEmpty(),
                artist = track.artist.orEmpty(),
                album = track.album.orEmpty(),
                coverUrl = NetEaseArtworkRegistry.coverUrlFor(track.contentUri),
                durationMs = track.durationMs,
                albumId = albumId ?: 0L,
                artistId = artistId ?: 0L,
            )
            model.downloadSongToLocal(song, quality)
        },
    )
}
