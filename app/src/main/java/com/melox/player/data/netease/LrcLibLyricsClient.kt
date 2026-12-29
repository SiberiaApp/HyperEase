package com.melox.player.data.netease

import com.melox.player.model.LyricsDocument
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

internal object LrcLibLyricsClient {
    private const val GET = "https://lrclib.net/api/get"
    private const val SEARCH = "https://lrclib.net/api/search"
    private val HTTP = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    fun fetchBestLyrics(
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
    ): LyricsDocument? {
        if (title.isBlank() || artist.isBlank() || durationMs <= 0L) return null
        val firstArtist = artist.substringBefore('/').substringBefore('、').substringBefore('&').trim()
        val exactUrl = buildString {
            append(GET)
            append("?track_name=").append(enc(title))
            append("&artist_name=").append(enc(firstArtist.ifBlank { artist }))
            append("&album_name=").append(enc(album))
            append("&duration=").append(((durationMs + 500L) / 1_000L).toString())
        }
        getJsonObject(exactUrl)?.let { synced(it, durationMs) }?.let { return it }

        val searchUrl = "$SEARCH?track_name=${enc(title)}&artist_name=${enc(firstArtist.ifBlank { artist })}"
        val array = getJsonArray(searchUrl) ?: return null
        data class Candidate(val item: JSONObject, val match: LyricSearchCandidate)
        val candidates = buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                add(
                    Candidate(
                        item,
                        LyricSearchCandidate(
                            id = item.optLong("id").toString(),
                            title = item.optString("trackName"),
                            artist = item.optString("artistName"),
                            album = item.optString("albumName"),
                            durationMs = (item.optDouble("duration", 0.0) * 1_000.0).toLong(),
                        ),
                    ),
                )
            }
        }
        val best = bestLyricCandidate(
            candidates.map { it.match },
            title,
            artist,
            album,
            durationMs,
        ) ?: return null
        return candidates.firstOrNull { it.match.id == best.id }?.let { synced(it.item, durationMs) }
    }

    private fun synced(item: JSONObject, durationMs: Long): LyricsDocument? {
        if (item.optBoolean("instrumental", false)) return null
        val body = item.optString("syncedLyrics").takeIf { it.isNotBlank() } ?: return null
        return parseNetEaseLrcAsDocument(body, durationMs)
    }

    private fun getJsonObject(url: String): JSONObject? = runCatching {
        val text = getText(url) ?: return@runCatching null
        JSONObject(text)
    }.getOrNull()

    private fun getJsonArray(url: String): JSONArray? = runCatching {
        val text = getText(url) ?: return@runCatching null
        JSONArray(text)
    }.getOrNull()

    private fun getText(url: String): String? = runCatching {
        val request = Request.Builder().url(url)
            .header("User-Agent", "HyperEase/1.0")
            .build()
        HTTP.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            response.body?.string()
        }
    }.getOrNull()

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
