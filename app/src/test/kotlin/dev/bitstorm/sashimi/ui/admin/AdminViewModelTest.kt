package dev.bitstorm.sashimi.ui.admin

import android.app.Application
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.admin.AdminGate
import dev.bitstorm.sashimi.core.admin.AdminLoad
import dev.bitstorm.sashimi.core.admin.CurrentUserDto
import dev.bitstorm.sashimi.core.admin.SessionInfoDto
import dev.bitstorm.sashimi.core.admin.UserPolicyDto
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.util.UiText
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AdminViewModelTest {
    @get:Rule
    val rule = ViewModelRule()

    private val server get() = rule.server
    private val gate = AdminGate()
    private val late = mutableListOf<UiText>()
    private val vm by lazy { AdminViewModel(server.client, gate, rule.appScope, elsewhere = { late += it }) }
    private val nell = SessionInfoDto(id = "nell", userName = "Nell")

    private fun sessions(vararg ids: String) =
        server.json("/Sessions", ids.joinToString(",", "[", "]") { """{"Id":"$it","NowPlayingItem":{"Id":"m$it","Name":"$it"}}""" })

    private fun order() = (vm.sessions.value as AdminLoad.Ready).data.map { it.id }

    /** [block] with the dashboard on screen. */
    private fun TestScope.onScreen(block: () -> Unit) {
        val screen = backgroundScope.launch { vm.notice.collect {} }
        runCurrent()
        block()
        screen.cancel()
        runCurrent()
    }

    @Test
    fun `streams keep their places though the server lists whoever reported last first`() =
        rule.test {
            sessions("a", "b", "c")
            backgroundScope.launch { vm.sessions.collect {} }
            runCurrent()
            assertEquals(listOf("a", "b", "c"), order())
            sessions("d", "c", "a", "b")
            advanceTimeBy(5_001)
            assertEquals(listOf("a", "b", "c", "d"), order())
            sessions("d", "a")
            advanceTimeBy(5_001)
            assertEquals(listOf("a", "d"), order())
        }

    @Test
    fun `how a command went is said on the screen`() =
        rule.test {
            server.routes["/Sessions/nell/Playing/Stop"] = 204 to ""
            onScreen {
                vm.stop(nell)
                runCurrent()
                assertEquals("Stopped Nell's stream.", vm.notice.value?.english())
            }
            assertEquals(emptyList<String>(), late)
        }

    @Test
    fun `leaving doesn't take a command back, and a failure is still said`() =
        rule.test {
            val held = server.hold()
            onScreen {
                vm.stop(nell)
                runCurrent()
            }
            assertEquals(1, held.count)
            server.resume()
            server.fail("/Sessions/nell/Playing/Stop", 500)
            held.release()
            runCurrent()
            advanceTimeBy(60_000)
            assertEquals(1, late.size)
            assertEquals("Couldn't do that", late.single().english().substringBefore(":"))
            assertNull(vm.notice.value)
        }

    // Somebody else signs in

    private suspend fun someoneElseSignsIn() {
        server.client.configure(serverUrl = "http://stub.local", accessToken = "other", userId = "u2")
        gate.refresh { CurrentUserDto(policy = UserPolicyDto(isAdministrator = true)) }
        assertTrue(gate.isAdmin.value)
    }

    private fun lateAnswerToStop(status: Int) =
        rule.test {
            val screen = backgroundScope.launch { vm.notice.collect {} }
            val held = server.hold()
            vm.stop(nell)
            runCurrent()
            assertEquals(1, held.count)
            someoneElseSignsIn()
            server.resume()
            server.routes["/Sessions/nell/Playing/Stop"] = status to ""
            held.release()
            runCurrent()
            assertNull("on the page", vm.notice.value)
            screen.cancel()
            runCurrent()
            assertEquals("elsewhere", emptyList<String>(), late)
            assertTrue("they are still an admin", gate.isAdmin.value)
            assertFalse(vm.forbidden.value)
        }

    @Test
    fun `a stop refused after a switch of account says nothing to the next person`() = lateAnswerToStop(403)

    @Test
    fun `a stop done after a switch of account says nothing to the next person`() = lateAnswerToStop(204)

    @Test
    fun `nothing is asked on the last person's page once somebody else is signed in`() =
        rule.test {
            sessions("a")
            backgroundScope.launch { vm.sessions.collect {} }
            runCurrent()
            val asked = server.requested.size
            someoneElseSignsIn()
            vm.stop(nell)
            vm.sendMessage(nell, "Hello")
            advanceTimeBy(60_000)
            assertEquals(asked, server.requested.size)
        }

    @Test
    fun `an update refused after a switch of account doesn't close the next person's dashboard`() =
        rule.test {
            sessions("a")
            val held = server.hold()
            backgroundScope.launch { vm.sessions.collect {} }
            runCurrent()
            someoneElseSignsIn()
            server.resume()
            server.fail("/Sessions", 403)
            held.release()
            runCurrent()
            assertTrue(gate.isAdmin.value)
            assertFalse(vm.forbidden.value)
        }
}
