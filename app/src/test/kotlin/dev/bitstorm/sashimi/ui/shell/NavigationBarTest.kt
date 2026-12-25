package dev.bitstorm.sashimi.ui.shell

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.bitstorm.sashimi.ui.nav.EditArtworkRoute
import dev.bitstorm.sashimi.ui.nav.EditMetadataRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.nav.WrappedRoute
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NavigationBarTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the tabs are away where a tap on one would lose something`() {
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = HomeRoute) {
                composable<HomeRoute> {}
                composable<EditMetadataRoute> {}
                composable<EditArtworkRoute> {}
                composable<WrappedRoute> {}
            }
        }

        fun isAwayOn(route: Any?): Boolean? {
            compose.runOnUiThread { route?.let { nav.navigate(it) } }
            compose.waitForIdle()
            return nav.currentDestination?.isWithoutNavigation()
        }
        assertEquals(false, isAwayOn(null))
        assertEquals("text that isn't saved", true, isAwayOn(EditMetadataRoute("f")))
        assertEquals("a picture on its way", true, isAwayOn(EditArtworkRoute("f", "MOVIE")))
        assertEquals(true, isAwayOn(WrappedRoute()))
    }
}
