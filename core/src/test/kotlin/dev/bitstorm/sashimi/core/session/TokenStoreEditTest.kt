package dev.bitstorm.sashimi.core.session

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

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
    fun `a pair is read whole while another replaces it`() {
        val done = AtomicBoolean()
        val writing =
            thread {
                repeat(2_000) { n ->
                    prefs.commit {
                        putString("token", "$n")
                        putString("id", "$n")
                    }
                }
                done.set(true)
            }
        while (!done.get()) prefs.readAll(setOf("token", "id"))!!.let { assertEquals(it["token"], it["id"]) }
        writing.join()
    }

    @Test
    fun `a store that can't be opened, or a value that can't be read, isn't the same as none`() {
        val closed: SharedPreferences? = null
        assertNull(closed.readAll(setOf("token")))
        prefs.commit {
            putString("token", "t")
            putInt("id", 1)
        }
        assertNull(prefs.readAll(setOf("token", "id")))
        assertEquals(mapOf("token" to "t"), prefs.readAll(setOf("token", "none")))
    }

    @Test
    fun `a store that can't be opened has saved nothing`() {
        val closed: SharedPreferences? = null
        assertFalse(closed.commit { putString("token", "t") })
    }
}
