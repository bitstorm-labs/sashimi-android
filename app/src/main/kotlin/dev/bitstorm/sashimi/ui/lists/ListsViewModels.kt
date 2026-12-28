package dev.bitstorm.sashimi.ui.lists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.AddResult
import dev.bitstorm.sashimi.core.lists.AddToListPicker
import dev.bitstorm.sashimi.core.lists.AddToListTarget
import dev.bitstorm.sashimi.core.lists.AddToListUiState
import dev.bitstorm.sashimi.core.lists.ListItem
import dev.bitstorm.sashimi.core.lists.ListMadeWithoutTitleException
import dev.bitstorm.sashimi.core.lists.NoEpisodesException
import dev.bitstorm.sashimi.core.lists.SharedList
import dev.bitstorm.sashimi.core.lists.SharedListsService
import dev.bitstorm.sashimi.core.lists.Watchlist
import dev.bitstorm.sashimi.core.lists.WatchlistService
import dev.bitstorm.sashimi.core.lists.WatchlistView
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.util.ResumeRefreshGate
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.OptimisticToggle
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.CoroutineContext

/** What a failed list call tells the user. */
internal fun listErrorMessage(e: Throwable): UiText =
    when (e) {
        is NoEpisodesException -> uiText(R.string.lists_no_episodes)
        is ListMadeWithoutTitleException -> uiText(R.string.lists_made_without_title, e.listName)
        is JellyfinError.Forbidden -> uiText(R.string.lists_only_maker_changes)
        else ->
            when (ServerFailure.of(e)) {
                ServerFailure.GONE -> uiText(R.string.lists_gone)
                ServerFailure.UNREACHABLE -> UiText.Sentences(listOf(UNREACHABLE, TRY_AGAIN))
                else -> UiText.Sentences(listOf(SERVER_PROBLEM, TRY_AGAIN))
            }
    }

internal val UNREACHABLE = uiText(R.string.lists_unreachable)
internal val SERVER_PROBLEM = uiText(R.string.lists_server_problem)
private val TRY_AGAIN = uiText(R.string.common_try_again_sentence)

/** [listErrorMessage] for all the lists at once, which can't be gone. */
internal fun listsErrorMessage(e: Throwable): UiText =
    if (ServerFailure.ofServer(e) == ServerFailure.UNREACHABLE) {
        UiText.Sentences(listOf(UNREACHABLE, TRY_AGAIN))
    } else {
        listErrorMessage(e)
    }

/** [listErrorMessage] for the Watchlist, which has nobody else's lists in it. */
internal fun watchlistErrorMessage(e: Throwable): UiText =
    if (e is JellyfinError.Forbidden) uiText(R.string.lists_watchlist_forbidden) else listErrorMessage(e)

// MARK: - Lists page

data class ListsUiState(
    val isLoading: Boolean = true,
    val error: UiText? = null,
    val mine: List<SharedList> = emptyList(),
    val others: List<SharedList> = emptyList(),
    val subscribed: Set<String> = emptySet(),
    /** The Watchlist card, first in Your lists. Null: the server has no Watchlist (or not yet loaded). */
    val watchlist: WatchlistSlot? = null,
)

/** The Watchlist card's state on the Lists page. */
sealed interface WatchlistSlot {
    data class Ready(
        val view: WatchlistView,
        /** The library items behind the cover's on-server entries ([Watchlist.cover]), by normalized id. */
        val coverItems: Map<String, BaseItemDto> = emptyMap(),
    ) : WatchlistSlot

    /** The server has a Watchlist (or may), but reading it failed: the card stays, saying so. */
    data object Failed : WatchlistSlot
}

