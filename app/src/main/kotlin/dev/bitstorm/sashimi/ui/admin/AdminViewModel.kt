package dev.bitstorm.sashimi.ui.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.admin.AdminDashboardSource
import dev.bitstorm.sashimi.core.admin.AdminGate
import dev.bitstorm.sashimi.core.admin.AdminLoad
import dev.bitstorm.sashimi.core.admin.HealthSnapshot
import dev.bitstorm.sashimi.core.admin.SessionInfoDto
import dev.bitstorm.sashimi.core.admin.StreamOrder
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText
import dev.bitstorm.sashimi.ui.util.words
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus

/**
 * Backs the Server, Activity and Health screens. Both polls are shared with
 * `WhileSubscribed(0)` and collected with `collectAsStateWithLifecycle`, so they
 * run only while a screen showing them is visible: navigating away or
 * backgrounding the app stops the requests at once.
 */
class AdminViewModel(
    private val client: JellyfinClient,
    private val gate: AdminGate,
    /** Outlives the screen: somebody who asks to stop a stream and leaves still means it. */
    private val commands: CoroutineScope,
    /** Says how it went on whichever page is open by then. */
    private val elsewhere: (UiText) -> Unit,
) : ViewModel() {
    /** Whose page this is: asked for them, or not at all, and an answer that comes later than a switch goes nowhere. */
    private val person = client.forThisSession()
    private val source = AdminDashboardSource(client)
    private val order = StreamOrder()

    private val _forbidden = MutableStateFlow(false)

    /** True once the server said this account is not an admin; the screen closes. */
    val forbidden: StateFlow<Boolean> = _forbidden.asStateFlow()

    val sessions: StateFlow<AdminLoad<List<SessionInfoDto>>?> =
        source
            .sessions()
            .map { if (it is AdminLoad.Ready) AdminLoad.Ready(order.apply(it.data)) else it }
            .shown()
            .stateIn(viewModelScope + person, SharingStarted.WhileSubscribed(0), null)

    val health: StateFlow<AdminLoad<HealthSnapshot>?> =
        source.health().shown().stateIn(viewModelScope + person, SharingStarted.WhileSubscribed(0), null)

    private val _notice = MutableStateFlow<UiText?>(null)

    /** A one-line result of Stop / Send message, shown as a snackbar. */
    val notice: StateFlow<UiText?> = _notice.asStateFlow()

    fun clearNotice() {
        _notice.value = null
    }

    fun stop(session: SessionInfoDto) {
        val name = session.userName
        val done = if (name == null) uiText(R.string.admin_stream_stopped) else uiText(R.string.admin_stream_stopped_for, name)
        act(done) { client.stopSession(session.id) }
    }

    fun sendMessage(
        session: SessionInfoDto,
        text: String,
    ) {
        val name = session.userName
        val done = if (name == null) uiText(R.string.admin_message_sent) else uiText(R.string.admin_message_sent_to, name)
        act(done) { client.sendSessionMessage(session.id, text.trim()) }
    }

    private fun act(
        success: UiText,
        call: suspend () -> Unit,
    ) {
        commands.launch(Dispatchers.Main + person) {
            val said =
                try {
                    call()
                    success
                } catch (e: CancellationException) {
                    throw e
                } catch (e: JellyfinError.Forbidden) {
                    client.checkSession()
                    watchForbidden(AdminLoad.Forbidden)
                    null
                } catch (e: JellyfinError) {
                    uiText(R.string.admin_action_failed, e.words)
                } ?: return@launch
            client.checkSession()
            if (_notice.subscriptionCount.value > 0) _notice.value = said else elsewhere(said)
        }
    }

    private fun <T> Flow<AdminLoad<T>>.shown(): Flow<AdminLoad<T>> =
        onEach {
            client.checkSession()
            watchForbidden(it)
        }

    private fun watchForbidden(load: AdminLoad<*>) {
        if (load is AdminLoad.Forbidden) {
            _forbidden.value = true
            gate.forbidden()
        }
    }

    class Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            AdminViewModel(
                ServiceLocator.jellyfin,
                ServiceLocator.adminGate,
                ServiceLocator.appScope,
                elsewhere = ServiceLocator.watchlistLinker::notice,
            ) as T
    }
}

/**
 * An admin page with its view model, one for each account: a page kept through a
 * switch must not show the next person the last one's server.
 */
@Composable
internal fun AdminPage(page: @Composable (AdminViewModel) -> Unit) {
    val server by ServiceLocator.session.activeServerId.collectAsStateWithLifecycle()
    val vm: AdminViewModel =
        viewModel(key = "admin-$server-${ServiceLocator.jellyfin.currentUserId}", factory = AdminViewModel.Factory())
    key(vm) { page(vm) }
}
