package dev.bitstorm.sashimi.ui.edit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.core.admin.AdminGate
import dev.bitstorm.sashimi.core.edit.ItemEdit
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EditMetadataState(
    /** As the server has it. Null until it has answered. */
    val before: ItemEdit? = null,
    val edit: ItemEdit? = null,
    val failure: ServerFailure? = null,
    val isSaving: Boolean = false,
    val isSaved: Boolean = false,
    /** Why it wasn't saved. */
    val notice: String? = null,
    /** Somebody else has signed in: this page is nobody's any more. */
    val isOver: Boolean = false,
) {
    val isChanged get() = edit != before
    val canSave get() = isChanged && !isSaving && edit?.isValid == true
}

/** A title's metadata, for an administrator to change. */
class EditMetadataViewModel(
    private val itemId: String,
    private val client: JellyfinClient,
    private val gate: AdminGate,
) : ViewModel() {
    /** Whose page this is: nothing is saved for anybody who signs in meanwhile. */
    private val person = client.forThisSession()

    private val _state = MutableStateFlow(EditMetadataState())
    val state: StateFlow<EditMetadataState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = EditMetadataState()
        whileSignedIn {
            runCatchingCancellable { ItemEdit.of(client.getItemToEdit(itemId)) }
                .onSuccess { found -> _state.update { it.copy(before = found, edit = found) } }
                .onFailure { error -> _state.update { it.copy(failure = failureOf(error)) } }
        }
    }

    fun change(how: (ItemEdit) -> ItemEdit) = _state.update { it.copy(edit = it.edit?.let(how)) }

    fun save() {
        val asked = _state.value
        val before = asked.before ?: return
        val edit = asked.edit ?: return
        if (!asked.canSave) return
        _state.update { it.copy(isSaving = true, notice = null) }
        whileSignedIn {
            runCatchingCancellable {
                // Asked for again: what has changed there since the page opened stays, unless it was changed here too.
                client.updateItem(itemId, edit.over(before, client.getItemToEdit(itemId)))
            }.onSuccess { _state.update { it.copy(isSaving = false, isSaved = true) } }
                .onFailure { error ->
                    val notice = failureOf(error).after("Couldn't save your changes.")
                    _state.update { it.copy(isSaving = false, notice = notice) }
                }
        }
    }

    private fun whileSignedIn(work: suspend () -> Unit) {
        viewModelScope.launch(person) { work() }.invokeOnCompletion { end ->
            if (end is CancellationException) _state.update { it.copy(isOver = true) }
        }
    }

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
            EditMetadataViewModel(itemId, ServiceLocator.client, ServiceLocator.adminGate) as T
    }
}
