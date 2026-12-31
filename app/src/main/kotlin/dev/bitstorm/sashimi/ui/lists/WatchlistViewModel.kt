package dev.bitstorm.sashimi.ui.lists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.MissingTitleDetails
import dev.bitstorm.sashimi.core.lists.Watchlist
import dev.bitstorm.sashimi.core.lists.WatchlistEntry
import dev.bitstorm.sashimi.core.lists.WatchlistFilter
import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.core.lists.WatchlistService
import dev.bitstorm.sashimi.core.lists.WatchlistTitleDetails
import dev.bitstorm.sashimi.core.lists.WatchlistView
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrMediaKind
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.util.ResumeRefreshGate
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class WatchlistUiState(
    val isLoading: Boolean = true,
    val error: UiText? = null,
    val view: WatchlistView? = null,
    /** On-server entries' library items, keyed by normalized id. */
    val items: Map<String, BaseItemDto> = emptyMap(),
    /** Seerr's word for not-on-server entries, by entry id. Absent: no session or no answer. */
    val badges: Map<String, SeerrBadge> = emptyMap(),
    /** The server answered 404: no Watchlist (plugin removed or too old). */
    val gone: Boolean = false,
    /** Show only what is on the server. */
    val availableOnly: Boolean = false,
) {
    /** What the page shows of [view]. */
    val filter: WatchlistFilter = WatchlistFilter(view?.entries.orEmpty(), availableOnly)
}

