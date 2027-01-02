package com.melox.player.ui.screen.settings

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.melox.player.BuildConfig
import com.melox.player.R
import com.melox.player.ui.component.Icon
import com.melox.player.ui.component.IconButton
import com.melox.player.ui.component.LazyColumn
import com.melox.player.ui.component.PageCard
import com.melox.player.ui.component.PageScaffold
import com.melox.player.ui.component.TopAppBar
import com.melox.player.ui.component.TopBarBackdrop
import com.melox.player.ui.component.adjustPadding
import com.melox.player.ui.component.navigationBackIcon
import com.melox.player.ui.component.overScrollVertical
import com.melox.player.ui.component.topBarIconSize
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private const val HeroCardMaxWidth = 440
private const val HeroCardEnterMillis = 520
private const val DownloadFadeMillis = 460
private const val DownloadStepMillis = 60L

private enum class UpdateUiStage {
    Check,
    Checking,
    UpdateAvailable,
    Downloading,
    Install,
}

@Composable
internal fun UpdateScreen(
    bottomContentPadding: androidx.compose.ui.unit.Dp,
    onBack: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val currentVersion = BuildConfig.VERSION_NAME.ifBlank { "0.1.4" }
    val latestVersion = "0.1.5"
    var stage by remember { mutableStateOf(UpdateUiStage.Check) }
    var progress by remember { mutableFloatStateOf(0f) }
    var showChangelog by remember { mutableStateOf(true) }

    LaunchedEffect(stage) {
        when (stage) {
            UpdateUiStage.Checking -> {
                delay(900)
                stage = UpdateUiStage.UpdateAvailable
            }
            UpdateUiStage.Downloading -> {
                delay(DownloadFadeMillis.toLong())
                progress = 0f
                while (progress < 1f) {
                    delay(DownloadStepMillis)
                    progress = (progress + 0.04f).coerceAtMost(1f)
                }
                stage = UpdateUiStage.Install
            }
            else -> Unit
        }
    }

    val hasUpdate = stage == UpdateUiStage.UpdateAvailable ||
        stage == UpdateUiStage.Downloading ||
        stage == UpdateUiStage.Install
    val statusText = when (stage) {
        UpdateUiStage.Check -> stringResource(R.string.update_status_idle)
        UpdateUiStage.Checking -> stringResource(R.string.update_status_checking)
        else -> stringResource(R.string.update_status_available)
    }

    PageScaffold(
        topBar = {
            TopBarBackdrop {
                TopAppBar(
                    title = stringResource(R.string.update_page_title),
                    scrollBehavior = scrollBehavior,
                    expandable = false,
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = navigationBackIcon(),
                                contentDescription = stringResource(R.string.back),
                                modifier = Modifier.topBarIconSize(),
                            )
                        }
                    },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .overScrollVertical(scrollBehavior = scrollBehavior)
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = padding.adjustPadding(
                    start = { it + 16.dp },
                    end = { it + 16.dp },
                    top = { it + 16.dp },
                    bottom = { maxOf(it, bottomContentPadding) + 96.dp },
                ),
                overscrollEffect = null,
            ) {
                item("update-hero") {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        UpdateHeroCard(
                            version = currentVersion,
                            currentVersion = currentVersion,
                            hasUpdate = hasUpdate,
                            checking = stage == UpdateUiStage.Checking,
                            showChangelog = showChangelog,
                            onToggleChangelog = { showChangelog = !showChangelog },
                            modifier = Modifier
                                .widthIn(max = HeroCardMaxWidth.dp)
                                .fillMaxWidth(),
                        )
                    }
                }
                item("update-changelog") {
                    AnimatedVisibility(
                        visible = showChangelog && hasUpdate,
                        enter = fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                            expandVertically(
                                animationSpec = tween(360, easing = FastOutSlowInEasing),
                            ),
                        exit = fadeOut(tween(180)) +
                            shrinkVertically(
                                animationSpec = tween(260, easing = FastOutSlowInEasing),
                            ),
                    ) {
                        ChangelogCard(
                            version = latestVersion,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }
            }
            UpdateActionButton(
                stage = stage,
                progress = progress,
                onClick = {
                    when (stage) {
                        UpdateUiStage.Check -> stage = UpdateUiStage.Checking
                        UpdateUiStage.UpdateAvailable -> {
                            progress = 0f
                            stage = UpdateUiStage.Downloading
                        }
                        UpdateUiStage.Install -> {
                            Toast.makeText(
                                context,
                                context.getString(R.string.update_install_not_ready),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        UpdateUiStage.Checking,
                        UpdateUiStage.Downloading,
                        -> Unit
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = bottomContentPadding + 16.dp),
            )
        }
    }
}

@Composable
private fun UpdateHeroCard(
    version: String,
    currentVersion: String,
    hasUpdate: Boolean,
    checking: Boolean,
    showChangelog: Boolean,
    onToggleChangelog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(20.dp)
    val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val onCard = MiuixTheme.colorScheme.onSurface
    val summary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val primary = MiuixTheme.colorScheme.primary
    val cardColor = lerp(
        MiuixTheme.colorScheme.surfaceContainer,
        primary,
        if (isDark) 0.12f else 0.08f,
    )
    val enter = remember { Animatable(0f) }
    val sheen = remember { Animatable(0f) }
    val gridReveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        enter.animateTo(1f, tween(HeroCardEnterMillis, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(Unit) {
        sheen.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
        while (true) {
            delay(8000)
            sheen.snapTo(0f)
            sheen.animateTo(1f, tween(1200, easing = LinearEasing))
        }
    }
    LaunchedEffect(Unit) {
        gridReveal.animateTo(1f, tween(1000, delayMillis = 100, easing = LinearEasing))
    }
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .graphicsLayer {
                alpha = enter.value
                translationY = (1f - enter.value) * 6.dp.toPx()
                val scale = 0.99f + 0.01f * enter.value
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(cardColor)
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (isDark) 0.045f else 0.06f),
                        0.55f to Color.Transparent,
                    ),
                )
                val gridBrush = Brush.linearGradient(
                    colors = listOf(
                        onCard.copy(alpha = if (isDark) 0.05f else 0.035f),
                        Color.Transparent,
                    ),
                    start = Offset(size.width, 0f),
                    end = Offset(size.width * 0.34f, size.height * 0.92f),
                )
                val gridLeft = size.width * 0.46f
                val gridBottom = size.height * 0.78f
                val step = 20.dp.toPx()
                fun lineReveal(t: Float): Float =
                    ((gridReveal.value - t * 0.45f) / 0.55f).coerceIn(0f, 1f)
                var gridX = gridLeft
                while (gridX < size.width) {
                    val t = ((gridX - gridLeft) / (size.width - gridLeft)).coerceIn(0f, 1f)
                    drawLine(
                        brush = gridBrush,
                        start = Offset(gridX, 0f),
                        end = Offset(gridX, gridBottom),
                        strokeWidth = 0.6.dp.toPx(),
                        alpha = lineReveal(t),
                    )
                    gridX += step
                }
                var gridY = 0f
                while (gridY < gridBottom) {
                    val t = (gridY / gridBottom).coerceIn(0f, 1f)
                    drawLine(
                        brush = gridBrush,
                        start = Offset(gridLeft, gridY),
                        end = Offset(size.width, gridY),
                        strokeWidth = 0.6.dp.toPx(),
                        alpha = lineReveal(t),
                    )
                    gridY += step
                }
                if (sheen.value < 1f) {
                    val band = size.width * 0.55f
                    val startX = -band + (size.width + band * 2f) * sheen.value
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = if (isDark) 0.06f else 0.10f),
                                Color.Transparent,
                            ),
                            startX = startX,
                            endX = startX + band,
                        ),
                    )
                }
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = if (isDark) 0.16f else 0.40f),
                            Color.Transparent,
                        ),
                    ),
                    start = Offset(size.width * 0.06f, 0.5.dp.toPx()),
                    end = Offset(size.width * 0.94f, 0.5.dp.toPx()),
                    strokeWidth = 0.8.dp.toPx(),
                )
            }
            .border(
                width = 0.8.dp,
                color = onCard.copy(alpha = if (isDark) 0.10f else 0.06f),
                shape = shape,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 20.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_hyperease),
                    contentDescription = null,
                    modifier = Modifier.size(38.dp),
                )
                Spacer(Modifier.size(10.dp))
                Column {
                    Text(
                        text = "HyperEase",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.1).sp,
                        color = onCard.copy(alpha = 0.90f),
                        maxLines = 1,
                    )
                    Text(
                        text = "V $currentVersion",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.3.sp,
                        color = summary,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            AnimatedHeroVersion(version = version, color = onCard)
            Spacer(Modifier.height(9.dp))
            Text(
                text = stringResource(R.string.update_current_version),
                fontSize = 12.sp,
                letterSpacing = 0.4.sp,
                color = onCard.copy(alpha = 0.42f),
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UpdateStatusCapsule(
                    text = when {
                        checking -> stringResource(R.string.update_status_checking)
                        hasUpdate -> stringResource(R.string.update_status_available)
                        else -> stringResource(R.string.update_status_idle)
                    },
                    highlighted = hasUpdate && !checking,
                )
                Spacer(Modifier.weight(1f))
                TextButton(
                    text = stringResource(R.string.update_changelog) + "  ›",
                    onClick = onToggleChangelog,
                    minWidth = 0.dp,
                    minHeight = 36.dp,
                    cornerRadius = 12.dp,
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                    colors = ButtonDefaults.textButtonColors(
                        color = Color.Transparent,
                        disabledColor = Color.Transparent,
                        textColor = summary,
                        disabledTextColor = summary,
                    ),
                    textStyle = MiuixTheme.textStyles.footnote1,
                )
            }
        }
        if (hasUpdate && !checking) {
            val pulse = rememberInfiniteTransition(label = "updateBorderPulse")
            val borderPulse by pulse.animateFloat(
                initialValue = 0.12f,
                targetValue = 0.32f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1800, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "updateBorderAlpha",
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = borderPulse / 0.32f }
                    .border(
                        width = 1.dp,
                        color = primary.copy(alpha = 0.32f),
                        shape = shape,
                    ),
            )
        }
    }
}

