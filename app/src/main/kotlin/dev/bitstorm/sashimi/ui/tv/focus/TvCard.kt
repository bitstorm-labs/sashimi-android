package dev.bitstorm.sashimi.ui.tv.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary

/** Artwork with words under it. The ring goes round the artwork; the whole card grows. */
@Composable
fun TvCard(
    onClick: () -> Unit,
    artSize: DpSize,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(6.dp),
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    art: @Composable BoxScope.() -> Unit,
    caption: @Composable ColumnScope.() -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val highlighted = interaction.isHighlighted()
    Column(
        modifier
            .tvFocusScale(highlighted)
            .tvClickable(interaction, onLongClick, onLongClickLabel, onClick)
            .width(artSize.width),
    ) {
        Box(Modifier.size(artSize).tvFocusRing(highlighted, shape)) {
            Box(Modifier.fillMaxSize().clip(shape).background(SashimiCard), content = art)
        }
        caption()
    }
}

/** A pill button. [prominent] is the white one: Play, Resume. */
@Composable
fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    prominent: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val highlighted = interaction.isHighlighted()
    val shape = RoundedCornerShape(50)
    val contentColor = if (prominent) Color.Black else SashimiTextPrimary
    Row(
        modifier
            .tvFocusScale(highlighted)
            .tvFocusRing(highlighted, shape)
            .clip(shape)
            .background(if (prominent) Color.White else SashimiCard)
            .tvClickable(interaction, onClick = onClick)
            .semantics { role = Role.Button }
            .height(29.dp)
            .padding(start = 10.dp, end = if (prominent) 14.dp else 11.dp),
        horizontalArrangement = Arrangement.spacedBy(4.5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, Modifier.size(if (prominent) 18.dp else 16.dp), tint = contentColor)
        Text(text, color = contentColor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