/** The Lists page: the Watchlist and your lists, then everyone's public lists. */
class ListsViewModel(
    private val service: SharedListsService = ServiceLocator.sharedLists,
    private val watchlist: WatchlistService = ServiceLocator.watchlist,
) : ViewModel() {
    private val _state = MutableStateFlow(ListsUiState())
    val state: StateFlow<ListsUiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 2)
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    private val resumeGate = ResumeRefreshGate()

    fun onScreenResumed() {
        if (resumeGate.onResume()) load()
    }

    fun onScreenPaused() = resumeGate.onPause()

    /** The load in flight. A newer one replaces it, or the older answer could land last and hide a list just made. */
    private var loadJob: Job? = null

    init {
        load()
        // Also a change that was still on its way when the viewer left its page.
        viewModelScope.launch { merge(watchlist.changes, service.changes).collect { if (resumeGate.onChange()) load() } }
    }

    fun load() {
        loadJob?.cancel()
        loadJob =
            viewModelScope.launch {
                val subs = async { runCatchingCancellable { service.subscriptions() } }
                val watchlistSlot = async { loadWatchlistSlot() }
                val lists = runCatchingCancellable { service.allLists() }
                lists
                    .onSuccess { all ->
                        val subscribed =
                            subs
                                .await()
                                .getOrNull()
                                ?.map { it.id }
                                ?.toSet() ?: _state.value.subscribed
                        _state.value =
                            ListsUiState(
                                isLoading = false,
                                mine = all.filter { it.isMine },
                                others = all.filterNot { it.isMine },
                                subscribed = subscribed,
                                watchlist = watchlistSlot.await(),
                            )
                    }.onFailure { e -> _state.update { it.copy(isLoading = false, error = listsErrorMessage(e)) } }
            }
    }

    /** A 404 means no card. Any other failure keeps the card, reading "Couldn't load". */
    private suspend fun loadWatchlistSlot(): WatchlistSlot? {
        val view = runCatchingCancellable { watchlist.view() }.getOrElse { return WatchlistSlot.Failed } ?: return null
        val onServer = Watchlist.cover(view).mapNotNull { it.itemId }
        // Without them the cover still draws: those posters fall back to the entry's own.
        val items = runCatchingCancellable { watchlist.libraryItems(onServer) }.getOrNull().orEmpty()
        return WatchlistSlot.Ready(view, items)
    }

    /** A new, empty list; [onCreated] gets its id. */
    fun create(
        name: String,
        isPublic: Boolean,
        onCreated: (String) -> Unit,
    ) {
        launchForGood(service.forThisSession()) {
            runCatchingCancellable { service.create(name.trim(), isPublic) }
                .onSuccess { id ->
                    load()
                    // Not on somebody who has gone on to another page.
                    if (viewModelScope.isActive) onCreated(id)
                }.onFailure {
                    _messages.say(
                        listErrorMessage(it),
                        lateMessage(uiText(R.string.lists_create_failed_named, name.trim()), it),
                    )
                }
        }
    }
}

// MARK: - List detail

data class ListDetailUiState(
    val isLoading: Boolean = true,
    val list: SharedList? = null,
    /** 404: deleted, or made private by its owner. */
    val gone: Boolean = false,
    val error: UiText? = null,
    /** Why there is no [list] to show; stays while it is asked for again. */
    val failure: ServerFailure? = null,
    val subscribed: Boolean = false,
    /** Cards added since the viewer last opened it (subscribers only), fixed at open. */
    val newIds: Set<String> = emptySet(),
    val deleted: Boolean = false,
    /** A Public/Private change is being sent and checked against the server. */
    val publicSaving: Boolean = false,
)

