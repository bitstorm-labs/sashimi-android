package dev.bitstorm.sashimi.ui.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.settingssync.SettingsSyncSchema
import dev.bitstorm.sashimi.english
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Every value another device can write is one Settings can show (settings sync, WORK-106). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SyncedOptionListsTest {
    @Test
    fun `resume threshold offers the shared list, 10 minutes included`() {
        assertEquals(SettingsSyncSchema.RESUME_THRESHOLDS, ResumeThresholdOptions.values.toList())
        assertEquals(
            "10 minutes",
            ResumeThresholdOptions.entries
                .last()
                .key
                .english(),
        )
    }

    @Test
    fun `a zero resume threshold reads Always resume, as on Apple and Roku`() {
        assertEquals(
            "Always resume",
            ResumeThresholdOptions.entries
                .first { it.value == 0 }
                .key
                .english(),
        )
    }

    @Test
    fun `languages are device default plus the 18 shared ones in order`() {
        assertEquals(listOf("") + SettingsSyncSchema.LANGUAGES, LanguageOptions.values.toList())
        assertEquals("the 19 names are all different", 19, languages.size)
    }

    @Test
    fun `a stored value the list does not offer shows as itself, not as the first option`() {
        assertEquals("English", dropdownLabel(languages, "en"))
        assertEquals("Device default", dropdownLabel(languages, ""))
        assertEquals("pt-BR", dropdownLabel(languages, "pt-BR"))
    }

    private val languages get() = LanguageOptions.worded(ApplicationProvider.getApplicationContext<Application>().resources)
}
