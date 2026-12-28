package dev.bitstorm.sashimi.ui.tv.admin

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.admin.SessionInfoDto
import dev.bitstorm.sashimi.core.admin.StreamCards
import dev.bitstorm.sashimi.core.admin.StreamFacts
import dev.bitstorm.sashimi.ui.admin.asString
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvDialog
import dev.bitstorm.sashimi.ui.tv.focus.TvPanelLine
import dev.bitstorm.sashimi.ui.tv.focus.TvSidePanel
import dev.bitstorm.sashimi.ui.tv.focus.TvTextField
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.util.episodeLetters

/** What is open over the dashboard, and about which stream. */
@Stable
internal class TvOverDashboard {
    enum class Step { DETAILS, STOP, MESSAGE }

    var stream by mutableStateOf<SessionInfoDto?>(null)
    var step by mutableStateOf(Step.DETAILS)

    /** What "Stop this stream?" was asked about. */
    var asked by mutableStateOf<SessionInfoDto?>(null)

    fun open(session: SessionInfoDto) {
        step = Step.DETAILS
        stream = session
    }
}

/** What can be done with a stream just now. */
private enum class Reach { COMMANDS, NONE, ENDED }

/** [onClosed] moves the focus back to the streams. */
@Composable
internal fun TvStreamPanels(
    over: TvOverDashboard,
    streams: List<SessionInfoDto>,
    onStop: (SessionInfoDto) -> Unit,
    onMessage: (SessionInfoDto, String) -> Unit,
    onClosed: () -> Unit,
) {
    val opened = over.stream ?: return
    // As it is now, or as it was last when it has ended: a panel that closed by itself would
    // leave an OK that was on its way to press whatever is underneath.
    val current = streams.firstOrNull { it.id == opened.id }
    val stream = current ?: opened
    SideEffect { if (current != null) over.stream = current }
    val reach =
        when {
            current == null -> Reach.ENDED
            stream.supportsRemoteControl -> Reach.COMMANDS
            else -> Reach.NONE
        }
    // Only about what was playing when it was asked: with the next episode the question goes.
    val asks = over.step == TvOverDashboard.Step.STOP && reach == Reach.COMMANDS && over.asked?.isSameStreamAs(stream) == true
    LaunchedEffect(asks) {
        if (!asks && over.step == TvOverDashboard.Step.STOP) over.step = TvOverDashboard.Step.DETAILS
    }

    fun close() {
        over.stream = null
        onClosed()
    }
    if (over.step == TvOverDashboard.Step.MESSAGE) {
        MessagePanel(
            stream,
            reach,
            onDismiss = { over.step = TvOverDashboard.Step.DETAILS },
            onSend = {
                onMessage(stream, it)
                close()
            },
        )
        return
    }
    DetailsPanel(
        stream,
        reach,
        asks,
        onDismiss = ::close,
        onMessage = { over.step = TvOverDashboard.Step.MESSAGE },
        onStop = {
            over.asked = stream
            over.step = TvOverDashboard.Step.STOP
        },
    )
    if (asks) {
        TvDialog(
            stringResource(R.string.admin_stop_stream_title),
            stopsText(StreamCards.title(stream.nowPlayingItem, episodeLetters()).title, stream.deviceName),
            dismissLabel = stringResource(R.string.common_cancel),
            onDismiss = { over.step = TvOverDashboard.Step.DETAILS },
            confirmLabel = stringResource(R.string.admin_stop_stream),
            onConfirm = {
                onStop(stream)
                close()
            },
        )
    }
}

@Composable
private fun stopsText(
    title: String,
    device: String?,
): String =
    if (device != null) {
        stringResource(R.string.admin_stops_on, title, device)
    } else {
        stringResource(R.string.admin_stops_on_their_device, title)
    }

@Composable
private fun messageTarget(session: SessionInfoDto): String {
    val viewer = session.userName
    val device = session.deviceName
    return when {
        viewer != null && device != null -> stringResource(R.string.admin_to_on, viewer, device)
        viewer != null -> stringResource(R.string.admin_to_on_their_device, viewer)
        device != null -> stringResource(R.string.admin_to_viewer_on, device)
        else -> stringResource(R.string.admin_to_viewer_on_their_device)
    }
}

