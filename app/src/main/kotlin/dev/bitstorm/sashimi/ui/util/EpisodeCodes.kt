package dev.bitstorm.sashimi.ui.util

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.ProgrammeLine
import dev.bitstorm.sashimi.core.model.EpisodeLetters

/** The one place the letters of an episode code come from, for every code a viewer reads. */
fun Resources.episodeLetters(): EpisodeLetters =
    EpisodeLetters(season = getString(R.string.common_season_letter), episode = getString(R.string.common_episode_letter))

@Composable
@ReadOnlyComposable
fun episodeLetters(): EpisodeLetters {
    // Read so that a change of language composes this again.
    LocalConfiguration.current
    return LocalContext.current.resources.episodeLetters()
}

/** A programme's second line, for state that outlives the screen; null when there is none. */
fun ProgrammeLine.uiText(): UiText? {
    val code = if (season != null && episode != null) UiText.Episode(season!!, episode!!, " ") else null
    return uiFacts(code, rest?.let(UiText::Raw))
}

/** Independent facts side by side, "S2:E4 · Dead Air"; null when there are none. */
fun uiFacts(vararg facts: UiText?): UiText? = facts.filterNotNull().takeIf { it.isNotEmpty() }?.let(UiText::Facts)
