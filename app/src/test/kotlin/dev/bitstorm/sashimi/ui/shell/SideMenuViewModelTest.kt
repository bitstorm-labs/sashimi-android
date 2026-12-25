package dev.bitstorm.sashimi.ui.shell

import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.channels.HomeChannels
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.HomeRowSettings
import dev.bitstorm.sashimi.core.home.HomeRowStore
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.model.UserDto
import dev.bitstorm.sashimi.core.seerr.SeerrAuthState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.net.SocketTimeoutException

/** The side menu follows the server, its user and the network, and keeps asking a server that did not answer. */
@OptIn(ExperimentalCoroutinesApi::class)
class SideMenuViewModelTest {
    @get:Rule val rule = ViewModelRule()

    private val server get() = rule.server
    private val views = "/Users/${StubJellyfin.USER}/Views"
    private val guide = "/VirtualChannels/Guide"
    private val serverId = MutableStateFlow<String?>("a")
    private val online = MutableStateFlow(true)
    private val seerr = MutableStateFlow<SeerrAuthState>(SeerrAuthState.NotConfigured)
    private val admin = MutableStateFlow(false)
    private val showLists = MutableStateFlow(false)
    private val channels = HeldServer()

    /** The Home rows, as each change saved them. */
    private val saved = mutableListOf<List<HomeRowConfig>>()

    private fun libraries(vararg ids: String) =
        server.json(
            views,
            ids.joinToString(prefix = """{"Items":[""", postfix = "]}") {
                """{"Id":"$it","Name":"$it","CollectionType":"movies"}"""
            },
        )

    private fun viewModel() =
        SideMenuViewModel(
            rowSettings =
                HomeRowSettings(
                    object : HomeRowStore {
                        override fun load(): List<HomeRowConfig>? = null

                        override fun save(rows: List<HomeRowConfig>) {
                            saved += rows
                        }
                    },
                ),
            activeServerId = serverId,
            currentUser = MutableStateFlow(UserDto(id = "u1", name = "alice")),
            isOnline = online,
            showLists = showLists,
            seerrState = seerr,
            isAdmin = admin,
            client = server.client,
            channels = HomeChannels(channels.client),
        )

    private fun SideMenuViewModel.libraryIds() = items.value.filterIsInstance<SideMenuItem.Library>().map { it.id }

    @Test
    fun `a server that does not answer at first is asked again until it does`() =
        rule.test {
            server.fail(views)
            val vm = viewModel()
            runCurrent()
            assertEquals(emptyList<String>(), vm.libraryIds())

            libraries("films")
            advanceUntilIdle()

            assertEquals(listOf("films"), vm.libraryIds())
        }

    @Test
    fun `a server that can't be reached is asked as long as background work is, not as briefly as for a page`() =
        rule.test {
            server.answer = { throw SocketTimeoutException("no connection") }
            // Held, or Retrofit hands the failure on from a thread outside the test's time.
            val requests = server.hold()
            viewModel()
            var tries = 0
            while (true) {
                advanceUntilIdle()
                if (requests.count == 0) break
                tries += requests.count
                requests.release()
            }
            assertEquals("six rounds of four", 6 * 4, tries)
        }

    @Test
    fun `the channels are asked for again until the server says it has some`() =
        rule.test {
            libraries("films")
            channels.fail(guide)
            val vm = viewModel()
            runCurrent()
            assertFalse(SideMenuItem.Channels in vm.items.value)
            channels.json(guide, """[{"Id":"one","Name":"Late Films"}]""")
            advanceUntilIdle()
            assertTrue(SideMenuItem.Channels in vm.items.value)
        }

    @Test
    fun `switching server lists the new server's libraries, even if the old one answers late`() =
        rule.test {
            val slow = server.hold()
            val vm = viewModel()
            runCurrent()
            assertEquals(1, slow.count)
            server.resume()
            libraries("new")
            serverId.value = "b"
            advanceUntilIdle()
            libraries("old")
            slow.release()
            advanceUntilIdle()

            assertEquals(listOf("new"), vm.libraryIds())
        }

    @Test
    fun `libraries that answered just before a switch are not saved as the next account's rows`() =
        rule.test {
            libraries("old")
            val slow = server.hold()
            viewModel()
            runCurrent()
            server.resume()
            // The answer is in, and somebody else signs in before the menu has read it.
            slow.release()
            serverId.value = "b"
            libraries("new")
            advanceUntilIdle()

            assertEquals(listOf(listOf("new")), saved.map { rows -> rows.mapNotNull { it.libraryId } }.distinct())
        }

    @Test
    fun `offline lists only what works offline, and the libraries come back with the network`() =
        rule.test {
            libraries("films")
            val vm = viewModel()
            advanceUntilIdle()

            online.value = false
            advanceUntilIdle()
            assertEquals(listOf(SideMenuItem.Home, SideMenuItem.Downloads, SideMenuItem.Settings), vm.items.value)

            online.value = true
            advanceUntilIdle()
            assertEquals(listOf("films"), vm.libraryIds())
        }

    @Test
    fun `Requests, Lists and the Dashboard come and go with the account and the setting`() =
        rule.test {
            libraries("films")
            val vm = viewModel()
            advanceUntilIdle()
            val optional = listOf(SideMenuItem.Requests, SideMenuItem.Lists, SideMenuItem.Dashboard)
            assertTrue(vm.items.value.none { it in optional })

            seerr.value = SeerrAuthState.Expired
            showLists.value = true
            admin.value = true
            advanceUntilIdle()
            assertTrue(vm.items.value.containsAll(optional))

            admin.value = false
            advanceUntilIdle()
            assertFalse(SideMenuItem.Dashboard in vm.items.value)
        }
}
