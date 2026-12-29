package com.melox.player.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.melox.player.MeloxApplication
import com.melox.player.data.netease.ExploreBody
import com.melox.player.data.netease.ExploreTile
import com.melox.player.data.netease.NetEaseDiscoverySlot
import com.melox.player.data.netease.NetEaseSong
import com.melox.player.data.netease.allSongs
import com.melox.player.data.netease.netEaseExploreSlotOrder
import com.melox.player.data.netease.songColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal enum class ExploreSlotPhase { IDLE, LOADING, READY, EMPTY, FAILED }

internal data class ExploreSlotState(
    val phase: ExploreSlotPhase = ExploreSlotPhase.IDLE,
    val body: ExploreBody? = null,
    val error: String? = null,
    val requestVersion: Long = 0L,
)

internal data class NetEaseExploreUiState(
    val ownerKey: String? = null,
    val sessionEpoch: Long = 0L,
    val generation: Long = 0L,
    val loaded: Boolean = false,
    val refreshing: Boolean = false,
    val slots: Map<String, ExploreSlotState> = emptyMap(),
)

internal class NetEaseExploreViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as MeloxApplication).netEase
    private val _state = MutableStateFlow(NetEaseExploreUiState())
    val state = _state.asStateFlow()

    private val slotJobs = mutableMapOf<String, Job>()

    fun syncSession(restoring: Boolean, userId: Long?, sessionEpoch: Long) {
        if (restoring) return
        val owner = userId?.takeIf { it > 0L }?.let { "user:$it" } ?: "guest"
        val current = _state.value
        if (current.ownerKey == owner && current.sessionEpoch == sessionEpoch) return
        cancelSlotJobs()
        _state.value = NetEaseExploreUiState(ownerKey = owner, sessionEpoch = sessionEpoch)
    }

    fun ensureLoaded() {
        val current = _state.value
        if (current.ownerKey == null || current.loaded || current.generation > 0L) return
        _state.update { it.copy(loaded = true) }
        loadGeneration(initial = true)
    }

    fun refresh() {
        val current = _state.value
        if (current.ownerKey == null || current.refreshing) return
        if (!current.loaded) {
            ensureLoaded()
            return
        }
        cancelSlotJobs()
        loadGeneration(initial = false)
    }

    fun retryBlock(slot: NetEaseDiscoverySlot) {
        val current = _state.value
        val owner = current.ownerKey ?: return
        if (slotJobs[slot.key]?.isActive == true) return
        val previous = current.slots[slot.key] ?: ExploreSlotState()
        val version = previous.requestVersion + 1L
        _state.update { state ->
            state.copy(
                slots = state.slots + (slot.key to previous.copy(
                    phase = ExploreSlotPhase.LOADING,
                    error = null,
                    requestVersion = version,
                )),
            )
        }
        launchSlot(
            slot = slot,
            ownerKey = owner,
            epoch = current.sessionEpoch,
            generation = current.generation,
            version = version,
            semaphore = Semaphore(3),
        )
    }

    private fun loadGeneration(initial: Boolean) {
        val base = _state.value
        val owner = base.ownerKey ?: return
        val generation = base.generation + 1L
        _state.update { state ->
            val slots = state.slots.mapValues { (_, slot) ->
                slot.copy(
                    phase = if (slot.body == null) ExploreSlotPhase.LOADING else slot.phase,
                    error = null,
                    requestVersion = slot.requestVersion + 1L,
                )
            } + netEaseExploreSlotOrder.filter { it.key !in state.slots }.associate { slot ->
                slot.key to ExploreSlotState(phase = ExploreSlotPhase.LOADING, requestVersion = 1L)
            }
            state.copy(
                generation = generation,
                loaded = true,
                refreshing = !initial || state.slots.isNotEmpty(),
                slots = slots,
            )
        }
        val semaphore = Semaphore(3)
        netEaseExploreSlotOrder.forEach { slot ->
            val version = _state.value.slots[slot.key]?.requestVersion ?: 1L
            launchSlot(slot, owner, base.sessionEpoch, generation, version, semaphore)
        }
    }

    private fun launchSlot(
        slot: NetEaseDiscoverySlot,
        ownerKey: String,
        epoch: Long,
        generation: Long,
        version: Long,
        semaphore: Semaphore,
    ) {
        val job = viewModelScope.launch {
            val outcome = try {
                semaphore.withPermit {
                    withContext(Dispatchers.IO) { fetch(slot) }
                }.let { body ->
                    if (body.isEmptyData()) SlotOutcome.Empty else SlotOutcome.Success(body)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                SlotOutcome.Failure(failure.message)
            }
            _state.update { current ->
                if (current.ownerKey != ownerKey || current.sessionEpoch != epoch || current.generation != generation) {
                    current
                } else {
                    val latest = current.slots[slot.key]
                    if (latest == null || latest.requestVersion != version) current
                    else {
                        val updated = when (outcome) {
                            is SlotOutcome.Success -> latest.copy(
                                phase = ExploreSlotPhase.READY,
                                body = outcome.body,
                                error = null,
                            )
                            SlotOutcome.Empty -> latest.copy(
                                phase = ExploreSlotPhase.EMPTY,
                                body = null,
                                error = null,
                            )
                            is SlotOutcome.Failure -> latest.copy(
                                phase = ExploreSlotPhase.FAILED,
                                error = outcome.message,
                            )
                        }
                        val nextSlots = current.slots + (slot.key to updated)
                        val settled = netEaseExploreSlotOrder.all { key ->
                            val state = nextSlots[key.key]?.phase
                            state != ExploreSlotPhase.IDLE && state != ExploreSlotPhase.LOADING
                        }
                        current.copy(
                            slots = nextSlots,
                            refreshing = current.refreshing && !settled,
                        )
                    }
                }
            }
        }
        slotJobs[slot.key] = job
    }

    private fun fetch(slot: NetEaseDiscoverySlot): ExploreBody = when (slot) {
        NetEaseDiscoverySlot.FOCUS -> ExploreBody.Focus(
            repository.discoveryBanners(7),
        )
        NetEaseDiscoverySlot.FRESH_SONGS -> {
            val songs = repository.discoveryNewSongs(12)
            ExploreBody.Songs(songColumns("fresh", songs, 3))
        }
        NetEaseDiscoverySlot.CHARTS -> ExploreBody.Covers(repository.discoveryCharts(8))
        NetEaseDiscoverySlot.NEW_ALBUMS -> ExploreBody.Covers(repository.discoveryNewAlbums(12))
        NetEaseDiscoverySlot.CURATED -> ExploreBody.Covers(repository.discoveryPlaylists(12))
    }

    private sealed interface SlotOutcome {
        data class Success(val body: ExploreBody) : SlotOutcome
        data object Empty : SlotOutcome
        data class Failure(val message: String?) : SlotOutcome
    }

    private fun ExploreBody?.isEmptyData(): Boolean = when (this) {
        null -> true
        is ExploreBody.Focus -> items.isEmpty()
        is ExploreBody.Songs -> allSongs(columns).isEmpty()
        is ExploreBody.Covers -> items.isEmpty()
        is ExploreBody.Genres -> items.isEmpty()
    }

    suspend fun songById(id: Long): NetEaseSong? =
        if (id <= 0L) null else withContext(Dispatchers.IO) {
            runCatching { repository.songDetails(listOf(id)).firstOrNull() }.getOrNull()
        }

    private fun cancelSlotJobs() {
        slotJobs.values.forEach { it.cancel() }
        slotJobs.clear()
    }
}
