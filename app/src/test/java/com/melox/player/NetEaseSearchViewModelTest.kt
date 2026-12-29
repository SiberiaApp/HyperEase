package com.melox.player

import com.melox.player.data.netease.NetEaseSearchPage
import com.melox.player.data.netease.NetEaseSearchType
import com.melox.player.data.netease.NetEaseSearchUiState
import com.melox.player.data.netease.NetEaseSong
import com.melox.player.data.netease.applySearchPage
import com.melox.player.data.netease.encodeNetEaseSearchRoute
import com.melox.player.data.netease.parseNetEaseSearchRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetEaseSearchViewModelTest {
    @Test
    fun routeRoundTripPreservesTypeAndEncodedQuery() {
        val query = "周杰伦: live/a?b"
        val key = encodeNetEaseSearchRoute(NetEaseSearchType.PLAYLIST, query)
        assertTrue(key.startsWith("PLAYLIST:"))
        assertFalse(key.contains("live/a"))
        val parsed = parseNetEaseSearchRoute(key)
        assertEquals(NetEaseSearchType.PLAYLIST, parsed?.type)
        assertEquals(query, parsed?.query)
    }

    @Test
    fun invalidRouteReturnsNull() {
        assertEquals(null, parseNetEaseSearchRoute(null))
        assertEquals(null, parseNetEaseSearchRoute("SONG:"))
        assertEquals(null, parseNetEaseSearchRoute("UNKNOWN:test"))
        assertEquals(null, parseNetEaseSearchRoute("bad"))
    }

    @Test
    fun firstPageReplacesResultsAndClearsLoading() {
        val state = NetEaseSearchUiState(
            query = "周杰伦",
            submittedQuery = "周杰伦",
            selectedType = NetEaseSearchType.SONG,
            loading = true,
            offset = 0,
        ).applySearchPage(
            page = NetEaseSearchPage(
                songs = listOf(song(1), song(2)),
                nextOffset = 2,
            ),
            type = NetEaseSearchType.SONG,
            append = false,
        )
        assertEquals(listOf(1L, 2L), state.songs.map { it.id })
        assertEquals(2, state.offset)
        assertTrue(state.hasMore)
        assertFalse(state.loading)
        assertTrue(state.loaded)
    }

    @Test
    fun appendDeduplicatesSongsAndKeepsOrder() {
        val state = NetEaseSearchUiState(
            submittedQuery = "周杰伦",
            selectedType = NetEaseSearchType.SONG,
            songs = listOf(song(1), song(2)),
            offset = 2,
            hasMore = true,
        ).applySearchPage(
            page = NetEaseSearchPage(
                songs = listOf(song(2), song(3)),
                nextOffset = null,
            ),
            type = NetEaseSearchType.SONG,
            append = true,
        )
        assertEquals(listOf(1L, 2L, 3L), state.songs.map { it.id })
        assertFalse(state.hasMore)
        assertFalse(state.loadingMore)
        assertTrue(state.loaded)
    }

    @Test
    fun switchingTypeClearsOtherLists() {
        val state = NetEaseSearchUiState(
            submittedQuery = "周杰伦",
            selectedType = NetEaseSearchType.ALBUM,
            songs = listOf(song(1)),
            albums = listOf(
                com.melox.player.data.netease.NetEasePlaylist(
                    id = 10,
                    name = "叶惠美",
                    coverUrl = null,
                    trackCount = 11,
                ),
            ),
            loading = true,
        ).applySearchPage(
            page = NetEaseSearchPage(
                albums = listOf(
                    com.melox.player.data.netease.NetEasePlaylist(
                        id = 10,
                        name = "叶惠美",
                        coverUrl = null,
                        trackCount = 11,
                    ),
                ),
                nextOffset = null,
            ),
            type = NetEaseSearchType.ALBUM,
            append = false,
        )
        assertTrue(state.songs.isEmpty())
        assertEquals(listOf(10L), state.albums.map { it.id })
        assertFalse(state.loading)
        assertFalse(state.hasMore)
    }

    private fun song(id: Long) = NetEaseSong(
        id = id,
        name = "Song $id",
        artist = "Artist",
        album = "Album",
        coverUrl = null,
        durationMs = 1000L,
    )
}
