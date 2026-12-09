package dev.bitstorm.sashimi.ui.wrapped

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import dev.bitstorm.sashimi.core.wrapped.WrappedCard

/** One Wrapped card's background, main text and secondary text. */
@Immutable
data class WrappedCardColors(
    val background: Color,
    val text: Color,
    val secondary: Color,
)

// The palette shipped on Sappho (background / text / secondary).
val WrappedPurple = WrappedCardColors(Color(0xFF26215C), Color(0xFFEEEDFE), Color(0xFFAFA9EC))
private val WrappedTeal = WrappedCardColors(Color(0xFF04342C), Color(0xFFE1F5EE), Color(0xFF9FE1CB))
private val WrappedCoral = WrappedCardColors(Color(0xFF4A1B0C), Color(0xFFFAECE7), Color(0xFFF5C4B3))
private val WrappedNavy = WrappedCardColors(Color(0xFF042C53), Color(0xFFE6F1FB), Color(0xFFB5D4F4))
private val WrappedCharcoal = WrappedCardColors(Color(0xFF2C2C2A), Color(0xFFF1EFE8), Color(0xFFB4B2A9))
private val WrappedPink = WrappedCardColors(Color(0xFF4B1528), Color(0xFFFBEAF0), Color(0xFFF4C0D1))
private val WrappedAmber = WrappedCardColors(Color(0xFF412402), Color(0xFFFAEEDA), Color(0xFFFAC775))

/**
 * The colours [card] draws in: the poster's when [card] is the one the poster colours
 * ([posterCard]) and those colours are known, its fixed palette entry otherwise.
 */
fun wrappedCardColors(
    card: WrappedCard,
    poster: WrappedCardColors?,
    posterCard: WrappedCard?,
): WrappedCardColors {
    if (poster != null && card == posterCard) return poster
    return when (card) {
        WrappedCard.INTRO, WrappedCard.SUMMARY -> WrappedPurple
        WrappedCard.TIME -> WrappedTeal
        WrappedCard.COUNT -> WrappedCoral
        WrappedCard.SHOW_OF_YEAR -> WrappedNavy
        WrappedCard.TOP_SHOWS -> WrappedCharcoal
        WrappedCard.MOVIES -> WrappedPink
        WrappedCard.HABITS -> WrappedAmber
    }
}
