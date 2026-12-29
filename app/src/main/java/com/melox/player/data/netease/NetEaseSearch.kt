package com.melox.player.data.netease

import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder

enum class NetEaseSearchType(val apiValue: Int) {
    SONG(1),
    ALBUM(10),
    ARTIST(100),
    PLAYLIST(1000),
}

internal const val LIVE_SEARCH_DEBOUNCE_MS = 300L

data class NetEaseSearchPage(
    val songs: List<NetEaseSong> = emptyList(),
    val albums: List<NetEasePlaylist> = emptyList(),
    val artists: List<NetEaseArtistRef> = emptyList(),
    val playlists: List<NetEasePlaylist> = emptyList(),
    val nextOffset: Int? = null,
)

data class NetEaseSearchRoute(
    val type: NetEaseSearchType,
    val query: String,
)

data class NetEaseSearchUiState(
    val query: String = "",
    val submittedQuery: String = "",
    val selectedType: NetEaseSearchType = NetEaseSearchType.SONG,
    val songs: List<NetEaseSong> = emptyList(),
    val albums: List<NetEasePlaylist> = emptyList(),
    val artists: List<NetEaseArtistRef> = emptyList(),
    val playlists: List<NetEasePlaylist> = emptyList(),
    val offset: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val failed: Boolean = false,
    val moreFailed: Boolean = false,
    val history: List<String> = emptyList(),
    val loaded: Boolean = false,
)

internal fun encodeNetEaseSearchRoute(type: NetEaseSearchType, query: String): String =
    "${type.name}:${URLEncoder.encode(query.trim(), Charsets.UTF_8.name())}"

internal fun parseNetEaseSearchRoute(contentKey: String?): NetEaseSearchRoute? {
    val raw = contentKey?.takeIf(String::isNotBlank) ?: return null
    val separator = raw.indexOf(':')
    if (separator <= 0) return null
    val type = NetEaseSearchType.entries.firstOrNull { it.name == raw.substring(0, separator) } ?: return null
    val query = runCatching {
        URLDecoder.decode(raw.substring(separator + 1), Charsets.UTF_8.name())
    }.getOrNull()?.trim().orEmpty()
    if (query.isEmpty()) return null
    return NetEaseSearchRoute(type, query)
}

internal fun parseNetEaseSearchPage(
    type: NetEaseSearchType,
    response: JSONObject,
    offset: Int,
    limit: Int,
): NetEaseSearchPage {
    val result = response.optJSONObject("result") ?: response.optJSONObject("data") ?: response
    val songs = if (type == NetEaseSearchType.SONG) {
        parseSongs(result.optJSONArray("songs")).distinctBy { it.id }
    } else {
        emptyList()
    }
    val albums = if (type == NetEaseSearchType.ALBUM) {
        parsePlaylists(result.optJSONArray("albums")).distinctBy { it.id }
    } else {
        emptyList()
    }
    val artists = if (type == NetEaseSearchType.ARTIST) {
        parseArtistRefs(result.optJSONArray("artists")).distinctBy { it.id }
    } else {
        emptyList()
    }
    val playlists = if (type == NetEaseSearchType.PLAYLIST) {
        parsePlaylists(result.optJSONArray("playlists")).distinctBy { it.id }
    } else {
        emptyList()
    }
    val itemCount = listOf(songs.size, albums.size, artists.size, playlists.size).maxOrNull() ?: 0
    val total = when (type) {
        NetEaseSearchType.SONG -> result.optInt("songCount", -1)
        NetEaseSearchType.ALBUM -> result.optInt("albumCount", -1)
        NetEaseSearchType.ARTIST -> result.optInt("artistCount", -1)
        NetEaseSearchType.PLAYLIST -> result.optInt("playlistCount", -1)
    }.takeIf { it >= 0 }
    val explicitMore = when {
        result.has("more") && !result.isNull("more") -> result.optBoolean("more")
        result.has("hasMore") && !result.isNull("hasMore") -> result.optBoolean("hasMore")
        else -> null
    }
    val more = when {
        itemCount == 0 || offset >= (total ?: Int.MAX_VALUE) -> false
        explicitMore != null -> explicitMore
        total != null -> offset + itemCount < total
        else -> false
    }
    return NetEaseSearchPage(
        songs = songs,
        albums = albums,
        artists = artists,
        playlists = playlists,
        nextOffset = if (more) offset + itemCount else null,
    )
}

internal fun NetEaseSearchUiState.applySearchPage(
    page: NetEaseSearchPage,
    type: NetEaseSearchType,
    append: Boolean,
): NetEaseSearchUiState {
    val pageCount = when (type) {
        NetEaseSearchType.SONG -> page.songs.size
        NetEaseSearchType.ALBUM -> page.albums.size
        NetEaseSearchType.ARTIST -> page.artists.size
        NetEaseSearchType.PLAYLIST -> page.playlists.size
    }
    val nextOffset = page.nextOffset ?: (offset.coerceAtLeast(0) + pageCount)
    return copy(
        songs = when (type) {
            NetEaseSearchType.SONG -> if (append) (songs + page.songs).distinctBy { it.id } else page.songs
            else -> if (append) songs else emptyList()
        },
        albums = when (type) {
            NetEaseSearchType.ALBUM -> if (append) (albums + page.albums).distinctBy { it.id } else page.albums
            else -> if (append) albums else emptyList()
        },
        artists = when (type) {
            NetEaseSearchType.ARTIST -> if (append) (artists + page.artists).distinctBy { it.id } else page.artists
            else -> if (append) artists else emptyList()
        },
        playlists = when (type) {
            NetEaseSearchType.PLAYLIST -> if (append) (playlists + page.playlists).distinctBy { it.id } else page.playlists
            else -> if (append) playlists else emptyList()
        },
        offset = nextOffset,
        hasMore = page.nextOffset != null,
        loading = false,
        loadingMore = false,
        failed = false,
        moreFailed = false,
        loaded = true,
    )
}
