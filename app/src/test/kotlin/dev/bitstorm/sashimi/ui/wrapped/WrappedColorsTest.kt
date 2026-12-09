package dev.bitstorm.sashimi.ui.wrapped

import androidx.compose.ui.graphics.Color
import dev.bitstorm.sashimi.core.wrapped.WrappedCard
import org.junit.Assert.assertEquals
import org.junit.Test

class WrappedColorsTest {
    private fun set(
        bg: Long,
        text: Long,
        secondary: Long,
    ) = WrappedCardColors(Color(bg), Color(text), Color(secondary))

    private val purple = set(0xFF26215C, 0xFFEEEDFE, 0xFFAFA9EC)
    private val teal = set(0xFF04342C, 0xFFE1F5EE, 0xFF9FE1CB)
    private val coral = set(0xFF4A1B0C, 0xFFFAECE7, 0xFFF5C4B3)
    private val navy = set(0xFF042C53, 0xFFE6F1FB, 0xFFB5D4F4)
    private val charcoal = set(0xFF2C2C2A, 0xFFF1EFE8, 0xFFB4B2A9)
    private val pink = set(0xFF4B1528, 0xFFFBEAF0, 0xFFF4C0D1)
    private val amber = set(0xFF412402, 0xFFFAEEDA, 0xFFFAC775)

    @Test
    fun `each card has its fixed colours`() {
        val expected =
            mapOf(
                WrappedCard.INTRO to purple,
                WrappedCard.SUMMARY to purple,
                WrappedCard.TIME to teal,
                WrappedCard.COUNT to coral,
                WrappedCard.SHOW_OF_YEAR to navy,
                WrappedCard.TOP_SHOWS to charcoal,
                WrappedCard.MOVIES to pink,
                WrappedCard.HABITS to amber,
            )
        assertEquals(WrappedCard.entries.toSet(), expected.keys)
        expected.forEach { (card, colours) ->
            assertEquals(card.name, colours, wrappedCardColors(card, poster = null, posterCard = null))
        }
        assertEquals(purple, WrappedPurple)
    }

    @Test
    fun `the poster card takes the poster colours`() {
        val p = set(0xFF101010, 0xFFF0F0F0, 0xFFC0C0C0)
        assertEquals(p, wrappedCardColors(WrappedCard.MOVIES, p, posterCard = WrappedCard.MOVIES))
        assertEquals(navy, wrappedCardColors(WrappedCard.SHOW_OF_YEAR, p, posterCard = WrappedCard.MOVIES))
    }
}
