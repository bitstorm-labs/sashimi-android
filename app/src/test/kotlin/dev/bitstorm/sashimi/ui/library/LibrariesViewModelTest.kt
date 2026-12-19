package dev.bitstorm.sashimi.ui.library

import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class LibrariesViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `an unreachable server is an error with a retry, not an empty list`() {
        var fail = true
        val vm =
            LibrariesViewModel(loadViews = {
                if (fail) throw IOException("unreachable")
                listOf(JellyfinLibrary(id = "m", name = "Movies", collectionType = "movies"))
            })

        assertNotNull(vm.state.value.error)
        assertEquals(false, vm.state.value.isLoading)

        fail = false
        vm.load()

        assertNull(vm.state.value.error)
        assertEquals(
            listOf("m"),
            vm.state.value.libraries
                .map { it.id },
        )
    }

    @Test
    fun `only media libraries are listed, as on Home and in the side menu`() {
        val vm =
            LibrariesViewModel(loadViews = {
                listOf(
                    JellyfinLibrary(id = "m", name = "Movies", collectionType = "movies"),
                    JellyfinLibrary(id = "p", name = "Playlists", collectionType = "playlists"),
                    JellyfinLibrary(id = "b", name = "Books", collectionType = "books"),
                    JellyfinLibrary(id = "x", name = "Mixed", collectionType = null),
                )
            })

        assertEquals(
            listOf("m", "x"),
            vm.state.value.libraries
                .map { it.id },
        )
    }
}
