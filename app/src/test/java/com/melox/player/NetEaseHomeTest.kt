package com.melox.player

import com.melox.player.data.netease.NetEaseSong
import com.melox.player.data.netease.NetEasePlaylist
import com.melox.player.data.netease.NetEaseProfile
import com.melox.player.ui.viewmodel.NetEaseUiState
import com.melox.player.ui.viewmodel.loadGuestHome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import com.melox.player.ui.screen.netease.homePicks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetEaseHomeTest {
    private fun song(id: Int) = NetEaseSong(id.toLong(), "Song $id", "Artist", "Album", null, 1000L)

    @Test fun guestShelvesRefreshIndependentlyWithoutUsingLoginState() = runBlocking {
        val state = MutableStateFlow(NetEaseUiState())
        val list = NetEasePlaylist(9, "Playlist", null, 10)
        loadGuestHome(state, { listOf(song(1)) }, { listOf(list) }, { error("offline") })
        assertTrue(!state.value.restoring && !state.value.loggedIn && !state.value.guestHome.loading)
        assertTrue(state.value.dailySongs.isEmpty() && state.value.recommendPlaylists.isEmpty())
        assertEquals(listOf(song(1)), state.value.guestHome.songs)
        loadGuestHome(state, { error("offline") }, { emptyList() }, { listOf(list.copy(id = 2)) })
        assertEquals(listOf(song(1)), state.value.guestHome.songs)
        assertEquals(listOf(list), state.value.guestHome.playlists)
        assertEquals(2L, state.value.guestHome.albums.single().id)
    }

    @Test fun guestResponsesCannotOverwriteNewSession() = runBlocking {
        val state = MutableStateFlow(NetEaseUiState())
        val loggedIn = NetEaseUiState(profile = NetEaseProfile(1, "User", null), sessionEpoch = 1, restoring = false)
        loadGuestHome(state, { state.value = loggedIn; listOf(song(1)) }, { emptyList() }, { emptyList() })
        assertEquals(loggedIn, state.value)
    }

    @Test fun dailyOrderSurvivesEverySectionBoundary() {
        for (size in 0..36) {
            val daily = (1..size).map(::song)
            val picks = homePicks(daily, emptyList())
            assertEquals(daily, picks.featured + picks.daily.flatten())
            assertTrue(picks.featured.size <= 5)
            assertTrue(picks.daily.all { it.size == 3 })
        }
    }

    @Test fun repeatedIdsDoNotCollideAcrossOrWithinShelves() {
        val daily = (1..8).map(::song)
        val picks = homePicks(daily + daily, (4..29).flatMap { listOf(song(it), song(it)) })
        assertEquals(daily, picks.featured + picks.daily.flatten())
        assertEquals((9..20).map(::song), picks.liked.flatten())
    }

    @Test fun favoritesStillShowWhenRecommendationsAreMissing() {
        val liked = (1..4).map(::song)
        val picks = homePicks(emptyList(), liked)
        assertTrue(picks.featured.isEmpty() && picks.daily.isEmpty())
        assertEquals(liked, picks.liked.flatten())
    }
}
