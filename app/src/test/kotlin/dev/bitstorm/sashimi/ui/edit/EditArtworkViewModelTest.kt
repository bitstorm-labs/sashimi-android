package dev.bitstorm.sashimi.ui.edit

import android.app.Application
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.admin.AdminGate
import dev.bitstorm.sashimi.core.admin.CurrentUserDto
import dev.bitstorm.sashimi.core.admin.UserPolicyDto
import dev.bitstorm.sashimi.core.edit.ArtworkKind
import dev.bitstorm.sashimi.core.edit.ItemArtwork
import dev.bitstorm.sashimi.core.edit.OfferedArtwork
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.english
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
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
class EditArtworkViewModelTest {
    @get:Rule val rule = ViewModelRule()
    private val server get() = rule.server
    private val gate = AdminGate()

    private val own = "/Items/f/Images"
    private val offered = "/Items/f/RemoteImages"
    private val use = "POST /Items/f/RemoteImages/Download"
    private val poster = OfferedArtwork(url = "https://pictures.test/a.jpg", provider = "Pictures")

    /** The changes asked for, with their query. */
    private val changes = mutableListOf<String>()

    private fun images(vararg tags: String) =
        tags.withIndex().joinToString(",", "[", "]") { (i, tag) -> """{"ImageType":"Backdrop","ImageIndex":$i,"ImageTag":"$tag"}""" }

    @Before
    fun setUp() {
        server.routes[own] = 200 to images("one", "two")
        server.routes[offered] =
            200 to """{"Images":[{"Url":"https://pictures.test/a.jpg","ProviderName":"Pictures"},{"ProviderName":"Broken"}]}"""
        server.routes[use] = 204 to ""
        server.answer = { request ->
            if (request.method != "GET") changes += "${request.method} ${request.url.encodedPath}?${request.url.query.orEmpty()}"
            null
        }
    }

    private suspend fun TestScope.loaded(): EditArtworkViewModel {
        gate.refresh { CurrentUserDto(policy = UserPolicyDto(isAdministrator = true)) }
        return EditArtworkViewModel("f", server.client, gate).also { advanceUntilIdle() }
    }

    private fun EditArtworkViewModel.tags() = state.value.images?.map { it.tag }

    @Test
    fun `a picture that is chosen is there right after`() =
        rule.test {
            val vm = loaded()
            assertEquals(listOf("one", "two"), vm.tags())
            vm.choose(ArtworkKind.BACKDROP)
            assertNull(
                "on their way",
                vm.state.value.offers
                    ?.found,
            )
            advanceUntilIdle()
            assertEquals(
                "one without an address is left out",
                listOf(poster),
                vm.state.value.offers
                    ?.found,
            )
            server.routes[own] = 200 to images("one", "two", "three")
            vm.use(poster)
            vm.use(poster)
            assertTrue(vm.state.value.isBusy)
            advanceUntilIdle()
            assertEquals(listOf("POST $offered/Download?type=Backdrop&imageUrl=https://pictures.test/a.jpg"), changes)
            assertEquals(listOf("one", "two", "three"), vm.tags())
            assertEquals(null to false, vm.state.value.offers to vm.state.value.isBusy)
        }

    @Test
    fun `one that couldn't be used says so, with the choice still open`() =
        rule.test {
            val vm = loaded()
            vm.choose(ArtworkKind.POSTER)
            advanceUntilIdle()
            server.routes[use] = 500 to ""
            vm.use(poster)
            advanceUntilIdle()
            assertEquals(
                "Couldn't use that picture. Your server had a problem. Try again later.",
                vm.state.value.notice
                    ?.english(),
            )
            assertEquals(
                listOf(poster),
                vm.state.value.offers
                    ?.found,
            )
            assertTrue(!vm.state.value.isBusy && gate.isAdmin.value)

            server.routes[use] = 403 to ""
            vm.use(poster)
            advanceUntilIdle()
            assertFalse("no administrator any more", gate.isAdmin.value)
            vm.clearNotice()
            assertNull(vm.state.value.notice)
        }

