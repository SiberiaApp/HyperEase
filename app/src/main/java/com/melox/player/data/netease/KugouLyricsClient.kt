package com.melox.player.data.netease

import android.util.Base64
import com.melox.player.model.LyricLine
import com.melox.player.model.LyricWord
import com.melox.player.model.LyricsDocument
import com.melox.player.model.LyricsFormat
import com.melox.player.model.LyricsSource
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.InflaterInputStream
import kotlin.math.max

internal object KugouLyricsClient {
    private const val SONGS =
        "https://mobileservice.kugou.com/api/v3/search/song?version=9108&plat=0&pagesize=8&showtype=0&keyword=%s"
    private const val BY_HASH =
        "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&hash=%s"
    private const val BY_NAME =
        "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&duration=%d&keyword=%s"
    private const val FILE =
        "https://lyrics.kugou.com/download?fmt=%s&charset=utf8&client=pc&ver=1&id=%s&accesskey=%s"
    private val KRC_KEY = byteArrayOf(
        64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45,
        -50, -46, 110, 105,
    )
    private val HTTP = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()
    private val KRC_LINE = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val KRC_WORD = Regex("""<(-?\d+),(-?\d+),\d+>([^<]*)""")

    fun fetchBestLyrics(
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
    ): LyricsDocument? {
        if (title.isBlank() || durationMs <= 0L) return null
        val terms = "$title $artist".trim()
        if (terms.isBlank()) return null
        val encoded = java.net.URLEncoder.encode(terms, "UTF-8")
        val songsJson = getText(String.format(SONGS, encoded)) ?: return null
        val info = runCatching {
            JSONObject(songsJson).optJSONObject("data")?.optJSONArray("info")
        }.getOrNull()
        val hashCandidate = if (info != null) {
            buildList {
                for (index in 0 until info.length()) {
                    val item = info.optJSONObject(index) ?: continue
                    val hash = item.optString("hash")
                    if (hash.isBlank()) continue
                    add(
                        LyricSearchCandidate(
                            id = hash,
                            title = cleanKugouName(item.optString("songname")),
                            artist = cleanKugouName(item.optString("singername")),
                            album = cleanKugouName(item.optString("album_name")),
                            durationMs = normalizeDuration(item.optLong("duration")),
                        ),
                    )
                }
            }
        } else {
            emptyList()
        }
        val matchedHash = bestLyricCandidate(hashCandidate, title, artist, album, durationMs)?.id
        var result = if (matchedHash != null) {
            fetchFromLyricSearch(String.format(BY_HASH, matchedHash), null, title, artist, album, durationMs)
        } else {
            null
        }
        if (result == null) {
            result = fetchFromLyricSearch(
                String.format(BY_NAME, durationMs, encoded),
                LyricSearchCandidate("", title, artist, album, durationMs),
                title,
                artist,
                album,
                durationMs,
            )
        }
        return result
    }

    private fun fetchFromLyricSearch(
        url: String,
        expected: LyricSearchCandidate?,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
    ): LyricsDocument? {
        val text = getText(url) ?: return null
        val candidates = runCatching {
            JSONObject(text).optJSONArray("candidates")
        }.getOrNull() ?: return null
        data class KugouCandidate(val id: Long, val accessKey: String, val durationMs: Long)
        val parsed = buildList {
            for (index in 0 until candidates.length()) {
                val item = candidates.optJSONObject(index) ?: continue
                val id = item.optLong("id")
                val key = item.optString("accesskey")
                if (id <= 0L || key.isBlank()) continue
                val candidateDuration = normalizeDuration(item.optLong("duration"))
                if (
                    expected != null &&
                    !matchesKugouCandidate(
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = durationMs,
                        candidateTitle = item.optString("song"),
                        candidateArtist = item.optString("singer"),
                        candidateDuration = candidateDuration,
                    )
                ) {
                    continue
                }
                add(KugouCandidate(id, key, candidateDuration))
            }
        }
        if (parsed.isEmpty()) return null
        for (candidate in parsed) {
            val krc = download(candidate.id, candidate.accessKey, "krc")
            if (krc != null) {
                parseKugouKrc(krc, durationMs)?.let { return it }
            }
            val lrc = download(candidate.id, candidate.accessKey, "lrc")
            if (lrc != null) {
                parseNetEaseLrcAsDocument(lrc, durationMs)?.let { return it }
            }
        }
        return null
    }

    private fun matchesKugouCandidate(
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        candidateTitle: String,
        candidateArtist: String,
        candidateDuration: Long,
    ): Boolean {
        if (candidateTitle.isBlank() || candidateArtist.isBlank()) return false
        // Reuse the common matcher on a one-item list; rejecting wrong versions is mandatory here.
        return bestLyricCandidate(
            listOf(
                LyricSearchCandidate(
                    id = "candidate",
                    title = cleanKugouName(candidateTitle),
                    artist = cleanKugouName(candidateArtist),
                    album = album,
                    durationMs = candidateDuration,
                ),
            ),
            title,
            artist,
            album,
            durationMs,
        ) != null
    }

