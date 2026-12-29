package com.melox.player.ui.screen.netease

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.melox.player.R
import com.melox.player.data.netease.NetEaseLyricCandidate
import com.melox.player.data.netease.NetEaseLyricsRegistry
import com.melox.player.ui.component.OverlayDropdownPreference
import com.melox.player.ui.screen.playback.TappableSliderPreference
import kotlin.math.abs
import kotlin.math.roundToInt

/** Track-scoped rows rendered inside Melox's existing LyricsInterfacePreferences card. */
@Composable
internal fun NetEaseLyricPreferences(contentUri: String) {
    if (com.melox.player.data.netease.netEaseId(contentUri) == null) return
    val revision by NetEaseLyricsRegistry.revision.collectAsStateWithLifecycle()
    val entry = remember(contentUri, revision) { NetEaseLyricsRegistry.entryFor(contentUri) }
    val candidates = entry?.candidates.orEmpty()
    val explicitIndex = candidates.indexOfFirst { it.id == entry?.selectedCandidateId }
    val selectedIndex = if (explicitIndex < 0) 0 else explicitIndex + 1
    val sourceLabels = candidates.map { sourceLabel(it) }
    val automaticLabel = stringResource(R.string.lyrics_track_auto)
    val sourceSummary = when {
        entry == null && NetEaseLyricsRegistry.isLoading(contentUri) ->
            stringResource(R.string.lyrics_track_loading)
        candidates.isEmpty() -> stringResource(R.string.lyrics_unavailable)
        selectedIndex == 0 -> entry?.selectedCandidate?.let { sourceLabel(it) }
        else -> null
    }

    // Track changes dispose the prior menu and slider draft with their owning preferences.
    key(contentUri) {
        OverlayDropdownPreference(
            title = stringResource(R.string.lyrics_track_source),
            summary = sourceSummary,
            items = listOf(automaticLabel) + sourceLabels,
            itemSummaries = listOf(null) + candidates.map { it.preview.takeIf(String::isNotBlank) },
            selectedIndex = selectedIndex,
            enabled = candidates.isNotEmpty(),
            showValue = candidates.isNotEmpty(),
            onSelectedIndexChange = { index ->
                when {
                    index == selectedIndex -> Unit
                    index == 0 -> NetEaseLyricsRegistry.resetSource(contentUri)
                    else -> candidates.getOrNull(index - 1)?.let { candidate ->
                        NetEaseLyricsRegistry.select(contentUri, candidate.id)
                    }
                }
            },
        )

        val storedOffset = entry?.offsetMs ?: 0L
        var offset by remember(storedOffset) { mutableFloatStateOf(storedOffset.toFloat()) }
        val offsetSummary = when {
            offset == 0f -> stringResource(R.string.lyrics_track_synced)
            offset < 0f -> stringResource(R.string.lyrics_track_early, abs(offset) / 1000f)
            else -> stringResource(R.string.lyrics_track_late, offset / 1000f)
        }
        TappableSliderPreference(
            title = stringResource(R.string.lyrics_track_offset),
            value = offset,
            valueText = offsetSummary,
            enabled = candidates.isNotEmpty(),
            valueRange = -2_000f..2_000f,
            steps = 7,
            showKeyPoints = true,
            onValueChange = { offset = it },
            onValueChangeFinished = {
                val committedOffset = offset.roundToInt().toLong()
                if (committedOffset != storedOffset) {
                    NetEaseLyricsRegistry.setOffset(contentUri, committedOffset)
                }
            },
            onTitleClick = {
                offset = 0f
                if (storedOffset != 0L) NetEaseLyricsRegistry.resetOffset(contentUri)
            },
            onTitleClickLabel = stringResource(R.string.lyrics_track_reset),
        )
    }
}

@Composable
private fun sourceLabel(candidate: NetEaseLyricCandidate): String = when (candidate.id) {
    "netease_yrc" -> stringResource(R.string.lyrics_track_netease_word)
    "netease_lrc" -> stringResource(R.string.lyrics_track_netease_line)
    "netease_pure" -> stringResource(R.string.lyrics_track_instrumental)
    "qq_qrc" -> stringResource(R.string.lyrics_track_qq_word)
    "qq_lrc" -> stringResource(R.string.lyrics_track_qq_line)
    "amll" -> stringResource(R.string.lyrics_track_amll)
    "kuwo_word" -> stringResource(R.string.lyrics_track_kuwo_word)
    "kuwo_lrc" -> stringResource(R.string.lyrics_track_kuwo_line)
    "kugou_word" -> stringResource(R.string.lyrics_track_kugou_word)
    "kugou_lrc" -> stringResource(R.string.lyrics_track_kugou_line)
    "lrclib" -> stringResource(R.string.lyrics_track_lrclib)
    "embedded_lrc" -> stringResource(R.string.lyrics_track_embedded_line)
    "embedded_text" -> stringResource(R.string.lyrics_track_embedded_text)
    else -> candidate.label
}
