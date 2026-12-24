package dev.bitstorm.sashimi.ui.tv.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.ui.theme.SashimiCard

/** Artwork with words under it. The ring goes round the artwork; the whole card grows. */
@Composable
fun TvCard(
    onClick: () -> Unit,
    artSize: DpSize,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(6.dp),
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    /** Its menu is open: stays highlighted though the menu has focus. */
    isHeld: Boolean = false,
    /** The next episode: a white ring, until focus puts its own there. */
    isMarked: Boolean = false,
    /** Wider than the artwork where the words need more room. */
    width: Dp = artSize.width,
    art: @Composable BoxScope.() -> Unit,
    /** Over the artwork but not clipped to [shape]: a round picture would cut its badges off. */
    overlay: @Composable BoxScope.() -> Unit = {},
    caption: @Composable ColumnScope.() -> Unit = {},
) {
    val interaction = remember { TvInteractionSource() }
    val highlighted = interaction.isHighlighted() || isHeld
    Box(
        modifier
            .tvFocusScale(highlighted)
            .tvClickable(interaction, onLongClick, onLongClickLabel, onClick)
            .width(width),
        contentAlignment = Alignment.TopCenter,
    ) {
        val ring =
            when {
                highlighted -> Modifier.tvFocusRing(true, shape)
                isMarked -> Modifier.tvRing(shape, Color.White, glowRadius = 5.dp)
                else -> Modifier
            }
        // Under the words too, so its glow doesn't colour them.
        Box(Modifier.size(artSize).then(ring))
        Column(verticalArrangement = LastOnTop, horizontalAlignment = Alignment.CenterHorizontally) {
            // First, though it is below: TalkBack reads in this order, and a card is its name before its badges.
            Column(horizontalAlignment = Alignment.CenterHorizontally, content = caption)
            Box(Modifier.size(artSize)) {
                Box(Modifier.fillMaxSize().clip(shape).background(SashimiCard), content = art)
                overlay()
            }
        }
    }
}

/** Of two things, the second above the first. */
private object LastOnTop : Arrangement.Vertical {
    override fun Density.arrange(
        totalSize: Int,
        sizes: IntArray,
        outPositions: IntArray,
    ) {
        outPositions[0] = sizes[1]
        outPositions[1] = 0
    }
}

/** How a [TvButton] looks before focus. */
enum class TvButtonStyle(
    val container: Color,
    val content: Color,
    val height: Dp,
    val startPadding: Dp,
    val endPadding: Dp,
    val fontSize: TextUnit,
    val iconSize: Dp,
) {
    /** The row of actions on a title. */
    Normal(SashimiCard, Color.White, 29.dp, 9.dp, 11.dp, 14.sp, 16.dp),

    /** The white one in that row: Play, Resume. */
    Prominent(Color.White, Color.Black, 29.dp, 10.dp, 14.dp, 14.sp, 18.dp),

    /** Beside another on a panel of [SashimiCard]'s colour. */
    OnCard(Color(0xFF3A3A42), Color.White, 29.dp, 11.dp, 11.dp, 14.sp, 16.dp),

    /** On a page with little else, such as sign-in. */
    Large(SashimiCard, Color.White, 36.dp, 18.dp, 18.dp, 15.sp, 18.dp),

    /** Sends a form, as wide as its fields. */
    Submit(Color(0xFF3A3A42), Color.White, 38.dp, 18.dp, 18.dp, 16.sp, 18.dp),

    /** [Submit] while the form can't be sent. */
    SubmitOff(Color(0xFF3A3A42), Color(0xFFA9A9B0), 38.dp, 18.dp, 18.dp, 16.sp, 18.dp),
}

/** A pill button. */
@Composable
fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    style: TvButtonStyle = TvButtonStyle.Normal,
    iconTint: Color = style.content,
    /** What TalkBack says in place of [text], where that alone doesn't say what for. */
    description: String? = null,
) {
    val interaction = remember { TvInteractionSource() }
    val highlighted = interaction.isHighlighted()
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .tvFocusScale(highlighted)
            .tvFocusRing(highlighted, shape)
            .clip(shape)
            .background(style.container)
            .tvClickable(interaction, onClick = onClick)
            .semantics {
                role = Role.Button
                if (description != null) contentDescription = description
            }.height(style.height)
            .padding(start = style.startPadding, end = style.endPadding),
        horizontalArrangement = Arrangement.spacedBy(4.5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, Modifier.size(style.iconSize), tint = iconTint)
        val words = if (description == null) Modifier else Modifier.notSpoken()
        Text(text, words, color = style.content, fontSize = style.fontSize, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