    private fun download(id: Long, accessKey: String, format: String): String? {
        val json = getText(String.format(FILE, format, id, accessKey)) ?: return null
        val content = runCatching { JSONObject(json).optString("content") }.getOrNull() ?: return null
        if (content.isBlank()) return null
        val bytes = runCatching { Base64.decode(content, Base64.DEFAULT) }.getOrNull() ?: return null
        return if (format == "krc") decodeKrc(bytes) else runCatching {
            String(bytes, Charsets.UTF_8).takeIf { it.contains("[") }
        }.getOrNull()
    }

    private fun decodeKrc(bytes: ByteArray): String? {
        if (bytes.size <= 4 || bytes[0] != 'k'.code.toByte() || bytes[1] != 'r'.code.toByte() ||
            bytes[2] != 'c'.code.toByte()
        ) {
            return null
        }
        val out = ByteArray(bytes.size - 4)
        for (index in out.indices) {
            out[index] = (bytes[index + 4].toInt() xor KRC_KEY[index % KRC_KEY.size].toInt()).toByte()
        }
        return runCatching {
            InflaterInputStream(ByteArrayInputStream(out)).use { stream ->
                val result = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    result.write(buffer, 0, read)
                    if (result.size() > 4 * 1024 * 1024) return@use null
                }
                String(result.toByteArray(), Charsets.UTF_8)
            }
        }.getOrNull()
    }

    private fun parseKugouKrc(raw: String, durationMs: Long): LyricsDocument? {
        data class Row(val begin: Long, val end: Long, val text: String, val words: List<LyricWord>)
        val rows = mutableListOf<Row>()
        for (rawLine in raw.lineSequence()) {
            val line = rawLine.trimEnd()
            if (line.startsWith("[language:") || line.isBlank()) continue
            val match = KRC_LINE.matchEntire(line) ?: continue
            val begin = match.groupValues[1].toLongOrNull() ?: continue
            val lineDuration = match.groupValues[2].toLongOrNull() ?: 0L
            val payload = match.groupValues[3]
            val words = mutableListOf<LyricWord>()
            val joined = StringBuilder()
            val matches = KRC_WORD.findAll(payload).toList()
            if (matches.isEmpty()) {
                val text = payload.trim()
                if (text.isNotEmpty()) rows.add(Row(begin, 0L, text, emptyList()))
                continue
            }
            for (marker in matches) {
                val text = marker.groupValues[3]
                joined.append(text)
                val offset = marker.groupValues[1].toLongOrNull() ?: continue
                val length = marker.groupValues[2].toLongOrNull() ?: continue
                if (length <= 0L) continue
                val start = begin + offset
                if (text.isBlank()) {
                    if (text.isNotEmpty() && words.isNotEmpty()) {
                        val previous = words.removeAt(words.lastIndex)
                        words.add(previous.copy(text = previous.text + text))
                    }
                    continue
                }
                words.add(
                    LyricWord(
                        startTimeMs = start,
                        endTimeMs = start + length,
                        text = text,
                        hasTrailingSpace = false,
                    ),
                )
            }
            if (words.isNotEmpty() || joined.isNotBlank()) {
                rows.add(
                    Row(
                        begin = begin,
                        end = if (lineDuration > 0) begin + lineDuration else words.maxOfOrNull { it.endTimeMs } ?: 0L,
                        text = joined.toString().trim(),
                        words = words,
                    ),
                )
            }
        }
        if (rows.isEmpty()) return null
        val lines = rows.mapIndexed { index, row ->
            val nextStart = rows.getOrNull(index + 1)?.begin
            val fallbackEnd = nextStart ?: if (durationMs > row.begin) durationMs else row.begin + 5_000L
            val end = if (row.end > row.begin) row.end else fallbackEnd
            LyricLine(
                agent = "main",
                startTimeMs = row.begin,
                endTimeMs = max(row.begin + 1L, end),
                text = row.text,
                words = row.words,
                translation = null,
            )
        }
        return LyricsDocument(
            lines = lines,
            format = LyricsFormat.LRC,
            source = LyricsSource.SIDECAR,
        )
    }

    private fun cleanKugouName(value: String): String =
        value.replace("<em>", "").replace("</em>", "").trim()

    private fun normalizeDuration(value: Long): Long =
        if (value in 1L..9_999L) value * 1_000L else value.coerceAtLeast(0L)

    private fun getText(url: String): String? = runCatching {
        val request = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0")
            .header("Accept-Encoding", "identity")
            .build()
        HTTP.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            response.body?.string()
        }
    }.getOrNull()
}