/** One list: the subscriber view, plus the owner's tools on your own list. */
class ListDetailViewModel(
    private val listId: String,
    private val service: SharedListsService = ServiceLocator.sharedLists,
    /** Tells the viewer once they have left this page. */
    private val notice: (UiText) -> Unit = { ServiceLocator.watchlistLinker.notice(it) },
) : ViewModel() {
    private val _state = MutableStateFlow(ListDetailUiState())
    val state: StateFlow<ListDetailUiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 2)
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    private val resumeGate = ResumeRefreshGate()

    /** The title in the spotlight (#244). A card's key and library id are both its display id. */
    val spotlight = SpotlightController(viewModelScope)

    /** Plays the spotlit title ([onPlay] gets the id), or says there's nothing to play. */
    fun play(
        item: BaseItemDto,
        onPlay: (String) -> Unit,
    ) {
        viewModelScope.launch {
            spotlight.playTarget(item, _messages::tryEmit)?.let(onPlay)
        }
    }

    fun onScreenResumed() {
        if (!resumeGate.onResume()) return
        load(markSeen = false)
        spotlight.selected.value?.let(spotlight::refresh)
    }

    /** [item] was marked as watched or a favourite from its menu. */
    fun onItemChanged(item: BaseItemDto) {
        load(markSeen = false)
        spotlight.refresh(item.id)
    }

    /** The load in flight; a newer one replaces it, so an older answer can't undo a change on screen. */
    private var loadJob: Job? = null

    /** The opening load (which marks what is new) has not finished; the load that replaces it does its part. */
    private var opening = false

    private val subscribeToggle = OptimisticToggle()

    init {
        load(markSeen = true)
    }

    /** For a page with nothing on it. */
    fun retry() = load(markSeen = false)

    /** Nothing is shown or recorded once [session] is over. */
    private fun load(
        markSeen: Boolean,
        session: CoroutineContext = service.forThisSession(),
    ) {
        if (markSeen) opening = true
        val subscribeMark = subscribeToggle.mark()
        loadJob?.cancel()
        if (_state.value.list == null) _state.update { it.copy(isLoading = true) }
        loadJob =
            viewModelScope.launch(session) {
                val subs = async { runCatchingCancellable { service.subscriptions() } }
                val result = runCatchingCancellable { service.list(listId) }
                val list =
                    result.getOrElse { e ->
                        _state.update {
                            it.copy(
                                isLoading = false,
                                gone = false,
                                error = listErrorMessage(e),
                                failure = ServerFailure.of(e),
                            )
                        }
                        return@launch
                    }
                if (list == null) {
                    _state.update { it.copy(isLoading = false, gone = true, list = null) }
                    return@launch
                }
                val sub = subs.await().getOrNull()?.firstOrNull { it.id == listId }
                val isOpening = opening
                opening = false
                val newIds =
                    if (isOpening && sub != null) {
                        val seen = sub.seen.toSet()
                        list.displayIds.filterNot { it in seen }.toSet()
                    } else {
                        _state.value.newIds
                    }
                _state.update {
                    it.copy(
                        isLoading = false,
                        list = list,
                        gone = false,
                        error = null,
                        failure = null,
                        // Asked for before the viewer tapped Subscribe: the switch on screen is newer.
                        subscribed = if (subscribeToggle.changedSince(subscribeMark)) it.subscribed else sub != null,
                        newIds = newIds,
                    )
                }
                spotlight.sync(list.displayIds) { it }
                // Opening a subscribed list means what it shows now has been seen.
                if (isOpening && sub != null && newIds.isNotEmpty()) {
                    ServiceLocator.appScope.launch(session) { runCatchingCancellable { service.markSeen(list) } }
                }
            }
    }

    private fun mutate(
        reload: Boolean = true,
        block: suspend (SharedList) -> Unit,
    ) {
        val list = _state.value.list ?: return
        launchForGood(service.forThisSession()) {
            runCatchingCancellable { block(list) }
                .onSuccess { if (reload) load(markSeen = false) }
                .onFailure {
                    _messages.say(
                        listErrorMessage(it),
                        lateMessage(uiText(R.string.lists_change_failed_named, list.name), it),
                        notice,
                    )
                }
        }
    }

    fun toggleSubscribe() {
        if (_state.value.list == null) return
        val subscribed = _state.value.subscribed
        val tap = subscribeToggle.tapped()
        _state.update { it.copy(subscribed = !subscribed) }
        mutate(reload = false) { list ->
            val result = runCatchingCancellable { if (subscribed) service.unsubscribe(list.id) else service.subscribe(list) }
            val isNewest = subscribeToggle.finished(tap)
            if (result.isFailure && isNewest) _state.update { it.copy(subscribed = subscribed) }
            result.getOrThrow()
        }
    }

    fun rename(name: String) = mutate { service.rename(it.id, name.trim()) }

    /**
     * The switch shows only what the server says: the list reloads once the
     * server has been re-read (see [SharedListsService.setPublic]), and if it
     * still disagrees the user is told.
     */
    fun setPublic(isPublic: Boolean) {
        if (_state.value.publicSaving) return
        _state.update { it.copy(publicSaving = true) }
        mutate { list ->
            try {
                val now = service.setPublic(list.id, isPublic)
                // The server's answer, shown at once; the reload that follows agrees.
                _state.update { s -> s.copy(list = s.list?.copy(isPublic = now)) }
                // Wherever the viewer is by now: they would believe the list is private.
                if (now != isPublic) {
                    val kept = if (now) R.string.lists_server_kept_public else R.string.lists_server_kept_private
                    _messages.say(uiText(kept, list.name), elsewhere = notice)
                }
            } finally {
                _state.update { it.copy(publicSaving = false) }
            }
        }
    }

    fun remove(card: ListItem) = mutate { service.remove(it.id, card) }

    /** One move at a time: the next one starts from where the last one ended. */
    private val moves = Mutex()

    /** Moves [card] one place up (-1) or down (+1) from where it is now, which can be after a menu for it was opened. */
    fun move(
        card: ListItem,
        by: Int,
    ) = mutate(reload = false) { list ->
        moves.withLock {
            val items = _state.value.list?.items ?: return@withLock
            val from = items.indexOfFirst { it.display.id == card.display.id }
            val moved = items.getOrNull(from) ?: return@withLock
            val target = items.getOrNull(from + by) ?: return@withLock
            runCatchingCancellable { service.move(list.id, moved, target) }.onFailure {
                // Now, not after the load: that can take long, and somebody else may have signed in by then.
                _messages.say(
                    listErrorMessage(it),
                    lateMessage(uiText(R.string.lists_move_failed_named, moved.item.name, list.name), it),
                    notice,
                )
                // It may have been made all the same, and only the answer lost. The next move waits to know.
                load(markSeen = false, service.forThisSession())
                loadJob?.join()
                return@withLock
            }
            val after = items.toMutableList()
            after[from] = target.copy(firstEntryIndex = moved.firstEntryIndex)
            after[from + by] = moved.copy(firstEntryIndex = target.firstEntryIndex)
            // At once, as the reload that follows will have it: another move may be waiting for its turn.
            _state.update { it.copy(list = it.list?.copy(items = after)) }
            load(markSeen = false)
        }
    }

    fun delete() {
        mutate(reload = false) {
            service.delete(it.id)
            runCatchingCancellable { service.unsubscribe(it.id) }
            _state.update { s -> s.copy(deleted = true) }
        }
    }

    /** A random title from the list, for Shuffle. */
    fun shuffleTarget(): String? =
        _state.value.list
            ?.items
            ?.randomOrNull()
            ?.item
            ?.id

    class Factory(
        private val listId: String,
    ) : androidx.lifecycle.ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ListDetailViewModel(listId) as T
    }
}

