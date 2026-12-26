package dev.bitstorm.sashimi.ui.shell

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.core.channels.HomeChannels
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.HomeRowSettings
import dev.bitstorm.sashimi.core.home.SideMenu
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.model.UserDto
import dev.bitstorm.sashimi.core.network.KeepsTrying
import dev.bitstorm.sashimi.core.seerr.SeerrAuthState
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.util.retryWithBackoff
import dev.bitstorm.sashimi.di.ServiceLocator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The side menu's items (#187): [SideMenu.items] over the Home rows and the
 * active server's libraries. The libraries are fetched whenever the active
 * server, its user or connectivity changes (and retried with backoff when that
 * fails); until they arrive the rows' own libraries stand in, so the menu is
 * complete from the first frame.
 */
class SideMenuViewModel(
    private val rowSettings: HomeRowSettings = ServiceLocator.homeRowSettings,
    private val activeServerId: StateFlow<String?> = ServiceLocator.session.activeServerId,
    private val currentUser: StateFlow<UserDto?> = ServiceLocator.session.currentUser,
    isOnline: StateFlow<Boolean> = ServiceLocator.networkMonitor.isOnline,
    showLists: StateFlow<Boolean> = ServiceLocator.appSettings.showLists,
    seerrState: StateFlow<SeerrAuthState> = ServiceLocator.seerr.state,
    isAdmin: StateFlow<Boolean> = ServiceLocator.adminGate.isAdmin,
    private val client: MediaServerClient = ServiceLocator.client,
    channels: HomeChannels = ServiceLocator.channels,
    hasDownloads: Flow<Boolean> = ServiceLocator.downloadManagerOrNull?.downloads?.map { it.isNotEmpty() } ?: flowOf(false),
) : ViewModel() {
    /** Null until the server has answered for the current server/user. */
    private val serverLibraries = MutableStateFlow<List<JellyfinLibrary>?>(null)

    init {
        // No page waits for it: the rows stand in meanwhile.
        viewModelScope.launch(KeepsTrying) {
            combine(activeServerId, currentUser, isOnline) { server, user, online ->
                Triple(server, user?.id, online)
            }.distinctUntilChanged().collectLatest { (server, user, online) ->
                if (!online) return@collectLatest
                serverLibraries.value = null
                // Retried with backoff: one failure used to leave the
                // provisional entries (generic icons) until the server, user
                // or connectivity happened to change. collectLatest stops the
                // retries when one of those does change.
                val libraries = retryWithBackoff { client.getUserViews() } ?: return@collectLatest
                // This answer may have been on its way here when somebody else signed in.
                if (activeServerId.value != server || currentUser.value?.id != user) return@collectLatest
                val media = libraries.filter { SideMenu.isMediaLibrary(it.collectionType) }
                // Same reconcile Home does, so the settings screen lists them too.
                rowSettings.updateLibraries(media)
                serverLibraries.value = media
            }
        }
        // Also when their row on Home is off, which is what else asks for them.
        viewModelScope.launch(KeepsTrying) {
            combine(activeServerId, currentUser, isOnline) { server, user, online ->
                (server to user?.id).takeIf { online && user != null }
            }.distinctUntilChanged().collectLatest { somebody ->
                if (somebody != null && client.capabilities.channels) retryWithBackoff { check(channels.load()) }
            }
        }
    }

    /** What some have and others don't: a Seerr account connected or expired, an administrator, a server with channels. */
    private val conditional =
        combine(seerrState, isAdmin, channels.cards) { seerr, admin, cards ->
            Triple(seerr.showsRequestsEntry, admin, cards.isNotEmpty())
        }

    /** Of the active server, whose client is there before it says which one it is. */
    private val offered = combine(activeServerId, hasDownloads.distinctUntilChanged()) { _, has -> client.capabilities to has }

    val items: StateFlow<List<SideMenuItem>> =
        combine(
            combine(rowSettings.rows, serverLibraries, ::Pair),
            isOnline,
            showLists,
            conditional,
            offered,
        ) { (rows, libraries), online, lists, (showRequests, showDashboard, showChannels), (capabilities, hasDownloads) ->
            SideMenu.items(
                rows,
                libraries ?: provisional(rows),
                online,
                lists,
                showRequests,
                showDashboard,
                showChannels,
                capabilities,
                hasDownloads,
            )
        }.stateIn(viewModelScope, SharingStarted.Eagerly, SideMenu.ALWAYS_SHOWN)

    private fun provisional(rows: List<HomeRowConfig>): List<JellyfinLibrary> =
        rows.mapNotNull { row ->
            val id = row.libraryId ?: return@mapNotNull null
            if (!row.isSideMenuDestination) null else JellyfinLibrary(id = id, name = row.libraryName ?: "", collectionType = null)
        }
}
