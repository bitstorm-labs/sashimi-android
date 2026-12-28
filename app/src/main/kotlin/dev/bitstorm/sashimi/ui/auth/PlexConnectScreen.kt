package dev.bitstorm.sashimi.ui.auth

import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabsClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.plex.PlexConnectProblem
import dev.bitstorm.sashimi.core.plex.PlexConnectState
import dev.bitstorm.sashimi.core.plex.PlexServerOffer
import dev.bitstorm.sashimi.core.seerr.PlexPin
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
import dev.bitstorm.sashimi.ui.requests.canOpenPlexAsAnother
import dev.bitstorm.sashimi.ui.requests.openPlexSignIn
import dev.bitstorm.sashimi.ui.requests.returnToApp
import dev.bitstorm.sashimi.ui.theme.OnPlexGold
import dev.bitstorm.sashimi.ui.theme.PlexGold
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.asString

/** How Plex's page is opened and left; a test has no browser. */
internal class PlexPage(
    val open: (pin: PlexPin, asAnother: Boolean) -> Unit,
    /** Brings the app back over it. */
    val close: () -> Unit,
    /** Whether coming back to the app means that the page was closed: a browser of its own can stay open behind it. */
    val isPartOfApp: Boolean,
    /** Whether it can open without the browser's own sign-in to Plex. */
    val canOpenAsAnother: Boolean = true,
)

/** Set by a test; otherwise the browser's. */
internal val LocalPlexPage = staticCompositionLocalOf<PlexPage?> { null }

@Composable
private fun plexPage(): PlexPage {
    LocalPlexPage.current?.let { return it }
    val context = LocalContext.current
    return PlexPage(
        open = { pin, asAnother -> openPlexSignIn(context, ServiceLocator.plexSignIn.webSignInUrl(pin), asAnother) },
        close = { returnToApp(context.applicationContext) },
        isPartOfApp = CustomTabsClient.getPackageName(context, null) != null,
        canOpenAsAnother = canOpenPlexAsAnother(context),
    )
}

/**
 * Signs in with Plex on Plex's own page and picks servers, or signs in to [target] again.
 * [onCancel]: closed without anything saved.
 */
@Composable
internal fun PlexConnectScreen(
    target: ServerConfig?,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    banner: String? = null,
    make: PlexConnectMaker = ServiceLocator::plexConnect,
) {
    val page = plexPage()
    val connect = rememberPlexConnect(strongPin = true, target, make)
    val state by connect.state.collectAsStateWithLifecycle()
    // Outlives the app being closed behind Plex's page, and says which PIN that page is open for.
    var opened by rememberSaveable(stateSaver = PinSaver) { mutableStateOf<PlexPin?>(null) }
    var isForAnother by rememberSaveable { mutableStateOf(false) }
    var hasLeft by rememberSaveable { mutableStateOf(false) }
    val currentPage by rememberUpdatedState(page)
    val currentOnCancel by rememberUpdatedState(onCancel)
    val currentOnDone by rememberUpdatedState(onDone)
    LaunchedEffect(connect) {
        connect.start(resume = opened, resumesForAnother = isForAnother)
        // Not from what is drawn: nothing is while Plex's page covers the app.
        connect.state.collect { now ->
            when (now) {
                is PlexConnectState.SigningIn -> {
                    val pin = now.pin
                    if (pin != null && pin != opened) {
                        isForAnother = now.isForAnother
                        hasLeft = false
                        // Otherwise they are told first how to change accounts there.
                        opened = pin.takeIf { !isForAnother || currentPage.canOpenAsAnother }
                        opened?.let { currentPage.open(it, isForAnother) }
                    }
                }
                PlexConnectState.Idle -> Unit
                else -> {
                    if (opened != null && now != PlexConnectState.Cancelled) currentPage.close()
                    opened = null
                }
            }
            if (now == PlexConnectState.Done) currentOnDone()
            if (now == PlexConnectState.Cancelled) currentOnCancel()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (opened != null) hasLeft = true }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        if (hasLeft && page.isPartOfApp) connect.pageClosed()
        connect.appReturned()
        hasLeft = false
    }
    BackHandler(onBack = connect::cancel)
    PlexConnectContent(
        state,
        banner,
        signsOutFirst = isForAnother && !page.canOpenAsAnother,
        actions =
            PlexConnectActions(
                onCancel = connect::cancel,
                onOpenPage = {
                    (state as? PlexConnectState.SigningIn)?.pin?.let {
                        opened = it
                        page.open(it, isForAnother)
                    }
                },
                onTryAgain = connect::tryAgain,
                onUseAnotherAccount = connect::useAnotherAccount,
                onToggle = connect::toggle,
                onAdd = connect::add,
                onAddForOther = connect::addForOtherAccount,
            ),
    )
}

