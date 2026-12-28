package dev.bitstorm.sashimi.ui.lists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.ListMadeWithoutTitleException
import dev.bitstorm.sashimi.core.lists.Watchlist
import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.core.lists.WatchlistSearchHit
import dev.bitstorm.sashimi.core.lists.WatchlistSearchResult
import dev.bitstorm.sashimi.core.lists.WatchlistService
import dev.bitstorm.sashimi.core.lists.WatchlistTitleDetails
import dev.bitstorm.sashimi.core.lists.WatchlistTitleRef
import dev.bitstorm.sashimi.core.lists.WatchlistV2
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.seerr.SeerrTitle
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.requests.findInLibrary
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

/** How long the page of a title waits for the server before it offers to try again. */
internal const val PATIENCE_MILLIS = 20_000L

/** For a change the viewer made: it still reaches the server when they leave the page at once, unless [session] is over. */
internal fun launchForGood(
    session: CoroutineContext,
    block: suspend CoroutineScope.() -> Unit,
) = ServiceLocator.appScope.launch(Dispatchers.Main + session, block = block)

/**
 * To the page that listens, or, when the viewer has left it, [late] to [elsewhere]:
 * to whichever page is open now.
 */
internal fun MutableSharedFlow<UiText>.say(
    message: UiText,
    late: UiText = message,
    elsewhere: (UiText) -> Unit = { ServiceLocator.watchlistLinker.notice(it) },
) {
    if (subscriptionCount.value > 0) tryEmit(message) else elsewhere(late)
}

/** What couldn't be done, naming what it is about, for a page that has nothing to do with it. */
internal fun lateMessage(
    what: UiText,
    e: Throwable,
    why: UiText = listErrorMessage(e),
): UiText {
    if (e is ListMadeWithoutTitleException) return why
    val reasons = (why as? UiText.Sentences)?.parts ?: listOf(why)
    // The server's part is left out where what to do about it follows: [what] has the room.
    val isLeftOut = reasons.size > 1 && (reasons.first() == UNREACHABLE || reasons.first() == SERVER_PROBLEM)
    return UiText.Sentences(listOf(what) + if (isLeftOut) reasons.drop(1) else reasons)
}

/** [lateMessage] about the Watchlist. */
internal fun lateWatchlistMessage(
    what: UiText,
    e: Throwable,
): UiText = lateMessage(what, e, watchlistErrorMessage(e))

internal val PLEX_STILL_LINKED = uiText(R.string.lists_plex_disconnect_failed)

// MARK: - ＋ Add

data class WatchlistAddUiState(
    val text: String = "",
    val isSearching: Boolean = false,
    /** The last answer for the text in the box; null before the first search. */
    val result: WatchlistSearchResult? = null,
    val error: UiText? = null,
    /** The page's own adds since the search ([WatchlistV2.key] → entry id), on top of the server's onWatchlist. */
    val added: Map<String, String> = emptyMap(),
    /** Adds on their way to the server. */
    val adding: Set<String> = emptySet(),
    /** The plugin answered 404 after all: no search on this server. */
    val unavailable: Boolean = false,
) {
    fun isAdded(hit: WatchlistSearchHit): Boolean = hit.onWatchlist || WatchlistV2.key(hit) in added
}

