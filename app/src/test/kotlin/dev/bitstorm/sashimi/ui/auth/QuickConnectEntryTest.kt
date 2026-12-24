package dev.bitstorm.sashimi.ui.auth

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignInPhase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The phone's Quick Connect code. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class QuickConnectEntryTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `it says when a code comes on screen, and when it leaves`() {
        var phase: QuickConnectSignInPhase by mutableStateOf(QuickConnectSignInPhase.Requesting)
        val shown = mutableListOf<Boolean>()
        compose.setContent { QuickConnectEntry(phase, onNewCode = {}, onCodeShown = { shown += it }, onCancel = {}, Modifier) }
        compose.waitForIdle()
        assertEquals(emptyList<Boolean>(), shown)
        phase = QuickConnectSignInPhase.Waiting("482917")
        compose.waitForIdle()
        assertEquals(listOf(true), shown)
        phase = QuickConnectSignInPhase.Expired
        compose.waitForIdle()
        assertEquals(listOf(true, false), shown)
    }
}
