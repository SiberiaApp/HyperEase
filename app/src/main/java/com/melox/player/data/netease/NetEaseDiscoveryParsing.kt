package com.melox.player.data.netease

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.discoveryText(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).trim().takeIf(String::isNotEmpty)

private fun JSONObject.discoveryPositiveId(): Long =
    optLong("id").takeIf { it > 0L }
        ?: optLong("resourceId").takeIf { it > 0L }
        ?: optLong("playlistId").takeIf { it > 0L }
        ?: optLong("albumId").takeIf { it > 0L }
        ?: 0L

private fun JSONObject.confirmedSong(): NetEaseSong? {
    val id = discoveryPositiveId()
    if (id <= 0L) return null
    val name = discoveryText("name") ?: return null
    val artists = optJSONArray("ar")?.takeIf { it.length() > 0 }
        ?: optJSONArray("artists")?.takeIf { it.length() > 0 }
        ?: return null
    val album = optJSONObject("al") ?: optJSONObject("album") ?: return null
    if (name.isBlank() || artists.length() == 0 || album.discoveryText("name") == null) return null
    return parseSong(this)
}

private fun JSONObject.songCandidates(): NetEaseSong? {
    confirmedSong()?.let { return it }
    val ext = optJSONObject("resourceExtInfo")
    listOf(
        ext?.optJSONObject("songData"),
        ext?.optJSONObject("song"),
        optJSONObject("songData"),
        optJSONObject("song"),
        optJSONObject("resource")?.takeIf { it.has("ar") || it.has("artists") },
    ).forEach { candidate ->
        candidate?.confirmedSong()?.let { return it }
    }
    return null
}

private fun JSONObject.playlistCandidates(): NetEasePlaylist? {
    val ext = optJSONObject("resourceExtInfo")
    listOf(
        ext?.optJSONObject("playlist"),
        optJSONObject("playlist"),
        optJSONObject("resource")?.takeIf { it.has("name") && (it.has("picUrl") || it.has("coverImgUrl")) },
        takeIf { it.has("name") && (it.has("picUrl") || it.has("coverImgUrl")) },
    ).forEach { candidate ->
        candidate ?: return@forEach
        parsePlaylists(JSONArray().put(candidate)).firstOrNull()?.let { return it }
    }
    return null
}

private fun JSONObject.albumTile(source: String): ExploreTile? {
    val id = discoveryPositiveId()
    if (id <= 0L) return null
    val name = discoveryText("name") ?: return null
    val artistArray = optJSONArray("artists") ?: optJSONArray("ar")
    val artistNames = (0 until (artistArray?.length() ?: 0)).mapNotNull {
        artistArray?.optJSONObject(it)?.discoveryText("name")
    }
    val subtitle = artistNames.joinToString(" / ").ifBlank {
        optJSONObject("artist")?.discoveryText("name")
            ?: discoveryText("artistName")
            ?: optLong("publishTime").takeIf { it > 0L }?.let { (it / 1000L).toString() }
            ?: optLong("size").takeIf { it > 0L }?.let { "$it 首" }
            ?: ""
    }.takeIf(String::isNotBlank)
    return ExploreTile(
        key = "$source:album:$id",
        title = name,
        subtitle = subtitle,
        coverUrl = discoveryText("picUrl") ?: discoveryText("coverImgUrl") ?: discoveryText("cover") ?: discoveryText("blurPicUrl"),
        target = ExploreTarget.Detail(NetEaseEntityRef(NetEaseEntityKind.ALBUM, id)),
        count = optLong("size").takeIf { it >= 0L && has("size") }?.toInt(),
    )
}

private fun JSONObject.playlistTile(source: String): ExploreTile? {
    val playlist = parsePlaylists(JSONArray().put(this)).firstOrNull() ?: return null
    val subtitle = playlist.creatorName?.takeIf(String::isNotBlank)
        ?: discoveryText("updateFrequency")?.takeIf(String::isNotBlank)
    return ExploreTile(
        key = "$source:playlist:${playlist.id}",
        title = playlist.name,
        subtitle = subtitle,
        coverUrl = playlist.coverUrl,
        target = ExploreTarget.Detail(NetEaseEntityRef(NetEaseEntityKind.PLAYLIST, playlist.id)),
        count = playlist.trackCount.takeIf { it > 0 },
    )
}