internal class PlexConnectActions(
    val onCancel: () -> Unit = {},
    val onOpenPage: () -> Unit = {},
    val onTryAgain: () -> Unit = {},
    val onUseAnotherAccount: () -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onAddForOther: () -> Unit = {},
)

private val ReadableWidth = 520.dp

@Composable
internal fun PlexConnectContent(
    state: PlexConnectState,
    banner: String?,
    actions: PlexConnectActions,
    /** Plex's page would go on as whom the browser knows: they have to sign out there. */
    signsOutFirst: Boolean = false,
) = when (state) {
    is PlexConnectState.Choosing -> Picker(state, actions)
    is PlexConnectState.Failed ->
        Message(plexProblemTitle(state.problem).asString(), plexProblemText(state.problem).asString()) {
            val hasNoServers = state.problem is PlexConnectProblem.NoServers
            PlexButton(stringResource(if (hasNoServers) R.string.auth_use_another_account else R.string.common_try_again)) {
                if (hasNoServers) actions.onUseAnotherAccount() else actions.onTryAgain()
            }
            // A server may have been shared meanwhile.
            if (hasNoServers) TextButton(actions.onTryAgain) { Text(stringResource(R.string.auth_check_again)) }
            TextButton(actions.onCancel) { Text(stringResource(R.string.common_cancel)) }
        }
    is PlexConnectState.OtherAccount ->
        Message(
            stringResource(R.string.auth_another_plex_account),
            otherPlexAccountText(state.accountName, state.server).asString(),
            state.problem,
        ) {
            PlexButton(
                stringResource(R.string.auth_use_another_account),
                isEnabled = !state.isAdding,
                onClick = actions.onUseAnotherAccount,
            )
            if (state.canAdd) {
                TextButton(actions.onAddForOther, enabled = !state.isAdding) {
                    Text(stringResource(R.string.auth_add_for_account, state.accountName), textAlign = TextAlign.Center)
                }
            }
            TextButton(actions.onCancel) { Text(stringResource(R.string.common_cancel)) }
        }
    is PlexConnectState.SigningIn if signsOutFirst && state.pin != null ->
        Message(stringResource(R.string.auth_use_another_plex_account), stringResource(R.string.plex_use_another_in_browser)) {
            PlexButton(stringResource(R.string.auth_open_plex_page), onClick = actions.onOpenPage)
            TextButton(actions.onCancel) { Text(stringResource(R.string.common_cancel)) }
        }
    is PlexConnectState.SigningIn -> Waiting(stringResource(R.string.auth_waiting_for_plex), banner, actions, canReopen = state.pin != null)
    else -> Waiting(stringResource(R.string.auth_looking_for_plex_servers), banner, actions, canReopen = false)
}

@Composable
private fun Waiting(
    text: String,
    banner: String?,
    actions: PlexConnectActions,
    canReopen: Boolean,
) = Message(stringResource(R.string.auth_sign_in_with_plex), banner) {
    CircularProgressIndicator(Modifier.padding(vertical = 8.dp), color = PlexGold)
    Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = SashimiTextSecondary, textAlign = TextAlign.Center)
    if (canReopen) {
        TextButton(actions.onOpenPage) { Text(stringResource(R.string.auth_open_plex_page_again), textAlign = TextAlign.Center) }
    }
    TextButton(actions.onCancel) { Text(stringResource(R.string.common_cancel)) }
}

