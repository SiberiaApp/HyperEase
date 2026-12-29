package com.melox.player.data.netease

import android.util.Base64
import com.melox.player.data.lyrics.LyricsParser
import com.melox.player.model.LyricsDocument
import com.melox.player.model.LyricsSource
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal data class QQLyricSearchCandidate(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
)

internal data class QQLyricPayload(
    val lyric: String,
    val translation: String?,
    val romanization: String?,
    val qrc: Boolean,
)

internal object QQMusicLyricsClient {
    private const val ENDPOINT = "https://u.y.qq.com/cgi-bin/musicu.fcg"
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    private val qrcLine = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val qrcToken = Regex("""([^()]*)\((\d+),(\d+)\)""")

    fun fetchBestLyrics(
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
    ): Pair<LyricsDocument?, LyricsDocument?>? {
        if (title.isBlank() || artist.isBlank()) return null
        val candidates = search("$title $artist")
            .ifEmpty { search(title) }
        val best = candidates.mapNotNull { candidate ->
            recordingScore(title, artist, album, durationMs, candidate)?.let { score ->
                Triple(candidate, score, score.primaryMatch)
            }
        }.sortedWith(
            compareByDescending<Triple<QQLyricSearchCandidate, CandidateScore, Boolean>> { it.second.total }
                .thenByDescending { it.third }
                .thenBy { abs(it.first.durationMs - durationMs) }
        ).firstOrNull()?.first ?: return null
        val qrcPayload = fetchLyricPayload(best, wordTimed = true)
        val qrcDocument = qrcPayload?.let { parseQrcPayload(it, best.durationMs) }
        if (qrcDocument != null && qrcDocument.lines.any { it.hasWordTiming }) {
            return qrcDocument to null
        }
        val lrcPayload = fetchLyricPayload(best, wordTimed = false)
        val lrcDocument = lrcPayload?.let { parseLrcPayload(it, best.durationMs) }
        return lrcDocument to null
    }

    private data class CandidateScore(val total: Int, val primaryMatch: Boolean)

    private fun recordingScore(
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        candidate: QQLyricSearchCandidate,
    ): CandidateScore? {
        if (candidate.id <= 0L) return null
        val titleNormalized = normalizeText(title)
        val candidateTitle = normalizeText(candidate.title)
        if (titleNormalized.isBlank() || candidateTitle.isBlank()) return null
        val titleSim = titleSimilarity(titleNormalized, candidateTitle)
        if (titleSim < 0.72) return null
        val titleScore = when {
            titleNormalized == candidateTitle -> 40
            titleNormalized in candidateTitle || candidateTitle in titleNormalized -> 32
            titleSim >= 0.9 -> 30
            titleSim >= 0.8 -> 24
            else -> 16
        }
        val originArtists = splitArtists(artist).map(::normalizeText).filter(String::isNotBlank)
        val candidateArtists = splitArtists(candidate.artist).map(::normalizeText).filter(String::isNotBlank)
        if (originArtists.isEmpty() || candidateArtists.isEmpty()) return null
        if (originArtists.none { a -> candidateArtists.any { it == a || it.contains(a) || a.contains(it) } }) {
            return null
        }
        val primaryMatch = originArtists.first().let { a ->
            candidateArtists.any { it == a || it.contains(a) || a.contains(it) }
        }
        val artistScore = if (primaryMatch) 25 else 12
        val albumNormalized = normalizeText(album)
        val candidateAlbum = normalizeText(candidate.album)
        val albumScore = when {
            albumNormalized.isNotBlank() && albumNormalized == candidateAlbum -> 15
            albumNormalized.isNotBlank() && candidateAlbum.isNotBlank() &&
                (albumNormalized in candidateAlbum || candidateAlbum in albumNormalized) -> 10
            else -> 0
        }
        val timingScore = if (durationMs > 0 && candidate.durationMs > 0) {
            val delta = abs(durationMs - candidate.durationMs)
            val tolerance = (durationMs / 40L).coerceIn(1_200L, 8_000L)
            if (delta > tolerance) return null
            when {
                delta <= 1_000L -> 8
                delta <= 4_000L -> 5
                else -> 0
            }
        } else 0
        return CandidateScore(titleScore + artistScore + albumScore + timingScore, primaryMatch)
    }

