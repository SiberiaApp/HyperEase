package com.melox.player.data.netease

internal sealed interface ExploreTarget {
    data class Detail(val ref: NetEaseEntityRef) : ExploreTarget
    data class Song(val id: Long) : ExploreTarget
    data class Genre(val tagId: Long) : ExploreTarget
    data class Daily(val id: Long) : ExploreTarget
}

internal data class ExploreTile(
    val key: String,
    val title: String,
    val subtitle: String? = null,
    val coverUrl: String? = null,
    val target: ExploreTarget,
    val count: Int? = null,
)

internal data class SongColumn(
    val key: String,
    val songs: List<NetEaseSong>,
)

internal sealed interface ExploreBody {
    data class Focus(val items: List<ExploreTile>) : ExploreBody
    data class Songs(val columns: List<SongColumn>) : ExploreBody
    data class Covers(val items: List<ExploreTile>) : ExploreBody
    data class Genres(val items: List<ExploreTile>) : ExploreBody
}

internal data class DiscoveryBlock(
    val key: String,
    val title: String?,
    val body: ExploreBody,
)

internal data class DiscoveryPage(
    val blocks: List<DiscoveryBlock> = emptyList(),
    val nextCursor: String? = null,
)

internal enum class NetEaseDiscoverySlot(val key: String) {
    FOCUS("focus"),
    FRESH_SONGS("fresh-songs"),
    CHARTS("charts"),
    NEW_ALBUMS("new-albums"),
    CURATED("curated"),
}

internal val netEaseExploreSlotOrder = listOf(
    NetEaseDiscoverySlot.FOCUS,
    NetEaseDiscoverySlot.FRESH_SONGS,
    NetEaseDiscoverySlot.NEW_ALBUMS,
    NetEaseDiscoverySlot.CHARTS,
    NetEaseDiscoverySlot.CURATED,
)

internal fun songColumns(sourceKey: String, songs: List<NetEaseSong>, perColumn: Int = 3): List<SongColumn> {
    val unique = songs.distinctBy { it.id }
    return unique.chunked(perColumn).mapIndexed { index, column ->
        SongColumn("$sourceKey:col:$index", column)
    }
}

/** Preserve server column boundaries, splitting only an overlong column inside itself. */
internal fun songColumnsFromColumns(sourceKey: String, columns: List<List<NetEaseSong>>, perColumn: Int = 3): List<SongColumn> {
    val seen = mutableSetOf<Long>()
    val result = mutableListOf<SongColumn>()
    columns.forEachIndexed { columnIndex, source ->
        val kept = source.filter { it.id > 0L && seen.add(it.id) }
        kept.chunked(perColumn).forEachIndexed { chunkIndex, chunk ->
            if (chunk.isNotEmpty()) {
                result += SongColumn("$sourceKey:$columnIndex:$chunkIndex", chunk)
            }
        }
    }
    return result
}

internal fun allSongs(columns: List<SongColumn>): List<NetEaseSong> =
    columns.flatMap { it.songs }.distinctBy { it.id }

internal fun targetKey(target: ExploreTarget): String = when (target) {
    is ExploreTarget.Detail -> "${target.ref.kind.name.lowercase()}:${target.ref.id}"
    is ExploreTarget.Song -> "song:${target.id}"
    is ExploreTarget.Genre -> "genre:${target.tagId}"
    is ExploreTarget.Daily -> "daily:${target.id}"
}

internal fun ExploreTile.targetKey(): String = targetKey(target)

internal fun ExploreTile.asHomePlaylist(): NetEasePlaylist = NetEasePlaylist(
    id = (target as? ExploreTarget.Detail)?.ref?.id ?: 0L,
    name = title,
    coverUrl = coverUrl,
    trackCount = count ?: 0,
    artistName = subtitle,
)

internal fun DiscoveryBlock.covers(): List<ExploreTile> =
    (body as? ExploreBody.Covers)?.items.orEmpty()

internal data class ExploreFocusSelection(
    val focus: List<ExploreTile>,
    val albums: List<ExploreTile>,
    val curated: List<ExploreTile>,
)

/** Use real banners first; otherwise promote one real lower-shelf item and remove it from that shelf. */
internal fun selectExploreFocus(
    banners: List<ExploreTile>,
    albums: List<ExploreTile>,
    curated: List<ExploreTile>,
): ExploreFocusSelection {
    val focus = if (banners.isNotEmpty()) {
        banners
    } else {
        listOfNotNull(albums.firstOrNull() ?: curated.firstOrNull())
    }
    val focusKeys = focus.mapTo(mutableSetOf()) { it.targetKey() }
    return ExploreFocusSelection(
        focus = focus,
        albums = albums.filterNot { it.targetKey() in focusKeys },
        curated = curated.filterNot { it.targetKey() in focusKeys },
    )
}
