package com.melox.player

import com.melox.player.data.netease.NetEaseSearchType
import com.melox.player.data.netease.parseNetEaseSearchPage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetEaseSearchParsingTest {
    @Test
    fun songSearchParsesArtistsAlbumAndDuration() {
        val page = parseNetEaseSearchPage(
            NetEaseSearchType.SONG,
            JSONObject(
                """
                {"result":{"songCount":100,"songs":[
                  {"id":11,"name":"晴天","ar":[{"id":1,"name":"周杰伦"}],
                   "al":{"id":2,"name":"叶惠美","picUrl":"https://img/album"},"dt":269000},
                  {"id":12,"name":"夜曲","ar":[{"id":1,"name":"周杰伦"}],
                   "al":{"id":3,"name":"十一月的萧邦"},"dt":256000}
                ]}}
                """.trimIndent(),
            ),
            offset = 0,
            limit = 30,
        )
        assertEquals(2, page.songs.size)
        val song = page.songs.first()
        assertEquals("晴天", song.name)
        assertEquals("周杰伦", song.artist)
        assertEquals("叶惠美", song.album)
        assertEquals(2L, song.albumId)
        assertEquals(269000L, song.durationMs)
        assertEquals("https://img/album", song.coverUrl)
        assertEquals(2, page.nextOffset)
    }

    @Test
    fun albumSearchParsesArtistCoverAndSize() {
        val page = parseNetEaseSearchPage(
            NetEaseSearchType.ALBUM,
            JSONObject(
                """
                {"result":{"albumCount":1,"albums":[
                  {"id":21,"name":"叶惠美","artist":{"id":1,"name":"周杰伦"},
                   "artists":[{"id":1,"name":"周杰伦"}],"picUrl":"https://img/album","size":11}
                ]}}
                """.trimIndent(),
            ),
            offset = 0,
            limit = 30,
        )
        val album = page.albums.single()
        assertEquals(21L, album.id)
        assertEquals("叶惠美", album.name)
        assertEquals("https://img/album", album.coverUrl)
        assertEquals(11, album.trackCount)
        assertEquals("周杰伦", album.artistName)
    }

    @Test
    fun artistSearchParsesIdNamePicAndAlias() {
        val page = parseNetEaseSearchPage(
            NetEaseSearchType.ARTIST,
            JSONObject(
                """
                {"result":{"artistCount":1,"artists":[
                  {"id":31,"name":"陈奕迅","picUrl":"https://img/artist","alias":["Eason Chan"]}
                ]}}
                """.trimIndent(),
            ),
            offset = 0,
            limit = 30,
        )
        val artist = page.artists.single()
        assertEquals(31L, artist.id)
        assertEquals("陈奕迅", artist.name)
        assertEquals("https://img/artist", artist.coverUrl)
        assertEquals(listOf("Eason Chan"), artist.aliases)
    }

    @Test
    fun playlistSearchParsesCoverTrackCountAndCreator() {
        val page = parseNetEaseSearchPage(
            NetEaseSearchType.PLAYLIST,
            JSONObject(
                """
                {"result":{"playlistCount":1,"playlists":[
                  {"id":41,"name":"周杰伦精选","coverImgUrl":"https://img/playlist",
                   "trackCount":50,"creator":{"userId":9,"nickname":"小明"}}
                ]}}
                """.trimIndent(),
            ),
            offset = 0,
            limit = 30,
        )
        val playlist = page.playlists.single()
        assertEquals(41L, playlist.id)
        assertEquals("周杰伦精选", playlist.name)
        assertEquals("https://img/playlist", playlist.coverUrl)
        assertEquals(50, playlist.trackCount)
        assertEquals("小明", playlist.creatorName)
    }

    @Test
    fun emptySearchResultHasNoNextOffset() {
        val page = parseNetEaseSearchPage(
            NetEaseSearchType.SONG,
            JSONObject("""{"result":{"songCount":0,"songs":[]}}"""),
            offset = 0,
            limit = 30,
        )
        assertTrue(page.songs.isEmpty())
        assertNull(page.nextOffset)
    }

    @Test
    fun explicitMoreFalseStopsPagination() {
        val page = parseNetEaseSearchPage(
            NetEaseSearchType.SONG,
            JSONObject(
                """
                {"result":{"songCount":100,"more":false,"songs":[
                  {"id":1,"name":"A","ar":[{"id":2,"name":"B"}],"al":{"id":3},"dt":1000}
                ]}}
                """.trimIndent(),
            ),
            offset = 0,
            limit = 30,
        )
        assertNull(page.nextOffset)
    }

    @Test
    fun countBelowCurrentOffsetStopsPagination() {
        val page = parseNetEaseSearchPage(
            NetEaseSearchType.ALBUM,
            JSONObject("""{"result":{"albumCount":5,"albums":[]}}"""),
            offset = 30,
            limit = 30,
        )
        assertTrue(page.albums.isEmpty())
        assertNull(page.nextOffset)
    }

    @Test
    fun duplicatesAreRemovedAndInvalidIdsAreFiltered() {
        val page = parseNetEaseSearchPage(
            NetEaseSearchType.SONG,
            JSONObject(
                """
                {"result":{"songCount":1,"songs":[
                  {"id":1,"name":"A","ar":[{"id":2,"name":"B"}],"al":{"id":3},"dt":1000},
                  {"id":1,"name":"A duplicate","ar":[{"id":2,"name":"B"}],"al":{"id":3},"dt":1000},
                  {"id":0,"name":"Invalid","ar":[],"al":{}}
                ]}}
                """.trimIndent(),
            ),
            offset = 0,
            limit = 30,
        )
        assertEquals(listOf(1L), page.songs.map { it.id })
        assertNull(page.nextOffset)
    }
}
