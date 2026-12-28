package dev.bitstorm.sashimi.ui.tv.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.core.channels.ChannelCard
import dev.bitstorm.sashimi.ui.channels.CARD_CLOCK_MS
import dev.bitstorm.sashimi.ui.channels.ChannelArt
import dev.bitstorm.sashimi.ui.channels.OFF_AIR_OPACITY
import dev.bitstorm.sashimi.ui.channels.facts
import dev.bitstorm.sashimi.ui.channels.rememberNow
import dev.bitstorm.sashimi.ui.channels.schedule
import dev.bitstorm.sashimi.ui.channels.spoken
import dev.bitstorm.sashimi.ui.theme.SashimiLink
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.components.WideSize
import dev.bitstorm.sashimi.ui.tv.focus.TvCard
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken

/** A channel on Home, by what it has on. One off the air keeps its place, and can have the focus. */
@Composable
internal fun TvChannelCard(
    card: ChannelCard,
    use24Hour: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val now = rememberNow(CARD_CLOCK_MS)
    val resources = LocalContext.current.resources
    val spoken = card.spoken(now, use24Hour, resources)
    TvCard(
        onClick = onClick,
        artSize = WideSize,
        modifier =
            modifier
                .semantics(mergeDescendants = true) { contentDescription = spoken }
                .alpha(if (card.isOffAir) OFF_AIR_OPACITY else 1f),
        shape = RoundedCornerShape(8.dp),
        art = {
            // Its words are in [spoken] already.
            Box(Modifier.clearAndSetSemantics { hideFromAccessibility() }) { ChannelArt(card, WideSize.width, now, textSize = 9.5.sp) }
        },
        caption = {
            Line(card.current?.title ?: card.channel.name, Color.White, 14.sp, 7, FontWeight.SemiBold)
            // Kept while empty, so that the last line is at one height along the row.
            Line(card.facts(resources).ifEmpty { " " }, SashimiTextSecondary, 12.sp, 2)
            Line(card.schedule(now, use24Hour, resources), if (card.isOffAir) SashimiTextSecondary else SashimiLink, 12.sp, 2)
        },
    )
}

@Composable
private fun Line(
    text: String,
    color: Color,
    size: TextUnit,
    top: Int,
    weight: FontWeight = FontWeight.Normal,
) = Text(
    text,
    Modifier.notSpoken().fillMaxWidth().padding(top = top.dp),
    color = color,
    fontSize = size,
    lineHeight = size * 1.25f,
    fontWeight = weight,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
)