    /** A second try would take away the next backdrop, which has moved up. */
    @Test
    fun `a picture is deleted once, also when the answer is lost`() =
        rule.test {
            val vm = loaded()
            server.routes["DELETE $own/Backdrop/1"] = 500 to ""
            vm.delete(ItemArtwork("Backdrop", 1, "two"))
            advanceUntilIdle()
            assertEquals(listOf("DELETE $own/Backdrop/1?"), changes)
            server.routes[own] = 200 to """[{"ImageType":"Primary","ImageTag":"p"}]"""
            server.routes["DELETE $own/Primary/0"] = 204 to ""
            vm.delete(ItemArtwork("Primary", tag = "p"))
            advanceUntilIdle()
            assertEquals("DELETE $own/Primary/0?", changes.last())
        }

    /** The page still shows "one", "two": the first was deleted meanwhile, here or by somebody else. */
    @Test
    fun `a picture is deleted where it is now, never another one in its place`() =
        rule.test {
            val vm = loaded()
            server.routes[own] = 200 to images("two", "three")
            vm.delete(ItemArtwork("Backdrop", 0, "one"))
            advanceUntilIdle()
            assertEquals("it is gone already", emptyList<String>(), changes)
            assertEquals(listOf("two", "three") to null, vm.tags() to vm.state.value.notice)

            server.routes["DELETE $own/Backdrop/0"] = 204 to ""
            vm.delete(ItemArtwork("Backdrop", 1, "two"))
            advanceUntilIdle()
            assertEquals(listOf("DELETE $own/Backdrop/0?"), changes)

            server.routes[own] = 404 to ""
            vm.delete(ItemArtwork("Backdrop", 1, "three"))
            advanceUntilIdle()
            assertEquals("without knowing where it is", 1, changes.size)
            assertTrue(
                vm.state.value.notice
                    ?.english()
                    .orEmpty()
                    .startsWith("Couldn't delete the picture."),
            )
        }

    @Test
    fun `the last choice counts, and one that fails can be tried again`() =
        rule.test {
            val vm = loaded()
            val late = server.hold()
            vm.choose(ArtworkKind.LOGO)
            runCurrent()
            server.resume()
            server.routes[offered] = 404 to ""
            vm.choose(ArtworkKind.BANNER, allLanguages = true)
            advanceUntilIdle()
            server.routes[offered] = 200 to """{"Images":[{"Url":"https://pictures.test/logo.png"}]}"""
            late.release()
            advanceUntilIdle()
            assertEquals(ArtworkOffers(ArtworkKind.BANNER, true, null, ServerFailure.GONE), vm.state.value.offers)
            server.routes[offered] = 200 to """{"Images":[]}"""
            vm.choose(ArtworkKind.BANNER, allLanguages = true)
            advanceUntilIdle()
            assertEquals(
                emptyList<OfferedArtwork>(),
                vm.state.value.offers
                    ?.found,
            )
            vm.closeOffers()
            assertNull(vm.state.value.offers)
            vm.choose(ArtworkKind.LOGO)
            vm.closeOffers()
            advanceUntilIdle()
            assertFalse("only the choice is closed", vm.state.value.isOver)
        }

    @Test
    fun `nothing is changed for whoever signs in meanwhile`() =
        rule.test {
            val vm = loaded()
            server.client.configure(serverUrl = "http://stub.local", accessToken = "bobs", userId = "bob")
            vm.delete(ItemArtwork("Backdrop", 0, "one"))
            advanceUntilIdle()
            assertEquals(emptyList<String>(), changes)
            assertTrue("the page closes", vm.state.value.isOver)
        }

    @Test
    fun `a page that can't load tries again`() =
        rule.test {
            server.routes[own] = 404 to ""
            val vm = loaded()
            assertEquals(ServerFailure.GONE, vm.state.value.failure)
            server.routes[own] = 200 to images("one")
            vm.load()
            advanceUntilIdle()
            assertEquals(listOf("one") to null, vm.tags() to vm.state.value.failure)
        }
}
