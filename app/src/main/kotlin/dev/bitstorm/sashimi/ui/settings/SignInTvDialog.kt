package dev.bitstorm.sashimi.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectApproval
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectApprovalClient
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectApprovalState
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectPhase
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.words
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Settings › Sign In a TV (port of sashimi-apple #801): approve the Quick
 * Connect code a TV shows with this phone's session. The logic lives in
 * [QuickConnectApproval]; this only gives it a scope. Scoped to the Settings
 * back-stack entry, which outlives the nav host being rebuilt on rotation, so
 * the open sheet and the typed code survive it.
 */
class SignInTvViewModel(
    client: QuickConnectApprovalClient = ServiceLocator.jellyfin,
) : ViewModel() {
    private val approval = QuickConnectApproval(client)
    val state: StateFlow<QuickConnectApprovalState> = approval.state
    private var refreshJob: Job? = null

    /** Each time Settings shows, and on a server switch (a stale check is cancelled). */
    fun refresh(server: String?) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch { approval.refreshAvailability(server) }
    }

    fun setCode(code: String) = approval.setCode(code)

    fun open() = approval.open()

    fun close() = approval.close()

    fun approve() {
        viewModelScope.launch { approval.approve() }
    }
}

/** Approval answer colour; the theme has no success colour of its own. */
private val ApprovedGreen = Color(0xFF34C759)

@Composable
fun SignInTvDialog(
    state: QuickConnectApprovalState,
    userName: String?,
    serverName: String?,
    onCodeChange: (String) -> Unit,
    onApprove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val approving = state.phase == QuickConnectPhase.Approving
    val approved = state.phase == QuickConnectPhase.Approved
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_sign_in_tv)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.settings_tv_code_intro))
                CodeEntry(
                    code = state.code,
                    enabled = !approving && !approved,
                    onCodeChange = onCodeChange,
                    onDone = { if (state.canApprove) onApprove() },
                )
                Text(
                    signsInText(userName, serverName),
                    style = MaterialTheme.typography.bodySmall,
                    color = SashimiTextSecondary,
                )
                when (val phase = state.phase) {
                    QuickConnectPhase.Approved ->
                        ResultLine(
                            Icons.Filled.CheckCircle,
                            stringResource(R.string.settings_tv_signed_in),
                            ApprovedGreen,
                        )
                    is QuickConnectPhase.Failed ->
                        ResultLine(Icons.Filled.Error, phase.failure.words.asString(), MaterialTheme.colorScheme.error)
                    QuickConnectPhase.Entering, QuickConnectPhase.Approving -> Unit
                }
            }
        },
        confirmButton = {
            if (approved) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_done)) }
            } else {
                TextButton(onClick = onApprove, enabled = state.canApprove) {
                    if (approving) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.settings_approve))
                    }
                }
            }
        },
        dismissButton = if (approved) null else ({ TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }),
    )
}

@Composable
private fun signsInText(
    userName: String?,
    serverName: String?,
): String =
    when {
        userName != null && serverName != null -> stringResource(R.string.settings_tv_signs_in, userName, serverName)
        serverName != null -> stringResource(R.string.settings_tv_signs_in_you, serverName)
        userName != null -> stringResource(R.string.settings_tv_signs_in_this_server, userName)
        else -> stringResource(R.string.settings_tv_signs_in_you_this_server)
    }

@Composable
private fun ResultLine(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: Color,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint)
        Text(text, color = tint, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Six digit boxes drawn over one text field that takes the typing, so the
 * number pad, paste and a hardware keyboard all work. The field's own text is
 * never drawn; the boxes are.
 */
@Composable
private fun CodeEntry(
    code: String,
    enabled: Boolean,
    onCodeChange: (String) -> Unit,
    onDone: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    val fieldName = stringResource(R.string.settings_tv_code)

    BasicTextField(
        // The caret is pinned to the end: the boxes can't show one mid-code,
        // and a field rebuilt on rotation would otherwise start it at 0, so
        // typing "456" after "123" sent 456123.
        value = TextFieldValue(code, TextRange(code.length)),
        onValueChange = { onCodeChange(it.text) },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier =
            Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = fieldName },
        decorationBox = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                repeat(QuickConnectApproval.CODE_LENGTH) { index ->
                    DigitBox(
                        digit = code.getOrNull(index)?.toString().orEmpty(),
                        isNext = focused && enabled && index == code.length,
                        modifier = Modifier.weight(1f).widthIn(max = 48.dp),
                    )
                }
            }
        },
    )
}

@Composable
private fun DigitBox(
    digit: String,
    isNext: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.aspectRatio(0.8f),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border =
            if (isNext) {
                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            } else {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                digit,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                fontSize = 26.sp,
            )
        }
    }
}
