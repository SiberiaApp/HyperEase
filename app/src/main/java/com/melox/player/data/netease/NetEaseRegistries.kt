package com.melox.player.data.netease

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.melox.player.model.LyricsDocument
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Keeps remote NetEase metadata addressable by Melox's existing contentUri-based pipelines. */
object NetEaseArtworkRegistry {
    private val covers = ConcurrentHashMap<String, String>()

    fun register(contentUri: String, coverUrl: String?) {
        if (contentUri.isNotBlank() && !coverUrl.isNullOrBlank()) {
            covers[contentUri] = coverUrl
        }
    }

    fun coverUrlFor(contentUri: String): String? = covers[contentUri] ?: netEaseCover(contentUri)
}

data class NetEaseLyricCandidate(
    val id: String,
    val label: String,
    val sourceName: String,
    val wordTimed: Boolean,
    val preview: String,
    val document: LyricsDocument,
)

data class NetEaseLyricsEntry(
    val candidates: List<NetEaseLyricCandidate>,
    val defaultCandidateId: String?,
    val selectedCandidateId: String? = null,
    val offsetMs: Long = 0L,
) {
    val selectedCandidate: NetEaseLyricCandidate?
        get() = candidates.firstOrNull { it.id == selectedCandidateId }
            ?: candidates.firstOrNull { it.id == defaultCandidateId }
            ?: candidates.firstOrNull()
}

object NetEaseLyricsRegistry {
    private val entries = ConcurrentHashMap<String, NetEaseLyricsEntry>()
    private val loadingKeys = ConcurrentHashMap.newKeySet<String>()
    private val _revision = MutableStateFlow(0L)
    val revision = _revision.asStateFlow()

    fun isLoading(contentUri: String?): Boolean =
        contentUri?.takeIf(String::isNotBlank)?.let(loadingKeys::contains) == true

    fun beginLoading(contentUri: String): Boolean {
        if (contentUri.isBlank() || entries.containsKey(contentUri) || !loadingKeys.add(contentUri)) return false
        bump()
        return true
    }

    fun finishLoading(contentUri: String) {
        if (contentUri.isNotBlank() && loadingKeys.remove(contentUri)) bump()
    }

    fun register(
        contentUri: String,
        candidates: List<NetEaseLyricCandidate>,
        defaultCandidateId: String?,
    ) {
        if (contentUri.isBlank() || candidates.isEmpty()) return
        val previous = entries[contentUri]
        val keepSelection = previous?.selectedCandidateId?.takeIf { selected ->
            candidates.any { it.id == selected }
        }
        entries[contentUri] = NetEaseLyricsEntry(
            candidates = candidates,
            defaultCandidateId = defaultCandidateId,
            selectedCandidateId = keepSelection,
            offsetMs = previous?.offsetMs ?: 0L,
        )
        bump()
    }

    fun entryFor(contentUri: String?): NetEaseLyricsEntry? =
        contentUri?.takeIf(String::isNotBlank)?.let(entries::get)

    fun select(contentUri: String, candidateId: String) {
        val current = entries[contentUri] ?: return
        if (current.candidates.none { it.id == candidateId }) return
        entries[contentUri] = current.copy(selectedCandidateId = candidateId)
        bump()
    }

    fun setOffset(contentUri: String, offsetMs: Long) {
        val current = entries[contentUri] ?: return
        entries[contentUri] = current.copy(offsetMs = offsetMs)
        bump()
    }

    fun resetOffset(contentUri: String) {
        val current = entries[contentUri] ?: return
        entries[contentUri] = current.copy(offsetMs = 0L)
        bump()
    }

    fun resetSource(contentUri: String) {
        val current = entries[contentUri] ?: return
        entries[contentUri] = current.copy(selectedCandidateId = null)
        bump()
    }

    fun documentFor(contentUri: String): LyricsDocument? {
        val entry = entries[contentUri] ?: return null
        val document = entry.selectedCandidate?.document ?: return null
        if (entry.offsetMs == 0L) return document
        return shiftDocument(document, entry.offsetMs)
    }

    private fun shiftDocument(document: LyricsDocument, deltaMs: Long): LyricsDocument =
        document.copy(
            lines = document.lines.map { line ->
                line.copy(
                    startTimeMs = (line.startTimeMs + deltaMs).coerceAtLeast(0L),
                    endTimeMs = (line.endTimeMs + deltaMs).coerceAtLeast(0L),
                    words = line.words.map { word ->
                        word.copy(
                            startTimeMs = (word.startTimeMs + deltaMs).coerceAtLeast(0L),
                            endTimeMs = (word.endTimeMs + deltaMs).coerceAtLeast(0L),
                            ruby = word.ruby.map { ruby ->
                                ruby.copy(
                                    startTimeMs = (ruby.startTimeMs + deltaMs).coerceAtLeast(0L),
                                    endTimeMs = (ruby.endTimeMs + deltaMs).coerceAtLeast(0L),
                                )
                            },
                        )
                    },
                )
            },
        )

    private fun bump() {
        _revision.update { it + 1L }
    }
}

private val remoteArtworkClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .build()

internal fun loadRemoteArtworkBitmap(url: String, targetSizePx: Int): Bitmap? = runCatching {
    val request = Request.Builder()
        .url(url)
        .header("User-Agent", "Mozilla/5.0")
        .build()
    remoteArtworkClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) return@runCatching null
        val bytes = response.body?.bytes() ?: return@runCatching null
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
        val size = targetSizePx.coerceAtLeast(1)
        val maxSide = maxOf(decoded.width, decoded.height)
        if (maxSide <= size) {
            decoded
        } else {
            val scale = size.toFloat() / maxSide
            val scaled = Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1),
                true,
            )
            if (scaled !== decoded) decoded.recycle()
            scaled
        }
    }
}.getOrNull()
