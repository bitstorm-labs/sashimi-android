package dev.bitstorm.sashimi.ui.tv.lists

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvSidePanel
import dev.bitstorm.sashimi.ui.tv.focus.TvTextField
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.tv.settings.SettingRow
import dev.bitstorm.sashimi.ui.tv.settings.TvSettingRow

/**
 * A list's name, and for a new one whether others can see it. Asks for both when
 * [asksWhoSees], in the same words as the phone. [onDone] closes it; the caller
 * moves focus back.
 */
@Composable
internal fun TvListNamePanel(
    title: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onDone: (name: String, isPublic: Boolean) -> Unit,
    current: String = "",
    asksWhoSees: Boolean = true,
    isBusy: Boolean = false,
    label: String = stringResource(R.string.lists_name),
    longest: Int = Int.MAX_VALUE,
) = TvSidePanel(onDismiss) {
    var name by rememberSaveable { mutableStateOf(current) }
    var isPublic by rememberSaveable { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    val confirm = remember { FocusRequester() }
    val isReady = name.isNotBlank() && name.trim() != current && !isBusy
    LaunchedEffect(Unit) { field.requestFocus() }
    Text(
        title,
        Modifier.announced().padding(top = 27.dp, bottom = 14.dp),
        fontSize = 19.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.Bold,
    )
    TvTextField(
        label = label,
        value = name,
        onValueChange = { name = it.take(longest) },
        modifier = Modifier.focusRequester(field),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Go),
        // Not saved yet: who sees it may still have to be chosen.
        keyboardActions = KeyboardActions(onGo = { confirm.requestFocus() }),
    )
    if (asksWhoSees) {
        val note = stringResource(if (isPublic) R.string.lists_public_note else R.string.lists_private_note)
        Spacer(Modifier.height(14.dp))
        SettingRow(TvSettingRow.Switch("public", stringResource(R.string.lists_public), isPublic, note) { isPublic = it })
    }
    // Down from the wide rows above goes to the nearest button otherwise, which is Cancel.
    val buttons = Modifier.focusProperties { onEnter = { confirm.requestFocus() } }.focusGroup()
    Row(buttons.padding(top = 20.dp), Arrangement.spacedBy(14.dp)) {
        TvButton(
            if (isBusy) stringResource(R.string.common_saving) else confirmLabel,
            onClick = { if (isReady) onDone(name.trim(), isPublic) },
            Modifier.focusRequester(confirm),
            style = if (isReady) TvButtonStyle.Submit else TvButtonStyle.SubmitOff,
        )
        TvButton(stringResource(R.string.common_cancel), onDismiss, style = TvButtonStyle.Submit)
    }
}
