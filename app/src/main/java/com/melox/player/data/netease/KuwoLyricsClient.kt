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
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.InflaterInputStream
import kotlin.math.max

internal object KuwoLyricsClient {
    private const val SEARCH_URL =
        "https://www.kuwo.cn/openapi/v1/www/search/searchMusicBykeyWord"
    private const val OPEN_LYRIC_URL =
        "https://www.kuwo.cn/openapi/v1/www/lyric/getlyric"
    private const val LRCX_URL = "https://newlyric.kuwo.cn/newlyric.lrc"
    private val KEY = "yeelion".toByteArray(Charsets.US_ASCII)
    private val HTTP = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()
    private val TIMESTAMP = Regex("""^\[(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?](.*)$""")
    private val WORD = Regex("""<(-?\d+),(-?\d+)>([^<]*)""")
    private val SCALE = Regex("""\[kuwo:([0-7]+)]""", RegexOption.IGNORE_CASE)

    fun fetchBestLyrics(
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
    ): LyricsDocument? {
        if (title.isBlank() || artist.isBlank()) return null
        var candidates = search("$title $artist")
        var best = bestLyricCandidate(candidates, title, artist, album, durationMs)
        if (best == null && album.isNotBlank()) {
            candidates = search("$title $album")
            best = bestLyricCandidate(candidates, title, artist, album, durationMs)
        }
        val rid = best?.id?.toLongOrNull() ?: return null
        val raw = runCatching { lrcx(rid) }.getOrNull()
            ?.takeIf { TIMESTAMP.containsMatchIn(it) }
            ?: runCatching { webLrc(rid) }.getOrNull()
            ?: return null
        return parse(raw, durationMs)
    }

    private fun search(keyword: String): List<LyricSearchCandidate> {
        val url = "$SEARCH_URL?key=${java.net.URLEncoder.encode(keyword, "UTF-8")}&pn=1&rn=20&httpsStatus=1"
        val text = getText(url) ?: return emptyList()
        val list = runCatching { JSONObject(text).optJSONObject("data")?.optJSONArray("list") }.getOrNull()
            ?: return emptyList()
        return buildList {
            for (index in 0 until list.length()) {
                val item = list.optJSONObject(index) ?: continue
                val rid = item.optLong("rid")
                if (rid <= 0L) continue
                add(
                    LyricSearchCandidate(
                        id = rid.toString(),
                        title = item.optString("name"),
                        artist = item.optString("artist"),
                        album = item.optString("album"),
                        durationMs = item.optLong("duration").coerceAtLeast(0L) * 1_000L,
                    ),
                )
            }
        }
    }

