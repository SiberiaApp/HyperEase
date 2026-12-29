package com.melox.player

import com.melox.player.data.netease.*
import com.melox.player.model.PlaybackQueueItem
import com.melox.player.model.withTrackMetadata
import org.junit.Assert.*
import org.junit.Test

class NetEasePlaybackTest {
    private fun song(id: Long) = NetEaseSong(id, "Song $id", "Artist", "Album", "https://p1.music.126.net/cover/$id.jpg?param=512y512", 150000L)

    @Test fun queueStartsOnTappedSongWithoutLosingItsNeighbors() {
        val songs = (1L..100L).map(::song)
        val queue = cloudQueue(songs, songs[52])
        assertEquals(52, queue.index)
        assertEquals(songs, queue.songs)
        assertEquals(54L, queue.songs[queue.index + 1].id)
        assertEquals(52L, queue.songs[queue.index - 1].id)
    }

    @Test fun repeatedSongsPreserveFirstOccurrenceAndSelection() {
        val queue = cloudQueue(listOf(song(2), song(2), song(1), song(4)), song(1))
        assertEquals(listOf(2L, 1L, 4L), queue.songs.map { it.id })
        assertEquals(1, queue.index)
        assertEquals(CloudQueue(listOf(song(7)), 0), cloudQueue(emptyList(), song(7)))
    }

    @Test fun queueMetadataCanBeRestoredWithoutASignedUrl() {
        val original = song(5)
        val track = original.asTrack()
        assertEquals(5L, netEaseId(track.contentUri))
        assertEquals(original.coverUrl, netEaseCover(track.contentUri))
        val item = PlaybackQueueItem("5", 5, track.contentUri, original.name, original.artist, original.album, original.durationMs, 0, 0)
        assertEquals(original, item.cloudSong())
        assertSame(item, item.withTrackMetadata(track.copy(contentUri = "content://media/5", title = "Local song")))
        assertNull(item.copy(trackId = 22).cloudSong())
        assertNull(track.bitrateBitsPerSecond)
    }

    @Test fun coverAndEntityIdsSurviveQueueRoundTrip() {
        val song = song(8).copy(coverUrl = "https://p1.music.126.net/a+b.jpg?param=1&x=2", albumId = 99L, artistId = 42L)
        val uri = song.asTrack().contentUri
        assertEquals(song.coverUrl, netEaseCover(uri))
        assertEquals(99L, netEaseAlbumId(uri))
        assertEquals(42L, netEaseArtistId(uri))
        assertEquals(song, PlaybackQueueItem("8", 8, uri, song.name, song.artist, song.album, song.durationMs, 0, 0).cloudSong())
        assertNull(netEaseCover(song.copy(coverUrl = null).asTrack().contentUri))
        assertNull(netEaseAlbumId("netease://song/8?otheralbumId=1"))
        assertNull(netEaseArtistId("content://media/8?artistId=2"))
    }

    @Test fun onlyPositiveCloudSongIdsEnterTheResolver() {
        for (value in listOf(null, "https://example.org", "content://media/5", "netease://song/0", "netease://song/-2", "netease://song/3/4")) {
            assertNull(netEaseId(value))
        }
        assertNull(netEaseCover(song(8).copy(coverUrl = "https://unrelated.example/cover").asTrack().contentUri))
    }

    @Test fun qualityIsReportedBySourceNotByUserPreference() {
        NetEaseQuality.entries.forEach { assertEquals(it, reportedQuality(it.level, 320000, "mp3")) }
        assertEquals(NetEaseQuality.LOSSLESS, reportedQuality(null, 980000, "flac"))
        assertEquals(NetEaseQuality.STANDARD, reportedQuality("", 128000, "MP3"))
        assertEquals(NetEaseQuality.EXHIGH, reportedQuality(null, 320000, "mp3"))
        assertNull(reportedQuality(null, 0, ""))
    }
}
