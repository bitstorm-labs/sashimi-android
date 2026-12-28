package dev.bitstorm.sashimi.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.browse.AlphabetIndex
import dev.bitstorm.sashimi.core.browse.LibraryFilter
import dev.bitstorm.sashimi.core.browse.LibraryGroup
import dev.bitstorm.sashimi.core.browse.LibraryGrouping
import dev.bitstorm.sashimi.core.browse.LibraryGroups
import dev.bitstorm.sashimi.core.browse.LibraryItemPager
import dev.bitstorm.sashimi.core.browse.LibraryKey
import dev.bitstorm.sashimi.core.browse.LibraryLook
import dev.bitstorm.sashimi.core.browse.LibraryLookStore
import dev.bitstorm.sashimi.core.browse.LibraryPage
import dev.bitstorm.sashimi.core.browse.LibraryQuery
import dev.bitstorm.sashimi.core.browse.LibrarySort
import dev.bitstorm.sashimi.core.browse.LibrarySortChoice
import dev.bitstorm.sashimi.core.browse.LibrarySortStore
import dev.bitstorm.sashimi.core.browse.SortDirection
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.after
import dev.bitstorm.sashimi.ui.util.failed
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryBrowseUiState(
    val isLoading: Boolean = true,
    val items: List<BaseItemDto> = emptyList(),
    val totalCount: Int = 0,
    val sort: LibrarySort = LibrarySort.NAME,
    val direction: SortDirection = SortDirection.ASCENDING,
    val filter: LibraryFilter = LibraryFilter.ALL,
    val filterOptions: List<LibraryFilter> = LibraryFilter.entries,
    val sortOptions: List<LibrarySort> = LibrarySort.entries,
    /** The library's genres for the Filter menu; empty hides the section. */
    val genres: List<String> = emptyList(),
    /** The genre filter, or null for any genre. */
    val genre: String? = null,
    val searchText: String = "",
    val look: LibraryLook = LibraryLook(),
    /** The name of the group the viewer opened. */
    val openGroup: String? = null,
    /**
     * Set when the server did not answer the item pages. Without it a failed
     * load ended as a finished load with no items: the library looked empty.
     */
    val failure: ServerFailure? = null,
) {
    val error: UiText?
        get() = failure?.let { failed(it, R.string.library_load_failed) }

    /**
     * Paging failed after some pages had loaded. The grid still shows what
     * arrived, so without a notice the library was silently cut short.
     */
    val incompleteNotice: UiText?
        get() = uiText(R.string.library_load_rest_failed).takeIf { error != null && !isLoading && items.isNotEmpty() }

    val groups: List<LibraryGroup> by lazy(LazyThreadSafetyMode.NONE) { LibraryGroups.of(items, look.grouping) }

    /** The open one, with what has loaded of it. */
    val group: LibraryGroup? get() = openGroup?.let { name -> groups.firstOrNull { it.name == name } }

    /** The groups themselves are on the page. A search goes over the titles. */
    val showsGroups: Boolean get() = look.grouping != LibraryGrouping.NONE && openGroup == null && searchText.isBlank()

    /** Only the last page tells which groups there are, and how large: until then they would jump about. */
    val awaitsGroups: Boolean get() = isLoading && (showsGroups || openGroup != null && group == null)

    /** Client-side search over the eagerly-loaded items (Swift displayedItems). */
    val displayedItems: List<BaseItemDto>
        get() {
            val all = if (openGroup == null) items else group?.items.orEmpty()
            return if (searchText.isBlank()) all else all.filter { it.name.contains(searchText, ignoreCase = true) }
        }
}

/**
 * Library browse state: sort/filter/genre/search + background paging
 * ([LibraryItemPager], 100/page). Port of MobileLibraryBrowseView. The sort is
 * remembered per library ([LibrarySortStore]). A reload cancels the previous
 * page loop, and a generation counter drops anything it emits late.
 */
