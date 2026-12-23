package dev.bitstorm.sashimi.ui.tv.home

import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.session.SessionIdentity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The hero's titles belong to one account. */
@OptIn(ExperimentalCoroutinesApi::class)
class TvHeroViewModelTest {
    @get:Rule val rule = ViewModelRule()

    private val server get() = rule.server
    private val sessionChanges = MutableSharedFlow<SessionIdentity>()
    private val films = listOf(JellyfinLibrary(id = "films", name = "Films", collectionType = "movies"))

    private fun viewModel() = TvHeroViewModel(server.client, sessionChanges) { it }

    /** The latest titles are a plain array. */
    private fun latest(id: String) =
        server.json("/Users/${StubJellyfin.USER}/Items/Latest", """[{"Id":"$id","Name":"$id","Type":"Movie"}]""")

    private fun TvHeroViewModel.ids() = titles.value.map { it.item.id }

    private fun bobSignsIn() = server.client.configure(serverUrl = "http://stub.local", accessToken = "bobs", userId = "bob")

    @Test
    fun `switching account empties the hero at once`() =
        rule.test {
            latest("m1")
            val vm = viewModel()
            vm.load(films)
            advanceUntilIdle()
            assertEquals(listOf("m1"), vm.ids())

            bobSignsIn()
            sessionChanges.emit(SessionIdentity("a", "bob"))
            runCurrent()
            assertEquals(emptyList<String>(), vm.ids())
        }

    @Test
    fun `titles that answered just before a switch are not shown`() =
        rule.test {
            latest("m1")
            val vm = viewModel()
            val late = server.hold()
            vm.load(films)
            runCurrent()
            late.release()
            launch { bobSignsIn() }
            advanceUntilIdle()

            assertEquals(emptyList<String>(), vm.ids())
        }
}
