package com.melox.player.data.netease

import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.text(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf(String::isNotBlank)

private fun JSONObject.count(key: String): Long? =
    if (isNull(key)) null else optLong(key, -1L).takeIf { it >= 0L }

private fun JSONObject.booleanOrNull(key: String): Boolean? =
    if (!has(key) || isNull(key)) null else optBoolean(key)

private fun JSONArray?.texts(): List<String> =
    (0 until (this?.length() ?: 0)).mapNotNull { this?.optString(it)?.takeIf(String::isNotBlank) }

internal fun parseArtistRefs(array: JSONArray?): List<NetEaseArtistRef> =
    (0 until (array?.length() ?: 0)).mapNotNull { index ->
        val artist = array?.optJSONObject(index) ?: return@mapNotNull null
        val id = artist.optLong("id").takeIf { it > 0L } ?: return@mapNotNull null
        NetEaseArtistRef(
            id = id, name = artist.text("name").orEmpty(),
            coverUrl = artist.text("picUrl") ?: artist.text("cover") ?: artist.text("img1v1Url"),
            aliases = artist.optJSONArray("alias").texts(),
        )
    }.distinctBy { it.id }

internal fun parseArtistDetailRef(id: Long, response: JSONObject): NetEaseArtistRef? {
    val data = response.optJSONObject("data") ?: response
    val artist = data.optJSONObject("artist") ?: response.optJSONObject("artist") ?: data
    val cover = artist.text("coverImgUrl")
        ?: artist.text("cover")
        ?: artist.text("picUrl")
        ?: artist.text("avatar")
        ?: artist.text("img1v1Url")
    val name = artist.text("name").orEmpty()
    if (name.isBlank() && cover == null) return null
    return NetEaseArtistRef(
        id = id,
        name = name,
        coverUrl = cover,
        aliases = artist.optJSONArray("alias").texts(),
    )
}

internal fun parseSongs(array: JSONArray?): List<NetEaseSong> =
    (0 until (array?.length() ?: 0)).mapNotNull { parseSong(array?.optJSONObject(it)) }

internal fun parseSong(song: JSONObject?): NetEaseSong? {
    song ?: return null
    val id = song.optLong("id").takeIf { it > 0L } ?: return null
    val artistArray = song.optJSONArray("ar")?.takeIf { it.length() > 0 } ?: song.optJSONArray("artists")
    val artists = parseArtistRefs(artistArray)
    val artistNames = (0 until (artistArray?.length() ?: 0)).mapNotNull {
        artistArray?.optJSONObject(it)?.text("name")
    }
    val album = song.optJSONObject("al") ?: song.optJSONObject("album")
    return NetEaseSong(
        id = id, name = song.text("name") ?: "未知歌曲",
        artist = artistNames.joinToString(" / ").ifBlank { "未知歌手" },
        album = album?.text("name") ?: "未知专辑", coverUrl = album?.text("picUrl"),
        durationMs = song.optLong("dt").takeIf { it > 0L } ?: song.optLong("duration").coerceAtLeast(0L),
        albumId = album?.optLong("id")?.takeIf { it > 0L } ?: 0L,
        artistId = artists.firstOrNull()?.id ?: 0L, artists = artists,
    )
}

internal fun parsePlaylists(array: JSONArray?): List<NetEasePlaylist> =
    (0 until (array?.length() ?: 0)).mapNotNull { index ->
        val item = array?.optJSONObject(index) ?: return@mapNotNull null
        val id = item.optLong("id").takeIf { it > 0L } ?: return@mapNotNull null
        val artistArray = item.optJSONArray("artists")
        val artistNames = (0 until (artistArray?.length() ?: 0)).mapNotNull {
            artistArray?.optJSONObject(it)?.text("name")
        }
        val creator = item.optJSONObject("creator") ?: item.optJSONObject("user")
        NetEasePlaylist(
            id = id, name = item.text("name") ?: "未命名歌单",
            coverUrl = item.text("picUrl") ?: item.text("coverImgUrl"),
            trackCount = (item.count("trackCount") ?: item.count("size") ?: 0L).toInt(),
            specialType = item.optInt("specialType"),
            ownerId = item.optLong("userId").takeIf { it > 0L }
                ?: creator?.optLong("userId") ?: 0L,
            publishTime = item.count("publishTime"),
            artistName = item.text("artistName")
                ?: item.optJSONObject("artist")?.text("name")
                ?: artistNames.joinToString(" / ").takeIf { it.isNotBlank() },
            creatorName = item.text("creatorName")
                ?: creator?.text("nickname")
                ?: creator?.text("name"),
        )
    }

/** Accept both the endpoint envelope and the unwrapped entity used by older responses. */
internal fun parseEntityDetail(kind: NetEaseEntityKind, id: Long, response: JSONObject): NetEaseEntityDetail {
    val data = response.optJSONObject("data") ?: response
    val key = when (kind) {
        NetEaseEntityKind.PLAYLIST -> "playlist"
        NetEaseEntityKind.ALBUM -> "album"
        NetEaseEntityKind.ARTIST -> "artist"
    }
    val entity = data.optJSONObject(key) ?: response.optJSONObject(key) ?: data
    val artists = if (kind == NetEaseEntityKind.ALBUM) {
        parseArtistRefs(entity.optJSONArray("artists")).ifEmpty {
            val primary = entity.optJSONObject("artist")
            val primaryId = primary?.optLong("id")?.takeIf { it > 0L } ?: entity.optLong("artistId")
            if (primaryId > 0L) listOf(NetEaseArtistRef(
                primaryId, primary?.text("name") ?: entity.text("artistName").orEmpty(),
                primary?.text("picUrl") ?: primary?.text("cover"), primary?.optJSONArray("alias").texts(),
            )) else emptyList()
        }
    } else emptyList()
    val songs = if (kind == NetEaseEntityKind.ARTIST) parseArtistSongsPage(response, 0).songs
        else parseSongs(response.optJSONArray("songs") ?: data.optJSONArray("songs") ?: entity.optJSONArray("songs"))
    val creator = entity.optJSONObject("creator")
    val metadata = buildMap {
        for (field in listOf("company", "type", "subType", "language", "copyright", "transName")) {
            entity.text(field)?.let { put(field, it) }
        }
        entity.optJSONArray("tags").texts().takeIf { it.isNotEmpty() }?.let { put("tags", it.joinToString(" / ")) }
        entity.optJSONArray("alias").texts().takeIf { it.isNotEmpty() }?.let { put("aliases", it.joinToString(" / ")) }
        creator?.text("nickname")?.let { put("creator", it) }
        creator?.count("userId")?.let { put("creatorId", it.toString()) }
    }
    return NetEaseEntityDetail(
        kind = kind, id = id,
        title = entity.text("name") ?: when (kind) {
            NetEaseEntityKind.PLAYLIST -> "歌单"
            NetEaseEntityKind.ALBUM -> "专辑"
            NetEaseEntityKind.ARTIST -> "歌手"
        },
        subtitle = when (kind) {
            NetEaseEntityKind.PLAYLIST -> creator?.text("nickname").orEmpty()
            NetEaseEntityKind.ALBUM -> artists.joinToString(" / ") { it.name }
            NetEaseEntityKind.ARTIST -> entity.optJSONArray("alias").texts().joinToString(" / ")
        },
        coverUrl = entity.text("coverImgUrl") ?: entity.text("cover") ?: entity.text("picUrl") ?: entity.text("img1v1Url"),
        description = entity.text("description") ?: entity.text("briefDesc"), songs = songs,
        artists = artists, metadata = metadata,
        publishTime = entity.count("publishTime"), createTime = entity.count("createTime"),
        updateTime = entity.count("updateTime"),
        trackCount = (entity.count("trackCount") ?: entity.count("musicSize") ?: entity.count("size"))?.toInt(),
        albumCount = (entity.count("albumSize") ?: entity.count("albumCount"))?.toInt(),
        mvCount = (entity.count("mvSize") ?: entity.count("mvCount"))?.toInt(),
        playCount = entity.count("playCount"),
        subscribedCount = entity.count("subscribedCount") ?: entity.count("subCount"),
        subscribed = when (kind) {
            NetEaseEntityKind.PLAYLIST ->
                entity.booleanOrNull("subscribed") ?: data.booleanOrNull("subscribed")
            NetEaseEntityKind.ALBUM ->
                entity.booleanOrNull("isSub") ?: entity.booleanOrNull("subscribed")
                    ?: data.booleanOrNull("isSub") ?: data.booleanOrNull("subscribed")
            NetEaseEntityKind.ARTIST ->
                entity.booleanOrNull("followed") ?: data.booleanOrNull("followed")
                    ?: response.booleanOrNull("followed")
        },
    )
}

private fun pageNextOffset(response: JSONObject, offset: Int, count: Int, limit: Int): Int? {
    if (count == 0) return null
    val next = response.count("nextOffset")?.toInt()?.takeIf { it > offset } ?: (offset + count)
    val total = response.count("total") ?: response.count("count") ?: response.count("albumSize")
    val more = when {
        !response.isNull("more") -> response.optBoolean("more")
        !response.isNull("hasMore") -> response.optBoolean("hasMore")
        total != null -> next.toLong() < total
        else -> count >= limit
    }
    return next.takeIf { more }
}

internal fun parseArtistSongsPage(response: JSONObject, offset: Int): NetEaseRepository.PlaylistPage {
    val data = response.optJSONObject("data") ?: response
    val rows = data.optJSONArray("songs") ?: response.optJSONArray("songs")
    return NetEaseRepository.PlaylistPage(parseSongs(rows), pageNextOffset(data, offset, rows?.length() ?: 0, 10))
}

internal fun parseArtistAlbumsPage(response: JSONObject, offset: Int, limit: Int = 12): NetEaseRepository.AlbumPage {
    val data = response.optJSONObject("data") ?: response
    val rows = data.optJSONArray("hotAlbums") ?: data.optJSONArray("albums") ?: response.optJSONArray("hotAlbums")
    return NetEaseRepository.AlbumPage(parsePlaylists(rows), pageNextOffset(data, offset, rows?.length() ?: 0, limit))
}
