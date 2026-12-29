package com.melox.player.data.netease

import com.melox.player.data.lyrics.LyricsParser
import com.melox.player.model.LyricAuxiliaryText
import com.melox.player.model.LyricsDocument
import com.melox.player.model.LyricsSource
import java.util.Locale
import kotlin.math.abs

private val yrcLine = Regex("""^\[(\d+),(\d+)](.*)$""")
private val yrcWordToken = Regex("""\((\d+),(\d+),\d+\)""")

/** Converts NetEase YRC word-timed lyrics into enhanced LRC understood by Melox's parser. */
internal fun parseNetEaseYrcAsDocument(yrc: String, durationMs: Long): LyricsDocument? {
    val enhanced = yrcToEnhancedLrc(yrc) ?: return null
    return LyricsParser.parse(
        raw = enhanced,
        source = LyricsSource.SIDECAR,
        durationMs = durationMs,
    )
}

internal fun parseNetEaseLrcAsDocument(lrc: String, durationMs: Long): LyricsDocument? =
    LyricsParser.parse(
        raw = lrc,
        source = LyricsSource.SIDECAR,
        durationMs = durationMs,
    )

private fun yrcToEnhancedLrc(yrc: String): String? {
    val output = StringBuilder()
    for (rawLine in yrc.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("{")) continue
        val lineMatch = yrcLine.matchEntire(line) ?: continue
        val lineStart = lineMatch.groupValues[1].toLongOrNull() ?: continue
        val payload = lineMatch.groupValues[3]
        data class Word(val startMs: Long, val text: String)
        val words = mutableListOf<Word>()
        var cursor = 0
        while (cursor < payload.length) {
            val match = yrcWordToken.find(payload, cursor) ?: break
            val startMs = match.groupValues[1].toLongOrNull() ?: lineStart
            val textStart = match.range.last + 1
            val next = yrcWordToken.find(payload, textStart)
            val textEnd = next?.range?.first ?: payload.length
            val text = payload.substring(textStart, textEnd)
            if (text.isNotEmpty()) words.add(Word(startMs, text))
            cursor = textEnd
        }
        if (words.isEmpty()) continue
        val absolute = words.first().startMs >= lineStart
        output.append('[').append(timestamp(lineStart)).append(']')
        words.forEach { word ->
            val startMs = if (absolute) word.startMs else lineStart + word.startMs
            output.append('<').append(timestamp(startMs)).append('>').append(word.text)
        }
        output.append('\n')
    }
    return output.toString().takeIf { it.isNotBlank() }
}

private fun timestamp(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val minutes = safe / 60_000L
    val seconds = (safe % 60_000L) / 1_000L
    val millis = safe % 1_000L
    return String.format(Locale.US, "%02d:%02d.%03d", minutes, seconds, millis)
}

internal fun attachNetEaseLyricsAuxiliary(
    base: LyricsDocument,
    translationLrc: String?,
    romanizationLrc: String?,
    durationMs: Long,
): LyricsDocument {
    if (translationLrc.isNullOrBlank() && romanizationLrc.isNullOrBlank()) return base
    val translation = translationLrc?.takeIf(String::isNotBlank)?.let {
        LyricsParser.parse(it, LyricsSource.SIDECAR, durationMs = durationMs)
    }
    val romanization = romanizationLrc?.takeIf(String::isNotBlank)?.let {
        LyricsParser.parse(it, LyricsSource.SIDECAR, durationMs = durationMs)
    }
    if (translation == null && romanization == null) return base

    fun nearest(lines: List<com.melox.player.model.LyricLine>, timeMs: Long): String? =
        lines.minByOrNull { abs(it.startTimeMs - timeMs) }
            ?.takeIf { abs(it.startTimeMs - timeMs) <= 120L }
            ?.displayText
            ?.takeIf(String::isNotBlank)

    return base.copy(
        lines = base.lines.map { line ->
            val translated = translation?.lines?.let { nearest(it, line.startTimeMs) }
            val romanized = romanization?.lines?.let { nearest(it, line.startTimeMs) }
            line.copy(
                translation = translated ?: line.translation,
                romanizations = if (romanized != null) {
                    listOf(LyricAuxiliaryText(text = romanized))
                } else {
                    line.romanizations
                },
                translations = if (translated != null) {
                    listOf(LyricAuxiliaryText(text = translated))
                } else {
                    line.translations
                },
            )
        },
    )
}

private fun lyricsCoverage(document: LyricsDocument): Long {
    val lines = document.lines
    if (lines.isEmpty()) return 0L
    val start = lines.minOf { it.startTimeMs }
    val end = lines.maxOf { maxOf(it.endTimeMs, it.startTimeMs + 1_000L) }
    return (end - start).coerceAtLeast(0L)
}

internal fun chooseBestNetEaseLyrics(
    amll: LyricsDocument?,
    yrc: LyricsDocument?,
    qqQrc: LyricsDocument?,
    lrc: LyricsDocument?,
    qqLrc: LyricsDocument?,
): LyricsDocument? {
    val candidates = buildList {
        amll?.let { add(it to 5) }
        yrc?.let { add(it to 4) }
        qqQrc?.let { add(it to 3) }
        lrc?.let { add(it to 2) }
        qqLrc?.let { add(it to 1) }
    }
    if (candidates.isEmpty()) return null
    val coverage = candidates.associate { (document, _) -> document to lyricsCoverage(document) }
    val bestCoverage = coverage.values.maxOrNull() ?: 0L
    val complete = if (bestCoverage <= 0L) {
        candidates
    } else {
        candidates.filter { (document, _) ->
            (coverage[document] ?: 0L) * 100L >= bestCoverage * 68L
        }.ifEmpty { candidates }
    }
    return complete.maxWithOrNull(
        compareBy<Pair<LyricsDocument, Int>>(
            { (document, _) -> document.lines.any { it.hasWordTiming } },
            { (_, rank) -> rank },
            { (document, _) -> document.lines.size },
        ),
    )?.first
}
