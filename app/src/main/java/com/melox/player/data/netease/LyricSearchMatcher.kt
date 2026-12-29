package com.melox.player.data.netease

import kotlin.math.abs
import java.util.Locale

internal data class LyricSearchCandidate(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val extra: String? = null,
)

private val lyricBracket = Regex("""[\(（\[【].*?[\)）\]】]""")

internal fun normalizeLyricText(value: String): String =
    value.lowercase(Locale.ROOT)
        .replace(lyricBracket, " ")
        .replace(Regex("""\b(feat|ft)\.?\s+.*""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""[^\p{L}\p{N}]+"""), "")
        .trim()

private fun lyricContains(a: String, b: String): Boolean {
    if (a.isBlank() || b.isBlank()) return false
    return a == b || a.contains(b) || b.contains(a)
}

private fun diceCoefficient(a: String, b: String): Double {
    if (a == b) return 1.0
    if (a.length < 2 || b.length < 2) return 0.0
    val counts = mutableMapOf<String, Int>()
    for (index in 0 until a.length - 1) {
        val gram = a.substring(index, index + 2)
        counts[gram] = (counts[gram] ?: 0) + 1
    }
    var overlap = 0
    for (index in 0 until b.length - 1) {
        val gram = b.substring(index, index + 2)
        val left = counts[gram] ?: continue
        if (left > 0) {
            overlap++
            counts[gram] = left - 1
        }
    }
    return 2.0 * overlap / ((a.length - 1) + (b.length - 1))
}

private fun artistMatches(wanted: String, got: String): Boolean {
    val a = normalizeLyricText(wanted)
    val b = normalizeLyricText(got)
    if (a.isBlank() || b.isBlank()) return false
    if (lyricContains(a, b)) return true
    val tokens = Regex("""[/,&、;|]+""").split(wanted.lowercase(Locale.ROOT))
        .map(::normalizeLyricText)
        .filter { it.length >= 2 }
    return tokens.any { token -> b.contains(token) }
}

/**
 * Pick a search result that is very likely the same recording. A title-only match is not enough:
 * lyric catalogues contain many covers, live versions and remixes with identical names.
 */
internal fun bestLyricCandidate(
    candidates: List<LyricSearchCandidate>,
    title: String,
    artist: String,
    album: String,
    durationMs: Long,
): LyricSearchCandidate? {
    val wantedTitle = normalizeLyricText(title)
    if (wantedTitle.isBlank()) return null
    val wantedAlbum = normalizeLyricText(album)
    var best: LyricSearchCandidate? = null
    var bestScore = Int.MIN_VALUE
    for (candidate in candidates) {
        if (candidate.id.isBlank()) continue
        val candidateTitle = normalizeLyricText(candidate.title)
        if (candidateTitle.isBlank()) continue
        val titleScore = when {
            candidateTitle == wantedTitle -> 60
            lyricContains(candidateTitle, wantedTitle) -> 42
            diceCoefficient(candidateTitle, wantedTitle) >= 0.72 -> 34
            else -> continue
        }
        val artistPresent = artist.isNotBlank() && candidate.artist.isNotBlank()
        val artistScore = when {
            !artistPresent -> 0
            artistMatches(artist, candidate.artist) -> 28
            else -> continue
        }
        val albumScore = if (
            wantedAlbum.isNotBlank() &&
            normalizeLyricText(candidate.album).let { it.isNotBlank() && (it.contains(wantedAlbum) || wantedAlbum.contains(it)) }
        ) {
            12
        } else {
            0
        }
        var durationScore = 0
        if (durationMs > 0L && candidate.durationMs > 0L) {
            val difference = abs(durationMs - candidate.durationMs)
            if (difference > 12_000L) continue
            durationScore = when {
                difference <= 2_000L -> 20
                difference <= 5_000L -> 12
                else -> 4
            }
        }
        val score = titleScore + artistScore + albumScore + durationScore
        if (score > bestScore) {
            bestScore = score
            best = candidate
        }
    }
    return best?.takeIf { bestScore >= 48 }
}
