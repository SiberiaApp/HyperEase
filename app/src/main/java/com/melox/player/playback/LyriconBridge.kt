package com.melox.player.playback

import android.content.Context
import android.media.session.PlaybackState
import android.os.SystemClock
import androidx.media3.common.Player
import com.melox.player.model.AppSettings
import com.melox.player.model.LyricAlignment
import com.melox.player.model.LyricsDocument
import com.melox.player.model.PlaybackQueueItem
import io.github.proify.lyricon.lyric.model.LyricWord as LyriconWord
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song
import io.github.proify.lyricon.provider.LyriconFactory
import io.github.proify.lyricon.provider.LyriconProvider

/** Publishes Melox playback and lyrics to the Lyricon central service. */
internal class LyriconBridge(
    private val context: Context,
) {
    private var provider: LyriconProvider? = null
    private var lastItemKey: String? = null
    private var lastDocument: LyricsDocument? = null
    private var lastDisplayTranslation: Boolean? = null
    private var lastDisplayRoma: Boolean? = null
    private var lastPlaybackStateKey: String? = null

    fun start() {
        if (provider != null) return
        val instance = runCatching {
            LyriconFactory.createProvider(context = context)
        }.getOrNull() ?: return
        instance.autoSync = true
        provider = instance
        runCatching { instance.register() }
    }

    fun stop() {
        val instance = provider ?: return
        provider = null
        runCatching { instance.unregister() }
        runCatching { instance.destroy() }
        lastItemKey = null
        lastDocument = null
        lastDisplayTranslation = null
        lastDisplayRoma = null
        lastPlaybackStateKey = null
    }

    /** Publish metadata/state/display flags. Lyrics are filled in by [publishLyrics] when ready. */
    fun sync(player: Player?, settings: AppSettings) {
        val active = provider ?: return
        if (player == null || player.currentMediaItem == null) {
            if (lastItemKey != null) {
                lastItemKey = null
                lastDocument = null
                runCatching { active.player.setSong(null) }
            }
            return
        }
        val item = player.currentMediaItem!!.toPlaybackQueueItem()
        val key = item.contentUri.ifBlank { item.mediaId }
        if (key != lastItemKey) {
            lastItemKey = key
            lastDocument = null
            runCatching {
                active.player.setSong(buildSong(item, null, player.duration))
            }
        }
        publishDisplay(settings)
        publishPlaybackState(player)
    }

    /** Publish a loaded lyric document for the current queue item. */
    fun publishLyrics(player: Player?, settings: AppSettings, document: LyricsDocument?) {
        val active = provider ?: return
        if (player == null || document == null) return
        val item = player.currentMediaItem?.toPlaybackQueueItem() ?: return
        val key = item.contentUri.ifBlank { item.mediaId }
        if (key == lastItemKey && document === lastDocument) return
        lastItemKey = key
        lastDocument = document
        runCatching {
            active.player.setSong(buildSong(item, document, player.duration))
        }
        publishDisplay(settings)
        publishPlaybackState(player)
    }

    private fun publishDisplay(settings: AppSettings) {
        val active = provider ?: return
        if (lastDisplayTranslation != settings.showLyricsTranslation) {
            lastDisplayTranslation = settings.showLyricsTranslation
            runCatching { active.player.setDisplayTranslation(settings.showLyricsTranslation) }
        }
        if (lastDisplayRoma != settings.showLyricsRomanization) {
            lastDisplayRoma = settings.showLyricsRomanization
            runCatching { active.player.setDisplayRoma(settings.showLyricsRomanization) }
        }
    }

    private fun publishPlaybackState(player: Player) {
        val active = provider ?: return
        val playing = player.playWhenReady
        val state = if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val position = player.currentPosition.coerceAtLeast(0L)
        val speed = player.playbackParameters.speed
        val key = "${player.currentMediaItemIndex}|$state|$position|$speed"
        if (key == lastPlaybackStateKey) return
        lastPlaybackStateKey = key
        val playbackState = PlaybackState.Builder()
            .setState(state, position, speed, SystemClock.elapsedRealtime())
            .build()
        runCatching { active.player.setPlaybackState(playbackState) }
    }

    private fun buildSong(item: PlaybackQueueItem, document: LyricsDocument?, fallbackDuration: Long): Song {
        val lines = document?.lines?.mapIndexedNotNull { index, line ->
            if (line.isBackground || line.displayText.isBlank()) return@mapIndexedNotNull null
            val words = line.words.takeIf { it.isNotEmpty() }?.map { word ->
                LyriconWord(
                    begin = word.startTimeMs,
                    end = word.endTimeMs,
                    text = word.text + if (word.hasTrailingSpace) " " else "",
                )
            }
            RichLyricLine(
                begin = line.startTimeMs,
                end = line.endTimeMs,
                text = line.displayText,
                words = words,
                translation = line.translations.firstOrNull()?.text ?: line.translation,
                roma = line.romanizations.joinToString("\n") { it.text }
                    .takeIf { it.isNotBlank() } ?: line.romanization,
                isAlignedRight = document.lineAlignment(index) == LyricAlignment.END,
            )
        }
        return Song(
            id = item.mediaId.ifBlank { item.contentUri },
            name = item.title,
            artist = item.artist,
            duration = item.durationMs.takeIf { it > 0L } ?: fallbackDuration.coerceAtLeast(0L),
            lyrics = lines,
        )
    }
}
