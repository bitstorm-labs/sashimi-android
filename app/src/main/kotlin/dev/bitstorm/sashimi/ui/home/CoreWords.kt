package dev.bitstorm.sashimi.ui.home

import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.util.AppVersion
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText

/** "0.38.0 (beta 1)", as Settings shows it. */
internal val AppVersion.label: UiText
    get() = beta?.let { uiText(R.string.home_version_beta, number, it) } ?: UiText.Raw(number)
