package dev.bitstorm.sashimi.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.search.RecentSearchStore
import dev.bitstorm.sashimi.core.seerr.SeerrSearch
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.failed
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val searchText: String = "",
    val results: List<BaseItemDto> = emptyList(),
    val isSearching: Boolean = false,
    /**
     * Set when the server did not answer [searchText]. A failed search used to
     * read "No results found" and then offer the title from Seerr as missing:
     * a dead server told the user the title did not exist.
     */
    val error: String? = null,
    /** What [results] and [error] are the answer to: typing runs ahead of it. */
    val answeredQuery: String = "",
) {
    /** The answer for [searchText] is still to come, so nothing may be said about it yet. */
    val isPending: Boolean get() = searchText.isNotEmpty() && (isSearching || answeredQuery != searchText)
}

/**
 * Search state: 300ms-debounced query + a 1.5s-debounced history commit that
 * only records queries the user settled on that produced results. Port of
 * MobileSearchView. Recent searches come from the shared [RecentSearchStore].
 */
class SearchViewModel(
    private val client: JellyfinClient,
    private val recentSearchStore: RecentSearchStore,
    /** "Not in your library": Seerr titles for the same query, only with a Seerr account. */
    val seerr: SeerrSearch,
) : ViewModel() {
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    val recentSearches = recentSearchStore.searches

    private var searchJob: Job? = null
    private var historyJob: Job? = null

    init {
        // A title requested from here says so once its page closes.
        viewModelScope.launch {
            seerr.requestsRevision.drop(1).collect {
                val now = _state.value
                // A search on its way asks Seerr itself.
                if (now.searchText.isEmpty() || now.isPending || now.error != null) return@collect
                searchJob?.cancel()
                searchJob = viewModelScope.launch { seerr.search(now.searchText, now.results) }
            }
        }
    }

    fun onSearchTextChange(text: String) {
        _state.update { it.copy(searchText = text) }

        searchJob?.cancel()
        searchJob =
            viewModelScope.launch {
                delay(SEARCH_DEBOUNCE_MS)
                performSearch(text)
            }

        // History: only after a 1.5s settle on a query that returned results.
        historyJob?.cancel()
        historyJob =
            viewModelScope.launch {
                delay(HISTORY_DEBOUNCE_MS)
                // This query's own answer. On a slow server the search is still
                // running here, with the previous query's results on screen: they
                // put a query that then found nothing in the history, and a
                // query with none before it was never recorded at all.
                val answered = _state.first { it.searchText != text || !it.isSearching }
                if (text.isNotEmpty() && answered.searchText == text && answered.results.isNotEmpty()) {
                    recentSearchStore.add(text)
                }
            }
    }

    /** One key of a keyboard on screen. An edit that changes nothing doesn't search again. */
    fun editSearchText(edit: (String) -> String) {
        val text = _state.value.searchText
        edit(text).takeIf { it != text }?.let(::onSearchTextChange)
    }

    /** Tapping a recent-search chip re-runs it immediately. */
    fun applyRecentSearch(query: String) = onSearchTextChange(query)

    fun clearRecentSearches() = recentSearchStore.clear()

    /** The error state's Try Again: the same query, now. */
    fun retry() {
        val text = _state.value.searchText
        searchJob?.cancel()
        searchJob = viewModelScope.launch { performSearch(text) }
    }

    private suspend fun performSearch(query: String) {
        if (query.isEmpty()) {
            _state.update { it.copy(results = emptyList(), isSearching = false, error = null, answeredQuery = "") }
            seerr.clear()
            return
        }
        _state.update { it.copy(isSearching = true, error = null) }
        // runCatchingCancellable, not runCatching: the plain version catches
        // Throwable including CancellationException, so a search cancelled by the
        // next keystroke did not die at its suspension point. It resumed,
        // substituted an empty list and wrote isSearching = false -- killing the
        // spinner and leaving the PREVIOUS query's results on screen, presented
        // as the answer for the new text.
        val answer = runCatchingCancellable { client.search(query = query, limit = 50) }
        // Ignore a stale response if the text moved on.
        if (_state.value.searchText == query) {
            val results = answer.getOrNull()
            if (results == null) {
                // No library answer, so no "Not in your library" row either:
                // without one, Seerr would list titles the library may well have.
                val error = failed(answer.exceptionOrNull(), "Couldn't search your library.")
                _state.update {
                    it.copy(results = emptyList(), isSearching = false, error = error, answeredQuery = query)
                }
                seerr.clear()
                return
            }
            // What Seerr had for the last query doesn't belong under this one's results.
            if (seerr.answer.value?.query != query.trim()) seerr.clear()
            _state.update { it.copy(results = results, isSearching = false, error = null, answeredQuery = query) }
            // After the library answers, so nothing appears in both rows.
            seerr.search(query, results)
        } else {
            _state.update { it.copy(isSearching = false) }
        }
    }

    class Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SearchViewModel(ServiceLocator.client, ServiceLocator.recentSearchStore, SeerrSearch(ServiceLocator.seerr)) as T
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 300L
        private const val HISTORY_DEBOUNCE_MS = 1_500L
    }
}
