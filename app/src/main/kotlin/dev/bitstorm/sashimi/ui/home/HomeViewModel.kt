package dev.bitstorm.sashimi.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.home.ContinueWatchingHides
import dev.bitstorm.sashimi.core.home.ContinueWatchingSource
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.HomeRowSettings
import dev.bitstorm.sashimi.core.home.SideMenu
import dev.bitstorm.sashimi.core.lists.SharedListsService
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.session.SessionIdentity
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
import dev.bitstorm.sashimi.core.util.ResumeRefreshGate
import dev.bitstorm.sashimi.core.util.mapBounded
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.library.shuffled
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.failed
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

data class HomeUiState(
    val isLoading: Boolean = false,
    /**
     * Set when the load genuinely failed, so the UI can distinguish that from a
     * genuinely empty account. Every call used to degrade to emptyList(), which
     * rendered a full library as "Start watching something to see it here."
     * whenever the server was down -- an outage presented as an empty account,
     * with no error, no retry and no clue what to do.
     */
    val error: UiText? = null,
    /** What the libraries failed on. Without them there is nothing to show; anything less is said in its own row. */
    val failure: ServerFailure? = null,
    val continueWatching: List<BaseItemDto> = emptyList(),
    val continueWatchingLibraryNames: Map<String, String> = emptyMap(),
    val libraries: List<dev.bitstorm.sashimi.core.model.JellyfinLibrary> = emptyList(),
)

/** What the Home snackbar says after a Remove from Continue Watching. */
sealed interface RemovalNotice {
    data class Removed(
        val receipt: ContinueWatchingHides.Receipt,
    ) : RemovalNotice

    data object Failed : RemovalNotice

    data object UndoFailed : RemovalNotice
}

/** A subscribed list's Home row: the list as this viewer sees it, and how many are new. */
data class ListRowData(
    val list: dev.bitstorm.sashimi.core.lists.SharedList,
    val newIds: Set<String>,
)

/** Result of a Recently Added row load: deduped items + per-series unplayed counts. */
data class RecentlyAddedData(
    val items: List<BaseItemDto> = emptyList(),
    val badgeCounts: Map<String, Int> = emptyMap(),
    /**
     * The load failed. The row hides as if empty, but unlike an empty answer
     * this is not kept: the next Home load (resume, reconnect, Try Again) asks
     * again. Cached as empty, one blip hid the row until an app restart.
     */
    val failed: Boolean = false,
) {
    /** Whether a row holding this needs no new load. */
    val isSettled: Boolean get() = !failed
}

/**
 * Home tab state. Port of Shared/ViewModels/HomeViewModel.swift (continue-
 * watching merge + library names) plus the per-row Recently Added loading that
 * MobileRecentlyAddedRow did in its own `.task`.
 */
