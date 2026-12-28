package dev.bitstorm.sashimi.ui.tv.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiOnAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable

/**
 * The letters beside a library sorted by name. Focus enters at the letter the
 * viewer is at; OK jumps to a letter's first title. Left and Back return to the
 * posters ([onLeave]) without moving them.
 */
@Composable
internal fun TvLetters(
    letters: List<Char>,
    current: () -> Char?,
    onLetter: (Char) -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val requesters = remember(letters) { letters.associateWith { FocusRequester() } }
    var hasFocus by remember { mutableStateOf(false) }
    BackHandler(enabled = hasFocus, onBack = onLeave)
    Column(
        modifier
            .width(26.dp)
            .fillMaxHeight()
            .background(SashimiCard.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
            .padding(vertical = 3.dp)
            .onFocusChanged { hasFocus = it.hasFocus }
            .focusProperties {
                onEnter = { (requesters[current()] ?: requesters.getValue(letters.first())).requestFocus() }
                onExit = {
                    when (requestedFocusDirection) {
                        // The ends stop: beyond them is only the pills, which is not where the viewer was heading.
                        FocusDirection.Up, FocusDirection.Down -> cancelFocusChange()
                        FocusDirection.Left -> onLeave()
                    }
                }
            }.focusGroup(),
    ) {
        for (letter in letters) {
            val spoken =
                if (letter == '#') {
                    stringResource(R.string.library_numbers_and_symbols)
                } else {
                    stringResource(R.string.library_letter, letter.toString())
                }
            val interaction = remember { TvInteractionSource() }
            val highlighted = interaction.isHighlighted()
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .focusRequester(requesters.getValue(letter))
                    .tvClickable(interaction) { onLetter(letter) }
                    .semantics {
                        role = Role.Button
                        contentDescription = spoken
                    }.then(
                        if (highlighted) {
                            Modifier.scale(1.2f).background(SashimiAccent, RoundedCornerShape(3.dp))
                        } else {
                            Modifier
                        },
                    ),
                Alignment.Center,
            ) {
                Text(
                    letter.toString(),
                    Modifier.notSpoken(),
                    color = if (highlighted) SashimiOnAccent else SashimiTextSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 13.sp,
                    fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}