internal fun parseRecentAlbumTiles(response: JSONObject, limit: Int = 10): List<ExploreTile> {
    val data = response.optJSONObject("data") ?: response
    val rows = data.optJSONArray("list") ?: data.optJSONArray("data") ?: return emptyList()
    val result = mutableListOf<ExploreTile>()
    for (index in 0 until rows.length()) {
        val outer = rows.optJSONObject(index) ?: continue
        val resourceType = outer.optString("resourceType")
        if (resourceType.isNotBlank() && !resourceType.equals("ALBUM", ignoreCase = true)) continue
        val item = outer.optJSONObject("data") ?: outer.optJSONObject("song") ?: outer
        val album = item.optJSONObject("al")
            ?: item.optJSONObject("album")
            ?: outer.optJSONObject("al")
            ?: outer.optJSONObject("album")
            ?: item.takeIf { it.has("id") && it.has("name") }
            ?: outer.takeIf { it.has("id") && it.has("name") }
            ?: continue
        val id = album.optLong("id").takeIf { it > 0L } ?: continue
        val name = album.discoveryText("name") ?: continue
        val artistArray = album.optJSONArray("ar") ?: album.optJSONArray("artists")
        val artists = (0 until (artistArray?.length() ?: 0)).mapNotNull { i ->
            artistArray?.optJSONObject(i)?.discoveryText("name")
        }.joinToString(" / ").takeIf(String::isNotBlank)
        val trackCount = listOf("size", "trackCount", "songCount", "musicSize")
            .firstNotNullOfOrNull { key ->
                album.optLong(key, -1L).takeIf { it > 0L }
            }
            ?: outer.optLong("songCount", -1L).takeIf { it > 0L }
        val tile = ExploreTile(
            key = "recent:album:$id",
            title = name,
            subtitle = artists,
            coverUrl = album.discoveryText("picUrl") ?: album.discoveryText("coverImgUrl"),
            target = ExploreTarget.Detail(NetEaseEntityRef(NetEaseEntityKind.ALBUM, id)),
            count = trackCount?.toInt(),
        )
        if (result.none { it.target == tile.target }) result += tile
        if (result.size >= limit) break
    }
    return result
}

private val discoveryLink = Regex("orpheus://(song|album|playlist)/([0-9]+)")

private fun JSONObject.discoveryBannerTarget(): ExploreTarget? {
    val kind: String
    val id: Long
    if (optString("targetType") == "1006") {
        // These rows have targetId=0. Only interpret internal links, never launch their URL.
        val path = optString("url").substringBefore('?').substringBefore('#')
        val match = discoveryLink.matchEntire(path) ?: return null
        kind = match.groupValues[1]
        id = match.groupValues[2].toLongOrNull() ?: return null
    } else {
        kind = when (optString("targetType")) {
            "1" -> "song"
            "10" -> "album"
            "1000" -> "playlist"
            "" -> optString("targetKind")
            else -> return null
        }
        id = optString("targetId").toLongOrNull() ?: return null
    }
    if (id <= 0L) return null
    return when (kind) {
        "song" -> ExploreTarget.Song(id)
        "album" -> ExploreTarget.Detail(NetEaseEntityRef(NetEaseEntityKind.ALBUM, id))
        "playlist" -> ExploreTarget.Detail(NetEaseEntityRef(NetEaseEntityKind.PLAYLIST, id))
        else -> null
    }
}

internal fun parseDiscoveryBanners(response: JSONObject, limit: Int = 7): List<ExploreTile> {
    if (limit <= 0) return emptyList()
    val blocks = response.optJSONObject("data")?.optJSONArray("blocks") ?: return emptyList()
    val result = mutableListOf<ExploreTile>()
    for (index in 0 until blocks.length()) {
        val block = blocks.optJSONObject(index) ?: continue
        if (block.optJSONObject("nativeConfig")?.optString("showType") != "DISCOVERY_BANNER") continue
        val rows = block.optJSONObject("nativeData")?.optJSONArray("banners") ?: continue
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            if (row.optBoolean("fromAd") || row.discoveryText("adid")?.let { it != "null" } == true) continue
            val target = row.discoveryBannerTarget() ?: continue
            val image = row.discoveryText("image") ?: row.discoveryText("pic") ?: continue
            if (image.toHttpUrlOrNull() == null || result.any { it.coverUrl == image }) continue
            result += ExploreTile(
                key = "focus:$image",
                title = row.discoveryText("mainTitle") ?: row.discoveryText("name")
                    ?: row.discoveryText("typeTitle") ?: "音乐推荐",
                coverUrl = image,
                target = target,
            )
            if (result.size >= limit) return result
        }
    }
    return result
}

internal fun parseDiscoveryNewSongs(response: JSONObject, limit: Int = 12): List<NetEaseSong> {
    val rows = response.optJSONArray("result")
        ?: (response.optJSONObject("data") ?: response).optJSONArray("result")
        ?: (response.optJSONObject("data") ?: response).optJSONArray("songs")
        ?: return emptyList()
    return buildList {
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val song = row.songCandidates() ?: continue
            if (none { it.id == song.id }) add(song)
            if (size >= limit) break
        }
    }
}

internal fun parseDiscoveryPlaylists(response: JSONObject, limit: Int = 12): List<ExploreTile> {
    val rows = response.optJSONArray("result")
        ?: (response.optJSONObject("data") ?: response).optJSONArray("playlists")
        ?: return emptyList()
    return buildList {
        for (index in 0 until rows.length()) {
            val tile = rows.optJSONObject(index)?.playlistTile("curated") ?: continue
            if (none { it.target == tile.target }) add(tile)
            if (size >= limit) break
        }
    }
}

