package dev.bitstorm.sashimi

import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A sashimi:// link must open once, not again on every activity recreation. */
class DeepLinkLaunchTest {
    @Test
    fun freshLaunchHandlesTheLink() {
        assertTrue(isFreshLaunch(hasSavedState = false, intentFlags = 0))
    }

    @Test
    fun recreationDoesNotReopenTheLink() {
        assertFalse(isFreshLaunch(hasSavedState = true, intentFlags = 0))
    }

    @Test
    fun relaunchFromRecentsDoesNotReopenTheLink() {
        assertFalse(isFreshLaunch(hasSavedState = false, intentFlags = Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
    }
}
