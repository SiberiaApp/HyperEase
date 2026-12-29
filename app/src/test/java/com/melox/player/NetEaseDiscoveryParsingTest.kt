package com.melox.player

import com.melox.player.data.netease.ExploreBody
import com.melox.player.data.netease.ExploreTarget
import com.melox.player.data.netease.NetEaseEntityKind
import com.melox.player.data.netease.NetEaseEntityRef
import com.melox.player.data.netease.NetEaseSong
import com.melox.player.data.netease.OfficialNeteaseClient
import com.melox.player.data.netease.allSongs
import com.melox.player.data.netease.cloudQueue
import com.melox.player.data.netease.parseDiscoveryBanners
import com.melox.player.data.netease.parseDiscoveryCharts
import com.melox.player.data.netease.parseDiscoveryNewAlbums
import com.melox.player.data.netease.parseDiscoveryNewSongs
import com.melox.player.data.netease.parseDiscoveryPlaylists
import com.melox.player.data.netease.parseHomepageBlocks
import com.melox.player.data.netease.parseRecentAlbumTiles
import com.melox.player.data.netease.selectExploreFocus
import com.melox.player.data.netease.songColumnsFromColumns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetEaseDiscoveryParsingTest {
    private fun songJson(id: Long) = JSONObject()
        .put("id", id)
        .put("name", "Song $id")
        .put("dt", 180_000)
        .put("ar", JSONArray().put(JSONObject().put("id", 10 + id).put("name", "Artist $id")))
        .put("al", JSONObject().put("id", 100 + id).put("name", "Album $id").put("picUrl", "https://p1.music.126.net/$id.jpg"))

    private fun song(id: Long) = NetEaseSong(
        id, "Song $id", "Artist", "Album", "https://p1.music.126.net/$id.jpg", 180_000,
        albumId = 100 + id, artistId = 10 + id,
    )

    @Test fun homepageBlocksPreserveColumnsSplitOnlyWithinColumnAndSkipUnknownCodes() {
        val response = JSONObject().put("data", JSONObject()
            .put("cursor", "abc")
            .put("blocks", JSONArray()
                .put(JSONObject()
                    .put("blockCode", "HOMEPAGE_BLOCK_STYLE_RCMD")
                    .put("id", "style-1")
                    .put("creatives", JSONArray()
                        .put(JSONObject().put("resources", JSONArray()
                            .put(JSONObject().put("resourceExtInfo", JSONObject().put("songData", songJson(1))))
                            .put(JSONObject().put("resourceExtInfo", JSONObject().put("songData", songJson(2))))))
                        .put(JSONObject().put("resources", JSONArray()
                            .put(JSONObject().put("resourceExtInfo", JSONObject().put("songData", songJson(3))))
                            .put(JSONObject().put("resourceExtInfo", JSONObject().put("songData", songJson(4))))
                            .put(JSONObject().put("resourceExtInfo", JSONObject().put("songData", songJson(5))))
                            .put(JSONObject().put("resourceExtInfo", JSONObject().put("songData", songJson(6))))
                            .put(JSONObject().put("resourceExtInfo", JSONObject().put("songData", songJson(1))))))))
                .put(JSONObject()
                    .put("blockCode", "HOMEPAGE_BLOCK_MGC_PLAYLIST")
                    .put("id", "mgc-1")
                    .put("creatives", JSONArray().put(JSONObject().put("resources", JSONArray()
                        .put(JSONObject().put("resourceExtInfo", JSONObject().put("playlist", JSONObject()
                            .put("id", 42).put("name", "Radar").put("picUrl", "https://p1.music.126.net/p.jpg")
                            .put("trackCount", 12))))))))
                .put(JSONObject().put("blockCode", "HOMEPAGE_BLOCK_UNKNOWN").put("id", "x"))
        ))
        val page = parseHomepageBlocks(response)
        assertEquals("abc", page.nextCursor)
        assertEquals(2, page.blocks.size)
        val style = page.blocks[0].body as ExploreBody.Songs
        assertEquals(listOf(1L, 2L), style.columns[0].songs.map { it.id })
        assertEquals(listOf(3L, 4L, 5L), style.columns[1].songs.map { it.id })
        assertEquals(listOf(6L), style.columns[2].songs.map { it.id })
        assertEquals(ExploreEntity.playlist(42), (page.blocks[1].body as ExploreBody.Covers).items.single().target)
    }

    @Test fun homepageIgnoresEmptyCreativeAndKeepsDuplicateRuleInsideSource() {
        val response = JSONObject().put("data", JSONObject().put("blocks", JSONArray()
            .put(JSONObject().put("blockCode", "HOMEPAGE_BLOCK_STYLE_RCMD").put("id", "s")
                .put("creatives", JSONArray()
                    .put(JSONObject().put("resources", JSONArray()))
                    .put(JSONObject().put("resources", JSONArray()
                        .put(JSONObject().put("resourceExtInfo", JSONObject().put("songData", songJson(7))))
                        .put(JSONObject().put("resourceExtInfo", JSONObject().put("songData", songJson(7)))))))))
        )
        val page = parseHomepageBlocks(response)
        val columns = (page.blocks.single().body as ExploreBody.Songs).columns
        assertEquals(1, columns.size)
        assertEquals(listOf(7L), columns.single().songs.map { it.id })
        assertNull(page.nextCursor)
    }

    @Test fun recentAlbumsDeduplicateValidPositiveIdsInFirstSeenOrder() {
        val ids = listOf(0L, 9000000001L, 7L, 9000000001L, -2L, 9L)
        val list = JSONArray()
        ids.forEachIndexed { index, id ->
            list.put(JSONObject().put("data", JSONObject().put("al", JSONObject()
                .put("id", id).put("name", "Album $index").put("picUrl", "https://p1.music.126.net/$index.jpg")
                .put("ar", JSONArray().put(JSONObject().put("name", "Artist $index"))))))
        }
        val tiles = parseRecentAlbumTiles(JSONObject().put("data", JSONObject().put("list", list)), 10)
        assertEquals(listOf(9000000001L, 7L, 9L), tiles.map { (it.target as ExploreTarget.Detail).ref.id })
        assertEquals(listOf("Album 1", "Album 2", "Album 5"), tiles.map { it.title })
        assertTrue(tiles.all { it.target is ExploreTarget.Detail && it.target.ref.kind == NetEaseEntityKind.ALBUM })
    }

    @Test fun recentAlbumEndpointMapsAlbumSizeAndArtists() {
        val response = JSONObject(
            """
            {"data":{"list":[{
              "resourceType":"ALBUM",
              "data":{
                "id":5,"name":"Album","picUrl":"https://p1.music.126.net/a.jpg",
                "size":11,"artists":[{"name":"Artist A"},{"name":"Artist B"}]
              }
            }]}}
            """.trimIndent(),
        )
        val tiles = parseRecentAlbumTiles(response, 10)
        assertEquals(1, tiles.size)
        assertEquals(11, tiles.single().count)
        assertEquals("Artist A / Artist B", tiles.single().subtitle)
        assertEquals("recent:album:5", tiles.single().key)
    }

    @Test fun discoveryFirstScreenUsesAndroidProfileOnInterface3() {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("POST", request.method)
            assertEquals("https://interface3.music.163.com/eapi/link/page/discovery/resource/show", request.url.toString())
            assertTrue("os=android" in request.header("Cookie").orEmpty().split("; "))
            assertTrue(request.header("User-Agent").orEmpty().contains("Android"))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(discoveryPage("").toString().toResponseBody()).build()
        }.build()
        val api = OfficialNeteaseClient(cookie = { error("Guest request read session") }, client = http)
        val page = api.request("link/page/discovery/resource/show", emptyMap(), authenticated = false)
        assertTrue(page.has("data"))
    }

    private fun discoveryPage(rows: String, showType: String = "DISCOVERY_BANNER") = JSONObject(
        """{"data":{"blocks":[{}, {"nativeConfig":{"showType":"$showType"},"nativeData":{"banners":[$rows]}}]}}""",
    )

    @Test fun discoveryBannersResolveInternalLinksBeforeLimitingAndDeduplicateByImage() {
        val page = discoveryPage("""
            {"targetType":1006,"targetId":0,"url":"https://example.com/album/1","pic":"https://img.test/ad"},
            {"targetType":1006,"targetId":0,"url":"orpheus://song/3474556028?source=banner","pic":"https://img.test/a","typeTitle":"新歌首发"},
            {"targetType":1006,"url":"orpheus://song/12","pic":"https://img.test/a"},
            {"targetType":"1006","url":"orpheus://album/42#intro","pic":"https://img.test/b"},
            {"targetType":1006,"url":"orpheus://playlist/999","pic":"https://img.test/c"}
        """)
        val tiles = parseDiscoveryBanners(page)
        assertEquals(listOf(ExploreTarget.Song(3474556028L),
            ExploreTarget.Detail(NetEaseEntityRef(NetEaseEntityKind.ALBUM, 42)), ExploreEntity.playlist(999)),
            tiles.map { it.target })
        assertEquals("新歌首发", tiles.first().title)
        assertEquals("https://img.test/a", tiles.first().coverUrl)
        assertEquals(tiles.take(2), parseDiscoveryBanners(page, 2))
        assertTrue(parseDiscoveryBanners(page, 0).isEmpty())
    }

    @Test fun discoveryBannersMapNormalizedKindsAndRequireUsableImages() {
        val tiles = parseDiscoveryBanners(discoveryPage("""
            {"targetKind":"album","targetId":8,"image":"https://img.test/album","mainTitle":"Album","name":"Other"},
            {"targetKind":"playlist","targetId":"9","image":"https://img.test/list","name":"Playlist"},
            {"targetKind":"song","targetId":10,"image":"https://img.test/song"},
            {"targetKind":"artist","targetId":11,"image":"https://img.test/artist"},
            {"targetKind":"album","targetId":12,"image":" "},
            {"targetKind":"song","targetId":13,"image":"file:///tmp/test"}
        """))
        assertEquals(listOf(ExploreTarget.Detail(NetEaseEntityRef(NetEaseEntityKind.ALBUM, 8)),
            ExploreEntity.playlist(9), ExploreTarget.Song(10)), tiles.map { it.target })
        assertEquals(listOf("Album", "Playlist", "音乐推荐"), tiles.map { it.title })
        assertEquals("https://img.test/album", tiles.first().coverUrl)
    }

    @Test fun discoveryBannersOnlyKeepWhitelistedDirectTargetsAndSkipAds() {
        val tiles = parseDiscoveryBanners(discoveryPage("""
            {"targetType":1,"targetId":5,"pic":"https://img.test/1","adid":null},
            {"targetType":10,"targetId":8,"pic":"https://img.test/2","adid":"null"},
            {"targetType":1000,"targetId":9,"pic":"https://img.test/3"},
            {"targetType":77,"targetId":7,"pic":"https://img.test/4"},
            {"targetType":1,"targetId":0,"pic":"https://img.test/5"},
            {"targetType":10,"targetId":1,"pic":"https://img.test/6","fromAd":true},
            {"targetType":1,"targetId":1,"pic":"https://img.test/7","adid":"123"},
            {"targetType":1006,"targetId":99,"url":"orpheus://artist/1","pic":"https://img.test/8"},
            {"targetType":1006,"url":"orpheus://album/0","pic":"https://img.test/9"},
            {"targetType":1006,"url":"orpheus://song/not-an-id","pic":"https://img.test/10"}
        """))
        assertEquals(listOf(ExploreTarget.Song(5), ExploreTarget.Detail(NetEaseEntityRef(NetEaseEntityKind.ALBUM, 8)),
            ExploreEntity.playlist(9)), tiles.map { it.target })
    }

    @Test fun discoveryBannersIgnoreGenericBannerResponsesAndUnrelatedBlocks() {
        val row = """{"targetType":10,"targetId":8,"title":"Other","pic":"https://img.test/a"}"""
        assertTrue(parseDiscoveryBanners(JSONObject("""{"banners":[$row]}""")).isEmpty())
        assertTrue(parseDiscoveryBanners(discoveryPage(row, "OTHER")).isEmpty())
        assertTrue(parseDiscoveryBanners(discoveryPage("")).isEmpty())
        assertTrue(parseDiscoveryBanners(discoveryPage("null, {}, 123")).isEmpty())
    }

    @Test fun newSongsRequireNestedOrConfirmedSongObjects() {
        val result = JSONArray()
            .put(JSONObject().put("song", songJson(11)).put("picUrl", "https://example.test/outer.jpg"))
            .put(JSONObject().put("id", 12).put("name", "Only outer activity").put("picUrl", "https://example.test/x.jpg"))
            .put(JSONObject().put("id", 13).put("name", "Incomplete").put("ar", JSONArray()))
        val songs = parseDiscoveryNewSongs(JSONObject().put("result", result))
        assertEquals(listOf(11L), songs.map { it.id })
        assertEquals("Artist 11", songs.single().artist)
    }

    @Test fun albumsChartsAndCuratedPlaylistsRetainTheirRealEntityKinds() {
        val albums = parseDiscoveryNewAlbums(JSONObject().put("albums", JSONArray()
            .put(JSONObject().put("id", 21).put("name", "New Album").put("picUrl", "https://p1.music.126.net/21.jpg")
                .put("artists", JSONArray().put(JSONObject().put("name", "Singer")))))
        )
        assertEquals(ExploreTarget.Detail(NetEaseEntityRef(NetEaseEntityKind.ALBUM, 21)), albums.single().target)
        assertEquals("Singer", albums.single().subtitle)

        val charts = parseDiscoveryCharts(JSONObject().put("list", JSONArray()
            .put(JSONObject().put("id", 31).put("name", "Weekly").put("coverImgUrl", "https://p1.music.126.net/31.jpg")
                .put("updateFrequency", "每周四更新").put("trackCount", 100)))
        )
        assertEquals("每周四更新", charts.single().subtitle)
        assertEquals(100, charts.single().count)
        assertEquals(ExploreTarget.Detail(NetEaseEntityRef(NetEaseEntityKind.PLAYLIST, 31)), charts.single().target)
        assertFalse(charts.single().subtitle.orEmpty().contains("官方"))

        val curated = parseDiscoveryPlaylists(JSONObject().put("result", JSONArray()
            .put(JSONObject().put("id", 41).put("name", "Public picks").put("picUrl", "https://p1.music.126.net/41.jpg")
                .put("trackCount", 20)))
        )
        assertEquals(ExploreTarget.Detail(NetEaseEntityRef(NetEaseEntityKind.PLAYLIST, 41)), curated.single().target)
    }

    @Test fun malformedEnvelopeIsRecognizedAsEmptyRatherThanUnknownEntity() {
        assertTrue(parseHomepageBlocks(JSONObject().put("data", JSONObject().put("blocks", JSONArray()))).blocks.isEmpty())
        assertTrue(parseDiscoveryBanners(JSONObject()).isEmpty())
        assertTrue(parseDiscoveryNewSongs(JSONObject()).isEmpty())
        assertTrue(parseDiscoveryNewAlbums(JSONObject()).isEmpty())
        assertTrue(parseDiscoveryCharts(JSONObject()).isEmpty())
        assertTrue(parseDiscoveryPlaylists(JSONObject()).isEmpty())
    }

    @Test fun columnsPreserveVisibleQueueOrderAndClickIndex() {
        val columns = songColumnsFromColumns(
            "fresh",
            listOf(listOf(song(1), song(2)), listOf(song(3), song(4), song(5)), listOf(song(6))),
        )
        val flattened = allSongs(columns)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), flattened.map { it.id })
        val queue = cloudQueue(flattened, song(3))
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), queue.songs.map { it.id })
        assertEquals(2, queue.index)
    }

    @Test fun focusPromotesRealAlbumOrPlaylistAndRemovesItFromTheSameShelf() {
        fun tile(kind: NetEaseEntityKind, id: Long) = com.melox.player.data.netease.ExploreTile(
            key = "${kind.name}:$id",
            title = "Tile $id",
            target = ExploreTarget.Detail(NetEaseEntityRef(kind, id)),
        )
        val album1 = tile(NetEaseEntityKind.ALBUM, 1)
        val album2 = tile(NetEaseEntityKind.ALBUM, 2)
        val playlist = tile(NetEaseEntityKind.PLAYLIST, 3)

        val fromAlbum = selectExploreFocus(emptyList(), listOf(album1, album2), listOf(playlist))
        assertEquals(listOf(album1), fromAlbum.focus)
        assertEquals(listOf(album2), fromAlbum.albums)
        assertEquals(listOf(playlist), fromAlbum.curated)

        val fromPlaylist = selectExploreFocus(emptyList(), emptyList(), listOf(playlist))
        assertEquals(listOf(playlist), fromPlaylist.focus)
        assertTrue(fromPlaylist.curated.isEmpty())

        val realBanner = tile(NetEaseEntityKind.ALBUM, 99)
        val banner = selectExploreFocus(listOf(realBanner), listOf(album1), listOf(playlist))
        assertEquals(listOf(realBanner), banner.focus)
        assertEquals(listOf(album1), banner.albums)

        val none = selectExploreFocus(emptyList(), emptyList(), emptyList())
        assertTrue(none.focus.isEmpty() && none.albums.isEmpty() && none.curated.isEmpty())
    }

    private object ExploreEntity {
        fun playlist(id: Long) = ExploreTarget.Detail(NetEaseEntityRef(NetEaseEntityKind.PLAYLIST, id))
    }
}
