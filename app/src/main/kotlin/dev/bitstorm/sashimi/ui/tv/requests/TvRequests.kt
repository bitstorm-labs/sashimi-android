package dev.bitstorm.sashimi.ui.tv.requests

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AllInbox
import androidx.compose.material.icons.filled.AutoAwesome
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.seerr.SeerrAuthState
import dev.bitstorm.sashimi.core.seerr.SeerrDiscover
import dev.bitstorm.sashimi.core.seerr.SeerrDiscoverSlider
import dev.bitstorm.sashimi.core.seerr.SeerrRequestAction
import dev.bitstorm.sashimi.core.seerr.SeerrRequestFilter
import dev.bitstorm.sashimi.core.seerr.SeerrRequestList
import dev.bitstorm.sashimi.core.seerr.SeerrRequestRow
import dev.bitstorm.sashimi.core.seerr.SeerrRequestScope
import dev.bitstorm.sashimi.core.seerr.SeerrSearch
import dev.bitstorm.sashimi.core.seerr.SeerrSearchItem
import dev.bitstorm.sashimi.core.seerr.SeerrTarget
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.requests.RequestsViewModel
import dev.bitstorm.sashimi.ui.requests.words
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiOnAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.components.TvToast
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.TvLostFocus
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvFocusScale
import dev.bitstorm.sashimi.ui.tv.focus.tvRing

/** Requests on a TV: the phone's view model, with a layout for a remote. */
@Composable
fun TvRequestsScreen(
    onOpen: (SeerrTarget) -> Unit,
    onSignIn: () -> Unit,
) {
    val vm: RequestsViewModel = viewModel()
    val auth by ServiceLocator.seerr.state.collectAsStateWithLifecycle()
    val appTitle by ServiceLocator.seerr.applicationTitle.collectAsStateWithLifecycle()
    val discover by vm.discover.state.collectAsStateWithLifecycle()
    val list by vm.list.state.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val scope by vm.scope.collectAsStateWithLifecycle()
    val found by vm.search.items.collectAsStateWithLifecycle()
    val answer by vm.search.answer.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(auth.user?.id) { if (auth.user != null) vm.loadOnce() }
    // With requests on screen a failure is said in passing; without any, the page says it.
    LaunchedEffect(list.errorMessage, list.rows.isEmpty()) {
        val error = list.errorMessage
        if (error != null && list.rows.isNotEmpty()) {
            TvToast.show(context, error.words().resolve(context.resources), isFailure = true, length = Toast.LENGTH_LONG)
            vm.clearListError()
        }
    }
    TvRequests(
        state =
            TvRequestsState(
                auth = auth,
                appTitle = appTitle,
                discover = discover,
                list = list,
                filter = filter,
                scope = scope.takeIf { vm.list.canChooseScope },
                showsRequester = vm.list.showsRequester,
                found = found,
                answer = answer,
            ),
        actions =
            TvRequestsActions(
                onOpen = onOpen,
                onSignIn = onSignIn,
                onRetry = vm::reloadAll,
                onFilter = vm::setFilter,
                onScope = vm::setScope,
                onTitleShown = vm::loadMore,
                onRequestShown = vm::loadMore,
                actionsFor = vm.list::actions,
                onPerform = vm::perform,
                onSearch = vm::search,
            ),
    )
}

internal data class TvRequestsState(
    val auth: SeerrAuthState,
    val appTitle: String = "Seerr",
    val discover: SeerrDiscover.State = SeerrDiscover.State(),
    val list: SeerrRequestList.State = SeerrRequestList.State(),
    val filter: SeerrRequestFilter = SeerrRequestFilter.ALL,
    /** Whose requests; null for somebody who can only see their own. */
    val scope: SeerrRequestScope? = null,
    val showsRequester: Boolean = false,
    val found: List<SeerrSearchItem> = emptyList(),
    val answer: SeerrSearch.Answer? = null,
)

/** What the page can do, so it can be tested without a server. */
internal class TvRequestsActions(
    val onOpen: (SeerrTarget) -> Unit = {},
    val onSignIn: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onFilter: (SeerrRequestFilter) -> Unit = {},
    val onScope: (SeerrRequestScope) -> Unit = {},
    /** Asks for the row's next titles when this is one of the last. */
    val onTitleShown: (SeerrDiscoverSlider, SeerrSearchItem) -> Unit = { _, _ -> },
    /** Asks for the next requests when this is one of the last. */
    val onRequestShown: (SeerrRequestRow) -> Unit = {},
    val actionsFor: (SeerrRequestRow) -> List<SeerrRequestAction> = { emptyList() },
    val onPerform: (SeerrRequestAction, SeerrRequestRow) -> Unit = { _, _ -> },
    val onSearch: (String) -> Unit = {},
)

private enum class Tab(
    val title: Int,
    val icon: ImageVector,
) {
    DISCOVER(R.string.requests_tab_discover, Icons.Filled.AutoAwesome),
    REQUESTS(R.string.requests_title, Icons.Filled.AllInbox),
}

