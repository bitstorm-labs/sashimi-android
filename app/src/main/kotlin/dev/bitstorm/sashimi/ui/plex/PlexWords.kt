package dev.bitstorm.sashimi.ui.plex

import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.plex.PlexError
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText

/** Why Plex won't play a title: its own words, which are written for the viewer. */
internal val PlexError.PlaybackRefused.words: UiText
    get() = text?.let(UiText::Raw) ?: uiText(R.string.plex_refused_to_play, code ?: 0)
