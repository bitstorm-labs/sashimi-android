package dev.bitstorm.sashimi.ui.tv.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.ConnectPlexOutcome
import dev.bitstorm.sashimi.core.seerr.PlexPin
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.lists.PinSaver
import dev.bitstorm.sashimi.ui.lists.connectPlexMessage
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvSidePanel
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** Links Plex with a code: gives it to `onPin`, and answers once it has been used or given up. */
internal typealias ConnectPlex = suspend (
    resume: PlexPin?,
    onPin: (PlexPin) -> Unit,
    stillWaiting: () -> Boolean,
) -> ConnectPlexOutcome

/** The app's own [ConnectPlex]: a short code, never Plex's page, which a TV may have no browser for. */
internal val connectPlexWithCode: ConnectPlex = { resume, onPin, stillWaiting ->
    ServiceLocator.watchlistConnectPlex.run(resume, onPin, onToken = {}, stillWaiting = stillWaiting, strong = false)
}

/**
 * The code to enter at plex.tv/link on a phone or computer. The app goes on by
 * itself once it has been used. [onDone] closes it; the caller moves focus back.
 */
@Composable
internal fun TvPlexCode(
    onDone: () -> Unit,
    /** Outlives this panel: closing it must not cut a link short. */
    scope: CoroutineScope = ServiceLocator.appScope,
    connect: ConnectPlex = connectPlexWithCode,
) {
    var pin by rememberSaveable(stateSaver = PinSaver) { mutableStateOf<PlexPin?>(null) }
    var error by rememberSaveable { mutableStateOf<UiText?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val isOpen = remember { AtomicBoolean(true) }
    val currentOnDone by rememberUpdatedState(onDone)
    DisposableEffect(Unit) { onDispose { isOpen.set(false) } }
    LaunchedEffect(attempt) {
        // Shown before the app was recreated: it stays until Try Again.
        if (error != null) return@LaunchedEffect
        scope.launch(Dispatchers.Main) {
            val outcome = connect(pin, { pin = it }, isOpen::get)
            if (!isOpen.get()) return@launch
            when (outcome) {
                // A conflict has a question of its own, over the whole app.
                ConnectPlexOutcome.Linked, ConnectPlexOutcome.Conflict, ConnectPlexOutcome.Abandoned -> currentOnDone()
                else -> error = connectPlexMessage(outcome)
            }
        }
    }
    TvPlexCodePanel(
        pin?.code,
        error?.asString(),
        onRetry = {
            pin = null
            error = null
            attempt++
        },
        onDone,
    )
}

/** The code, or what went wrong. Also for signing in to Requests. */
@Composable
internal fun TvPlexCodePanel(
    /** Null until there is one. */
    code: String?,
    error: String?,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    waiting: String = stringResource(R.string.lists_code_waiting),
) = TvSidePanel(onCancel) { TvPlexCodeContent(code, error, onRetry, onCancel, waiting = waiting) }

/** [TvPlexCodePanel] without the panel, for a page of its own. */
@Composable
internal fun TvPlexCodeContent(
    code: String?,
    error: String?,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    /** While there is no code. */
    pending: String = stringResource(R.string.lists_code_getting),
    waiting: String = stringResource(R.string.lists_code_waiting),
) {
    val button = remember { FocusRequester() }
    // Try Again comes and goes, and takes focus with it.
    LaunchedEffect(error != null) { button.requestFocus() }
    Column(modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        val status = if (code == null) pending else waiting
        // Letter by letter, not as a word.
        val spelled = code?.toList()?.joinToString(" ")
        // On the button with the focus: TalkBack drops anything else announced as the focus moves there.
        val spoken = error ?: spelled?.let { stringResource(R.string.lists_code_spoken, it, status) } ?: status
        val focused = Modifier.focusRequester(button).semantics { stateDescription = spoken }
        // One height whatever it says, so the buttons stay put.
        Column(
            Modifier.height(220.dp),
            Arrangement.Center,
            Alignment.CenterHorizontally,
        ) {
            if (error != null) {
                Text(
                    error,
                    color = SashimiTextSecondary,
                    fontSize = 17.sp,
                    lineHeight = 23.sp,
                    textAlign = TextAlign.Center,
                )
            } else {
                spelled?.let { Code(it) }
                Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = SashimiAccent, strokeWidth = 2.5.dp)
                    Text(
                        status,
                        color = SashimiTextSecondary,
                        fontSize = 13.sp,
                    )
                }
            }
        }
        Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(14.dp)) {
            if (error != null) {
                TvButton(
                    stringResource(R.string.common_try_again),
                    onRetry,
                    focused,
                    style = TvButtonStyle.Large,
                )
            }
            TvButton(
                stringResource(R.string.common_cancel),
                onCancel,
                if (error == null) focused else Modifier,
                icon = Icons.Filled.Close,
                style = TvButtonStyle.Large,
            )
        }
    }
}

@Composable
private fun Code(spelled: String) {
    Text(
        stringResource(R.string.lists_code_go_to),
        color = SashimiTextSecondary,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
    )
    Text("plex.tv/link", Modifier.padding(top = 5.dp), fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
    Text(
        stringResource(R.string.lists_code_and_enter),
        Modifier.padding(top = 7.dp),
        color = SashimiTextSecondary,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
    )
    Text(
        spelled,
        // Not as a word.
        Modifier.semantics { contentDescription = spelled },
        fontSize = 60.sp,
        lineHeight = 72.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
}