/** ＋ Add's search (watchlist v2 §2): debounced, the stale reply dropped, ＋ adds straight from the list. */
class WatchlistAddViewModel(
    private val service: WatchlistService = ServiceLocator.watchlist,
    private val linker: WatchlistPlexLinker<UiText> = ServiceLocator.watchlistLinker,
) : ViewModel() {
    private val _state = MutableStateFlow(WatchlistAddUiState())
    val state: StateFlow<WatchlistAddUiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 2)
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    private var searchJob: Job? = null

    fun onTextChange(text: String) {
        _state.update { it.copy(text = text) }
        searchJob?.cancel()
        if (!WatchlistV2.searchable(text)) {
            _state.update { it.copy(isSearching = false, result = null, error = null) }
            return
        }
        searchJob =
            viewModelScope.launch {
                delay(DEBOUNCE_MILLIS)
                search(text)
            }
    }

    /** Back from a title's page, where it may have been added or removed: ask again, the server's word replaces ours. */
    fun onScreenResumed() {
        if (_state.value.result == null || !WatchlistV2.searchable(_state.value.text)) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch { search(_state.value.text, fresh = true) }
    }

    fun retry() {
        searchJob?.cancel()
        searchJob = viewModelScope.launch { search(_state.value.text) }
    }

    private suspend fun search(
        text: String,
        fresh: Boolean = false,
    ) {
        _state.update { it.copy(isSearching = true, error = null) }
        runCatchingCancellable { service.search(text) }
            .onSuccess { result ->
                when {
                    result == null -> _state.update { it.copy(isSearching = false, unavailable = true) }
                    WatchlistV2.isCurrent(result, _state.value.text) ->
                        _state.update { it.copy(isSearching = false, result = result, added = if (fresh) emptyMap() else it.added) }
                    // A reply for older text: the newer search is on its way.
                    else -> Unit
                }
            }.onFailure { e -> _state.update { it.copy(isSearching = false, error = watchlistErrorMessage(e)) } }
    }

    fun add(hit: WatchlistSearchHit) {
        val key = WatchlistV2.key(hit)
        if (_state.value.isAdded(hit) || key in _state.value.adding) return
        _state.update { it.copy(adding = it.adding + key) }
        launchForGood(service.forThisSession()) {
            runCatchingCancellable { service.add(WatchlistV2.newEntry(hit)) }
                .onSuccess { reply -> _state.update { it.copy(added = it.added + (key to reply.entry.id)) } }
                .onFailure {
                    _messages.say(
                        watchlistErrorMessage(it),
                        lateWatchlistMessage(uiText(R.string.lists_watchlist_add_failed_named, hit.title), it),
                        linker::notice,
                    )
                }
            _state.update { it.copy(adding = it.adding - key) }
        }
    }

    private companion object {
        const val DEBOUNCE_MILLIS = 350L
    }
}

// MARK: - A title not on the server

sealed interface TitleDetailsState {
    data object Loading : TitleDetailsState

    data class Ready(
        val details: WatchlistTitleDetails,
    ) : TitleDetailsState

    /** No provider knows it, or the plugin is older: the page shows what it was given. */
    data object Unavailable : TitleDetailsState

    data class Failed(
        val message: UiText,
    ) : TitleDetailsState
}

data class WatchlistTitleUiState(
    val details: TitleDetailsState = TitleDetailsState.Loading,
    /** On the Watchlist, with its entry id for the toggle-off. Null id: not on it. */
    val entryId: String? = null,
    /** Whether the Watchlist state is known yet. */
    val watchlistKnown: Boolean = false,
    /** It couldn't be found out: [WatchlistTitleViewModel.load] asks again. */
    val watchlistFailed: Boolean = false,
    val saving: Boolean = false,
    /** The title is on the server after all: the page hands over to the library page. */
    val libraryItemId: String? = null,
) {
    /** The Watchlist's button is a Try Again. */
    val canCheckAgain: Boolean get() = watchlistFailed && !watchlistKnown
}

/**
 * The title page for a title the server doesn't have (watchlist v2 §3): its
 * details from the server's metadata providers, the Watchlist toggle, and the
 * existing Seerr request flow when signed into Requests.
 */
