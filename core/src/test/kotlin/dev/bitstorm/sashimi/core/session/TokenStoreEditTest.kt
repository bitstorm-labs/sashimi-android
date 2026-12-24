package dev.bitstorm.sashimi.core.session

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A token and its device id are written and deleted as one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TokenStoreEditTest {
    private val prefs =
        ApplicationProvider
            .getApplicationContext<Context>()
            .getSharedPreferences("tokens", Context.MODE_PRIVATE)

    @Test
    fun `everything is on disk once it says so`() {
        assertTrue(
            prefs.commit {
                putString("token", "t")
                putString("id", "i")
            },
        )
        assertEquals(mapOf("token" to "t", "id" to "i"), prefs.all)
    }

    @Test
    fun `a write that fails half-way saves nothing, and says so instead of throwing`() {
        val saved =
            prefs.commit {
                putString("token", "t")
                throw SecurityException("no key")
            }
        assertFalse(saved)
        assertEquals(emptyMap<String, Any>(), prefs.all)
    }

    @Test
    fun `a store that can't be opened has saved nothing`() {
        val closed: SharedPreferences? = null
        assertFalse(closed.commit { putString("token", "t") })
    }
}