/** The Watchlist screen: its entries, the Plex card and link, Remove a Title. */
class WatchlistViewModel(
    private val service: WatchlistService = ServiceLocator.watchlist,
    private val seerr: SeerrSession = ServiceLocator.seerr,
    private val linker: WatchlistPlexLinker<UiText> = ServiceLocator.watchlistLinker,
    /** The setting behind All or Available, and what changes it. */
    private val availableOnly: StateFlow<Boolean> = ServiceLocator.appSettings.watchlistAvailableOnly,
    private val saveAvailableOnly: (Boolean) -> Unit = { ServiceLocator.appSettings.setWatchlistAvailableOnly(it) },
) : ViewModel() {
    private val _state = MutableStateFlow(WatchlistUiState(availableOnly = availableOnly.value))
    val state: StateFlow<WatchlistUiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 2)
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    private val resumeGate = ResumeRefreshGate()

    /** The title in the spotlight (#244), keyed by entry id; only on-server entries have details to fetch. */
    val spotlight = SpotlightController(viewModelScope)

    /** Plays an on-server title ([onPlay] gets the id), or says there's nothing to play. */
    fun play(
        item: BaseItemDto,
        onPlay: (String) -> Unit,
    ) {
        viewModelScope.launch {
            spotlight.playTarget(item, _messages::tryEmit)?.let(onPlay)
        }
    }

    /** Only ever on a title the page shows. */
    private fun syncSpotlight(elseFirst: Boolean = false) {
        val shown = _state.value.filter.shown
        val byId = shown.associateBy { it.id }
        spotlight.sync(shown.map { it.id }, elseFirst) { byId[it]?.itemId }
        spotlight.selected.value
            ?.let { byId[it] }
            ?.let(::loadMissing)
    }

    private val missingDetails = MissingTitleDetails { service.details(it) }
    private val asking = mutableSetOf<String>()

    /** Not-on-server titles' provider details (backdrop, line, overview), by entry id, as they arrive. */
    private val _missing = MutableStateFlow<Map<String, WatchlistTitleDetails>>(emptyMap())
    val missing: StateFlow<Map<String, WatchlistTitleDetails>> = _missing.asStateFlow()

    /** Waits until the viewer has stayed on a title the server doesn't have. */
    private var waiting: Job? = null

    /**
     * Moves the spotlight to [entry]: the library item for an on-server title, the provider's details for one that
     * isn't. They are asked for once the viewer has stayed on it for [afterMillis].
     */
    fun select(
        entry: WatchlistEntry,
        afterMillis: Long = 0,
    ) {
        spotlight.select(entry.id, entry.itemId, afterMillis)
        waiting?.cancel()
        waiting =
            viewModelScope.launch {
                delay(afterMillis)
                loadMissing(entry)
            }
    }

    private fun loadMissing(entry: WatchlistEntry) {
        if (entry.itemId != null || missingDetails.isKnown(entry.id) || !asking.add(entry.id)) return
        viewModelScope.launch {
            try {
                missingDetails.load(entry)?.let { d -> _missing.update { it + (entry.id to d) } }
            } finally {
                asking.remove(entry.id)
            }
        }
    }

    /** The load in flight. Loads start from init, Plex link changes, resume and the card, so a newer one cancels it. */
    private var loadJob: Job? = null

    /** Entries removed here. A load that read the list before the removal reached the server still has them. */
    private val removed = mutableSetOf<String>()

    /** "Not now" is on its way: a load that answers meanwhile may not know of it yet. */
    private var dismissing = false

    init {
        load()
        // Linked, switched (the app-wide Switch prompt) or disconnected, here or in Settings: re-read the Plex line.
        // Or a title added or taken off on another page, when the server had taken it.
        viewModelScope.launch { merge(linker.changes, service.changes).collect { if (resumeGate.onChange()) load() } }
    }

    /** All, or only what is on the server: remembered on this device. */
    fun setAvailableOnly(value: Boolean) = saveAvailableOnly(value)

    init {
        // From the setting: the Watchlist can be open twice, as a tab and from Lists.
        viewModelScope.launch {
            availableOnly.collect { value ->
                if (value == _state.value.availableOnly) return@collect
                _state.update { it.copy(availableOnly = value) }
                syncSpotlight(elseFirst = true)
            }
        }
    }

    /** ＋ Add: only with Sashimi Lists 0.3.0 (asked once per server and user). */
    private val _canAdd = MutableStateFlow(false)
    val canAdd: StateFlow<Boolean> = _canAdd.asStateFlow()

    init {
        // After _canAdd exists: init blocks run in declaration order.
        viewModelScope.launch { _canAdd.value = service.v2Available() }
    }

    fun onScreenResumed() {
        if (resumeGate.onResume()) load()
        // A failed ask (offline, say) is asked again; a real answer is kept by the service.
        if (!_canAdd.value) viewModelScope.launch { _canAdd.value = service.v2Available() }
    }

    fun onScreenPaused() = resumeGate.onPause()

    fun load() {
        loadJob?.cancel()
        loadJob =
            viewModelScope.launch {
                val answer =
                    runCatchingCancellable { service.view() }.getOrElse { e ->
                        // A failure is not absence: keep what's shown, or say it couldn't load.
                        _state.update { it.copy(isLoading = false, error = watchlistErrorMessage(e)) }
                        return@launch
                    }
                if (answer == null) {
                    _state.update { WatchlistUiState(isLoading = false, gone = true, availableOnly = it.availableOnly) }
                    return@launch
                }
                val view =
                    answer.copy(
                        entries = answer.entries.filterNot { it.id in removed },
                        cardDismissed = answer.cardDismissed || dismissing,
                    )
                _state.update { it.copy(isLoading = false, error = null, view = view, gone = false) }
                syncSpotlight()
                val ids = view.entries.mapNotNull { it.itemId }
                val items = runCatchingCancellable { service.libraryItems(ids) }.getOrNull()
                if (items != null) _state.update { it.copy(items = items) }
                _state.update { it.copy(badges = badges(view.entries)) }
            }
    }

    /** Requested or not, from the person's own Seerr session; at most four at once. */
    private suspend fun badges(entries: List<WatchlistEntry>): Map<String, SeerrBadge> {
        val client = seerr.client ?: return emptyMap()
        if (!seerr.isActive) return emptyMap()
        val userId = seerr.user?.id
        val gate = Semaphore(4)
        // Children of the load, not of viewModelScope: a cancelled load cancels its lookups.
        return coroutineScope {
            entries
                .filter { it.itemId == null }
                .mapNotNull { e -> e.tmdbId?.toIntOrNull()?.let { e to it } }
                .map { (entry, tmdb) ->
                    async {
                        gate.withPermit {
                            runCatchingCancellable {
                                val kind = if (entry.isSeries) SeerrMediaKind.TV else SeerrMediaKind.MOVIE
                                entry.id to SeerrBadge.of(client.details(kind, tmdb).mediaInfo, userId)
                            }.getOrNull()
                        }
                    }
                }.awaitAll()
                .filterNotNull()
                .toMap()
        }
    }

    fun remove(entry: WatchlistEntry) {
        val before = _state.value.view ?: return
        removed += entry.id
        _state.update { it.copy(view = before.copy(entries = before.entries.filterNot { e -> e.id == entry.id })) }
        syncSpotlight()
        launchForGood(service.forThisSession()) {
            val result = runCatchingCancellable { service.remove(entry.id) }
            // Read again from here on, so the server knows best: the title may be added back.
            removed -= entry.id
            result.onFailure { e ->
                _state.update { s ->
                    s.copy(view = s.view?.let { v -> v.copy(entries = Watchlist.afterFailedRemove(v.entries, entry, before.entries)) })
                }
                // It may be the only one there is to show.
                syncSpotlight()
                _messages.say(
                    watchlistErrorMessage(e),
                    lateWatchlistMessage(uiText(R.string.lists_watchlist_remove_failed_named, entry.title), e),
                    linker::notice,
                )
            }
        }
    }

    /** "Not now": hidden at once, for good on this account; back if the server didn't take it. */
    fun dismissCard() {
        val before = _state.value.view ?: return
        dismissing = true
        _state.update { it.copy(view = before.copy(cardDismissed = true)) }
        launchForGood(service.forThisSession()) {
            val result = runCatchingCancellable { service.dismissCard() }
            dismissing = false
            // It may have read the Watchlist before the server had this.
            if (loadJob?.isActive == true) load()
            result.onFailure { e ->
                _state.update { s -> s.copy(view = s.view?.copy(cardDismissed = false)) }
                _messages.say(
                    watchlistErrorMessage(e),
                    lateWatchlistMessage(uiText(R.string.lists_watchlist_card_hide_failed), e),
                    linker::notice,
                )
            }
        }
    }

    fun disconnect() {
        launchForGood(service.forThisSession()) {
            runCatchingCancellable { linker.disconnect() }
                .onFailure { _messages.say(watchlistErrorMessage(it), lateWatchlistMessage(PLEX_STILL_LINKED, it), linker::notice) }
        }
    }

    /** A random on-server title, for Shuffle. */
    fun shuffleTarget(): String? =
        _state.value.view
            ?.entries
            ?.mapNotNull { it.itemId }
            ?.randomOrNull()
}
