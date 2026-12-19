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
        val memory = WrappedHomeRowMemory(InMemoryWrappedHomeRowStore(), { ME })
        assertTrue(memory.showsHomeRow(full))
        memory.dismiss(2026)
        assertFalse(memory.showsHomeRow(full))
        assertTrue(memory.showsHomeRow(full.copy(year = 2027)))
        assertTrue(2026 in memory.dismissedYears.value)
    }

    @Test
    fun `dismissal follows the response year not the clock`() {
        val memory = WrappedHomeRowMemory(InMemoryWrappedHomeRowStore(), { ME })
        memory.dismiss(2025)
        assertFalse(memory.showsHomeRow(full.copy(year = 2025)))
    }

    @Test
    fun `prefs store survives a new instance`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        PrefsWrappedHomeRowStore(ctx).dismiss(ME, 2026)
        ctx
            .getSharedPreferences("sashimi_wrapped", Context.MODE_PRIVATE)
            .edit()
            .putString("other", "x")
            .apply()
        assertEquals(setOf(2026), PrefsWrappedHomeRowStore(ctx).dismissedYears(ME))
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
        assertFalse(WrappedHomeRowMemory(PrefsWrappedHomeRowStore(ctx), { ME }).showsHomeRow(full.copy(year = 2025)))
    }

    @Test
    fun `the home row needs the entry rule too`() {
        val memory = WrappedHomeRowMemory(InMemoryWrappedHomeRowStore(), { ME })
        assertFalse(memory.showsHomeRow(full.copy(eligible = false)))
        assertFalse(memory.showsHomeRow(null))
    }

    @Test
    fun `a dismissal already in the store is honoured by a new memory`() {
        val store = InMemoryWrappedHomeRowStore().apply { dismiss(ME, 2026) }
        assertFalse(WrappedHomeRowMemory(store, { ME }).showsHomeRow(full))
    }

    @Test
    fun `stored dismissals are loaded when the memory is built`() {
        val store = InMemoryWrappedHomeRowStore().apply { dismiss(ME, 2025) }
        assertEquals(setOf(2025), WrappedHomeRowMemory(store, { ME }).dismissedYears.value)
    }

    @Test
    fun `showsHomeRow only reads, so it is safe to call during composition`() {
        val store = InMemoryWrappedHomeRowStore().apply { dismiss(ME, 2026) }
        val memory = WrappedHomeRowMemory(store, { ME })
        val before = memory.dismissedYears.value
        assertFalse(memory.showsHomeRow(full))
        assertTrue(memory.showsHomeRow(full.copy(year = 2027)))
        assertSame(before, memory.dismissedYears.value)
    }

    @Test
    fun `a year one account hid still shows for another account on the device`() {
        var account = ME
        val memory = WrappedHomeRowMemory(InMemoryWrappedHomeRowStore()) { account }
        memory.dismiss(2026)

        account = "server-2/user-9"
        memory.accountChanged()
        assertTrue(memory.showsHomeRow(full))

        account = ME
        memory.accountChanged()
        assertFalse(memory.showsHomeRow(full))
    }

    @Test
    fun `prefs store keeps each account's hidden years apart`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        PrefsWrappedHomeRowStore(ctx).dismiss(ME, 2026)
        assertEquals(emptySet<Int>(), PrefsWrappedHomeRowStore(ctx).dismissedYears("server-2/user-9"))
        assertEquals(emptySet<Int>(), PrefsWrappedHomeRowStore(ctx).dismissedYears(null))
    }

    @Test
    fun `a year hidden before per-account keys belongs to the first account that reads it`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx
            .getSharedPreferences("sashimi_wrapped", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("banner.dismissed.2026", true)
            .commit()
        val store = PrefsWrappedHomeRowStore(ctx)
        assertEquals(setOf(2026), store.dismissedYears(ME))
        assertEquals(emptySet<Int>(), store.dismissedYears("server-2/user-9"))
        assertEquals(setOf(2026), store.dismissedYears(ME))
    }

    private companion object {
        const val ME = "server-1/user-1"
    }
}
