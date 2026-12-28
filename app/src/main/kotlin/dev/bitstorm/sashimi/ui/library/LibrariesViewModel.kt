package dev.bitstorm.sashimi.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.home.SideMenu
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.failed
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LibrariesUiState(
    val isLoading: Boolean = true,
    val libraries: List<JellyfinLibrary> = emptyList(),
    /** Set when the server did not answer: an outage must not read as "no libraries". */
    val error: UiText? = null,
)

/**
 * The Libraries tab's list: the media libraries only, by the same rule as Home
 * and the side menu ([SideMenu.isMediaLibrary]), so playlists and collections
 * folders do not show here when they show nowhere else.
 */
class LibrariesViewModel(
    private val loadViews: suspend () -> List<JellyfinLibrary> = { ServiceLocator.client.getUserViews() },
) : ViewModel() {
    private val _state = MutableStateFlow(LibrariesUiState())
    val state: StateFlow<LibrariesUiState> = _state.asStateFlow()

    private var loadJob: Job? = null

    init {
        load()
    }

    fun load() {
        loadJob?.cancel()
        _state.value = _state.value.copy(isLoading = true, error = null)
        loadJob =
            viewModelScope.launch {
                _state.value =
                    runCatchingCancellable { loadViews() }.fold(
                        onSuccess = { views ->
                            LibrariesUiState(isLoading = false, libraries = views.filter { SideMenu.isMediaLibrary(it.collectionType) })
                        },
                        onFailure = { e ->
                            // Keep what was listed; only say it could not be refreshed.
                            _state.value.copy(isLoading = false, error = failed(e, R.string.library_list_load_failed))
                        },
                    )
            }
    }
}
