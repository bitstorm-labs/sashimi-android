package dev.bitstorm.sashimi.ui.edit

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.admin.AdminGate
import dev.bitstorm.sashimi.core.edit.ArtworkKind
import dev.bitstorm.sashimi.core.edit.ItemArtwork
import dev.bitstorm.sashimi.core.edit.OfferedArtwork
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.after
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the providers have of one kind. */
data class ArtworkOffers(
    val kind: ArtworkKind,
    val allLanguages: Boolean = false,
    /** Null while they are on their way. */
    val found: List<OfferedArtwork>? = null,
    val failure: ServerFailure? = null,
)

data class EditArtworkState(
    /** Null until the server has answered. */
    val images: List<ItemArtwork>? = null,
    val failure: ServerFailure? = null,
    /** The open list to choose from. */
    val offers: ArtworkOffers? = null,
    /** The server is putting one in, or taking one away. */
    val isBusy: Boolean = false,
    val notice: UiText? = null,
    /** Somebody else has signed in: this page is nobody's any more. */
    val isOver: Boolean = false,
)

/** A title's pictures, for an administrator to change. */
class EditArtworkViewModel(
    private val itemId: String,
    private val client: JellyfinClient,
    private val gate: AdminGate,
) : ViewModel() {
    /** Whose page this is: nothing is changed for anybody who signs in meanwhile. */
    private val person = client.forThisSession()

    private val _state = MutableStateFlow(EditArtworkState())
    val state: StateFlow<EditArtworkState> = _state.asStateFlow()
    private var offersJob: Job? = null

    init {
        load()
    }

    fun load() {
        _state.value = EditArtworkState()
        whileSignedIn { readImages() }
    }

    /** One that fails leaves the pictures there are. */
    private suspend fun readImages() {
        runCatchingCancellable { client.getArtwork(itemId) }
            .onSuccess { found -> _state.update { it.copy(images = found, failure = null) } }
            .onFailure { error -> _state.update { it.copy(failure = failureOf(error)) } }
    }

    fun choose(
        kind: ArtworkKind,
        allLanguages: Boolean = false,
    ) {
        offersJob?.cancel()
        _state.update { it.copy(offers = ArtworkOffers(kind, allLanguages)) }
        offersJob =
            whileSignedIn {
                runCatchingCancellable { client.getOfferedArtwork(itemId, kind, allLanguages).filter { it.url != null } }
                    .onSuccess { found -> _state.update { it.copy(offers = it.offers?.copy(found = found)) } }
                    .onFailure { error -> _state.update { it.copy(offers = it.offers?.copy(failure = failureOf(error))) } }
            }
    }

    fun closeOffers() {
        offersJob?.cancel()
        _state.update { it.copy(offers = null) }
    }

    fun use(offer: OfferedArtwork) {
        val kind = _state.value.offers?.kind ?: return
        val url = offer.url ?: return
        change(R.string.edit_use_picture_failed) {
            client.useArtwork(itemId, kind, url)
            closeOffers()
        }
    }

    /** The server goes by its place alone, and another may be there by now: it is looked up again first. */
    fun delete(image: ItemArtwork) =
        change(R.string.edit_delete_picture_failed) {
            client
                .getArtwork(itemId)
                .firstOrNull { it.type == image.type && it.tag == image.tag }
                ?.let { client.deleteArtwork(itemId, it) }
        }

    private fun change(
        @StringRes failed: Int,
        work: suspend () -> Unit,
    ) {
        if (_state.value.isBusy) return
        _state.update { it.copy(isBusy = true, notice = null) }
        whileSignedIn {
            val result = runCatchingCancellable { work() }
            // Also after a failure: it may have been done, with only the answer lost.
            readImages()
            val notice = result.exceptionOrNull()?.let { failureOf(it).after(failed) }
            _state.update { it.copy(isBusy = false, notice = notice) }
        }
    }

    private fun whileSignedIn(work: suspend () -> Unit) = launchWhileHere(person, { _state.update { it.copy(isOver = true) } }, work)

    fun clearNotice() = _state.update { it.copy(notice = null) }

    private fun failureOf(error: Throwable): ServerFailure {
        // The menu entry was from before: they aren't an administrator any more.
        if (error is JellyfinError.Forbidden) gate.forbidden()
        return ServerFailure.of(error)
    }

    class Factory(
        private val itemId: String,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            EditArtworkViewModel(itemId, ServiceLocator.jellyfin, ServiceLocator.adminGate) as T
    }
}
