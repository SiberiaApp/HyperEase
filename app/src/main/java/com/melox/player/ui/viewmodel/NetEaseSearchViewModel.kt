package com.melox.player.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.melox.player.MeloxApplication
import com.melox.player.data.netease.NetEaseSearchType
import com.melox.player.data.netease.NetEaseSearchUiState
import com.melox.player.data.netease.applySearchPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NetEaseSearchViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as MeloxApplication).netEase
    private val _state = MutableStateFlow(
        NetEaseSearchUiState(history = repository.searchHistory()),
    )
    val state = _state.asStateFlow()
    private var searchJob: Job? = null
    private var requestGeneration = 0

    fun setQuery(query: String) {
        _state.update { it.copy(query = query) }
    }

    fun submit(
        query: String,
        type: NetEaseSearchType = state.value.selectedType,
    ) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        val history = repository.addSearchHistory(cleaned)
        _state.update { it.copy(query = cleaned, history = history) }
        startSearch(cleaned, type, offset = 0, append = false)
    }

    /** Search as the user types, without adding partial keywords to history. */
    fun liveSearch(
        query: String,
        type: NetEaseSearchType = state.value.selectedType,
    ) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        val current = state.value
        if (
            cleaned == current.submittedQuery &&
            type == current.selectedType &&
            (current.loading || current.loaded || current.failed)
        ) {
            return
        }
        _state.update { it.copy(query = cleaned) }
        startSearch(cleaned, type, offset = 0, append = false)
    }

    fun selectType(type: NetEaseSearchType) {
        val current = state.value
        if (current.selectedType == type) return
        if (current.submittedQuery.isBlank()) {
            _state.update { it.copy(selectedType = type) }
            return
        }
        startSearch(current.submittedQuery, type, offset = 0, append = false)
    }

    fun loadMore() {
        val current = state.value
        if (current.loading || current.loadingMore || !current.hasMore) return
        if (current.submittedQuery.isBlank()) return
        startSearch(current.submittedQuery, current.selectedType, offset = current.offset, append = true)
    }

    fun retry() {
        val current = state.value
        if (current.loading || current.loadingMore || current.submittedQuery.isBlank()) return
        when {
            current.moreFailed -> startSearch(
                current.submittedQuery,
                current.selectedType,
                offset = current.offset,
                append = true,
            )
            current.failed -> startSearch(
                current.submittedQuery,
                current.selectedType,
                offset = 0,
                append = false,
            )
        }
    }

    fun clearResults() {
        searchJob?.cancel()
        _state.update {
            it.copy(
                songs = emptyList(),
                albums = emptyList(),
                artists = emptyList(),
                playlists = emptyList(),
                offset = 0,
                hasMore = false,
                loading = false,
                loadingMore = false,
                failed = false,
                moreFailed = false,
                loaded = false,
            )
        }
    }

    fun ensureSearch(query: String, type: NetEaseSearchType) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        // A search already in progress (including live edits on the result page) owns the state.
        // Only restore from the route when the ViewModel has no search yet, e.g. after process death.
        if (state.value.submittedQuery.isNotBlank()) return
        startSearch(cleaned, type, offset = 0, append = false)
    }

    fun removeHistory(query: String) {
        _state.update { it.copy(history = repository.removeSearchHistory(query)) }
    }

    fun clearHistory() {
        _state.update { it.copy(history = repository.clearSearchHistory()) }
    }

    private fun startSearch(
        query: String,
        type: NetEaseSearchType,
        offset: Int,
        append: Boolean,
    ) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        val generation = ++requestGeneration
        if (!append) searchJob?.cancel()
        _state.update { current ->
            if (append) {
                current.copy(
                    submittedQuery = cleaned,
                    selectedType = type,
                    loadingMore = true,
                    moreFailed = false,
                )
            } else {
                current.copy(
                    query = cleaned,
                    submittedQuery = cleaned,
                    selectedType = type,
                    songs = emptyList(),
                    albums = emptyList(),
                    artists = emptyList(),
                    playlists = emptyList(),
                    offset = 0,
                    hasMore = false,
                    loading = true,
                    loadingMore = false,
                    failed = false,
                    moreFailed = false,
                    loaded = false,
                )
            }
        }
        searchJob = viewModelScope.launch {
            val page = try {
                withContext(Dispatchers.IO) { repository.search(cleaned, type, offset) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (generation != requestGeneration) return@launch
            _state.update { current ->
                if (current.submittedQuery != cleaned || current.selectedType != type) {
                    current
                } else if (page == null) {
                    current.copy(
                        loading = if (append) current.loading else false,
                        loadingMore = false,
                        failed = !append,
                        moreFailed = append,
                    )
                } else {
                    current.applySearchPage(page, type, append)
                }
            }
        }
    }
}
