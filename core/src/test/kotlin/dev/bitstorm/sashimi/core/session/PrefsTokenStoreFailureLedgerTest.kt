package dev.bitstorm.sashimi.core.session

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The failure count outlives the process: a new instance (a new launch) reads it back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrefsTokenStoreFailureLedgerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the count survives a new instance and clears`() {
        assertNull(PrefsTokenStoreFailureLedger(context).read())
        PrefsTokenStoreFailureLedger(context).write("java.lang.IllegalStateException", 2)
        assertEquals("java.lang.IllegalStateException" to 2, PrefsTokenStoreFailureLedger(context).read())
        PrefsTokenStoreFailureLedger(context).clear()
        assertNull(PrefsTokenStoreFailureLedger(context).read())
    }
}