// MARK: - Add to List picker

/** The Add to List picker for one title: the Watchlist, then your lists, marked where it is already on. */
class AddToListViewModel(
    private val target: AddToListTarget,
    private val service: SharedListsService = ServiceLocator.sharedLists,
    private val watchlist: WatchlistService = ServiceLocator.watchlist,
) : ViewModel() {
    private val _state = MutableStateFlow(AddToListUiState())
    val state: StateFlow<AddToListUiState> = _state.asStateFlow()

    private val libraryItem: BaseItemDto? get() = (target as? AddToListTarget.Library)?.item

    private val picker = AddToListPicker(service, watchlist)
    private var loading: Job? = null

    /**
     * Reads your lists afresh. Called each time the picker opens: the
     * ViewModel outlives the dialog (it belongs to the detail page), and a
     * list made or changed since must show.
     */
    fun load() = load(after = null)

    /** After a failure, which stays on screen until there is an answer. */
    fun retry() = load(after = _state.value.failure)

    private fun load(after: ServerFailure?) {
        loading?.cancel()
        // A change may still be on its way from the last time it was open.
        loading =
            viewModelScope.launch {
                picker.load(target).collect { read ->
                    _state.update { read.copy(busy = it.busy, failure = if (read.isLoading) after else read.failure) }
                }
            }
    }

    /** [done] gets the line to show, and whether it says that it failed. */
    fun addToWatchlist(done: (message: UiText, isFailure: Boolean) -> Unit) =
        run(done, ::watchlistErrorMessage) {
            val entry =
                when (target) {
                    is AddToListTarget.Library -> Watchlist.newEntry(target.item) ?: throw IllegalStateException("not eligible")
                    is AddToListTarget.Seerr -> Watchlist.newEntry(target.details)
                }
            uiText(if (watchlist.add(entry).added) R.string.lists_added_to_watchlist else R.string.lists_already_on_watchlist)
        }

    /** Adds to [list]; [done] as for [addToWatchlist]. */
    fun add(
        list: SharedList,
        done: (message: UiText, isFailure: Boolean) -> Unit,
    ) = run(done) {
        val item = libraryItem ?: throw IllegalStateException("not a library item")
        when (service.add(list.id, item)) {
            AddResult.ADDED -> uiText(R.string.lists_added_to, list.name)
            AddResult.ALREADY_ON_LIST -> uiText(R.string.lists_already_on, list.name)
        }
    }

    fun createAndAdd(
        name: String,
        isPublic: Boolean,
        done: (message: UiText, isFailure: Boolean) -> Unit,
    ) = run(done) {
        service.create(name.trim(), isPublic, firstItem = libraryItem ?: throw IllegalStateException("not a library item"))
        uiText(R.string.lists_added_to, name.trim())
    }

    private fun run(
        done: (message: UiText, isFailure: Boolean) -> Unit,
        why: (Throwable) -> UiText = ::listErrorMessage,
        block: suspend () -> UiText,
    ) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        val lastLoad = loading
        launchForGood(service.forThisSession()) {
            val result = runCatchingCancellable { block() }
            val message = result.getOrElse { lateMessage(uiText(R.string.lists_add_failed_named, target.title), it, why(it)) }
            _state.update { it.copy(busy = false) }
            // Opened again meanwhile: what it read is from before this change.
            if (loading !== lastLoad) load()
            done(message, result.isFailure)
        }
    }

    class Factory(
        private val target: AddToListTarget,
    ) : androidx.lifecycle.ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = AddToListViewModel(target) as T
    }
}
