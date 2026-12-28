package dev.bitstorm.sashimi.ui.edit

import android.app.Application
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.admin.AdminGate
import dev.bitstorm.sashimi.core.admin.CurrentUserDto
import dev.bitstorm.sashimi.core.admin.UserPolicyDto
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.english
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EditMetadataViewModelTest {
    @get:Rule val rule = ViewModelRule()
    private val server get() = rule.server
    private val gate = AdminGate()
    private val saved = mutableListOf<String>()

    private val got = "/Users/u1/Items/f"
    private val put = "POST /Items/f"

    private fun film(overview: String) =
        """{"Id":"f","Name":"Low Tide","Overview":"$overview","Genres":[],"Tags":[],"ProviderIds":{},"CustomRating":"x"}"""

    @Before
    fun setUp() {
        server.routes[got] = 200 to film("Before")
        server.routes[put] = 204 to ""
        server.answer = { request ->
            if (request.method == "POST") saved += Buffer().also { request.body!!.writeTo(it) }.readUtf8()
            null
        }
    }

    private fun model() = EditMetadataViewModel("f", server.client, gate)

    @Test
    fun `it saves the whole title with what was changed`() =
        rule.test {
            gate.refresh { CurrentUserDto(policy = UserPolicyDto(isAdministrator = true)) }
            val vm = model()
            advanceUntilIdle()
            assertFalse("nothing to save yet", vm.state.value.canSave)
            vm.change { it.copy(name = "High Tide") }
            server.routes[got] = 200 to film("Changed by somebody else")
            vm.save()
            vm.save()
            assertTrue(vm.state.value.isSaving)
            advanceUntilIdle()
            assertTrue(vm.state.value.isSaved)
            assertEquals(listOf(film("Changed by somebody else").replace("Low Tide", "High Tide")), saved)
            assertTrue(gate.isAdmin.value)
        }

    @Test
    fun `one word can be put right in a title with an odd year, and its cast isn't sent`() =
        rule.test {
            val vm = EditMetadataViewModel("f", server.client, gate)
            val rest = """"ProductionYear":0,"CommunityRating":85.5,"Genres":[],"Tags":[],"ProviderIds":{}"""
            server.routes[got] = 200 to """{"Id":"f","Name":"Low Tide","Overview":"Teh sea",$rest,"People":[{"Name":"Ida Berg"}]}"""
            vm.load()
            advanceUntilIdle()
            vm.change { it.copy(overview = "The sea") }
            assertTrue(vm.state.value.canSave)
            vm.save()
            advanceUntilIdle()
            assertEquals(listOf("""{"Id":"f","Name":"Low Tide","Overview":"The sea",$rest}"""), saved)
        }

    @Test
    fun `what can't be right isn't sent`() =
        rule.test {
            val vm = model()
            advanceUntilIdle()
            vm.change { it.copy(year = "12") }
            vm.save()
            advanceUntilIdle()
            assertEquals(emptyList<String>(), saved)
            assertFalse(vm.state.value.isSaving)
        }

    @Test
    fun `a failure says why and keeps what was typed`() =
        rule.test {
            gate.refresh { CurrentUserDto(policy = UserPolicyDto(isAdministrator = true)) }
            val vm = model()
            advanceUntilIdle()
            vm.change { it.copy(name = "High Tide") }
            server.routes[put] = 500 to ""
            vm.save()
            advanceUntilIdle()
            assertEquals(
                "Couldn't save your changes. Your server had a problem. Try again later.",
                vm.state.value.notice
                    ?.english(),
            )
            assertEquals(
                "High Tide",
                vm.state.value.edit
                    ?.name,
            )
            assertTrue(vm.state.value.canSave && !vm.state.value.isSaved && gate.isAdmin.value)
            vm.clearNotice()
            assertNull(vm.state.value.notice)

            server.routes[put] = 403 to ""
            vm.save()
            advanceUntilIdle()
            assertEquals(
                "Couldn't save your changes. Your account isn't allowed to do that.",
                vm.state.value.notice
                    ?.english(),
            )
            assertFalse("no administrator any more", gate.isAdmin.value)
        }

    @Test
    fun `a page that can't load tries again`() =
        rule.test {
            server.routes[got] = 404 to ""
            val vm = model()
            advanceUntilIdle()
            assertEquals(ServerFailure.GONE, vm.state.value.failure)
            server.routes[got] = 200 to film("Before")
            vm.load()
            advanceUntilIdle()
            assertNull(vm.state.value.failure)
            assertEquals(
                "Low Tide",
                vm.state.value.edit
                    ?.name,
            )
        }

    @Test
    fun `nothing is saved for whoever signs in meanwhile`() =
        rule.test {
            val vm = model()
            advanceUntilIdle()
            vm.change { it.copy(name = "High Tide") }
            val late = server.hold()
            vm.save()
            runCurrent()
            server.resume()
            server.client.configure(serverUrl = "http://stub.local", accessToken = "bobs", userId = "bob")
            late.release()
            advanceUntilIdle()
            assertEquals(emptyList<String>(), saved)
            assertTrue("the page closes", vm.state.value.isOver && !vm.state.value.isSaved)
        }

    @Test
    fun `a page that is still loading then closes too`() =
        rule.test {
            val late = server.hold()
            val vm = model()
            runCurrent()
            assertFalse(vm.state.value.isOver)
            server.client.configure(serverUrl = "http://stub.local", accessToken = "bobs", userId = "bob")
            server.resume()
            late.release()
            advanceUntilIdle()
            assertTrue(vm.state.value.isOver)
        }
}
