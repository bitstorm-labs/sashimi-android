package dev.bitstorm.sashimi.core.themesong

import dev.bitstorm.sashimi.core.herotrailer.HeroTrailerPolicy

/** The "Play theme songs" setting as it applies right now. */
object ThemeSongPolicy {
    /**
     * Until the user picks a value it is off at compact width (a phone, or a
     * folded foldable) and on wherever the window is wide (tablet, TV): the
     * same window rule as the hero trailers, and the same split as Sashimi
     * Apple's iPhone versus iPad and Apple TV.
     */
    fun settingOn(
        stored: Boolean?,
        isCompactWidth: Boolean,
    ): Boolean = HeroTrailerPolicy.settingOn(stored, isCompactWidth)
}
