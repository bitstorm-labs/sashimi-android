package dev.bitstorm.sashimi.ui.lists

import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.ListSpotlight
import dev.bitstorm.sashimi.core.lists.SpotlightDetails
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.shuffle.JellyfinTvShuffleSource
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.after
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The spotlight half of a list page's view model: which title is selected and
 * the full item behind it (overview, genres, seasons, the series' backdrop),
 * fetched once per title. Keys are the page's own (a list card's display id,
 * a Watchlist entry id); [select] takes the library id to fetch, null for a
 * title the server doesn't have.
 */
class SpotlightController(
    private val scope: CoroutineScope,
    private val details: SpotlightDetails = SpotlightDetails { ServiceLocator.client.getItem(it) },
) {
    private val _selected = MutableStateFlow<String?>(null)
    val selected: StateFlow<String?> = _selected.asStateFlow()

    /** Full items by library id, as they arrive. */
    private val _loaded = MutableStateFlow<Map<String, BaseItemDto>>(emptyMap())
    val loaded: StateFlow<Map<String, BaseItemDto>> = _loaded.asStateFlow()

    /** The list as [sync] last saw it. */
    private var keys = emptyList<String>()

    /** Waits until the viewer has stayed on a title. */
    private var waiting: Job? = null

    /** [afterMillis]: only once the viewer has stayed on it that long, so passing a title asks the server nothing. */
    fun select(
        key: String,
        libraryId: String?,
        afterMillis: Long = 0,
    ) {
        _selected.value = key
        waiting?.cancel()
        if (libraryId == null || libraryId in _loaded.value) return
        waiting =
            scope.launch {
                delay(afterMillis)
                // On its own: the next title must not cancel an answer that is on its way.
                scope.launch { details.load(libraryId)?.let { item -> _loaded.update { it + (libraryId to item) } } }
            }
    }

    /** Fetches [libraryId] again, if it was looked at: it may have been watched since. */
    fun refresh(libraryId: String) {
        if (libraryId !in _loaded.value) return
        scope.launch { details.load(libraryId)?.let { item -> _loaded.update { it + (libraryId to item) } } }
    }

    /**
     * After the list changed: keep the spotlight on its title while it's there, else on what took its place,
     * or on the first with [elseFirst]: another choice of titles, where nothing took its place.
     */
    fun sync(
        keys: List<String>,
        elseFirst: Boolean = false,
        libraryIdOf: (String) -> String?,
    ) {
        val key = ListSpotlight.selected(keys, _selected.value, before = if (elseFirst) emptyList() else this.keys)
        this.keys = keys
        if (key == null) {
            _selected.value = null
        } else {
            select(key, libraryIdOf(key))
        }
    }

    /** The id Play starts for [item] (a show's next episode). Null when there's none; [say] then gets the reason. */
    suspend fun playTarget(
        item: BaseItemDto,
        say: (UiText) -> Unit,
    ): String? =
        runCatchingCancellable { ListSpotlight.playTarget(item, JellyfinTvShuffleSource(ServiceLocator.client)) }
            .onSuccess { if (it == null) say(uiText(R.string.lists_nothing_to_play)) }
            .onFailure { say(ServerFailure.of(it).after(R.string.common_start_playing_failed)) }
            .getOrNull()
}