class LibraryBrowseViewModel(
    private val client: MediaServerClient,
    private val library: LibraryKey,
    private val collectionType: String?,
    private val sortStore: LibrarySortStore,
    private val lookStore: LibraryLookStore,
    private val tvShuffleMode: () -> TvShuffleMode,
) : ViewModel() {
    private val libraryId = library.libraryId
    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<LibraryBrowseUiState> = _state.asStateFlow()

    private val pager = LibraryItemPager(client, PAGE_SIZE)
    private var loadGeneration = 0
    private var loadJob: Job? = null

    /** Cards refetched after a long-press action during this load, by id; see [refreshAfterAction]. */
    private val patched = mutableMapOf<String, BaseItemDto>()

    /** Titles found to be gone from the server during this load. */
    private val removed = mutableSetOf<String>()

    /** The title opened last, until the page is back. */
    private var openedId: String? = null

    /** How far this load has got, for [retry]. */
    private var lastPage: LibraryPage? = null

    /** The furthest index an alphabet jump wants loaded; the pager reads it before each request. */
    @Volatile private var reach = 0

    private val includeTypes: List<ItemType>?
        get() =
            when (collectionType) {
                "movies" -> listOf(ItemType.MOVIE)
                "tvshows" -> listOf(ItemType.SERIES)
                else -> null
            }

    init {
        reload()
        loadGenres()
    }

    private fun initialState(): LibraryBrowseUiState {
        val options = LibrarySort.optionsFor(collectionType)
        val saved = sortStore.load(library)
        // A sort this library does not offer (e.g. saved before its type changed) reads as Name.
        val sort = saved.sort.takeIf { it in options } ?: LibrarySort.NAME
        return LibraryBrowseUiState(sort = sort, direction = saved.direction, sortOptions = options, look = lookStore.load(library))
            .withFiltersOfServer()
    }

    /** Another server may be active by now, and have nothing for the filter that is on. */
    private fun LibraryBrowseUiState.withFiltersOfServer(): LibraryBrowseUiState {
        val options = LibraryFilter.optionsFor(client.capabilities)
        return copy(filterOptions = options, filter = filter.takeIf { it in options } ?: LibraryFilter.ALL)
    }

    /** Picks a sort. Picking Random again draws a new order. */
    fun setSort(sort: LibrarySort) {
        if (sort == _state.value.sort && sort != LibrarySort.RANDOM) return
        _state.update { it.copy(sort = sort) }
        saveSort()
        reload()
    }

    fun toggleDirection() {
        if (!_state.value.sort.isDirectional) return
        _state.update { it.copy(direction = it.direction.toggled()) }
        saveSort()
        reload()
    }

    fun setFilter(filter: LibraryFilter) {
        if (filter == _state.value.filter || filter !in _state.value.filterOptions) return
        _state.update { it.copy(filter = filter) }
        reload()
    }

    fun setGenre(genre: String?) {
        if (genre == _state.value.genre) return
        _state.update { it.copy(genre = genre) }
        reload()
    }

    /** The same titles laid out another way: nothing is asked for again. */
    fun setLook(look: LibraryLook) {
        _state.update { (if (look.grouping == it.look.grouping) it else it.withoutGroup()).copy(look = look) }
        lookStore.save(library, look)
    }

    /** Null goes back to all of them. */
    fun openGroup(name: String?) = _state.update { if (name == null) it.withoutGroup() else it.copy(openGroup = name) }

    fun setSearchText(text: String) = _state.update { it.copy(searchText = text) }

    /**
     * The Shuffle button's item (navigates to detail): a random movie, or for a
     * TV library whatever the TV Shuffle setting picks. Null when there is none;
     * [say] then gets the reason. In a group, one of its titles.
     */
    suspend fun shuffleItem(say: (UiText) -> Unit): BaseItemDto? {
        _state.value.group?.let { return it.items.random() }
        return client.shuffled(libraryId, collectionType, tvShuffleMode(), say)
    }

    /**
     * After a long-press action (watched, favorite, reset, refresh metadata)
     * on [item]: refetch that one item and swap it in place. A full reload
     * cleared the list, so the grid fell back to the spinner and came back at
     * the top, and the whole library was paged again: marking item 800 watched
     * dropped the user at item 1 (#316). If the refetch fails the card stays
     * as it was until the next reload.
     */
    fun refreshAfterAction(item: BaseItemDto) {
        val generation = loadGeneration
        viewModelScope.launch {
            val answer = runCatchingCancellable { client.getItem(item.id) }
            // A reload since then owns the list; its pages already carry the change.
            if (generation != loadGeneration) return@launch
            if (answer.isFailure && ServerFailure.of(answer.exceptionOrNull()) == ServerFailure.GONE) {
                remove(item.id)
                return@launch
            }
            val fresh = answer.getOrNull() ?: return@launch
            // getItem does not ask for SortName, which the alphabet index reads.
            val patch = fresh.copy(sortName = fresh.sortName ?: item.sortName)
            // Kept for the rest of this load: the pager emits its own
            // accumulated list after every page, and that list still holds
            // the card as it was fetched, so the next page undid the change.
            patched[patch.id] = patch
            _state.update { s -> s.copy(items = s.items.map { patched[it.id] ?: it }).withoutLostGroup() }
        }
    }

    /** A title was opened from the grid; see [onScreenResumed]. */
    fun onOpened(itemId: String) {
        openedId = itemId
    }

    /** Back from a title: it may have been watched, marked or deleted there. Only that one is asked for again. */
    fun onScreenResumed() {
        val id = openedId ?: return
        openedId = null
        _state.value.items
            .firstOrNull { it.id == id }
            ?.let(::refreshAfterAction)
    }

    /** Try Again: from the page that failed, keeping what is on screen. A random order can't be taken up again. */
    fun retry() {
        val page = lastPage
        val isOffered = _state.value.filter in LibraryFilter.optionsFor(client.capabilities)
        if (page == null || !isOffered || _state.value.items.isEmpty() || _state.value.sort == LibrarySort.RANDOM) {
            reload()
            return
        }
        val generation = loadGeneration
        loadJob?.cancel()
        _state.update { it.copy(isLoading = true, failure = null) }
        loadJob = viewModelScope.launch { loadItems(generation, from = page) }
    }

    /**
     * The alphabet index's jump: the absolute index of the first item at
     * [letter] (or the next letter that has items), loaded and ready to scroll
     * to. Answered from the loaded items when they cover it; otherwise a
     * server count gives the index and the pager is asked to reach it, which
     * it does in its next request. Null when the library changed meanwhile,
     * the server could not be asked, or loading stopped short; the grid then
     * stays where it is, and [say] gets the reason if it was the server.
     */
    suspend fun indexForLetter(
        letter: Char,
        say: (UiText) -> Unit,
    ): Int? {
        val s = _state.value
        val generation = loadGeneration
        AlphabetIndex
            .localIndex(
                itemLetters = s.items.map(AlphabetIndex::sortLetterOf),
                letter = letter,
                direction = s.direction,
                fullyLoaded = !s.isLoading && s.items.size >= s.totalCount,
            )?.let { return it }
        val index =
            runCatchingCancellable { AlphabetIndex.resolve(client, letter, queryFor(s), s.totalCount) }
                .onFailure { if (generation == loadGeneration) say(ServerFailure.of(it).after(R.string.library_jump_failed)) }
                .getOrNull() ?: return null
        if (generation != loadGeneration) return null
        reach = maxOf(reach, index)
        val settled =
            _state.first { generation != loadGeneration || it.items.size > index || !it.isLoading }
        if (generation != loadGeneration) return null
        if (settled.items.size > index) return index
        settled.failure?.let { say(it.after(R.string.library_jump_failed)) }
        return null
    }

    private fun remove(itemId: String) {
        // Remembered for the rest of this load, as [patched] is: the pager's own list still has it.
        if (!removed.add(itemId)) return
        _state.update { s ->
            s
                .copy(items = s.items.filterNot { it.id == itemId }, totalCount = (s.totalCount - 1).coerceAtLeast(0))
                .withoutLostGroup()
        }
    }

    private fun saveSort() {
        val s = _state.value
        sortStore.save(library, LibrarySortChoice(s.sort, s.direction))
    }

    private fun loadGenres() {
        viewModelScope.launch {
            // No genres (or no answer) just hides the Genre section of the Filter menu.
            val genres = runCatchingCancellable { client.getGenres(libraryId, includeTypes) }.getOrDefault(emptyList())
            _state.update { it.copy(genres = genres) }
        }
    }

    private fun reload() {
        // A new load fetches every card afresh, so the patches are spent.
        patched.clear()
        removed.clear()
        lastPage = null
        loadGeneration += 1
        val generation = loadGeneration
        loadJob?.cancel()
        reach = 0
        _state.update { it.withFiltersOfServer().copy(isLoading = true, items = emptyList(), totalCount = 0, failure = null) }
        loadJob = viewModelScope.launch { loadItems(generation) }
    }

    private suspend fun loadItems(
        generation: Int,
        from: LibraryPage? = null,
    ) {
        val query = queryFor(_state.value)
        val result =
            runCatchingCancellable {
                pager.load(query, reach = { reach }, from = from).collect { page ->
                    if (generation != loadGeneration) return@collect
                    lastPage = page
                    val items = page.items.filterNot { it.id in removed }.map { patched[it.id] ?: it }
                    _state.update { it.copy(items = items, totalCount = page.totalCount) }
                }
            }
        if (generation == loadGeneration) {
            _state.update { it.copy(isLoading = false, failure = result.exceptionOrNull()?.let(ServerFailure::of)).withoutLostGroup() }
        }
    }

    /** Back among the groups. What was searched for was meant for the group's own titles. */
    private fun LibraryBrowseUiState.withoutGroup() = if (openGroup == null) this else copy(openGroup = null, searchText = "")

    /**
     * A filter can leave nothing of the open group, and so can its last title being deleted or given another
     * genre. Until everything has loaded its titles may still be on their way.
     */
    private fun LibraryBrowseUiState.withoutLostGroup() = if (!isLoading && group == null) withoutGroup() else this

    private fun queryFor(s: LibraryBrowseUiState) =
        LibraryQuery(
            parentId = libraryId,
            includeTypes = includeTypes,
            sort = s.sort,
            direction = s.direction,
            filter = s.filter,
            genre = s.genre,
        )

    class Factory(
        private val libraryId: String,
        private val collectionType: String?,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            LibraryBrowseViewModel(
                ServiceLocator.client,
                LibraryKey(ServiceLocator.session.activeServerId.value, libraryId),
                collectionType,
                sortStore = ServiceLocator.appSettings.librarySorts,
                lookStore = ServiceLocator.appSettings.libraryLooks,
                tvShuffleMode = { ServiceLocator.appSettings.tvShuffleMode.value },
            ) as T
    }

    companion object {
        private const val PAGE_SIZE = 100
    }
}
