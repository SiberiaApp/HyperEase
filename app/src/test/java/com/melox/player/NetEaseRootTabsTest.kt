package com.melox.player

import com.melox.player.model.BottomBarTab
import com.melox.player.model.netEaseRootTabs
import com.melox.player.model.resolveNetEaseDefaultHomePage
import com.melox.player.model.resolveNetEaseRoot
import com.melox.player.ui.rootPagerUserScrollEnabled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetEaseRootTabsTest {
    @Test fun productShellIsFixedAndSearchIsNotATab() {
        assertEquals(listOf(BottomBarTab.HOME, BottomBarTab.EXPLORE, BottomBarTab.MY), netEaseRootTabs)
        assertEquals(3, netEaseRootTabs.distinct().size)
        assertFalse(BottomBarTab.SETTINGS in netEaseRootTabs)
    }

    @Test fun legacyStoredPagesProjectIntoTheThreeRoots() {
        assertEquals(BottomBarTab.MY, resolveNetEaseRoot("FAVORITES"))
        assertEquals(BottomBarTab.MY, resolveNetEaseRoot("MY"))
        assertEquals(BottomBarTab.EXPLORE, resolveNetEaseRoot("HEARTBEAT"))
        assertEquals(BottomBarTab.EXPLORE, resolveNetEaseRoot("EXPLORE"))
        assertEquals(BottomBarTab.HOME, resolveNetEaseRoot("HOME"))
        assertEquals(BottomBarTab.HOME, resolveNetEaseRoot("UNKNOWN"))
        assertEquals(BottomBarTab.HOME, resolveNetEaseRoot(null))
        assertEquals(BottomBarTab.HOME, resolveNetEaseRoot("3"))
        assertEquals(resolveNetEaseRoot("FAVORITES"), resolveNetEaseDefaultHomePage("FAVORITES"))
        assertEquals(resolveNetEaseRoot(resolveNetEaseRoot("HEARTBEAT").name), resolveNetEaseRoot("HEARTBEAT"))
    }

    @Test fun shelfGestureBlocksHomeAndExploreButNotMyOrOffscreenTabs() {
        assertFalse(rootPagerUserScrollEnabled(BottomBarTab.HOME, true))
        assertFalse(rootPagerUserScrollEnabled(BottomBarTab.EXPLORE, true))
        assertTrue(rootPagerUserScrollEnabled(BottomBarTab.MY, true))
        assertTrue(rootPagerUserScrollEnabled(BottomBarTab.HOME, false))
        assertTrue(rootPagerUserScrollEnabled(BottomBarTab.EXPLORE, false))
    }
}
