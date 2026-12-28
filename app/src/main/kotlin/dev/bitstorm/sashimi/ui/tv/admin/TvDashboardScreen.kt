package dev.bitstorm.sashimi.ui.tv.admin

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.core.admin.ActivityKind
import dev.bitstorm.sashimi.core.admin.ActivityRows
import dev.bitstorm.sashimi.core.admin.AdminLoad
import dev.bitstorm.sashimi.core.admin.HealthLevel
import dev.bitstorm.sashimi.core.admin.HealthLines
import dev.bitstorm.sashimi.core.admin.HealthSnapshot
import dev.bitstorm.sashimi.core.admin.ServerSummary
import dev.bitstorm.sashimi.core.admin.SessionInfoDto
import dev.bitstorm.sashimi.ui.admin.AdminViewModel
import dev.bitstorm.sashimi.ui.admin.AudioFg
import dev.bitstorm.sashimi.ui.admin.DirectFg
import dev.bitstorm.sashimi.ui.admin.ErrorColor
import dev.bitstorm.sashimi.ui.admin.WarningColor
import dev.bitstorm.sashimi.ui.admin.rememberLastReady
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.components.TvToast
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.TvLostFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvRow
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.rememberIsSpoken
import dev.bitstorm.sashimi.ui.tv.focus.tvRowHighlight
import dev.bitstorm.sashimi.ui.tv.requests.Loading
import java.time.Instant

internal const val NOT_ADMIN = "Your account can't manage this server any more."

/** The server's dashboard on a TV: the phone's view model, with a layout for a remote. */
@Composable
fun TvDashboardScreen(
    onClose: () -> Unit,
    vm: AdminViewModel,
) {
    // Only in front: signing in to another server covers the page without stopping it.
    val sessions by vm.sessions.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    val health by vm.health.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    val isForbidden by vm.forbidden.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(isForbidden) {
        if (isForbidden) {
            TvToast.show(context, NOT_ADMIN, isFailure = true, length = Toast.LENGTH_LONG)
            onClose()
        }
    }
    LaunchedEffect(notice) {
        notice?.let {
            TvToast.show(context, it.resolve(context.resources))
            vm.clearNotice()
        }
    }
    val lastSessions = rememberLastReady(sessions)
    TvDashboard(
        TvDashboardState(
            streams = lastSessions?.let(ServerSummary::playing),
            health = rememberLastReady(health),
            isFailing = sessions is AdminLoad.Failed,
            isHealthFailing = health is AdminLoad.Failed,
        ),
        onStop = vm::stop,
        onMessage = vm::sendMessage,
    )
}

internal data class TvDashboardState(
    /** Who is watching; null until the server has said. */
    val streams: List<SessionInfoDto>? = null,
    val health: HealthSnapshot? = null,
    val isFailing: Boolean = false,
    val isHealthFailing: Boolean = false,
)

@Composable
internal fun TvDashboard(
    state: TvDashboardState,
    onStop: (SessionInfoDto) -> Unit,
    onMessage: (SessionInfoDto, String) -> Unit,
) {
    val streams = state.streams
    if (streams == null && !state.isFailing) {
        Box(Modifier.fillMaxSize().background(SashimiBackground)) { Loading() }
        return
    }
    val content = remember { FocusRequester() }
    val over = remember { TvOverDashboard() }
    var hasFocus by remember { mutableStateOf(false) }
    TvFirstFocus(content)
    // The last stream ends, or the first starts, and the card or box that had the focus is gone.
    TvLostFocus(content, { hasFocus }, isPaused = over.stream != null)
    Column(
        Modifier
            .fillMaxSize()
            .background(SashimiBackground)
            .onFocusChanged { hasFocus = it.hasFocus }
            // A panel is open over it: a card that took the focus for a moment would be the one it comes back to.
            .focusProperties { onEnter = { if (over.stream == null) content.requestFocus() else cancelFocusChange() } }
            .focusGroup(),
    ) {
        Header(state)
        NowPlaying(state, over, content)
        if (streams != null) Panels(state, streams)
    }
    TvStreamPanels(over, streams.orEmpty(), onStop, onMessage, onClosed = { content.requestFocus() })
}