@Composable
private fun DetailsPanel(
    stream: SessionInfoDto,
    reach: Reach,
    /** The question about stopping it is over this, and has the focus. */
    asks: Boolean,
    onDismiss: () -> Unit,
    onMessage: () -> Unit,
    onStop: () -> Unit,
) = TvSidePanel(onDismiss) {
    val first = remember { FocusRequester() }
    val stop = remember { FocusRequester() }
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(reach, asks) {
        if (!asks) (if (asked && reach == Reach.COMMANDS) stop else first).requestFocusWhenPlaced()
        asked = asks
    }
    Row(Modifier.padding(top = TvMargins.Vertical, bottom = 14.dp), Arrangement.spacedBy(13.dp)) {
        StreamPoster(stream, DpSize(75.dp, 112.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val title = StreamCards.title(stream.nowPlayingItem, episodeLetters())
            Text(
                title.title,
                fontSize = 19.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOf(title.sub.asString(), title.ep).filter { it.isNotEmpty() }.joinToString(" · "),
                Modifier.padding(bottom = 4.dp),
                color = SashimiTextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            StreamPills(stream)
        }
    }
    Facts(stream)
    Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(7.dp)) {
        when (reach) {
            Reach.COMMANDS -> {
                TvPanelLine(
                    stringResource(R.string.admin_send_a_message),
                    Icons.AutoMirrored.Filled.Chat,
                    onMessage,
                    Modifier.focusRequester(first),
                )
                TvPanelLine(
                    stringResource(R.string.admin_stop_stream),
                    Icons.Filled.Stop,
                    onStop,
                    Modifier.focusRequester(stop),
                    isDestructive = true,
                )
            }
            Reach.NONE -> {
                val app = stream.client
                NoteText(
                    if (app != null) {
                        stringResource(R.string.admin_no_commands, app)
                    } else {
                        stringResource(R.string.admin_no_commands_this_app)
                    },
                )
                TvPanelLine(stringResource(R.string.common_close), Icons.Filled.Close, onDismiss, Modifier.focusRequester(first))
            }
            Reach.ENDED -> {
                NoteText(stringResource(R.string.admin_stream_ended))
                TvPanelLine(stringResource(R.string.common_close), Icons.Filled.Close, onDismiss, Modifier.focusRequester(first))
            }
        }
    }
}

@Composable
private fun NoteText(text: String) =
    Text(text, Modifier.announced().padding(bottom = 5.dp), color = SashimiTextSecondary, fontSize = 13.sp, lineHeight = 18.sp)

@Composable
private fun ColumnScope.Facts(stream: SessionInfoDto) =
    Column(Modifier.weight(1f, fill = false), Arrangement.spacedBy(4.5.dp)) {
        StreamFacts.of(stream).forEach { (label, value) ->
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    label.asString(),
                    Modifier.width(95.dp),
                    color = SashimiTextTertiary,
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    maxLines = 1,
                )
                Text(value.asString(), fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }

/** As much as the phone sends. */
private const val MESSAGE_MAX = 200

@Composable
private fun MessagePanel(
    stream: SessionInfoDto,
    reach: Reach,
    onDismiss: () -> Unit,
    onSend: (String) -> Unit,
) = TvSidePanel(onDismiss) {
    var message by remember { mutableStateOf("") }
    val field = remember { FocusRequester() }
    val send = remember { FocusRequester() }
    val isReady = message.isNotBlank() && reach == Reach.COMMANDS
    LaunchedEffect(Unit) { field.requestFocus() }
    Text(
        stringResource(R.string.admin_send_a_message),
        Modifier.announced().padding(top = 27.dp),
        fontSize = 19.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.Bold,
    )
    Text(
        messageTarget(stream),
        Modifier.padding(top = 3.dp, bottom = 13.dp),
        color = SashimiTextSecondary,
        fontSize = 13.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    TvTextField(
        label = stringResource(R.string.admin_message),
        value = message,
        onValueChange = { message = it.take(MESSAGE_MAX) },
        modifier = Modifier.focusRequester(field),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { send.requestFocus() }),
    )
    Text(
        when (reach) {
            Reach.COMMANDS -> stringResource(R.string.admin_shown_ten_seconds)
            Reach.NONE ->
                stream.client?.let { stringResource(R.string.admin_no_messages, it) }
                    ?: stringResource(R.string.admin_no_messages_this_app)
            Reach.ENDED -> stringResource(R.string.admin_stream_ended)
        },
        Modifier.padding(top = 9.dp),
        color = SashimiTextTertiary,
        fontSize = 12.sp,
    )
    Row(
        Modifier.focusProperties { onEnter = { send.requestFocus() } }.focusGroup().padding(top = 17.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        TvButton(
            stringResource(R.string.common_send),
            onClick = { if (isReady) onSend(message.trim()) },
            Modifier.focusRequester(send),
            style = if (isReady) TvButtonStyle.Submit else TvButtonStyle.SubmitOff,
        )
        TvButton(stringResource(R.string.common_cancel), onDismiss, style = TvButtonStyle.Submit)
    }
}
