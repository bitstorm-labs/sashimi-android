package dev.bitstorm.sashimi.core.wrapped

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.session.PrefsWrappedHomeRowStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WrappedHomeRowMemoryTest {
    private val full = Wrapped(year = 2026, window = WrappedWindow(open = true), eligible = true)

    @Test
    fun `dismissing a year hides only that year`() {
        val memory = WrappedHomeRowMemory(InMemoryWrappedHomeRowStore())
        assertTrue(memory.showsHomeRow(full))
        memory.dismiss(2026)
        assertFalse(memory.showsHomeRow(full))
        assertTrue(memory.showsHomeRow(full.copy(year = 2027)))
        assertTrue(2026 in memory.dismissedYears.value)
    }

    @Test
    fun `dismissal follows the response year not the clock`() {
        val memory = WrappedHomeRowMemory(InMemoryWrappedHomeRowStore())
        memory.dismiss(2025)
        assertFalse(memory.showsHomeRow(full.copy(year = 2025)))
    }

    @Test
    fun `prefs store survives a new instance`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        PrefsWrappedHomeRowStore(ctx).dismiss(2026)
        ctx
            .getSharedPreferences("sashimi_wrapped", Context.MODE_PRIVATE)
            .edit()
            .putString("other", "x")
            .apply()
        assertEquals(setOf(2026), PrefsWrappedHomeRowStore(ctx).dismissedYears())
    }

    @Test
    fun `a year hidden through the 0_25_0 banner stays hidden`() {
        // 0.25.0 wrote this key from the banner's close button; the row reads the same key.
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx
            .getSharedPreferences("sashimi_wrapped", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("banner.dismissed.2025", true)
            .commit()
        assertFalse(WrappedHomeRowMemory(PrefsWrappedHomeRowStore(ctx)).showsHomeRow(full.copy(year = 2025)))
    }

    @Test
    fun `the home row needs the entry rule too`() {
        val memory = WrappedHomeRowMemory(InMemoryWrappedHomeRowStore())
        assertFalse(memory.showsHomeRow(full.copy(eligible = false)))
        assertFalse(memory.showsHomeRow(null))
    }

    @Test
    fun `a dismissal already in the store is honoured by a new memory`() {
        val store = InMemoryWrappedHomeRowStore().apply { dismiss(2026) }
        assertFalse(WrappedHomeRowMemory(store).showsHomeRow(full))
    }

    @Test
    fun `stored dismissals are loaded when the memory is built`() {
        val store = InMemoryWrappedHomeRowStore().apply { dismiss(2025) }
        assertEquals(setOf(2025), WrappedHomeRowMemory(store).dismissedYears.value)
    }

    @Test
    fun `showsHomeRow only reads, so it is safe to call during composition`() {
        val store = InMemoryWrappedHomeRowStore().apply { dismiss(2026) }
        val memory = WrappedHomeRowMemory(store)
        val before = memory.dismissedYears.value
        assertFalse(memory.showsHomeRow(full))
        assertTrue(memory.showsHomeRow(full.copy(year = 2027)))
        assertSame(before, memory.dismissedYears.value)
    }
}