@Composable
private fun Message(
    title: String,
    text: String?,
    problem: PlexConnectProblem? = null,
    buttons: @Composable ColumnScope.() -> Unit,
) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
    Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    Alignment.CenterHorizontally,
) {
    Text(
        title,
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineSmall,
        textAlign = TextAlign.Center,
    )
    if (text != null) {
        Text(
            text,
            Modifier.widthIn(max = 480.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = SashimiTextSecondary,
            textAlign = TextAlign.Center,
        )
    }
    problem?.let { ProblemLine(it) }
    buttons()
}

@Composable
private fun ProblemLine(problem: PlexConnectProblem) =
    Text(
        plexProblemText(problem).asString(),
        Modifier.widthIn(max = 480.dp).semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        textAlign = TextAlign.Center,
    )

@Composable
private fun PlexButton(
    text: String,
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true,
    onClick: () -> Unit,
) = Button(
    onClick,
    modifier.widthIn(max = 400.dp).fillMaxWidth().heightIn(min = 48.dp),
    enabled = isEnabled,
    colors = ButtonDefaults.buttonColors(containerColor = PlexGold, contentColor = OnPlexGold),
) { Text(text, textAlign = TextAlign.Center) }

@Composable
private fun Picker(
    state: PlexConnectState.Choosing,
    actions: PlexConnectActions,
) = Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
    Column(Modifier.widthIn(max = ReadableWidth).fillMaxSize().padding(horizontal = 16.dp)) {
        TextButton(actions.onCancel, Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.common_cancel)) }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(
                    stringResource(R.string.auth_choose_plex_servers),
                    Modifier.padding(horizontal = 8.dp, vertical = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
            if (state.servers.all { it.isAdded }) {
                item {
                    Text(
                        allPlexServersAddedText(state.opensAdded).asString(),
                        Modifier.padding(horizontal = 8.dp),
                        color = SashimiTextSecondary,
                    )
                }
            }
            items(state.servers, key = { it.id }) { offer ->
                OfferRow(
                    offer,
                    offer.id in state.ticked,
                    isEnabled = !state.isAdding,
                    opensAdded = state.opensAdded,
                ) { actions.onToggle(offer.id) }
            }
            item {
                Column(Modifier.padding(horizontal = 8.dp)) {
                    Text(
                        stringResource(R.string.auth_signed_in_as, state.accountName),
                        Modifier.padding(top = 8.dp),
                        color = SashimiTextTertiary,
                    )
                    TextButton(
                        actions.onUseAnotherAccount,
                        enabled = !state.isAdding,
                    ) { Text(stringResource(R.string.auth_use_another_account)) }
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterHorizontally,
        ) {
            state.problem?.let { ProblemLine(it) }
            if (state.servers.any { !it.isAdded }) {
                PlexButton(
                    if (state.isAdding) stringResource(R.string.auth_adding) else addPlexServersLabel(state.ticked.size).asString(),
                    isEnabled = state.ticked.isNotEmpty() && !state.isAdding,
                    onClick = actions.onAdd,
                )
            }
        }
    }
}

@Composable
private fun OfferRow(
    offer: PlexServerOffer,
    isTicked: Boolean,
    isEnabled: Boolean,
    opensAdded: Boolean,
    onToggle: () -> Unit,
) {
    val openLabel = stringResource(R.string.auth_open)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SashimiCard)
            .then(
                if (offer.isAdded && opensAdded) {
                    Modifier.clickable(enabled = isEnabled, onClickLabel = openLabel, role = Role.Button, onClick = onToggle)
                } else {
                    Modifier.toggleable(isTicked || offer.isAdded, isEnabled && !offer.isAdded, Role.Checkbox) { onToggle() }
                },
            ).heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        Icon(
            if (isTicked || offer.isAdded) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            contentDescription = null,
            Modifier.size(24.dp),
            tint = if (isTicked) PlexGold else SashimiTextTertiary,
        )
        Column(Modifier.weight(1f)) {
            val faded = (offer.isAdded && !opensAdded) || !offer.isOnline
            Text(offer.title.asString(), color = if (faded) SashimiTextSecondary else MaterialTheme.colorScheme.onSurface)
            Text(offer.detail(opensAdded).asString(), color = SashimiTextTertiary, style = MaterialTheme.typography.bodySmall)
        }
    }
}
