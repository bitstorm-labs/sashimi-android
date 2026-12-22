package dev.bitstorm.sashimi.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.core.browse.AlphabetIndex
import dev.bitstorm.sashimi.core.browse.LibraryFilter
import dev.bitstorm.sashimi.core.browse.LibraryItemPager
import dev.bitstorm.sashimi.core.browse.LibraryQuery
import dev.bitstorm.sashimi.core.browse.LibrarySort
import dev.bitstorm.sashimi.core.browse.LibrarySortChoice
import dev.bitstorm.sashimi.core.browse.LibrarySortStore
import dev.bitstorm.sashimi.core.browse.SortDirection
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.shuffle.JellyfinTvShuffleSource
import dev.bitstorm.sashimi.core.shuffle.TvShuffle
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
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
    val sortOptions: List<LibrarySort> = LibrarySort.entries,
    /** The library's genres for the Filter menu; empty hides the section. */
    val genres: List<String> = emptyList(),
    /** The genre filter, or null for any genre. */
    val genre: String? = null,
    val searchText: String = "",
    /**
     * Set when the server did not answer the item pages. Without it a failed
     * load ended as a finished load with no items: the library looked empty.
     */
    val error: String? = null,
) {
    /**
     * Paging failed after some pages had loaded. The grid still shows what
     * arrived, so without a notice the library was silently cut short.
     */
    val incompleteNotice: String?
        get() = if (error != null && !isLoading && items.isNotEmpty()) "Couldn't load the rest of this library." else null

    /** Client-side search over the eagerly-loaded items (Swift displayedItems). */
    val displayedItems: List<BaseItemDto>
        get() =
            if (searchText.isBlank()) {
                items
            } else {
                items.filter { it.name.contains(searchText, ignoreCase = true) }
            }
}

/**
 * Library browse state: sort/filter/genre/search + background paging
 * ([LibraryItemPager], 100/page). Port of MobileLibraryBrowseView. The sort is
 * remembered per library ([LibrarySortStore]). A reload cancels the previous
 * page loop, and a generation counter drops anything it emits late.
 */
class LibraryBrowseViewModel(
    private val client: JellyfinClient,
    private val libraryId: String,
    private val collectionType: String?,
    private val sortStore: LibrarySortStore,
    private val tvShuffleMode: () -> TvShuffleMode,
) : ViewModel() {
    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<LibraryBrowseUiState> = _state.asStateFlow()

    private val pager = LibraryItemPager(client, PAGE_SIZE)
    private var loadGeneration = 0
    private var loadJob: Job? = null

    /** Cards refetched after a long-press action during this load, by id; see [refreshAfterAction]. */
    private val patched = mutableMapOf<String, BaseItemDto>()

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
        val saved = sortStore.load(libraryId)
        // A sort this library does not offer (e.g. saved before its type changed) reads as Name.
        val sort = saved.sort.takeIf { it in options } ?: LibrarySort.NAME
        return LibraryBrowseUiState(sort = sort, direction = saved.direction, sortOptions = options)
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
        if (filter == _state.value.filter) return
        _state.update { it.copy(filter = filter) }
        reload()
    }

    fun setGenre(genre: String?) {
        if (genre == _state.value.genre) return
        _state.update { it.copy(genre = genre) }
        reload()
    }

    fun setSearchText(text: String) = _state.update { it.copy(searchText = text) }

    /**
     * The Shuffle button's item (navigates to detail): a random movie, or for a
     * TV library whatever the TV Shuffle setting picks.
     */
    suspend fun shuffleItem(): BaseItemDto? {
        val types = if (collectionType == "tvshows") listOf(ItemType.EPISODE) else listOf(ItemType.MOVIE)
        return runCatchingCancellable {
            TvShuffle.pick(libraryId, types, tvShuffleMode(), JellyfinTvShuffleSource(client))
        }.getOrNull()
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
            val fresh = runCatchingCancellable { client.getItem(item.id) }.getOrNull() ?: return@launch
            // A reload since then owns the list; its pages already carry the change.
            if (generation != loadGeneration) return@launch
            // getItem does not ask for SortName, which the alphabet index reads.
            val patch = fresh.copy(sortName = fresh.sortName ?: item.sortName)
            // Kept for the rest of this load: the pager emits its own
            // accumulated list after every page, and that list still holds
            // the card as it was fetched, so the next page undid the change.
            patched[patch.id] = patch
            _state.update { s -> s.copy(items = s.items.map { patched[it.id] ?: it }) }
        }
    }

    /** A title was opened from the grid; see [onScreenResumed]. */
    fun onOpened(itemId: String) = Unit

    /** Back from a title. */
    fun onScreenResumed() = Unit

    /** The error state's Try Again. */
    fun retry() = reload()

    /**
     * The alphabet index's jump: the absolute index of the first item at
     * [letter] (or the next letter that has items), loaded and ready to scroll
     * to. Answered from the loaded items when they cover it; otherwise a
     * server count gives the index and the pager is asked to reach it, which
     * it does in its next request. Null when the library changed meanwhile,
     * the server could not be asked, or loading stopped short; the grid then
     * stays where it is.
     */
    suspend fun indexForLetter(letter: Char): Int? {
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
                .getOrNull() ?: return null
        if (generation != loadGeneration) return null
        reach = maxOf(reach, index)
        val settled =
            _state.first { generation != loadGeneration || it.items.size > index || !it.isLoading }
        return index.takeIf { generation == loadGeneration && settled.items.size > index }
    }

    private fun saveSort() {
        val s = _state.value
        sortStore.save(libraryId, LibrarySortChoice(s.sort, s.direction))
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
        loadGeneration += 1
        val generation = loadGeneration
        loadJob?.cancel()
        reach = 0
        _state.update { it.copy(isLoading = true, items = emptyList(), totalCount = 0, error = null) }
        loadJob = viewModelScope.launch { loadItems(generation) }
    }

    private suspend fun loadItems(generation: Int) {
        val query = queryFor(_state.value)
        val result =
            runCatchingCancellable {
                pager.load(query, reach = { reach }).collect { page ->
                    if (generation != loadGeneration) return@collect
                    _state.update { it.copy(items = page.items.map { item -> patched[item.id] ?: item }, totalCount = page.totalCount) }
                }
            }
        if (generation == loadGeneration) {
            val error = if (result.isFailure) "Couldn't reach your server." else null
            _state.update { it.copy(isLoading = false, error = error) }
        }
    }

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
                libraryId,
                collectionType,
                sortStore = ServiceLocator.appSettings.librarySorts,
                tvShuffleMode = { ServiceLocator.appSettings.tvShuffleMode.value },
            ) as T
    }

    companion object {
        private const val PAGE_SIZE = 100
    }
}