@Composable
internal fun TvRequests(
    state: TvRequestsState,
    actions: TvRequestsActions,
) {
    if (state.auth.user == null) {
        SignedOut(state.auth == SeerrAuthState.Expired, state.appTitle, actions.onSignIn)
        return
    }
    var isSearching by rememberSaveable { mutableStateOf(false) }
    // Back from the search is to the field that opened it.
    var wasSearching by remember { mutableStateOf(false) }
    if (isSearching) {
        TvRequestSearch(state, actions, onLeave = {
            wasSearching = true
            isSearching = false
        })
        return
    }
    var tab by rememberSaveable { mutableStateOf(Tab.DISCOVER) }
    var isInTabs by rememberSaveable { mutableStateOf(false) }
    val tabs = remember { FocusRequester() }
    val content = remember { FocusRequester() }
    // Trying again shows the wheel, not that there is nothing.
    val isDiscoverLoaded = state.discover.hasLoaded && !(state.discover.isLoading && state.discover.rows.isEmpty())
    val canEnter = tab == Tab.REQUESTS || isDiscoverLoaded
    var contentHasFocus by remember { mutableStateOf(false) }
    // Android may have put it there already, and asking a group again moves it to the group's first element.
    TvFirstFocus(content, ready = canEnter, unless = { isInTabs || contentHasFocus })

    val over = remember { TvOverRequests() }
    var hasFocus by remember { mutableStateOf(false) }
    // Try Again goes away with what it was for.
    TvLostFocus(if (isInTabs || !canEnter) tabs else content, { hasFocus }, isPaused = over.requestId != null)
    Column(
        Modifier
            .fillMaxSize()
            .background(SashimiBackground)
            .onFocusChanged { hasFocus = it.hasFocus }
            .focusProperties {
                // Cards that have just loaded can't take it for a frame. It would end at the tabs then; TvLostFocus asks again.
                onEnter = {
                    val start = if (isInTabs || !canEnter) tabs else content
                    if (!start.requestFocus(FocusDirection.Enter)) cancelFocusChange()
                }
            }.focusGroup(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = PageStart, end = TvMargins.Side, top = TvMargins.Vertical)
                // By the keys, not the focus: Android puts that here by itself while there is nothing else.
                .onPreviewKeyEvent {
                    isInTabs = true
                    false
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.requests_title), fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.size(22.dp))
            Row(
                // Up from the page is to the open tab: the other one would be a step away from it.
                Modifier.focusProperties { onEnter = { tabs.requestFocus() } }.focusGroup(),
                Arrangement.spacedBy(12.dp),
            ) {
                Tab.entries.forEach { entry ->
                    TvPill(
                        stringResource(entry.title),
                        isSelected = entry == tab,
                        onClick = { tab = entry },
                        if (entry == tab) Modifier.focusRequester(tabs) else Modifier,
                        icon = entry.icon,
                    )
                }
            }
            Text(
                stringResource(R.string.requests_from_app, state.appTitle),
                Modifier.weight(1f),
                color = SashimiTextSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.End,
                maxLines = 1,
            )
        }
        Box(
            Modifier.fillMaxSize().onFocusChanged {
                contentHasFocus = it.hasFocus
                if (it.hasFocus) isInTabs = false
            },
        ) {
            when (tab) {
                Tab.DISCOVER ->
                    if (isDiscoverLoaded) {
                        TvDiscover(
                            state,
                            actions,
                            onSearch = { isSearching = true },
                            startsOnField = wasSearching,
                            focusRequester = content,
                        )
                    } else {
                        Loading()
                    }
                Tab.REQUESTS -> TvRequestList(state, actions, over, content)
            }
        }
    }
    TvRequestPanels(over, state, actions, onClosed = { content.requestFocus() })
}

/** Lined up with the other sections, to the right of the side menu. */
internal val PageStart = 20.dp

@Composable
internal fun Loading() = Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = SashimiAccent) }

@Composable
private fun SignedOut(
    isExpired: Boolean,
    appTitle: String,
    onSignIn: () -> Unit,
) = Column(
    Modifier.fillMaxSize().background(SashimiBackground),
    Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
    Alignment.CenterHorizontally,
) {
    val button = remember { FocusRequester() }
    TvFirstFocus(button)
    Text(
        stringResource(if (isExpired) R.string.requests_expired else R.string.requests_sign_in_to_request, appTitle),
        color = SashimiTextSecondary,
        fontSize = 17.sp,
    )
    TvButton(
        stringResource(if (isExpired) R.string.requests_sign_in_again else R.string.common_sign_in),
        onSignIn,
        Modifier.focusRequester(button),
        style = TvButtonStyle.Large,
    )
}

/** One of a few, the chosen one filled. */
@Composable
internal fun TvPill(
    text: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    /** What TalkBack says in place of [text], where that alone doesn't say what for. */
    description: String? = null,
) {
    val interaction = remember { TvInteractionSource() }
    val highlighted = interaction.isHighlighted()
    val shape = RoundedCornerShape(50)
    val content = if (isSelected) SashimiOnAccent else Color.White
    Row(
        modifier
            .tvFocusScale(highlighted)
            // The usual ring wouldn't show on the filled one.
            .then(if (highlighted) Modifier.tvRing(shape, if (isSelected) Color.White else SashimiAccent) else Modifier)
            .background(if (isSelected) SashimiAccent else SashimiCard, shape)
            .tvClickable(interaction, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                selected = isSelected
                if (description != null) contentDescription = description
            }.height(28.dp)
            .padding(horizontal = 13.dp),
        Arrangement.spacedBy(6.dp),
        Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, Modifier.size(14.dp), tint = content)
        Text(
            text,
            if (description ==
                null
            ) {
                Modifier
            } else {
                Modifier.notSpoken()
            },
            color = content,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
