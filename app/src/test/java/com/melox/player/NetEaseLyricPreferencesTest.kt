package com.melox.player

import com.melox.player.data.netease.NetEaseLyricCandidate
import com.melox.player.data.netease.NetEaseLyricsRegistry
import com.melox.player.model.LyricLine
import com.melox.player.model.LyricWord
import com.melox.player.model.LyricsDocument
import com.melox.player.model.LyricsFormat
import com.melox.player.model.LyricsSource
import org.junit.Assert.*
import org.junit.Test

class NetEaseLyricPreferencesTest {
    private val registry = NetEaseLyricsRegistry
    private fun candidate(id: String): NetEaseLyricCandidate {
        val line = LyricLine("main", 1000, 2000, id, listOf(LyricWord(1100, 1700, id, false)), null)
        val doc = LyricsDocument(listOf(line), LyricsFormat.LRC, LyricsSource.SIDECAR)
        return NetEaseLyricCandidate(id, id, id, true, id, doc)
    }

    @Test fun switchingAndResetAreScopedToThePlayingTrack() {
        val a = "https://example.invalid/a"
        val b = "https://example.invalid/b"
        val sources = listOf(candidate("netease_yrc"), candidate("qq_qrc"))
        for (uri in listOf(a, b)) registry.register(uri, sources, "qq_qrc")
        assertSame(sources.last().document, registry.documentFor(a))
        registry.select(a, "netease_yrc")
        registry.setOffset(a, -500)
        val adjusted = registry.documentFor(a)!!.lines.single()
        assertEquals("netease_yrc", adjusted.text)
        assertEquals(500L, adjusted.startTimeMs)
        assertEquals(600L, adjusted.words.single().startTimeMs)
        assertSame(sources.last().document, registry.documentFor(b))
        registry.resetSource(a)
        assertNull(registry.entryFor(a)!!.selectedCandidateId)
        assertEquals("qq_qrc", registry.documentFor(a)!!.lines.single().text)
        assertEquals(-500L, registry.entryFor(a)!!.offsetMs)
        registry.resetOffset(a)
        assertSame(sources.last().document, registry.documentFor(a))
    }

    @Test fun loadingHasOneOwnerAndCanRetryAfterNoResult() {
        val uri = "https://example.invalid/retry"
        assertTrue(registry.beginLoading(uri))
        assertTrue(registry.isLoading(uri))
        assertFalse(registry.beginLoading(uri))
        registry.finishLoading(uri)
        assertFalse(registry.isLoading(uri))
        assertTrue(registry.beginLoading(uri))
        registry.register(uri, listOf(candidate("amll")), "amll")
        registry.finishLoading(uri)
        assertFalse(registry.beginLoading(uri))
    }
}
