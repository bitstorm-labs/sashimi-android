package dev.bitstorm.sashimi.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.person.ServerMediaGroup
import dev.bitstorm.sashimi.core.search.RecentSearchStore
import dev.bitstorm.sashimi.core.search.SearchProgress
import dev.bitstorm.sashimi.core.search.ServerSearch
import dev.bitstorm.sashimi.core.seerr.SeerrSearch
import dev.bitstorm.sashimi.core.session.SessionIdentity
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.failed
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val searchText: String = "",
    /** Each title once, with every saved server that has it. */
    val titles: List<ServerMediaGroup> = emptyList(),
    /** More than one server was asked, so titles say where they are. */
    val severalServers: Boolean = false,
    /** Only its titles can be marked, played and downloaded from a card's menu. */
    val activeServerId: String = "",
    /** Servers that haven't answered yet, and those that couldn't be asked: [titles] may be missing theirs. */
    val waitingServers: Int = 0,
    val failedServers: Int = 0,
    val isSearching: Boolean = false,
    /**
     * Set when the server did not answer [searchText]. A failed search used to
     * read "No results found" and then offer the title from Seerr as missing:
     * a dead server told the user the title did not exist.
     */
    val error: String? = null,
    /** What [titles] and [error] are the answer to: typing runs ahead of it. */
    val answeredQuery: String = "",
) {
    /** What there is to say about [titles] besides how many there are. */
    val missing: String?
        get() =
            when {
                failedServers == 0 || error != null -> null
                failedServers == 1 -> "1 server couldn't be reached, so this list may be incomplete."
                else -> "$failedServers servers couldn't be reached, so this list may be incomplete."
            }

    /** After the count, while titles may still be added. */
    val stillWaiting: String
        get() =
            when (waitingServers) {
                0 -> ""
                1 -> " · 1 server hasn't answered yet"
                else -> " · $waitingServers servers haven't answered yet"
            }

    fun hasMenu(title: ServerMediaGroup) = title.primary.serverId == activeServerId

    /** The answer for [searchText] is still to come, so nothing may be said about it yet. */
    val isPending: Boolean get() = searchText.isNotEmpty() && (isSearching || answeredQuery != searchText)
}

/**
 * Search state: 300ms-debounced query + a 1.5s-debounced history commit that
 * only records queries the user settled on that produced results. Port of
 * MobileSearchView. Recent searches come from the shared [RecentSearchStore].
 */
class SearchViewModel(
    private val servers: ServerSearch,
    private val recentSearchStore: RecentSearchStore,
    /** "Not in your library": Seerr titles for the same query, only with a Seerr account. */
    val seerr: SeerrSearch,
    /** Another server or account, or a server added or removed. */
    changes: Flow<*> = emptyFlow<Unit>(),
) : ViewModel() {
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    val recentSearches = recentSearchStore.searches

    private var searchJob: Job? = null

    /** The last answer, from which a refresh of the same query goes on. */
    private var progress = SearchProgress()
    private var historyJob: Job? = null

    init {
        viewModelScope.launch {
            changes.collect {
                // What was found belongs to whoever searched. Nothing on its way may land either.
                searchJob?.cancel()
                show(SearchProgress(), query = "", isSearching = false)
                seerr.clear()
                val text = _state.value.searchText
                if (text.isNotEmpty()) searchJob = viewModelScope.launch { performSearch(text) }
            }
        }
        // A title requested from here says so once its page closes.
        viewModelScope.launch {
            seerr.requestsRevision.drop(1).collect {
                val now = _state.value
                // A search on its way asks Seerr itself.
                if (now.searchText.isEmpty() || now.isPending || now.error != null) return@collect
                searchJob?.cancel()
                searchJob = viewModelScope.launch { seerr.search(now.searchText, progress.items) }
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
                // One server that found something is enough, however long the others take.
                val answered =
                    _state.first { it.searchText != text || !it.isSearching || (it.answeredQuery == text && it.titles.isNotEmpty()) }
                if (text.isNotEmpty() && answered.searchText == text && answered.titles.isNotEmpty()) {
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
            show(SearchProgress(), query = "", isSearching = false)
            seerr.clear()
            return
        }
        val earlier = if (_state.value.answeredQuery == query) progress else SearchProgress()
        _state.update { it.copy(isSearching = true, error = null) }
        // Collected here, so the next keystroke ends it: no answer lands under other words.
        servers.search(query, earlier).collect { now ->
            // What Seerr had for the last query doesn't belong under this one's results.
            if (seerr.answer.value?.query != query.trim()) seerr.clear()
            show(now, query, isSearching = !now.isComplete)
        }
        if (progress.activeServerId !in progress.failures) {
            // After every library has answered, so nothing appears in both rows.
            seerr.search(query, progress.items)
        } else {
            // No answer from this server's library, so no "Not in your library" row either:
            // without one, Seerr would list titles the library may well have.
            seerr.clear()
        }
    }

    private fun show(
        now: SearchProgress,
        query: String,
        isSearching: Boolean,
    ) {
        progress = now
        _state.update {
            it.copy(
                titles = now.titles,
                severalServers = now.asked > 1,
                activeServerId = now.activeServerId,
                waitingServers = now.waiting,
                failedServers = now.failures.size,
                isSearching = isSearching,
                error = if (now.failures.size == now.asked) whyNothing(now) else null,
                answeredQuery = query,
            )
        }
    }

    private fun whyNothing(now: SearchProgress): String {
        val reasons = now.failures.values.map { ServerFailure.ofServer(it) }
        if (now.asked > 1 && reasons.all { it == ServerFailure.UNREACHABLE }) {
            return "Couldn't reach any of your servers. Check that they're running, then try again."
        }
        return failed(now.failures[now.activeServerId] ?: now.failures.values.first(), "Couldn't search your library.")
    }

    class Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SearchViewModel(
                ServiceLocator.serverSearch(),
                ServiceLocator.recentSearchStore,
                SeerrSearch(ServiceLocator.seerr),
                ServiceLocator.session.let { session ->
                    merge(
                        SessionIdentity.changes(session.activeServerId, session.currentUser),
                        session.servers
                            .map { servers -> servers.map { it.id } }
                            .distinctUntilChanged()
                            .drop(1),
                    )
                },
            ) as T
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 300L
        private const val HISTORY_DEBOUNCE_MS = 1_500L
    }
}
