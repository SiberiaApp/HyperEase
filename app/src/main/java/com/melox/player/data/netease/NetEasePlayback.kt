package com.melox.player.data.netease

import com.melox.player.R
import com.melox.player.model.MusicTrack
import com.melox.player.model.PlaybackQueueItem
import java.net.URLDecoder
import java.net.URLEncoder
import java.io.IOException

internal enum class NetEaseQuality(val level: String, val title: Int) {
    STANDARD("standard", R.string.ncm_standard),
    HIGHER("higher", R.string.ncm_higher),
    EXHIGH("exhigh", R.string.ncm_exhigh),
    LOSSLESS("lossless", R.string.ncm_lossless),
    HIRES("hires", R.string.ncm_hires),
    SURROUND("jyeffect", R.string.ncm_surround),
    SPATIAL("sky", R.string.ncm_spatial),
    MASTER("jymaster", R.string.ncm_master),
    DOLBY("dolby", R.string.ncm_dolby);

    companion object {
        fun from(level: String?) = entries.firstOrNull { it.level == level }
    }
}

internal data class CloudStream(
    val url: String, val quality: NetEaseQuality?, val bitrate: Int,
    val expiresAt: Long, val trial: Boolean,
    val type: String? = null, val sizeBytes: Long? = null,
)

internal class TrackUnavailable : IOException("No playable NetEase stream")

internal fun reportedQuality(level: String?, bitrate: Int, type: String): NetEaseQuality? =
    NetEaseQuality.from(level) ?: when {
        type.equals("flac", true) -> NetEaseQuality.LOSSLESS
        bitrate >= 300000 -> NetEaseQuality.EXHIGH
        bitrate >= 180000 -> NetEaseQuality.HIGHER
        bitrate > 0 -> NetEaseQuality.STANDARD
        else -> null
    }

private const val PREFIX = "netease://song/"

internal fun netEaseId(uri: String?): Long? {
    if (uri == null || !uri.startsWith(PREFIX)) return null
    return uri.substringAfter(PREFIX).substringBefore('?').toLongOrNull()?.takeIf { it > 0 }
}

// Persist public cover metadata with the queue, never signed playback URLs or account data.
private val coverHost = Regex("https?://[a-zA-Z0-9.-]+\\.music\\.126\\.net/[^\\s]+")
private fun queryValue(uri: String, key: String): String? {
    if (netEaseId(uri) == null) return null
    val encoded = uri.substringAfter('?', "").substringBefore('#').splitToSequence('&')
        .firstOrNull { it.startsWith("$key=") }?.substringAfter('=') ?: return null
    return runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrNull()
}

internal fun netEaseAlbumId(uri: String): Long? = queryValue(uri, "albumId")?.toLongOrNull()?.takeIf { it > 0 }
internal fun netEaseArtistId(uri: String): Long? = queryValue(uri, "artistId")?.toLongOrNull()?.takeIf { it > 0 }
internal fun netEaseCover(uri: String): String? = queryValue(uri, "cover")?.takeIf(coverHost::matches)

internal fun NetEaseSong.asTrack(): MusicTrack {
    val cover = coverUrl?.takeIf(coverHost::matches)?.let { "?cover=" + URLEncoder.encode(it, "UTF-8") }.orEmpty()
    val entity = "${if (cover.isEmpty()) "?" else "&"}albumId=$albumId&artistId=$artistId"
    return MusicTrack(
        id = id, title = name, artist = artist, album = album, durationMs = durationMs,
        contentUri = "$PREFIX$id$cover$entity", fileName = name, dateAddedEpochSeconds = 0L,
        dateModifiedEpochSeconds = 0L, fileSizeBytes = 0L,
        titleSectionKey = name.trim().take(1).uppercase().ifBlank { "#" }, titleSortKey = name.lowercase(),
    )
}

internal fun PlaybackQueueItem.cloudSong(): NetEaseSong? {
    val id = netEaseId(contentUri)?.takeIf { it == trackId } ?: return null
    return NetEaseSong(id, title, artist.orEmpty(), album.orEmpty(), NetEaseArtworkRegistry.coverUrlFor(contentUri), durationMs,
        albumId = netEaseAlbumId(contentUri) ?: 0L, artistId = netEaseArtistId(contentUri) ?: 0L)
}

internal data class CloudQueue(val songs: List<NetEaseSong>, val index: Int)

internal fun cloudQueue(source: List<NetEaseSong>, selected: NetEaseSong): CloudQueue {
    val songs = source.distinctBy { it.id }
    val index = songs.indexOfFirst { it.id == selected.id }
    return if (index >= 0) CloudQueue(songs, index) else CloudQueue(listOf(selected), 0)
}