@Composable
private fun AnimatedHeroVersion(
    version: String,
    color: Color,
) {
    val chars = remember(version) { version.toList() }
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            text = "V ",
            fontSize = 23.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.5.sp,
            color = color.copy(alpha = 0.34f),
            modifier = Modifier.alignByBaseline(),
        )
        chars.forEachIndexed { index, ch ->
            val rise = remember(version, index) { Animatable(0f) }
            LaunchedEffect(version, index) {
                delay(120L + index * 30L)
                rise.animateTo(1f, tween(440, easing = FastOutSlowInEasing))
            }
            Text(
                text = ch.toString(),
                fontSize = 50.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-1.2).sp,
                color = color,
                modifier = Modifier
                    .alignByBaseline()
                    .clipToBounds()
                    .graphicsLayer {
                        translationY = (1f - rise.value) * 60.dp.toPx()
                        alpha = rise.value
                    },
            )
        }
    }
}

@Composable
private fun UpdateStatusCapsule(
    text: String,
    highlighted: Boolean,
) {
    val container = if (highlighted) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.surfaceContainerHigh
    }
    val content = if (highlighted) {
        MiuixTheme.colorScheme.onPrimary
    } else {
        MiuixTheme.colorScheme.onSurfaceVariantSummary
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(container)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            Modifier
                .size(5.dp)
                .clip(RoundedCornerShape(50))
                .background(content.copy(alpha = 0.75f)),
        )
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            fontWeight = if (highlighted) FontWeight.Medium else FontWeight.Normal,
            color = content,
        )
    }
}

