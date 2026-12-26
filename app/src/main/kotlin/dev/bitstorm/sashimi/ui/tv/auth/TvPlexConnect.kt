package dev.bitstorm.sashimi.ui.tv.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.core.plex.PlexConnectProblem
import dev.bitstorm.sashimi.core.plex.PlexConnectState
import dev.bitstorm.sashimi.core.plex.PlexServerOffer
import dev.bitstorm.sashimi.core.seerr.PlexPin
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.lists.PinSaver
import dev.bitstorm.sashimi.ui.plex.PlexConnectMaker
import dev.bitstorm.sashimi.ui.plex.addPlexServersLabel
import dev.bitstorm.sashimi.ui.plex.allPlexServersAddedText
import dev.bitstorm.sashimi.ui.plex.detail
import dev.bitstorm.sashimi.ui.plex.otherPlexAccountText
import dev.bitstorm.sashimi.ui.plex.plexProblemText
import dev.bitstorm.sashimi.ui.plex.plexProblemTitle
import dev.bitstorm.sashimi.ui.plex.rememberPlexConnect
import dev.bitstorm.sashimi.ui.plex.title
import dev.bitstorm.sashimi.ui.theme.JellyfinPurple
import dev.bitstorm.sashimi.ui.theme.PlexGold
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiCaution
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvRowHighlight
import dev.bitstorm.sashimi.ui.tv.lists.TvPlexCodeContent

private val ButtonWidth = 300.dp

/** Jellyfin or Plex: the first thing of the first run, and of Add Server. */
@Composable
internal fun TvConnectChoice(
    message: String? = null,
    onChoose: (ServerKind) -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    val words = "Connect to your media server"
    Column(
        Modifier.fillMaxSize().background(SashimiBackground).padding(horizontal = TvMargins.Side, vertical = TvMargins.Vertical),
        Arrangement.Center,
        Alignment.CenterHorizontally,
    ) {
        Text("Sashimi", fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold)
        Text(words, Modifier.announced().padding(top = 6.dp), color = SashimiTextSecondary, fontSize = 17.sp)
        if (message != null) Text(message, Modifier.announced().padding(top = 10.dp), color = SashimiCaution, fontSize = 14.sp)
        Spacer(Modifier.height(32.dp))
        TvButton(
            "Sign in with Jellyfin",
            { onChoose(ServerKind.JELLYFIN) },
            Modifier.focusRequester(first).width(ButtonWidth),
            icon = Icons.Filled.Dns,
            style = TvButtonStyle.Submit,
            iconTint = JellyfinPurple,
        )
        Spacer(Modifier.height(16.dp))
        TvButton(
            "Sign in with Plex",
            { onChoose(ServerKind.PLEX) },
            Modifier.width(ButtonWidth),
            icon = Icons.Filled.Dns,
            style = TvButtonStyle.Submit,
            iconTint = PlexGold,
        )
    }
}

/**
 * Signs in with a code from plex.tv/link and picks servers, or signs in to [target] again. Back
 * closes it with nothing saved.
 */
