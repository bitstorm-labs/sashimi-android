package dev.bitstorm.sashimi.ui.library

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The alphabet's jump to a letter whose page has only just arrived. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GridJumpTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `it waits for the grid to have the item`() {
        val grid = LazyGridState()
        var count by mutableIntStateOf(100)
        lateinit var scope: CoroutineScope
        compose.setContent {
            scope = rememberCoroutineScope()
            // Read here, as a page reads its state: the grid gets it only when this is composed again.
            val shown = count
            LazyVerticalGrid(GridCells.Fixed(3), Modifier.size(300.dp), grid) {
                items(shown) { Box(Modifier.height(100.dp)) }
            }
        }
        compose.runOnIdle {
            // As the view model does: the items are in the state, and the grid has not drawn them yet.
            count = 1_000
            scope.launch(start = CoroutineStart.UNDISPATCHED) { grid.scrollToLoaded(600) }
        }
        compose.waitForIdle()
        assertEquals(600, grid.firstVisibleItemIndex)
    }
}