@Composable
private fun ChangelogCard(
    version: String,
    modifier: Modifier = Modifier,
) {
    val onCard = MiuixTheme.colorScheme.onSurface
    val summary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    PageCard(
        modifier = modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "V $version",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.1).sp,
                    color = onCard,
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = stringResource(R.string.update_latest_version),
                    fontSize = 12.sp,
                    letterSpacing = 0.3.sp,
                    color = summary,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(13.dp))
            Text(
                text = stringResource(R.string.update_changelog_body),
                style = MiuixTheme.textStyles.body2,
                color = summary,
                lineHeight = 22.sp,
            )
        }
    }
}

@Composable
private fun UpdateActionButton(
    stage: UpdateUiStage,
    progress: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cover = remember { Animatable(1f) }
    var fadeDone by remember { mutableStateOf(true) }
    LaunchedEffect(stage) {
        when (stage) {
            UpdateUiStage.Downloading -> {
                fadeDone = false
                cover.animateTo(0f, tween(DownloadFadeMillis, easing = FastOutSlowInEasing))
                fadeDone = true
            }
            UpdateUiStage.UpdateAvailable,
            UpdateUiStage.Install,
            -> cover.animateTo(1f, tween(240, easing = FastOutSlowInEasing))
            else -> cover.animateTo(1f, tween(240, easing = FastOutSlowInEasing))
        }
    }
    val enabled = stage == UpdateUiStage.Check ||
        stage == UpdateUiStage.UpdateAvailable ||
        stage == UpdateUiStage.Install
    val filled = stage == UpdateUiStage.UpdateAvailable ||
        stage == UpdateUiStage.Downloading ||
        stage == UpdateUiStage.Install
    val fraction = when (stage) {
        UpdateUiStage.Check,
        UpdateUiStage.Checking,
        -> 0f
        UpdateUiStage.UpdateAvailable,
        UpdateUiStage.Install,
        -> 1f
        UpdateUiStage.Downloading -> if (fadeDone) {
            progress.coerceIn(0f, 1f)
        } else {
            cover.value.coerceIn(0f, 1f)
        }
    }
    val label = when (stage) {
        UpdateUiStage.Check -> stringResource(R.string.update_action_check)
        UpdateUiStage.Checking -> stringResource(R.string.update_action_checking)
        UpdateUiStage.UpdateAvailable -> stringResource(R.string.update_action_update)
        UpdateUiStage.Downloading -> if (fadeDone) {
            stringResource(
                R.string.update_action_downloading,
                (progress.coerceIn(0f, 1f) * 100f).toInt(),
            )
        } else {
            stringResource(R.string.update_action_update)
        }
        UpdateUiStage.Install -> stringResource(R.string.update_action_install)
    }
    val contentColor = if (filled) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface
    Box(
        modifier = modifier.height(50.dp),
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(25.dp))
                .background(MiuixTheme.colorScheme.surfaceContainerHigh),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .background(MiuixTheme.colorScheme.primary),
            )
        }
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.fillMaxSize(),
            cornerRadius = 25.dp,
            minWidth = 0.dp,
            colors = ButtonDefaults.buttonColors(
                color = Color.Transparent,
                disabledColor = Color.Transparent,
                contentColor = contentColor,
                disabledContentColor = contentColor,
            ),
            insideMargin = PaddingValues(0.dp),
        ) {
            Text(
                text = label,
                style = MiuixTheme.textStyles.button,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
        }
    }
}
