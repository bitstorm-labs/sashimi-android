package dev.bitstorm.sashimi.i18n

import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.ui.components.episodeInfo
import dev.bitstorm.sashimi.ui.tv.detail.tvEpisodeCaption
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.episodeLetters
import dev.bitstorm.sashimi.ui.util.uiText
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** A button and the list beside it name an episode the same way, in every language. */
@RunWith(RobolectricTestRunner::class)
class EpisodeCodeTest {
    private val episode =
        BaseItemDto(id = "e", name = "Harbour Lights", type = ItemType.EPISODE, parentIndexNumber = 2, indexNumber = 4)

    @Test
    fun `buttons and lists write the same code`() {
        val codes =
            mapOf("en" to "S2:E4", "de" to "S2:F4", "es" to "T2:E4", "fr" to "S2:É4", "ja" to "S2:E4", "pt-rBR" to "T2:E4")
        for ((language, code) in codes) {
            RuntimeEnvironment.setQualifiers(language)
            val resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources
            assertEquals(language, code, resources.listCode())
            assertEquals(language, code, resources.tvCode())
            val button = uiText(R.string.detail_play_episode, UiText.Episode(2, 4, ":")).resolve(resources)
            assertEquals(language, resources.getString(R.string.detail_play_episode, code), button)
        }
    }

    private fun Resources.listCode() = episodeInfo(episode, isYouTube = false, episodeLetters())?.substringBefore(" - ")

    private fun Resources.tvCode() = tvEpisodeCaption(episode, isYouTube = false, this)
}
