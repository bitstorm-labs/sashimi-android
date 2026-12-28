package dev.bitstorm.sashimi.ui.tv.search

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiOnAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable

private const val PER_ROW = 6
private const val CHARACTERS = "abcdefghijklmnopqrstuvwxyz0123456789'-:.&,"
private const val SPACE = "space"
private const val DELETE = "delete"
private val Gap = 5.dp
private val KeyHeight = 31.dp

/**
 * Letters in a grid, as on Apple TV: the TV's own keyboard would cover the
 * results. Focus comes back to the key it left. Holding Delete clears it all.
 */
@Composable
internal fun TvKeyboard(
    onEdit: ((String) -> String) -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    var lastKey by rememberSaveable { mutableStateOf(CHARACTERS.first().toString()) }
    val target = remember { FocusRequester() }

    @Composable
    fun keyModifier(key: String) =
        Modifier
            .then(if (key == lastKey) Modifier.focusRequester(target) else Modifier)
            .onFocusChanged { if (it.isFocused) lastKey = key }

    Column(
        modifier
            .focusRequester(focusRequester)
            .focusProperties { onEnter = { target.requestFocus() } }
            .focusGroup(),
        Arrangement.spacedBy(Gap),
    ) {
        for (row in CHARACTERS.chunked(PER_ROW)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Gap)) {
                for (character in row) {
                    Key(
                        description = character.uppercase(),
                        onClick = { onEdit { withCharacter(it, character) } },
                        modifier = Modifier.weight(1f).then(keyModifier(character.toString())),
                    ) { tint ->
                        Text(
                            character.uppercase(),
                            Modifier.notSpoken(),
                            color = tint,
                            fontSize = 18.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Gap)) {
            Key(
                description = stringResource(R.string.search_space),
                onClick = { onEdit { withCharacter(it, ' ') } },
                modifier = Modifier.weight(1f).then(keyModifier(SPACE)),
            ) { tint -> Icon(Icons.Filled.SpaceBar, contentDescription = null, Modifier.size(20.dp), tint) }
            Key(
                description = stringResource(R.string.common_delete),
                onClick = { onEdit(::withoutLast) },
                onLongClick = { onEdit { "" } },
                modifier = Modifier.weight(1f).then(keyModifier(DELETE)),
            ) { tint -> Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = null, Modifier.size(20.dp), tint) }
        }
    }
}

@Composable
private fun Key(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier,
    onLongClick: (() -> Unit)? = null,
    content: @Composable (tint: Color) -> Unit,
) {
    val clear = stringResource(R.string.search_clear)
    val interaction = remember { TvInteractionSource() }
    val highlighted = interaction.isHighlighted()
    val shape = RoundedCornerShape(5.dp)
    val look =
        if (highlighted) {
            Modifier
                .zIndex(1f)
                .scale(1.1f)
                .dropShadow(shape, Shadow(radius = 12.dp, color = SashimiAccent, alpha = 0.5f))
                .background(SashimiAccent, shape)
        } else {
            Modifier.background(SashimiCard, shape)
        }
    Box(
        modifier
            .then(look)
            .tvClickable(interaction, onLongClick, clear.takeIf { onLongClick != null }, onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = description
            }.height(KeyHeight),
        Alignment.Center,
    ) { content(if (highlighted) SashimiOnAccent else SashimiTextSecondary) }
}