@Composable
internal fun TvPlexConnect(
    target: ServerConfig?,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    message: String? = null,
    make: PlexConnectMaker = ServiceLocator::plexConnect,
) {
    val connect = rememberPlexConnect(strongPin = false, target, make)
    val state by connect.state.collectAsStateWithLifecycle()
    // The code on screen stays good when Android recreates the app.
    var pin by rememberSaveable(stateSaver = PinSaver) { mutableStateOf<PlexPin?>(null) }
    val currentOnCancel by rememberUpdatedState(onCancel)
    val currentOnDone by rememberUpdatedState(onDone)
    LaunchedEffect(connect) {
        connect.start(resume = pin)
        connect.state.collect { now ->
            if (now != PlexConnectState.Idle) pin = (now as? PlexConnectState.SigningIn)?.pin
            if (now == PlexConnectState.Done) currentOnDone()
            if (now == PlexConnectState.Cancelled) currentOnCancel()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { connect.appReturned() }
    BackHandler(onBack = connect::cancel)
    TvPlexConnectContent(
        state,
        message,
        TvPlexConnectActions(
            onCancel = connect::cancel,
            onTryAgain = connect::tryAgain,
            onUseAnotherAccount = connect::useAnotherAccount,
            onToggle = connect::toggle,
            onAdd = connect::add,
            onAddForOther = connect::addForOtherAccount,
        ),
    )
}

internal class TvPlexConnectActions(
    val onCancel: () -> Unit = {},
    val onTryAgain: () -> Unit = {},
    val onUseAnotherAccount: () -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onAddForOther: () -> Unit = {},
)

@Composable
internal fun TvPlexConnectContent(
    state: PlexConnectState,
    message: String?,
    actions: TvPlexConnectActions,
) = Column(
    Modifier.fillMaxSize().background(SashimiBackground).padding(horizontal = TvMargins.Side, vertical = TvMargins.Vertical),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    when (state) {
        is PlexConnectState.Choosing -> Picker(state, actions)
        is PlexConnectState.Failed -> {
            val hasNoServers = state.problem is PlexConnectProblem.NoServers
            Question(plexProblemTitle(state.problem), plexProblemText(state.problem)) { first ->
                TvButton(if (hasNoServers) "Check Again" else "Try Again", actions.onTryAgain, first, style = TvButtonStyle.Large)
                if (hasNoServers) TvButton("Use Another Account", actions.onUseAnotherAccount, style = TvButtonStyle.Large)
                TvButton("Cancel", actions.onCancel, style = TvButtonStyle.Large)
            }
        }
        is PlexConnectState.OtherAccount -> {
            val text = otherPlexAccountText(state.accountName, state.server)
            Question("Another Plex Account", text, state.problem?.let(::plexProblemText)) { first ->
                TvButton("Use Another Account", actions.onUseAnotherAccount, first, style = TvButtonStyle.Large)
                if (state.canAdd) {
                    val label = if (state.isAdding) "Adding…" else "Add It for ${state.accountName} Too"
                    TvButton(label, actions.onAddForOther, style = TvButtonStyle.Large)
                }
                TvButton("Cancel", actions.onCancel, style = TvButtonStyle.Large)
            }
        }
        else -> {
            Text("Sign in with Plex", Modifier.padding(top = 28.dp), fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
            if (message != null) Text(message, Modifier.padding(top = 8.dp), color = SashimiCaution, fontSize = 14.sp)
            TvPlexCodeContent(
                code = (state as? PlexConnectState.SigningIn)?.pin?.code,
                error = null,
                onRetry = {},
                onCancel = actions.onCancel,
                modifier = Modifier.weight(1f),
                pending = if (state is PlexConnectState.SigningIn) "Getting a code…" else "Looking for your Plex servers…",
            )
        }
    }
}

/** What went wrong or is to be decided, with what can be done about it. Focus starts on the first button. */
@Composable
private fun Question(
    title: String,
    text: String,
    problem: String? = null,
    buttons: @Composable (first: Modifier) -> Unit,
) = Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
    val first = remember { FocusRequester() }
    LaunchedEffect(title, text) { first.requestFocus() }
    val spoken = listOfNotNull("$title.", text, problem).joinToString(" ")
    Text(title, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
    Text(
        text,
        Modifier.padding(top = 12.dp).width(560.dp),
        color = SashimiTextSecondary,
        fontSize = 17.sp,
        lineHeight = 23.sp,
        textAlign = TextAlign.Center,
    )
    if (problem != null) Problem(problem, Modifier.padding(top = 12.dp).width(560.dp))
    Row(Modifier.padding(top = 28.dp), Arrangement.spacedBy(14.dp)) {
        // On the button with the focus: TalkBack drops anything else announced as the focus moves there.
        buttons(Modifier.focusRequester(first).semantics { stateDescription = spoken })
    }
}

@Composable
private fun Problem(
    text: String,
    modifier: Modifier,
) = Text(
    text,
    modifier.announced(),
    color = MaterialTheme.colorScheme.error,
    fontSize = 14.sp,
    lineHeight = 19.sp,
    textAlign = TextAlign.Center,
)

/** The servers on the right, what to do with them on the left: Add is one press away, however many there are. */
@Composable
private fun Picker(
    state: PlexConnectState.Choosing,
    actions: TvPlexConnectActions,
) = Row(Modifier.fillMaxSize(), Arrangement.spacedBy(40.dp)) {
    val hasNew = state.servers.any { !it.isAdded }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    val canAdd = state.ticked.isNotEmpty() && !state.isAdding
    Column(Modifier.width(320.dp).fillMaxHeight(), Arrangement.Center) {
        Text("Choose your Plex servers", fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
        Text(
            "Signed in as ${state.accountName}",
            Modifier.padding(top = 8.dp, bottom = 24.dp),
            color = SashimiTextSecondary,
            fontSize = 15.sp,
        )
        val allAdded = allPlexServersAddedText(state.opensAdded)
        if (!hasNew) Text(allAdded, Modifier.padding(bottom = 16.dp), fontSize = 15.sp, lineHeight = 20.sp)
        state.problem?.let { Problem(plexProblemText(it), Modifier.padding(bottom = 16.dp)) }
        val spoken = "Choose your Plex servers. Signed in as ${state.accountName}." + if (hasNew) "" else " $allAdded"
        val start = Modifier.focusRequester(first).semantics { stateDescription = spoken }
        if (hasNew) {
            TvButton(
                if (state.isAdding) "Adding…" else addPlexServersLabel(state.ticked.size),
                // Keeps the focus while it can't be pressed: a disabled button would drop it.
                onClick = { if (canAdd) actions.onAdd() },
                start.fillMaxWidth(),
                style = if (canAdd) TvButtonStyle.Submit else TvButtonStyle.SubmitOff,
            )
            Spacer(Modifier.height(14.dp))
        }
        TvButton(
            "Use Another Account",
            onClick = { if (!state.isAdding) actions.onUseAnotherAccount() },
            Modifier.fillMaxWidth(),
            style = TvButtonStyle.Submit,
        )
        Spacer(Modifier.height(14.dp))
        TvButton("Cancel", actions.onCancel, (if (hasNew) Modifier else start).fillMaxWidth(), style = TvButtonStyle.Submit)
    }
    LazyColumn(
        Modifier.weight(1f).fillMaxHeight().focusGroup(),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        items(state.servers, key = {
            it.id
        }) { offer -> OfferRow(offer, offer.id in state.ticked, state.opensAdded) { actions.onToggle(offer.id) } }
    }
}

@Composable
private fun OfferRow(
    offer: PlexServerOffer,
    isTicked: Boolean,
    opensAdded: Boolean,
    onToggle: () -> Unit,
) {
    val interaction = remember { TvInteractionSource() }
    val isOn = isTicked || offer.isAdded
    Row(
        Modifier
            .padding(3.dp)
            .tvRowHighlight(interaction.isHighlighted())
            .tvClickable(interaction, onClick = onToggle)
            .semantics(mergeDescendants = true) {
                // One that is there already says so itself, and isn't a choice.
                if (!offer.isAdded) {
                    role = Role.Checkbox
                    toggleableState = ToggleableState(isTicked)
                } else if (opensAdded) {
                    role = Role.Button
                }
            }.fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Icon(
            if (isOn) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            contentDescription = null,
            Modifier.size(22.dp),
            tint = if (isTicked) PlexGold else SashimiTextTertiary,
        )
        Column(Modifier.weight(1f)) {
            Text(
                offer.title,
                color =
                    if ((offer.isAdded && !opensAdded) ||
                        !offer.isOnline
                    ) {
                        SashimiTextSecondary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                fontSize = 16.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                offer.detail(opensAdded),
                color = SashimiTextSecondary,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
