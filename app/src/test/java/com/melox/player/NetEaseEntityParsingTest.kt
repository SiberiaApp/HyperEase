package com.melox.player

import com.melox.player.data.netease.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NetEaseEntityParsingTest {
    @Test fun artistDetailReadsNestedArtistAndOptionalCounts() {
        val detail = parseEntityDetail(NetEaseEntityKind.ARTIST, 42, JSONObject("""
            {"data":{"artist":{"id":42,"name":"Artist","cover":"https://image/artist",
              "alias":["Alias"],"briefDesc":"Biography","musicSize":31,"albumSize":15,"mvSize":2}}}
        """))
        assertEquals("Artist", detail.title)
        assertEquals("Alias", detail.subtitle)
        assertEquals("Biography", detail.description)
        assertEquals(31, detail.trackCount)
        assertEquals(15, detail.albumCount)
        assertEquals(2, detail.mvCount)
        assertNull(detail.publishTime)
        assertTrue(detail.relatedAlbums.isEmpty())
    }

    @Test fun albumHasDedicatedArtistsAndSongEntityIds() {
        val detail = parseEntityDetail(NetEaseEntityKind.ALBUM, 9, JSONObject("""
            {"data":{"album":{"id":9,"name":"Album","company":"Label","publishTime":1700000000000,
              "size":2,"artists":[{"id":42,"name":"One"},{"id":43,"name":"Two"}]},
              "songs":[{"id":7,"name":"Song","duration":1234,"album":{"id":9,"name":"Album"},
                "artists":[{"id":42,"name":"One"},{"id":43,"name":"Two"}]}]}}
        """))
        assertEquals(listOf(42L, 43L), detail.artists.map { it.id })
        assertEquals("One / Two", detail.subtitle)
        assertTrue(detail.relatedAlbums.isEmpty())
        assertEquals("Label", detail.metadata["company"])
        assertEquals(1700000000000L, detail.publishTime)
        assertEquals(2, detail.trackCount)
        val song = detail.songs.single()
        assertEquals(9L, song.albumId)
        assertEquals(42L, song.artistId)
        assertEquals(listOf(42L, 43L), song.artists.map { it.id })
        assertEquals("One / Two", song.artist)
    }

    @Test fun albumFallsBackToSingleArtistAndModernSongKeys() {
        val detail = parseEntityDetail(NetEaseEntityKind.ALBUM, 9, JSONObject("""
            {"album":{"name":"Album","artist":{"id":42,"name":"Artist"}},
             "songs":[{"id":7,"ar":[{"id":42,"name":"Artist"}],"al":{"id":9},"dt":5000}]}
        """))
        assertEquals(42L, detail.artists.single().id)
        assertEquals(9L, detail.songs.single().albumId)
        assertEquals(42L, detail.songs.single().artistId)
        assertEquals(5000L, detail.songs.single().durationMs)
    }

    @Test fun songPageUsesExplicitMoreAndTotalWithoutGuessingAnExtraFullPage() {
        val rows = JSONArray().apply { repeat(10) { put(JSONObject().put("id", it + 1)) } }
        assertEquals(10, parseArtistSongsPage(JSONObject().put("songs", rows).put("total", 11), 0).nextOffset)
        assertNull(parseArtistSongsPage(JSONObject().put("songs", rows).put("total", 10), 0).nextOffset)
        assertNull(parseArtistSongsPage(JSONObject().put("songs", rows).put("more", false), 0).nextOffset)
        assertEquals(20, parseArtistSongsPage(JSONObject().put("data", JSONObject().put("songs", rows).put("more", true)), 10).nextOffset)
        assertNull(parseArtistSongsPage(JSONObject().put("songs", JSONArray()).put("more", true), 10).nextOffset)
    }

    @Test fun albumPageSupportsTwelveAlbumsAndExplicitEnd() {
        val rows = JSONArray().apply { repeat(12) { put(JSONObject().put("id", it + 1).put("size", 8)) } }
        val first = parseArtistAlbumsPage(JSONObject().put("hotAlbums", rows).put("more", true), 0)
        assertEquals(12, first.albums.size)
        assertEquals(8, first.albums.first().trackCount)
        assertEquals(12, first.nextOffset)
        assertNull(parseArtistAlbumsPage(JSONObject().put("data", JSONObject().put("albums", rows).put("more", false)), 12).nextOffset)
    }

    @Test fun entitySubscriptionStateAndPlaylistReleaseTimeAreParsed() {
        val playlist = parseEntityDetail(NetEaseEntityKind.PLAYLIST, 3, JSONObject("""
            {"playlist":{"name":"Playlist","subscribed":true,"subscribedCount":12,"publishTime":1700000000000}}
        """))
        assertEquals(true, playlist.subscribed)
        assertEquals(12L, playlist.subscribedCount)

        val album = parseEntityDetail(NetEaseEntityKind.ALBUM, 9, JSONObject("""
            {"album":{"name":"Album","isSub":false},"songs":[]}
        """))
        assertEquals(false, album.subscribed)

        val artist = parseEntityDetail(NetEaseEntityKind.ARTIST, 42, JSONObject("""
            {"data":{"artist":{"id":42,"name":"Artist","followed":true}}}
        """))
        assertEquals(true, artist.subscribed)
        val playlists = parsePlaylists(JSONArray().put(JSONObject("""
            {"id":3,"name":"Playlist","publishTime":1700000000000}
        """)))
        assertEquals(1700000000000L, playlists.single().publishTime)
    }

    @Test fun absentCountsRemainUnknownWhileExplicitZeroIsKept() {
        val detail = parseEntityDetail(NetEaseEntityKind.PLAYLIST, 3,
            JSONObject("""{"playlist":{"name":"Playlist","trackCount":0,"playCount":0,"createTime":12}}"""))
        assertEquals(0, detail.trackCount)
        assertEquals(0L, detail.playCount)
        assertEquals(12L, detail.createTime)
        assertNull(detail.subscribedCount)
        assertTrue(detail.metadata.isEmpty())
    }
}
