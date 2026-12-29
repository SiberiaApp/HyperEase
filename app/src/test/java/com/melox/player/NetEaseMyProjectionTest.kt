package com.melox.player

import com.melox.player.data.netease.NetEasePlaylist
import com.melox.player.data.netease.NetEaseProfile
import com.melox.player.data.netease.NetEaseSong
import com.melox.player.ui.screen.netease.MyPlaylistOwnership
import com.melox.player.ui.screen.netease.myAlbumColumnCount
import com.melox.player.ui.screen.netease.myGuestPlaylists
import com.melox.player.ui.screen.netease.myExtraPreviewCount
import com.melox.player.ui.screen.netease.myLikedSongs
import com.melox.player.ui.screen.netease.myOrdinaryPlaylists
import com.melox.player.ui.viewmodel.GuestHome
import com.melox.player.ui.viewmodel.NetEaseUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class NetEaseMyProjectionTest {
    private fun playlist(
        id: Long,
        name: String,
        ownerId: Long = 0L,
        specialType: Int = 0,
        coverUrl: String? = null,
        trackCount: Int = 0,
    ) = NetEasePlaylist(
        id = id,
        name = name,
        coverUrl = coverUrl,
        trackCount = trackCount,
        specialType = specialType,
        ownerId = ownerId,
    )

    private fun song(id: Long) = NetEaseSong(id, "Song $id", "Artist", "Album", null, 1000L)

    @Test fun standardAccountProjectsLikedAndOrdinaryPlaylistsInServerOrder() {
        val liked = playlist(900, "夏夜录音室喜欢的音乐", 101, specialType = 5, trackCount = 326)
        val state = NetEaseUiState(
            profile = NetEaseProfile(101, "夏夜录音室", null),
            likedPlaylist = liked,
            userPlaylists = listOf(
                liked,
                playlist(42, "晚班公交的最后一排", 101, trackCount = 43),
                playlist(43, "下班后听一点爵士", 202, trackCount = 128),
                playlist(44, "旧相机与新照片", 0, trackCount = 27),
                playlist(42, "重复记录", 101, trackCount = 43),
                playlist(45, "我喜欢的音乐", 202, trackCount = 16),
                playlist(0, "异常记录", 101, trackCount = 7),
            ),
        )
        val result = myOrdinaryPlaylists(state)
        assertEquals(listOf(42L, 43L, 44L, 45L), result.map { it.playlist.id })
        assertEquals(
            listOf(
                MyPlaylistOwnership.CREATED,
                MyPlaylistOwnership.COLLECTED,
                MyPlaylistOwnership.UNKNOWN,
                MyPlaylistOwnership.COLLECTED,
            ),
            result.map { it.ownership },
        )
        assertEquals("我喜欢的音乐", result.last().playlist.name)
    }

    @Test fun expandCountOnlyIncludesTheNextTwoPreviewRows() {
        assertEquals(listOf(0, 0, 1, 2, 2), listOf(0, 3, 4, 5, 100).map(::myExtraPreviewCount))
    }

    @Test fun likedSongsDeduplicateByPositiveIdAndKeepFirstOrder() {
        val input = listOf(0L, 301L, 302L, 302L, 303L, 304L, 305L, 306L).map(::song)
        assertEquals(
            listOf(301L, 302L, 303L, 304L, 305L, 306L),
            myLikedSongs(input).map { it.id },
        )
    }

    @Test fun guestPlaylistsPreferImagesWithoutRequestingNewOnes() {
        val guest = GuestHome(
            playlists = listOf(
                playlist(1, "无图", coverUrl = null),
                playlist(2, "有图 A", coverUrl = "https://example.invalid/a"),
                playlist(2, "重复", coverUrl = "https://example.invalid/dup"),
                playlist(3, "有图 B", coverUrl = "https://example.invalid/b"),
            ),
        )
        val result = myGuestPlaylists(guest)
        assertEquals(listOf(2L, 3L, 1L), result.map { it.id })
    }

    @Test fun albumsTakeTwoToFourColumnsFromAvailableTrackWidth() {
        assertEquals(2, myAlbumColumnCount(366f))
        assertEquals(2, myAlbumColumnCount(296f))
        assertEquals(3, myAlbumColumnCount(576f))
        assertEquals(4, myAlbumColumnCount(736f))
        assertEquals(1, myAlbumColumnCount(296f, fontScale = 1.3f))
    }
}