    private fun titleSimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isBlank() || b.isBlank()) return 0.0
        val longer = maxOf(a.length, b.length)
        val common = longestCommonSubsequence(a, b)
        return common.toDouble() / longer
    }

    private fun longestCommonSubsequence(a: String, b: String): Int {
        val dp = IntArray(b.length + 1)
        for (ca in a) {
            var previous = 0
            for (j in 1..b.length) {
                val temp = dp[j]
                dp[j] = if (ca == b[j - 1]) previous + 1 else maxOf(dp[j], dp[j - 1])
                previous = temp
            }
        }
        return dp[b.length]
    }

    private fun splitArtists(value: String): List<String> =
        value.split(Regex("""\s*[/,&、]\s*""")).map(String::trim).filter(String::isNotBlank)

    private fun normalizeText(value: String): String =
        value.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private fun search(keyword: String): List<QQLyricSearchCandidate> {
        val header = jsonComm()
        val param = JSONObject().apply {
            put("query", keyword)
            put("search_type", 0)
            put("page_num", 1)
            put("num_per_page", 20)
            put("highlight", 0)
            put("nqc_flag", 0)
            put("page_id", 1)
            put("grp", 1)
        }
        val request = JSONObject().apply {
            put("method", "DoSearchForQQMusicMobile")
            put("module", "music.search.SearchCgiService")
            put("param", param)
        }
        val body = JSONObject().apply {
            put("comm", header)
            put("request", request)
        }
        val response = post(body) ?: return emptyList()
        val list = response.optJSONObject("request")
            ?.optJSONObject("data")
            ?.optJSONObject("body")
            ?.optJSONArray("item_song")
            ?: return emptyList()
        return buildList {
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                val id = item.optLong("id").takeIf { it > 0L } ?: continue
                val title = item.optString("name").ifBlank { item.optString("title") }
                if (title.isBlank()) continue
                val singers = item.optJSONArray("singer") ?: item.optJSONArray("singers")
                val artist = (0 until (singers?.length() ?: 0)).mapNotNull { index ->
                    singers?.optJSONObject(index)?.optString("name")?.takeIf { it.isNotBlank() }
                }.joinToString(" / ")
                val album = item.optJSONObject("album")?.optString("name")
                    ?: item.optJSONObject("album")?.optString("title")
                    ?: ""
                add(
                    QQLyricSearchCandidate(
                        id = id,
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = item.optLong("interval").coerceAtLeast(0L) * 1_000L,
                    ),
                )
            }
        }
    }

    private fun fetchLyricPayload(candidate: QQLyricSearchCandidate, wordTimed: Boolean): QQLyricPayload? {
        val param = JSONObject().apply {
            put("albumName", base64(candidate.album))
            put("crypt", 1)
            put("ct", 19)
            put("cv", 2111)
            put("interval", candidate.durationMs / 1_000L)
            put("lrc_t", 0)
            put("qrc", if (wordTimed) 1 else 0)
            put("qrc_t", 0)
            put("roma", 1)
            put("roma_t", 0)
            put("singerName", base64(candidate.artist))
            put("songID", candidate.id)
            put("songName", base64(candidate.title))
            put("trans", 1)
            put("trans_t", 0)
            put("type", 0)
        }
        val request = JSONObject().apply {
            put("method", "GetPlayLyricInfo")
            put("module", "music.musichallSong.PlayLyricInfo")
            put("param", param)
        }
        val body = JSONObject().apply {
            put("comm", jsonComm())
            put("music.musichallSong.PlayLyricInfo.GetPlayLyricInfo", request)
        }
        val response = post(body) ?: return null
        val data = response.optJSONObject("music.musichallSong.PlayLyricInfo.GetPlayLyricInfo")
            ?.optJSONObject("data")
            ?: return null
        val rawLyric = data.optString("lyric")
        val lyric = decodeQrc(rawLyric)
        if (lyric.isBlank()) return null
        val translation = decodeQrc(data.optString("trans")).takeIf { it.isNotBlank() }
        val romanization = decodeQrc(data.optString("roma")).takeIf { it.isNotBlank() }
        return QQLyricPayload(lyric, translation, romanization, wordTimed)
    }

    private fun decodeQrc(value: String): String {
        if (value.isBlank()) return ""
        return if (value.trimStart().startsWith("[")) value else QRCUtils.decodeLyric(value, false)
    }

    private fun parseQrcPayload(payload: QQLyricPayload, durationMs: Long): LyricsDocument? {
        val document = parseQrcAsDocument(payload.lyric, durationMs) ?: return null
        return attachNetEaseLyricsAuxiliary(document, payload.translation, payload.romanization, durationMs)
    }

    private fun parseLrcPayload(payload: QQLyricPayload, durationMs: Long): LyricsDocument? {
        val document = LyricsParser.parse(payload.lyric, LyricsSource.SIDECAR, durationMs = durationMs) ?: return null
        return attachNetEaseLyricsAuxiliary(document, payload.translation, payload.romanization, durationMs)
    }

    private fun parseQrcAsDocument(qrc: String, durationMs: Long): LyricsDocument? {
        val output = StringBuilder()
        for (rawLine in qrc.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("[ti:") || line.startsWith("[ar:") || line.startsWith("[al:") ||
                line.startsWith("[by:") || line.startsWith("[offset:")
            ) {
                continue
            }
            val lineMatch = qrcLine.matchEntire(line) ?: continue
            val lineStart = lineMatch.groupValues[1].toLongOrNull() ?: continue
            val payload = lineMatch.groupValues[3]
            val tokens = qrcToken.findAll(payload).mapNotNull { match ->
                val text = match.groupValues[1]
                val start = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
                val duration = match.groupValues[3].toLongOrNull() ?: 0L
                if (text.isBlank() && duration <= 0L) null else text to start
            }.toList()
            if (tokens.isEmpty()) continue
            val absolute = tokens.first().second >= lineStart
            output.append('[').append(timestamp(lineStart)).append(']')
            tokens.forEach { (text, start) ->
                val wordStart = if (absolute) start else lineStart + start
                output.append('<').append(timestamp(wordStart)).append('>').append(text)
            }
            output.append('\n')
        }
        if (output.isBlank()) return null
        return LyricsParser.parse(
            raw = output.toString(),
            source = LyricsSource.SIDECAR,
            durationMs = durationMs,
        )
    }

    private fun timestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        return String.format(
            Locale.US,
            "%02d:%02d.%03d",
            safe / 60_000L,
            (safe % 60_000L) / 1_000L,
            safe % 1_000L,
        )
    }

    private fun base64(value: String): String =
        Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    private fun post(body: JSONObject): JSONObject? = runCatching {
        val request = Request.Builder()
            .url(ENDPOINT)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/91.0.4472.164 Safari/537.36")
            .header("Referer", "https://y.qq.com/")
            .post(body.toString().toRequestBody(jsonType))
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val text = response.body?.string() ?: return@use null
            JSONObject(text)
        }
    }.getOrNull()

    private fun jsonComm(): JSONObject = JSONObject().apply {
        put("ct", 11)
        put("cv", "1003006")
        put("v", "1003006")
        put("os_ver", "15")
        put("phonetype", "24122RKC7C")
        put("tmeAppID", "qqmusiclight")
        put("nettype", "NETWORK_WIFI")
        put("udid", "0")
    }
}