private val PageStart = 20.dp
private val PagePadding = PaddingValues(start = PageStart, end = TvMargins.Side)

@Composable
private fun Header(state: TvDashboardState) =
    Row(
        Modifier.padding(PagePadding).padding(top = 25.dp).height(35.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Text("Dashboard", fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
        val info = state.health?.info
        Text(
            listOfNotNull(info?.serverName, info?.version?.let { "Jellyfin $it" }).joinToString(" · "),
            Modifier.weight(1f),
            color = SashimiTextSecondary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val streams = state.streams ?: return@Row
        val summary = ServerSummary.of(streams)
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            CountPill("${summary.streaming}", "streaming", StreamingColor)
            if (summary.streaming > 0) CountPill("${summary.converting}", "converting", WarningColor)
            if (summary.totalBitrate > 0) CountPill(ServerSummary.mbps(summary.totalBitrate), "out", Color.White)
        }
    }

private val StreamingColor = Color(0xFFB28EDE)

@Composable
private fun CountPill(
    count: String,
    what: String,
    color: Color,
) = Text(
    buildAnnotatedString {
        withStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold)) { append(count) }
        append(" $what")
    },
    Modifier.background(SashimiCard, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
    fontSize = 12.5.sp,
    lineHeight = 16.sp,
    fontWeight = FontWeight.Medium,
    maxLines = 1,
)

/** The most cards that fit beside each other. */
private const val CARDS_IN_VIEW = 3

@Composable
private fun NowPlaying(
    state: TvDashboardState,
    over: TvOverDashboard,
    focusRequester: FocusRequester,
) {
    val streams = state.streams
    var lastFocused by rememberSaveable { mutableStateOf("") }
    Row(Modifier.padding(PagePadding).padding(top = 6.dp, bottom = 3.dp).height(27.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Now playing", color = SashimiTextSecondary, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        if (streams != null && streams.size > CARDS_IN_VIEW) {
            val place = streams.indexOfFirst { it.id == lastFocused }.coerceAtLeast(0) + 1
            Text("$place of ${streams.size}", color = SashimiTextSecondary, fontSize = 12.sp)
        }
    }
    if (streams.isNullOrEmpty()) {
        EmptyBox(isOffline = streams == null, focusRequester)
    } else {
        TvRow(
            streams,
            key = { it.id },
            focusRequester = focusRequester,
            contentPadding = PagePadding,
            spacing = 14.dp,
        ) { stream, modifier ->
            TvStreamCard(
                stream,
                isOpen = over.stream?.id == stream.id,
                onClick = { over.open(stream) },
                modifier.onFocusChanged { if (it.isFocused) lastFocused = stream.id },
            )
        }
    }
    val hint = if (streams.isNullOrEmpty()) "" else "Select a stream for details, or to stop it or send a message."
    Text(
        if (state.isFailing && streams != null) "Can't reach the server. Showing the last update." else hint,
        Modifier.padding(PagePadding).padding(top = 7.dp).height(18.dp),
        color = if (state.isFailing) WarningColor else SashimiTextTertiary,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        maxLines = 1,
    )
}

/** Takes the focus though it does nothing: there is nothing else on the page, and the remote must be somewhere. */
@Composable
private fun EmptyBox(
    isOffline: Boolean,
    focusRequester: FocusRequester,
) {
    val interaction = remember { TvInteractionSource() }
    Column(
        Modifier
            .padding(PagePadding)
            .focusRequester(focusRequester)
            .tvRowHighlight(interaction.isHighlighted(), shape = RoundedCornerShape(12.dp))
            .focusable(interactionSource = interaction)
            .semantics(mergeDescendants = true) {}
            .fillMaxWidth()
            .height(StreamCardHeight),
        Arrangement.spacedBy(7.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        if (isOffline) {
            CircularProgressIndicator(Modifier.size(32.dp), color = SashimiAccent, strokeWidth = 3.5.dp)
        } else {
            Icon(Icons.Filled.Tv, contentDescription = null, Modifier.size(36.dp), tint = SashimiTextSecondary)
        }
        Text(
            if (isOffline) "Can't reach the server" else "Nobody's watching",
            Modifier.padding(top = 4.dp),
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            if (isOffline) "Trying again every few seconds." else "Streams show up here as soon as they start.",
            color = SashimiTextSecondary,
            fontSize = 13.sp,
        )
    }
}

/** As many lines as a panel has room for. */
private const val PANEL_LINES = 5

@Composable
private fun Panels(
    state: TvDashboardState,
    streams: List<SessionInfoDto>,
) = Row(Modifier.padding(PagePadding).padding(top = 9.dp), Arrangement.spacedBy(14.dp)) {
    val health = state.health
    val now = remember(health) { Instant.now() }
    val waiting = if (state.isHealthFailing) "Can't reach the server" else "Checking…"
    Panel("Recent activity", Modifier.weight(1f)) {
        val rows = remember(health) { health?.let { ActivityRows.of(it.activity.take(PANEL_LINES), now) } }
        when {
            rows == null -> PanelRow(null, waiting)
            rows.isEmpty() -> PanelRow(null, "No activity yet")
            else -> rows.forEach { PanelRow(it.kind.color, it.text, it.`when`) }
        }
    }
    Panel("Health", Modifier.weight(1f)) {
        if (health == null) {
            PanelRow(null, waiting)
        } else {
            HealthLines.of(health, streams, now, limit = PANEL_LINES).forEach { PanelRow(it.level.color, it.label, it.value) }
        }
    }
}

private val ActivityKind.color: Color
    get() =
        when (this) {
            ActivityKind.PLAYBACK -> SashimiAccent
            ActivityKind.PEOPLE -> AudioFg
            ActivityKind.SERVER -> DirectFg
            ActivityKind.FAILURE -> ErrorColor
        }

private val HealthLevel.color: Color
    get() =
        when (this) {
            HealthLevel.GOOD -> DirectFg
            HealthLevel.WARNING -> WarningColor
            HealthLevel.BAD -> ErrorColor
        }

@Composable
private fun Panel(
    title: String,
    modifier: Modifier,
    rows: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val interaction = remember { TvInteractionSource() }
    val readable =
        if (rememberIsSpoken()) {
            Modifier
                .tvRowHighlight(interaction.isHighlighted(), shape = shape)
                .focusable(interactionSource = interaction)
                .semantics(mergeDescendants = true) {}
        } else {
            Modifier
        }
    Column(
        modifier
            .height(146.dp)
            .background(SashimiCard, shape)
            .then(readable)
            .padding(horizontal = 14.dp, vertical = 11.dp),
    ) {
        Text(
            title,
            Modifier.padding(bottom = 6.dp),
            color = SashimiTextSecondary,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
        rows()
    }
}

private val ShortAge = Regex("""(\d+) ([mhd])\b""")

/** "16 m ago" for a screen reader, to which that is a length: "16 minutes ago". */
internal fun ageSpoken(text: String): String =
    ShortAge.replace(text) { match ->
        val (count, letter) = match.destructured
        val unit = mapOf("m" to "minute", "h" to "hour", "d" to "day").getValue(letter)
        "$count $unit${if (count == "1") "" else "s"}"
    }

@Composable
private fun PanelRow(
    dot: Color?,
    text: String,
    trailing: String = "",
) = Row(Modifier.fillMaxWidth().height(18.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    if (dot != null) Box(Modifier.size(6.5.dp).background(dot, CircleShape))
    Text(text, Modifier.weight(1f), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.width(4.dp))
    val spoken = ageSpoken(trailing)
    val words = if (spoken == trailing) Modifier else Modifier.semantics { contentDescription = spoken }
    Text(trailing, words, color = SashimiTextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
}
