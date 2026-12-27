package dev.bitstorm.sashimi.ui.tv.shell

import android.app.Application
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.onAllNodesWithText
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import dev.bitstorm.sashimi.PlexHouse
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.server.ActiveServerClient
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.PlexServerInfo
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.ui.detail.DetailViewModel
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.untilOnMain
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Two Plex servers number their titles alike: 47673 is a film on both, and not the same one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
class TvServerSwitchTest {
    @get:Rule(order = 0)
    val attic = PlexHouse()

    @get:Rule(order = 1)
    val barn = PlexHouse()

    @get:Rule(order = 2)
    val tv = TvComposeRule()

    private val servers =
        listOf("attic", "barn").map {
            ServerConfig(it, it, "http://$it.test", "Ada", "account", ServerKind.PLEX, PlexServerInfo("machine"))
        }
    private val client =
        ActiveServerClient(JellyfinClient(deviceId = "this-device", clientVersion = "1.2.3")) { server, _, _ ->
            (if (server.id == "attic") attic else barn).client
        }
    private var active by mutableStateOf("attic")
    private lateinit var navigator: NavHostController

    private fun use(id: String) {
        client.activatePlex(servers.first { it.id == id }, Credential("t", "this-device")) {}
        active = id
    }

    @Test
    fun `a title's page goes when the server is switched, and the other server isn't asked for its number`() {
        for (house in listOf(attic, barn)) house.fixture("/library/metadata/${PlexHouse.FILM}", "metadata-movie")
        use("attic")
        tv.show {
            TvSections(listOf(SideMenuItem.Home, SideMenuItem.Settings), TvAccount("Ada", servers, active, {}, {})) { nav ->
                navigator = nav
                NavHost(nav, HomeRoute) {
                    composable<HomeRoute> { TvComingSoon("Home") }
                    composable<DetailRoute> { entry ->
                        val id = entry.toRoute<DetailRoute>().itemId
                        // As the page itself makes it.
                        val vm = viewModel { DetailViewModel(client, MutableStateFlow(emptyList()), id, serverId = active) }
                        val state by vm.state.collectAsState()
                        LifecycleResumeEffect(vm) {
                            vm.onScreenResumed()
                            onPauseOrDispose {}
                        }
                        state.item?.let { TvComingSoon("Title") }
                    }
                }
            }
        }
        tv.compose.runOnUiThread { navigator.navigate(DetailRoute(PlexHouse.FILM)) }
        untilOnMain("its page is open") {
            tv.compose
                .onAllNodesWithText("Title: coming soon")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        assertTrue(attic.asked.any { it.path.endsWith(PlexHouse.FILM) })
        tv.compose.runOnUiThread { use("barn") }
        tv.compose.waitForIdle()
        repeat(20) { untilOnMain("time passes") { true } }
        assertEquals(
            0,
            tv.compose
                .onAllNodesWithText("Title: coming soon")
                .fetchSemanticsNodes()
                .size,
        )
        assertEquals("Home: coming soon", tv.focusedText())
        assertEquals(emptyList<String>(), barn.asked.map { it.path })
    }
}
