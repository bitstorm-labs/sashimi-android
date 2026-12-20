package dev.bitstorm.sashimi.ui.settings

import dev.bitstorm.sashimi.core.settingssync.SettingsSyncSchema
import org.junit.Assert.assertEquals
import org.junit.Test

/** Every value another device can write is one Settings can show (settings sync, WORK-106). */
class SyncedOptionListsTest {
    @Test
    fun `resume threshold offers the shared list, 10 minutes included`() {
        assertEquals(SettingsSyncSchema.RESUME_THRESHOLDS, ResumeThresholdOptions.values.toList())
        assertEquals("10 minutes", ResumeThresholdOptions.entries.last().key)
    }

    @Test
    fun `a zero resume threshold reads Always resume, as on Apple and Roku`() {
        assertEquals("Always resume", ResumeThresholdOptions.entries.first { it.value == 0 }.key)
    }

    @Test
    fun `languages are device default plus the 18 shared ones in order`() {
        assertEquals(listOf("") + SettingsSyncSchema.LANGUAGES, LanguageOptions.values.toList())
    }

    @Test
    fun `a stored value the list does not offer shows as itself, not as the first option`() {
        assertEquals("English", dropdownLabel(LanguageOptions, "en"))
        assertEquals("Device default", dropdownLabel(LanguageOptions, ""))
        assertEquals("pt-BR", dropdownLabel(LanguageOptions, "pt-BR"))
    }
}
