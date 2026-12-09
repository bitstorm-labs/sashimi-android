package dev.bitstorm.sashimi.core.wrapped

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.session.PrefsWrappedBannerStore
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
class WrappedBannerMemoryTest {
    private val full = Wrapped(year = 2026, window = WrappedWindow(open = true), eligible = true)

    @Test
    fun `dismissing a year hides only that year`() {
        val memory = WrappedBannerMemory(InMemoryWrappedBannerStore())
        assertTrue(memory.showsBanner(full))
        memory.dismiss(2026)
        assertFalse(memory.showsBanner(full))
        assertTrue(memory.showsBanner(full.copy(year = 2027)))
        assertTrue(2026 in memory.dismissedYears.value)
    }

    @Test
    fun `dismissal follows the response year not the clock`() {
        val memory = WrappedBannerMemory(InMemoryWrappedBannerStore())
        memory.dismiss(2025)
        assertFalse(memory.showsBanner(full.copy(year = 2025)))
    }

    @Test
    fun `prefs store survives a new instance`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        PrefsWrappedBannerStore(ctx).dismiss(2026)
        ctx
            .getSharedPreferences("sashimi_wrapped", Context.MODE_PRIVATE)
            .edit()
            .putString("other", "x")
            .apply()
        assertEquals(setOf(2026), PrefsWrappedBannerStore(ctx).dismissedYears())
    }

    @Test
    fun `banner needs the entry rule too`() {
        val memory = WrappedBannerMemory(InMemoryWrappedBannerStore())
        assertFalse(memory.showsBanner(full.copy(eligible = false)))
        assertFalse(memory.showsBanner(null))
    }

    @Test
    fun `a dismissal already in the store is honoured by a new memory`() {
        val store = InMemoryWrappedBannerStore().apply { dismiss(2026) }
        assertFalse(WrappedBannerMemory(store).showsBanner(full))
    }

    @Test
    fun `stored dismissals are loaded when the memory is built`() {
        val store = InMemoryWrappedBannerStore().apply { dismiss(2025) }
        assertEquals(setOf(2025), WrappedBannerMemory(store).dismissedYears.value)
    }

    @Test
    fun `showsBanner only reads, so it is safe to call during composition`() {
        val store = InMemoryWrappedBannerStore().apply { dismiss(2026) }
        val memory = WrappedBannerMemory(store)
        val before = memory.dismissedYears.value
        assertFalse(memory.showsBanner(full))
        assertTrue(memory.showsBanner(full.copy(year = 2027)))
        assertSame(before, memory.dismissedYears.value)
    }
}