class HomeViewModel(
    private val client: MediaServerClient,
    val homeRowSettings: HomeRowSettings,
    private val hides: ContinueWatchingHides,
    /**
     * Outlives this ViewModel: a removal the user committed to must finish. On
     * the main thread, where accounts are switched, as everything here is.
     */
    private val appScope: CoroutineScope,
    /** Server or account switches ([SessionIdentity.changes]). */
    sessionChanges: Flow<SessionIdentity>,
    private val isOnline: StateFlow<Boolean> = ServiceLocator.networkMonitor.isOnline,
    private val sharedLists: () -> SharedListsService = { ServiceLocator.sharedLists },
    /** Says it on whichever page is open, or once the film has ended. */
    private val elsewhere: (UiText) -> Unit = { ServiceLocator.watchlistLinker.notice(it) },
) : ViewModel() {
    // Loading from the start: the first load is launched after the first
    // frame, and a not-loading empty state drew "Start watching something to
    // see it here." on every cold open, and for as long as a slow server took
    // (#316).
    private val _state = MutableStateFlow(HomeUiState(isLoading = true))
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    /** Snackbars for Remove from Continue Watching, one per removal. */
    private val _removals = MutableSharedFlow<RemovalNotice>(extraBufferCapacity = 4)
    val removals: SharedFlow<RemovalNotice> = _removals.asSharedFlow()

    /**
     * Cards removed but not yet confirmed by a reload. A load that started
     * before the removal finished would otherwise paint the card back.
     */
    private val pendingRemovals = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Recently Added results cached per libraryId. Rows read from here, so a row
     * scrolled out of and back into the LazyColumn reuses the cached data instead
     * of refetching (the source of the visible loading churn). A missing key means
     * "still loading" — the row shows placeholder cards until the value lands.
     */
    private val _recentlyAdded = MutableStateFlow<Map<String, RecentlyAddedData>>(emptyMap())
    val recentlyAdded: StateFlow<Map<String, RecentlyAddedData>> = _recentlyAdded.asStateFlow()

    /**
     * In-flight row loads, keyed by libraryId, so each row launches once.
     *
     * A Set could only record THAT a row was loading, not which coroutine, so a
     * refresh could not cancel the old one -- and the old job's removal deleted
     * the entry the NEW job had registered, defeating the in-flight guard for
     * every subsequent call.
     */
    private val loadingRows = mutableMapOf<String, Job>()

    /** Invalidates row loads started before the current refresh. */
    private var rowGeneration = 0

    val rows = homeRowSettings.rows

    /** The search that is on its way. */
    private var shuffling: Any? = null

    /** The Shuffle button's item, from [library]. Null when there is none ([say] then gets the reason) or one is on its way. */
    suspend fun shuffleItem(
        library: JellyfinLibrary,
        mode: TvShuffleMode,
        say: (UiText) -> Unit,
    ): BaseItemDto? {
        if (shuffling != null) return null
        val mine = Any()
        shuffling = mine
        try {
            return client.shuffled(library.id, library.collectionType, mode, say)
        } finally {
            if (shuffling === mine) shuffling = null
        }
    }

    /**
     * The rows the phone's Home lists. Without the libraries, a row that has nothing yet
     * is left out: its placeholder cards would say that something is still loading.
     */
    val shownRows: StateFlow<List<HomeRowConfig>> =
        combine(rows, _state, _recentlyAdded, ::shown)
            .stateIn(viewModelScope, SharingStarted.Eagerly, shown(rows.value, _state.value, _recentlyAdded.value))

    private fun shown(
        rows: List<HomeRowConfig>,
        state: HomeUiState,
        loaded: Map<String, RecentlyAddedData>,
    ) = rows.filter {
        // Menu-only entries (Search, Watchlist, Lists, Dashboard, Downloads) hold a place in the order, not a row.
        it.isEnabled &&
            !it.isMenuOnly &&
            SideMenu.isOffered(it.kind, client.capabilities) &&
            (it.kind != HomeRowConfig.Kind.LIBRARY || state.failure == null || it.libraryId in loaded)
    }

    /**
     * Subscribed lists by playlist id, loaded after the other rows so Home
     * never waits on them. A missing key: still loading (or the list is gone).
     */
    private val _listRows = MutableStateFlow<Map<String, ListRowData>>(emptyMap())
    val listRows: StateFlow<Map<String, ListRowData>> = _listRows.asStateFlow()

    private var listsJob: Job? = null

    init {
        // A server switch (logo menu) keeps Home composed, so nothing else
        // reloads it: the old server's rows stayed, and their cards opened ids
        // that mean nothing on the new server. Drop them and load afresh.
        viewModelScope.launch {
            sessionChanges.collect {
                pendingRemovals.value = emptySet()
                // That one ends by itself, but a server out of reach takes its time.
                shuffling = null
                listsJob?.cancel()
                _listRows.value = emptyMap()
                forgetRowLoads()
                _recentlyAdded.value = emptyMap()
                _state.value = HomeUiState(isLoading = true)
                loadJob?.cancel()
                loadJob = launch { load(rows = RowRefresh.CLEAR) }
            }
        }
        // Reload when connectivity returns: content that loaded (or failed)
        // while offline is stale, and the offline->online composable swap
        // alone doesn't refetch reliably.
        viewModelScope.launch {
            var wasOnline = isOnline.value
            isOnline.collect { online ->
                if (online && !wasOnline) loadContent()
                wasOnline = online
            }
        }
    }

    /**
     * Reloads Home, replacing any reload still in flight. Its Recently Added
     * rows refresh in place: they were cached for the ViewModel's life, so
     * "N new" badges and new titles stayed stale after playback until a pull
     * to refresh (#316).
     */
    fun loadContent() {
        _state.update { it.copy(isLoading = it.continueWatching.isEmpty()) }
        loadJob?.cancel()
        loadJob = viewModelScope.launch { load(rows = RowRefresh.IN_PLACE) }
    }

    /** The latest [loadContent]; init, resume, Try Again and the online transition can overlap. */
    private var loadJob: Job? = null

    /**
     * Bumped by every [load]. A load writes state only while it is the newest:
     * loads launched from different places (and from [appScope] after a
     * removal) could finish out of order, and the slower, older one painted
     * its rows over the newer answer (#316).
     */
    private val loadGeneration = AtomicInteger()

    private enum class RowRefresh {
        /** Keep the cached rows. */
        NONE,

        /** Refetch every row, showing the old content until the new arrives. */
        IN_PLACE,

        /** Drop every row to placeholders and refetch (a server switch, pull to refresh). */
        CLEAR,
    }

    private val resumeGate = ResumeRefreshGate()

    /** Every RESUME of Home but the first reloads it. */
    fun onScreenResumed() {
        if (resumeGate.onResume()) loadContent()
    }

    /** Suspending reload for pull-to-refresh (the caller drives the spinner). */
    suspend fun refresh() = load(rows = RowRefresh.CLEAR)

    /** Everything a load asks for and writes is for whoever was signed in when it began; if that changes, it starts again. */
    private suspend fun load(rows: RowRefresh = RowRefresh.NONE) {
        val generation = loadGeneration.incrementAndGet()
        val session = client.forThisSession()
        try {
            withContext(session) { load(rows, generation, session) }
        } catch (e: CancellationException) {
            // Cancelled itself, or only out of date?
            currentCoroutineContext().ensureActive()
            if (viewModelScope.isActive && generation == loadGeneration.get()) load(rows)
        }
    }

    private suspend fun load(
        rows: RowRefresh,
        generation: Int,
        session: CoroutineContext,
    ) {
        fun isCurrent() = generation == loadGeneration.get()
        // Cancellable: a superseded load is cancelled, and plain runCatching
        // turned that into "Something went wrong" over the newer load.
        runCatchingCancellable {
            // Each row is still individually tolerant -- one failing row should
            // not blank the others -- but the RESULTS are kept so a total
            // failure can be told apart from a genuinely empty account.
            val librariesDeferred = viewModelScope.async(session) { runCatchingCancellable { client.getUserViews() } }
            val continueWatchingDeferred =
                viewModelScope.async(session) { runCatchingCancellable { ContinueWatchingSource.load(client, hides) } }
            val librariesResult = librariesDeferred.await()

            // Libraries are the load-bearing call: a user with an account always
            // has at least one, so its failure means the server did not answer.
            if (librariesResult.isFailure) {
                continueWatchingDeferred.cancel()
                if (!isCurrent()) return@runCatchingCancellable
                val failure = ServerFailure.ofServer(librariesResult.exceptionOrNull())
                val error = failed(failure, R.string.home_library_load_failed)
                _state.update { it.copy(isLoading = false, error = error, failure = failure) }
                return@runCatchingCancellable
            }

            val libs = librariesResult.getOrDefault(emptyList())
            val removedNow = pendingRemovals.value
            val cwResult = continueWatchingDeferred.await()
            val cw = cwResult.getOrNull()?.filterNot { it.id in removedNow }
            val mediaLibraries = libs.filter { SideMenu.isMediaLibrary(it.collectionType) }
            if (!isCurrent()) return@runCatchingCancellable
            client.checkSession()
            homeRowSettings.updateLibraries(mediaLibraries)
            // The libraries answered but Continue Watching did not: the rows
            // still show, with a retry, rather than an empty row that reads as
            // "nothing to continue". A row already on screen is kept.
            val cwError = if (cw == null) uiText(R.string.home_continue_watching_load_failed) else null
            _state.update {
                it.copy(
                    isLoading = false,
                    error = cwError,
                    failure = null,
                    continueWatching = cw ?: it.continueWatching,
                    libraries = mediaLibraries,
                )
            }
            if (rows != RowRefresh.NONE) {
                // Cancel, don't just forget. RecentlyAddedLoader issues a
                // getLatestMedia plus up to 20 getItem calls for a TV
                // library, so these live for seconds: clearing the set left the
                // old load running, and if it finished second its stale result
                // overwrote the fresh one and the row showed pre-refresh content
                // until you navigated away and back.
                forgetRowLoads()
                if (rows == RowRefresh.CLEAR) _recentlyAdded.value = emptyMap()
            }
            prefetchRecentlyAdded(mediaLibraries, force = rows == RowRefresh.IN_PLACE)
            loadListRows()
            loadContinueWatchingLibraryNames(cw ?: _state.value.continueWatching, ::isCurrent)
        }.onFailure {
            if (!isCurrent()) return@onFailure
            _state.update {
                it.copy(isLoading = false, error = uiText(R.string.home_library_failed_unexpectedly), failure = ServerFailure.ERROR)
            }
        }
    }

    private fun forgetRowLoads() {
        rowGeneration += 1
        loadingRows.values.forEach { it.cancel() }
        loadingRows.clear()
    }

    /**
     * Kick off every enabled library row's Recently Added load up front (parallel),
     * so the data is usually ready before the row scrolls into view — replacing the
     * old per-row lazy fetch that spun a spinner each time a row appeared.
     */
    private fun prefetchRecentlyAdded(
        libraries: List<JellyfinLibrary>,
        force: Boolean,
    ) {
        val byId = libraries.associateBy { it.id }
        for (row in homeRowSettings.rows.value) {
            if (row.kind != HomeRowConfig.Kind.LIBRARY || !row.isEnabled) continue
            val libraryId = row.libraryId ?: continue
            loadRecentlyAdded(libraryId, row.libraryName ?: "", byId[libraryId]?.collectionType, force)
        }
    }

    /**
     * Load a row's Recently Added once and cache it by libraryId. Idempotent: a row
     * already cached (a failed load does not count) or in flight is skipped, so scrolling it back into view never
     * refetches. Safe to call from row composition as a fallback for rows not
     * covered by the up-front prefetch.
     */
    fun ensureRecentlyAdded(
        libraryId: String,
        libraryName: String,
        collectionType: String?,
    ) = loadRecentlyAdded(libraryId, libraryName, collectionType, force = false)

    /** [force]: refetch a row that is already cached (a reload refreshing in place). */
    private fun loadRecentlyAdded(
        libraryId: String,
        libraryName: String,
        collectionType: String?,
        force: Boolean,
    ) {
        if (!force && _recentlyAdded.value[libraryId]?.isSettled == true) return
        if (loadingRows[libraryId]?.isActive == true) return
        val generation = rowGeneration
        loadingRows[libraryId] =
            viewModelScope.launch(client.forThisSession()) {
                val result =
                    runCatchingCancellable {
                        RecentlyAddedLoader.load(client, libraryId, libraryName, collectionType)
                    }.getOrElse { RecentlyAddedData(failed = true) }
                // A refresh that started after this load owns the row now.
                if (generation != rowGeneration) return@launch
                client.checkSession()
                _recentlyAdded.update { rows ->
                    // A failed refresh keeps a good row already on screen; the
                    // failed marker is only for a row that has nothing yet.
                    // Resume refreshes every row, so overwriting made rows
                    // vanish on any blip.
                    if (result.failed && rows[libraryId]?.isSettled == true) rows else rows + (libraryId to result)
                }
                // Only clear the entry if it is still OURS -- removing blindly
                // deleted a newer job's registration.
                if (loadingRows[libraryId] === coroutineContext[Job]) loadingRows.remove(libraryId)
            }
    }

    /**
     * Subscribed lists become Home rows. Each list loads on its own, in
     * parallel; a list that answers 404 (deleted, or made private) loses its
     * row and is pruned from the subscriptions on their next save. Any other
     * failure keeps the row as it was, so a blip never unsubscribes anyone.
     * The rows and their settings belong to the account the load began for: an
     * answer that comes after a switch goes nowhere.
     */
    private fun loadListRows() {
        listsJob?.cancel()
        if (!client.capabilities.lists) return
        listsJob =
            viewModelScope.launch(client.forThisSession()) {
                val service = sharedLists()
                val subs = runCatchingCancellable { service.subscriptions() }.getOrNull() ?: return@launch
                // Every row's creator in one plugin call, not one per list.
                val owners = service.owners(subs.map { it.id })
                val loaded =
                    subs
                        .map { sub -> sub to async { runCatchingCancellable { service.list(sub.id, owners) } } }
                        .map { (sub, result) -> Triple(sub, result.await().getOrNull(), result.await().isSuccess) }
                client.checkSession()
                val titles = homeRowSettings.rows.value.associate { it.listId to it.listTitle }
                homeRowSettings.updateListRows(
                    loaded
                        .filter { (sub, list, ok) -> list != null || !ok && sub.id !in service.missing }
                        .map { (sub, list, _) -> sub.id to (list?.rowTitle ?: titles[sub.id] ?: "List") },
                )
                _listRows.value =
                    loaded
                        .mapNotNull { (sub, list, _) ->
                            list ?: return@mapNotNull null
                            val seen = sub.seen.toSet()
                            sub.id to ListRowData(list, list.displayIds.filterNot { it in seen }.toSet())
                        }.toMap()
            }
    }

    /**
     * Remove from Continue Watching: the card goes at once, the server (or the
     * local hide store) is updated, then the row reloads. A failure puts the
     * card back on that reload and says so.
     */
    fun removeFromContinueWatching(item: BaseItemDto) {
        pendingRemovals.update { it + item.id }
        _state.update { s -> s.copy(continueWatching = s.continueWatching.filterNot { it.id == item.id }) }
        appScope.launch(Dispatchers.Main + client.forThisSession()) {
            try {
                val result = hides.remove(client, item)
                // The next person neither hears of it nor can undo it.
                client.checkSession()
                if (result is ContinueWatchingHides.Result.Failed) pendingRemovals.update { it - item.id }
                when (result) {
                    is ContinueWatchingHides.Result.Removed -> _removals.tryEmit(RemovalNotice.Removed(result.receipt))
                    is ContinueWatchingHides.Result.Failed ->
                        sayFailed(RemovalNotice.Failed, uiText(R.string.home_remove_continue_failed_named, item.rowTitle))
                }
                load()
            } finally {
                pendingRemovals.update { it - item.id }
            }
        }
    }

    fun undoRemoval(receipt: ContinueWatchingHides.Receipt) {
        // The removal's own reload may still be running; until it ends the card
        // counts as removed, and the reload below would leave it out again.
        pendingRemovals.update { it - receipt.item.id }
        appScope.launch(Dispatchers.Main + client.forThisSession()) {
            val restored = runCatchingCancellable { hides.undo(client, receipt) }
            client.checkSession()
            if (restored.isFailure) {
                sayFailed(RemovalNotice.UndoFailed, uiText(R.string.home_restore_continue_failed_named, receipt.item.rowTitle))
            }
            load()
        }
    }

    /** On Home, or, when the viewer has left it, [late], which names the title. */
    private fun sayFailed(
        notice: RemovalNotice,
        late: UiText,
    ) {
        if (_removals.subscriptionCount.value > 0) _removals.tryEmit(notice) else elsewhere(late)
    }

    private val BaseItemDto.rowTitle: String get() = seriesName ?: name

    private suspend fun loadContinueWatchingLibraryNames(
        items: List<BaseItemDto>,
        isCurrent: () -> Boolean,
    ) {
        val seriesIds =
            items.mapNotNull { if (it.type == ItemType.EPISODE) it.seriesId else it.id }.toSet()
        // A few lookups at a time: one getItemAncestors per series, one after
        // another, kept the row's library labels waiting on a slow server (#316).
        val libraryBySeries =
            seriesIds
                .mapBounded { seriesId ->
                    runCatchingCancellable {
                        client.getItemAncestors(seriesId).firstOrNull { it.type == ItemType.COLLECTION_FOLDER }
                    }.getOrNull()?.let { seriesId to it.name }
                }.filterNotNull()
                .toMap()
        val names = mutableMapOf<String, String>()
        for (item in items) {
            val name = libraryBySeries[item.seriesId] ?: libraryBySeries[item.id] ?: continue
            names[item.id] = name
        }
        if (!isCurrent()) return
        _state.update { it.copy(continueWatchingLibraryNames = names) }
    }

    class Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            HomeViewModel(
                ServiceLocator.client,
                ServiceLocator.homeRowSettings,
                ServiceLocator.continueWatchingHides,
                ServiceLocator.appScope,
                SessionIdentity.changes(ServiceLocator.session.activeServerId, ServiceLocator.session.currentUser),
            ) as T
    }
}