class WatchlistTitleViewModel(
    val ref: WatchlistTitleRef,
    private val service: WatchlistService = ServiceLocator.watchlist,
    private val seerr: SeerrSession = ServiceLocator.seerr,
    private val linker: WatchlistPlexLinker<UiText> = ServiceLocator.watchlistLinker,
) : ViewModel() {
    private val _state = MutableStateFlow(WatchlistTitleUiState())
    val state: StateFlow<WatchlistTitleUiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 2)
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    /** Request / Requested, from the person's own Seerr session; null when not signed in or no TMDB id. */
    private val _request = MutableStateFlow<SeerrTitle?>(null)
    val request: StateFlow<SeerrTitle?> = _request.asStateFlow()

    init {
        load()
        refreshRequest()
    }

    /** On open and on coming back (from signing into Requests, say): Request appears or goes with the sign-in. */
    fun refreshRequest() {
        val target = ref.seerrTarget()?.takeIf { seerr.isActive }
        if (target == null) {
            _request.value = null
            return
        }
        if (_request.value != null) return
        val model = SeerrTitle(target, seerr, ::findInLibrary)
        _request.value = model
        viewModelScope.launch { model.load() }
    }

    fun retryRequest() {
        val model = _request.value ?: return refreshRequest()
        viewModelScope.launch { model.load() }
    }

    private var loadJob: Job? = null

    /** One each: asking for the details again must not end the wait for a change that hangs. */
    private var loadPatience: Job? = null
    private var savePatience: Job? = null

    /**
     * A server that doesn't answer can take minutes to give up on. After a while the
     * page offers to try again; an answer that still comes counts all the same.
     */
    private fun offerTryAgainAfterAWhile(giveUp: (WatchlistTitleUiState) -> WatchlistTitleUiState) =
        viewModelScope.launch {
            delay(PATIENCE_MILLIS)
            _state.update(giveUp)
        }

    fun load() {
        _state.update { it.copy(details = TitleDetailsState.Loading, watchlistFailed = false) }
        loadPatience?.cancel()
        loadPatience =
            offerTryAgainAfterAWhile {
                val isWaiting = it.details == TitleDetailsState.Loading
                val details = if (isWaiting) TitleDetailsState.Failed(uiText(R.string.lists_details_load_failed)) else it.details
                it.copy(details = details, watchlistFailed = !it.watchlistKnown)
            }
        loadJob?.cancel()
        loadJob =
            viewModelScope.launch {
                runCatchingCancellable { service.details(ref) }
                    .onSuccess { details ->
                        if (details == null) {
                            _state.update { it.copy(details = TitleDetailsState.Unavailable) }
                            loadWatchlistState()
                        } else {
                            _state.update {
                                it.copy(
                                    details = TitleDetailsState.Ready(details),
                                    entryId = details.watchlistEntryId.takeIf { details.onWatchlist },
                                    watchlistKnown = true,
                                    watchlistFailed = false,
                                    libraryItemId = details.itemId,
                                )
                            }
                        }
                    }.onFailure { e ->
                        _state.update { it.copy(details = TitleDetailsState.Failed(watchlistErrorMessage(e))) }
                        loadWatchlistState()
                    }
            }
    }

    /** Without details, the Watchlist itself says whether the title is on it. */
    private suspend fun loadWatchlistState() {
        val view = runCatchingCancellable { service.view() }.getOrNull()
        if (view == null) {
            _state.update { it.copy(watchlistFailed = !it.watchlistKnown) }
            return
        }
        val candidate = ref.newEntry()
        val entry = view.entries.firstOrNull { it.type == ref.type && Watchlist.matches(it, candidate) }
        _state.update { it.copy(entryId = entry?.id, watchlistKnown = true, watchlistFailed = false) }
    }

    /** Counts the changes made here. */
    private var saves = 0

    /** Add to Watchlist / ✓ On Watchlist. Adding never requests the title. */
    fun toggleWatchlist() {
        val s = _state.value
        if (s.saving || !s.watchlistKnown) return
        _state.update { it.copy(saving = true) }
        savePatience?.cancel()
        savePatience =
            offerTryAgainAfterAWhile { if (it.saving) it.copy(saving = false, watchlistKnown = false, watchlistFailed = true) else it }
        val save = ++saves
        launchForGood(service.forThisSession()) {
            val entryId = s.entryId
            runCatchingCancellable {
                if (entryId != null) {
                    service.remove(entryId)
                    null
                } else {
                    val body = (s.details as? TitleDetailsState.Ready)?.let { WatchlistV2.newEntry(it.details) } ?: ref.newEntry()
                    service.add(body).entry.id
                }
            }.onSuccess { id -> if (save == saves) _state.update { it.copy(entryId = id) } }
                .onFailure {
                    val failed =
                        if (entryId != null) R.string.lists_watchlist_remove_failed_named else R.string.lists_watchlist_add_failed_named
                    _messages.say(watchlistErrorMessage(it), lateWatchlistMessage(uiText(failed, ref.title), it), linker::notice)
                }
            // Not a newer one's, made after this one was given up on.
            if (save == saves) {
                val gaveUp = !_state.value.saving
                _state.update { it.copy(saving = false) }
                savePatience?.cancel()
                // What the page has read meanwhile may be from before this change.
                if (gaveUp) load()
            }
        }
    }

    fun requestMovie() {
        val model = _request.value ?: return
        viewModelScope.launch { model.requestMovie() }
    }

    fun requestSeasons(plan: dev.bitstorm.sashimi.core.seerr.SeerrSeasonPlan) {
        val model = _request.value ?: return
        viewModelScope.launch { model.requestSeasons(plan) }
    }
}
