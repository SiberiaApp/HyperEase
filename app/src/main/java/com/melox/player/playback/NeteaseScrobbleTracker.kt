package com.melox.player.playback

import android.os.SystemClock
import android.util.Log
import androidx.media3.common.Player
import com.melox.player.MeloxApplication
import com.melox.player.data.netease.netEaseId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** MeiloX-style PC NCBL playback reporting: `_plv` at start, `_pld` when the session ends. */
internal class NeteaseScrobbleTracker(
    private val application: MeloxApplication,
) {
    private data class PlaybackSession(
        val songId: Long,
        var durationMs: Long,
        var started: Boolean = false,
        var startedWallMs: Long = 0L,
        var playedMs: Long = 0L,
        var playingSince: Long = 0L,
        var sessionEpoch: Long = -1L,
    )

    private val repository get() = application.netEase
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueLock = Any()
    private var queueTail: Job? = null
    private var active: PlaybackSession? = null

    fun syncInitial(player: Player) {
        active = sessionOf(player)
        active?.let { updatePlaying(it, player) }
    }

    fun onAutoTransition(player: Player) {
        onMediaItemTransition(player, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
    }

    fun onMediaItemTransition(
        player: Player,
        reason: Int = Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED,
    ) {
        val nextId = currentSongId(player)
        val current = active
        val newSession = nextId != current?.songId || reason in NEW_SESSION_REASONS
        if (!newSession) {
            current?.let { updatePlaying(it, player) }
            return
        }
        finish(endReasonForTransition(reason), System.currentTimeMillis())
        active = sessionOf(player)
        active?.let { updatePlaying(it, player) }
    }

    fun onPlaybackStateChanged(player: Player) {
        when (player.playbackState) {
            Player.STATE_ENDED -> finish("playend", System.currentTimeMillis())
            Player.STATE_IDLE -> finish("interrupt", System.currentTimeMillis())
            else -> active?.let { updatePlaying(it, player) }
        }
    }

    fun onTick(player: Player) {
        val nextId = currentSongId(player)
        val current = active
        if (current != null && current.songId != nextId) {
            finish("interrupt", System.currentTimeMillis())
            active = sessionOf(player)
        } else if (current == null && nextId != null) {
            active = sessionOf(player)
        }
        active?.let { updatePlaying(it, player) }
    }

    fun flushOnStop() {
        finish("interrupt", System.currentTimeMillis())
    }

    private fun updatePlaying(session: PlaybackSession, player: Player) {
        if (player.duration > 0L && session.durationMs <= 0L) session.durationMs = player.duration
        val now = SystemClock.elapsedRealtime()
        if (!player.isPlaying) {
            pauseTimer(session, now)
            return
        }
        if (!session.started) {
            session.started = true
            session.startedWallMs = System.currentTimeMillis()
            session.sessionEpoch = repository.sessionEpoch()
            sendStart(session)
        }
        if (session.playingSince == 0L) session.playingSince = now
    }

    private fun sendStart(session: PlaybackSession) {
        if (!repository.hasSession) return
        val epoch = session.sessionEpoch
        val totalSec = (session.durationMs / 1000L).toInt().coerceAtLeast(0)
        val at = session.startedWallMs
        enqueue("start ${session.songId}") {
            repository.scrobbleStart(
                songId = session.songId,
                totalSec = totalSec,
                bitrateKbps = 320,
                level = "exhigh",
                atMs = at,
                expectedEpoch = epoch,
            )
        }
    }

    private fun finish(reason: String, endedAtWallMs: Long) {
        val session = active ?: return
        pauseTimer(session, SystemClock.elapsedRealtime())
        if (!session.started) {
            session.playedMs = 0L
            session.playingSince = 0L
            return
        }
        val totalSec = (session.durationMs / 1000L).toInt().coerceAtLeast(0)
        val playedSec = (session.playedMs / 1000L).toInt().coerceAtLeast(0)
        val epoch = session.sessionEpoch
        session.started = false
        session.startedWallMs = 0L
        session.playedMs = 0L
        session.playingSince = 0L
        session.sessionEpoch = -1L
        if (!repository.hasSession || repository.sessionEpoch() != epoch) return
        enqueue("end ${session.songId}") {
            repository.scrobbleEnd(
                songId = session.songId,
                playedSec = playedSec,
                totalSec = totalSec,
                bitrateKbps = 320,
                level = "exhigh",
                endReason = reason,
                atMs = endedAtWallMs,
                expectedEpoch = epoch,
            )
        }
    }

    private fun pauseTimer(session: PlaybackSession, now: Long) {
        val since = session.playingSince
        if (since != 0L) {
            session.playedMs += (now - since).coerceAtLeast(0L)
            session.playingSince = 0L
        }
    }

    private fun enqueue(label: String, block: suspend () -> Unit) {
        synchronized(queueLock) {
            val previous = queueTail
            queueTail = scope.launch {
                previous?.join()
                runCatching { block() }.onFailure { failure ->
                    Log.w("NeteaseScrobble", "NCBL $label failed", failure)
                }
            }
        }
    }

    private fun sessionOf(player: Player): PlaybackSession? {
        val item = player.currentMediaItem?.toPlaybackQueueItem() ?: return null
        val songId = netEaseId(item.contentUri) ?: return null
        val durationMs = item.durationMs.takeIf { it > 0L } ?: player.duration.coerceAtLeast(0L)
        return PlaybackSession(songId = songId, durationMs = durationMs)
    }

    private fun currentSongId(player: Player): Long? =
        player.currentMediaItem?.toPlaybackQueueItem()?.contentUri?.let(::netEaseId)

    private fun endReasonForTransition(reason: Int): String = when (reason) {
        Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
        Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> "playend"
        Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> "ui"
        else -> "interrupt"
    }

    private companion object {
        val NEW_SESSION_REASONS = setOf(
            Player.MEDIA_ITEM_TRANSITION_REASON_AUTO,
            Player.MEDIA_ITEM_TRANSITION_REASON_SEEK,
            Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT,
        )
    }
}