internal fun parseDiscoveryNewAlbums(response: JSONObject, limit: Int = 12): List<ExploreTile> {
    val data = response.optJSONObject("data") ?: response
    val rows = data.optJSONArray("albums") ?: response.optJSONArray("albums")
        ?: data.optJSONArray("hotAlbums") ?: return emptyList()
    return buildList {
        for (index in 0 until rows.length()) {
            val tile = rows.optJSONObject(index)?.albumTile("release") ?: continue
            if (none { it.target == tile.target }) add(tile)
            if (size >= limit) break
        }
    }
}

internal fun parseDiscoveryCharts(response: JSONObject, limit: Int = 8): List<ExploreTile> {
    val data = response.optJSONObject("data") ?: response
    val rows = data.optJSONArray("list") ?: response.optJSONArray("list")
        ?: data.optJSONArray("topList") ?: return emptyList()
    return buildList {
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val tile = row.playlistTile("chart") ?: continue
            val updated = row.discoveryText("updateFrequency")
            val tileWithSubtitle = if (updated != null) tile.copy(subtitle = updated) else tile
            if (none { it.target == tile.target }) add(tileWithSubtitle)
            if (size >= limit) break
        }
    }
}

internal fun parseHomepageBlocks(response: JSONObject): DiscoveryPage {
    val data = response.optJSONObject("data") ?: response
    val blocks = data.optJSONArray("blocks") ?: return DiscoveryPage()
    val result = mutableListOf<DiscoveryBlock>()
    for (blockIndex in 0 until blocks.length()) {
        val block = blocks.optJSONObject(blockIndex) ?: continue
        val code = block.discoveryText("blockCode") ?: continue
        val stableId = block.discoveryText("id") ?: block.discoveryText("blockId") ?: blockIndex.toString()
        val title = block.discoveryText("title")
        val creatives = block.optJSONArray("creatives") ?: continue
        when (code) {
            "HOMEPAGE_BLOCK_STYLE_RCMD" -> {
                val columns = mutableListOf<List<NetEaseSong>>()
                for (creativeIndex in 0 until creatives.length()) {
                    val resources = creatives.optJSONObject(creativeIndex)?.optJSONArray("resources") ?: continue
                    val songs = buildList {
                        for (resourceIndex in 0 until resources.length()) {
                            resources.optJSONObject(resourceIndex)?.songCandidates()?.let { add(it) }
                        }
                    }
                    if (songs.isNotEmpty()) columns += songs
                }
                val body = ExploreBody.Songs(songColumnsFromColumns("homepage:style:$stableId", columns))
                if ((body as ExploreBody.Songs).columns.isNotEmpty()) {
                    result += DiscoveryBlock("homepage:style:$stableId", title ?: "为你选的歌", body)
                }
            }
            "HOMEPAGE_BLOCK_MGC_PLAYLIST" -> {
                val tiles = buildList<ExploreTile> {
                    for (creativeIndex in 0 until creatives.length()) {
                        val resources = creatives.optJSONObject(creativeIndex)?.optJSONArray("resources") ?: continue
                        for (resourceIndex in 0 until resources.length()) {
                            val playlist = resources.optJSONObject(resourceIndex)?.playlistCandidates() ?: continue
                            val tile = netEasePlaylistJson(playlist).playlistTile("radar") ?: continue
                            if (none { it.target == tile.target }) add(tile)
                        }
                    }
                }
                if (tiles.isNotEmpty()) {
                    result += DiscoveryBlock("homepage:playlist:$stableId", title ?: "推荐歌单", ExploreBody.Covers(tiles))
                }
            }
            else -> Unit
        }
    }
    val cursor = data.discoveryText("cursor")
        ?: data.discoveryText("nextCursor")
    val normalizedCursor = cursor?.takeUnless { it == "-1" || it == "0" }
    return DiscoveryPage(result, normalizedCursor)
}

private fun netEasePlaylistJson(playlist: NetEasePlaylist): JSONObject = JSONObject()
    .put("id", playlist.id)
    .put("name", playlist.name)
    .put("picUrl", playlist.coverUrl ?: JSONObject.NULL)
    .put("trackCount", playlist.trackCount)
    .put("specialType", playlist.specialType)
    .put("userId", playlist.ownerId)
    .apply { playlist.creatorName?.let { put("creatorName", it) } }

/** Merge independently loaded shelves without hiding duplicate playlist IDs that come from different sources. */
internal fun dedupeRadarPlaylists(playlists: List<NetEasePlaylist>): List<NetEasePlaylist> =
    playlists.filter { it.name.contains("雷达") }.distinctBy { it.id }.take(8)