    private fun lrcx(rid: Long): String? {
        val request = "user=12345,web,web,web&requester=localhost&req=1&rid=MUSIC_$rid&lrcx=1"
        val encoded = Base64.encodeToString(xor(request.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        val response = getBytes("$LRCX_URL?$encoded", ua = "okhttp/3.10.0") ?: return null
        return decodeLrcx(response)
    }

    private fun decodeLrcx(response: ByteArray): String? {
        val prefix = "tp=content".toByteArray(Charsets.US_ASCII)
        if (response.size < prefix.size) return null
        for (index in prefix.indices) if (response[index] != prefix[index]) return null
        val separator = "\r\n\r\n".toByteArray(Charsets.US_ASCII)
        val headerEnd = indexOf(response, separator)
        if (headerEnd < 0) return null
        val payload = response.copyOfRange(headerEnd + separator.size, response.size)
        val inflated = runCatching {
            InflaterInputStream(ByteArrayInputStream(payload)).use { stream ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > 4 * 1024 * 1024) return@use null
                }
                out.toByteArray()
            }
        }.getOrNull() ?: return null
        val decoded = runCatching {
            Base64.decode(inflated.toString(Charsets.US_ASCII).trim(), Base64.DEFAULT)
        }.getOrNull() ?: return null
        return runCatching { String(xor(decoded), Charset.forName("GB18030")).trim() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    private fun webLrc(rid: Long): String? {
        val text = getText("$OPEN_LYRIC_URL?musicId=$rid&httpsStatus=1") ?: return null
        val list = runCatching {
            JSONObject(text).optJSONObject("data")?.optJSONArray("lrclist")
        }.getOrNull() ?: return null
        val output = StringBuilder()
        for (index in 0 until list.length()) {
            val item = list.optJSONObject(index) ?: continue
            val time = item.optString("time").toDoubleOrNull() ?: continue
            val ms = (time * 1000.0).toLong().coerceAtLeast(0L)
            output.append(
                String.format(
                    Locale.ROOT,
                    "[%02d:%02d.%03d]",
                    ms / 60_000L,
                    (ms / 1_000L) % 60L,
                    ms % 1_000L,
                ),
            ).append(item.optString("lineLyric")).append('\n')
        }
        return output.toString().takeIf { it.isNotBlank() }
    }

    private fun parse(raw: String, durationMs: Long): LyricsDocument? {
        val lrcx = parseLrcx(raw, durationMs)
        if (lrcx != null && lrcx.lines.any { it.hasWordTiming }) return lrcx
        return parseNetEaseLrcAsDocument(raw, durationMs) ?: lrcx
    }

    private fun parseLrcx(raw: String, durationMs: Long): LyricsDocument? {
        var beginDiv = 2L
        var durationDiv = 2L
        SCALE.find(raw)?.let { match ->
            val encoded = match.groupValues[1].toIntOrNull(8) ?: 0
            val begin = encoded / 10
            val duration = encoded % 10
            if (begin > 0 && duration > 0) {
                beginDiv = begin * 2L
                durationDiv = duration * 2L
            }
        }
        data class Row(
            val begin: Long,
            val end: Long,
            val text: String,
            val words: List<LyricWord>,
        )
        val rows = mutableListOf<Row>()
        for (line in raw.lineSequence()) {
            if (line.startsWith("[kuwo:") || line.isBlank()) continue
            val match = TIMESTAMP.matchEntire(line.trimEnd()) ?: continue
            val frac = match.groupValues[3]
            val fraction = when (frac.length) {
                1 -> (frac.toLongOrNull() ?: 0L) * 100L
                2 -> (frac.toLongOrNull() ?: 0L) * 10L
                3 -> frac.toLongOrNull() ?: 0L
                else -> 0L
            }
            val begin = match.groupValues[1].toLongOrNull()?.times(60_000L)
                ?.plus((match.groupValues[2].toLongOrNull() ?: 0L) * 1_000L)
                ?.plus(fraction) ?: continue
            val payload = match.groupValues[4]
            val markers = WORD.findAll(payload).toList()
            if (markers.isEmpty()) {
                val text = payload.trim()
                if (text.isNotEmpty()) rows.add(Row(begin, 0L, text, emptyList()))
                continue
            }
            if (markers.all { it.groupValues[1] == "0" && it.groupValues[2] == "0" }) {
                // Kuwo auxiliary lines (translation/romanisation) carry zero word markers.
                continue
            }
            val words = mutableListOf<LyricWord>()
            val joined = StringBuilder()
            for (marker in markers) {
                val text = marker.groupValues[3]
                joined.append(text)
                val first = marker.groupValues[1].toLongOrNull() ?: 0L
                val second = marker.groupValues[2].toLongOrNull() ?: 0L
                val relative = Math.floorDiv(first + second, beginDiv)
                val duration = Math.floorDiv(first - second, durationDiv)
                val start = begin + relative
                if (duration <= 0L || start < begin) continue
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
                        endTimeMs = start + duration,
                        text = text,
                        hasTrailingSpace = false,
                    ),
                )
            }
            if (words.isNotEmpty()) {
                val end = words.maxOf { it.endTimeMs }
                rows.add(Row(begin, end, joined.toString().trim(), words))
            } else if (joined.isNotBlank()) {
                rows.add(Row(begin, 0L, joined.toString().trim(), emptyList()))
            }
        }
        if (rows.isEmpty()) return null
        val lines = rows.mapIndexed { index, row ->
            val nextStart = rows.getOrNull(index + 1)?.begin
            val fallbackEnd = nextStart ?: if (durationMs > row.begin) durationMs else row.begin + 5_000L
            LyricLine(
                agent = "main",
                startTimeMs = row.begin,
                endTimeMs = max(row.begin + 1L, if (row.end > row.begin) row.end else fallbackEnd),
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

    private fun getText(url: String, ua: String = "Mozilla/5.0"): String? = runCatching {
        val request = Request.Builder().url(url)
            .header("User-Agent", ua)
            .header("Referer", "https://www.kuwo.cn/")
            .header("Accept-Encoding", "identity")
            .build()
        HTTP.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            response.body?.string()
        }
    }.getOrNull()

    private fun getBytes(url: String, ua: String): ByteArray? = runCatching {
        val request = Request.Builder().url(url)
            .header("User-Agent", ua)
            .header("Referer", "https://www.kuwo.cn/")
            .header("Accept-Encoding", "identity")
            .build()
        HTTP.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            response.body?.bytes()
        }
    }.getOrNull()

    private fun xor(value: ByteArray): ByteArray = ByteArray(value.size) { index ->
        (value[index].toInt() xor KEY[index % KEY.size].toInt()).toByte()
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (start in 0..haystack.size - needle.size) {
            for (offset in needle.indices) {
                if (haystack[start + offset] != needle[offset]) continue@outer
            }
            return start
        }
        return -1
    }
}
