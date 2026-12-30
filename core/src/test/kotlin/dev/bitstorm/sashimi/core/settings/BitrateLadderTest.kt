package dev.bitstorm.sashimi.core.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.HomeRowSettings
import dev.bitstorm.sashimi.core.home.HomeRowStore
import dev.bitstorm.sashimi.core.settingssync.AppSyncedSettings
import dev.bitstorm.sashimi.core.settingssync.SettingsSyncSchema
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BitrateLadderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun prefs() = context.getSharedPreferences(AppSettings.PREFS, Context.MODE_PRIVATE)

    @Before
    fun clear() {
        prefs().edit().clear().commit()
    }

    private fun loaded(saved: Int): AppSettings {
        prefs().edit().putInt("maxBitrate", saved).commit()
        return AppSettings(context)
    }

    @Test
    fun `the list is the shared ladder, in order`() {
        assertEquals(
            listOf(0, 120_000_000, 80_000_000, 40_000_000, 20_000_000, 8_000_000, 4_000_000, 2_000_000, 1_000_000, 720_000),
            AppSettings.MAX_BITRATE_OPTIONS.values.toList(),
        )
        assertEquals(
            listOf("4K", "4K", "4K", "4K", "1080p", "720p", "720p", "480p", "360p"),
            AppSettings.MAX_BITRATE_OPTIONS.keys
                .drop(1)
                .map { it.substringBefore(" ") },
        )
    }

    @Test
    fun `the label's resolution is the width cap, 4K never caps`() {
        assertEquals(
            listOf(null, null, null, null, 1920, 1280, 1280, 854, 640),
            BitrateLadder.TIERS.map { it.maxWidth },
        )
        assertNull(BitrateLadder.maxWidth(0))
        assertNull(BitrateLadder.maxWidth(120_000_000))
        assertNull(BitrateLadder.maxWidth(20_000_000))
        assertEquals(1920, BitrateLadder.maxWidth(8_000_000))
        assertEquals(1280, BitrateLadder.maxWidth(4_000_000))
        assertEquals(1280, BitrateLadder.maxWidth(2_000_000))
        assertEquals(854, BitrateLadder.maxWidth(1_000_000))
        assertEquals(640, BitrateLadder.maxWidth(720_000))
        // Between rungs: never a wider picture than the rung below.
        assertEquals(1920, BitrateLadder.maxWidth(10_000_000))
        assertEquals(1280, BitrateLadder.maxWidth(3_000_000))
        assertEquals(640, BitrateLadder.maxWidth(500_000))
    }

    @Test
    fun `saved values map to the nearest option that is not higher`() {
        assertEquals(8_000_000, loaded(10_000_000).maxBitrate.value)
        assertEquals(120_000_000, loaded(AppSettings.UNLIMITED_BITRATE).maxBitrate.value)
        assertEquals(4_000_000, loaded(3_000_000).maxBitrate.value)
        assertEquals(0, loaded(0).maxBitrate.value)
        assertEquals(20_000_000, loaded(30_000_000).maxBitrate.value)
        assertEquals(2_000_000, loaded(2_500_000).maxBitrate.value)
        assertEquals(120_000_000, loaded(200_000_000).maxBitrate.value)
        assertEquals(720_000, loaded(500_000).maxBitrate.value)
        assertEquals(720_000, loaded(1).maxBitrate.value)
        for (v in AppSettings.MAX_BITRATE_OPTIONS.values) assertEquals(v, loaded(v).maxBitrate.value)
    }

    @Test
    fun `the mapped value is written back once`() {
        loaded(10_000_000)
        assertEquals(8_000_000, prefs().getInt("maxBitrate", -99))

        var writes = 0
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> writes++ }
        prefs().registerOnSharedPreferenceChangeListener(listener)
        AppSettings(context)
        assertEquals("a value already on the list is not rewritten", 0, writes)
    }

    @Test
    fun `an install that never chose stays unset`() {
        assertEquals(0, AppSettings(context).maxBitrate.value)
        assertFalse(prefs().contains("maxBitrate"))
    }

    @Test
    fun `maxBitrate is not synced, so a remote value can neither land nor leave`() {
        assertFalse("maxBitrate" in SettingsSyncSchema.ANDROID_KEYS)
        val settings = AppSettings(context)
        val rows =
            HomeRowSettings(
                object : HomeRowStore {
                    override fun load(): List<HomeRowConfig>? = null

                    override fun save(rows: List<HomeRowConfig>) = Unit
                },
            )
        val synced = AppSyncedSettings(settings, rows)
        synced.apply("maxBitrate", JsonPrimitive(10_000_000), 5, emptyMap())
        assertEquals(0, settings.maxBitrate.value)
        var reported: String? = null
        settings.onSyncedSettingChanged = { reported = it }
        settings.setMaxBitrate(8_000_000)
        assertNull(reported)
    }
}
