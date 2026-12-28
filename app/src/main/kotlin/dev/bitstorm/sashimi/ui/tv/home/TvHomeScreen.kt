package dev.bitstorm.sashimi.ui.tv.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.detail.ItemContextActions
import dev.bitstorm.sashimi.core.seerr.SeerrTarget
import dev.bitstorm.sashimi.core.wrapped.rowYears
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.channels.KeepChannelsCurrent
import dev.bitstorm.sashimi.ui.components.words
import dev.bitstorm.sashimi.ui.home.HomeViewModel
import dev.bitstorm.sashimi.ui.home.RemovalNotice
import dev.bitstorm.sashimi.ui.requests.HomeRequestsViewModel
import dev.bitstorm.sashimi.ui.tv.components.TvToast
import dev.bitstorm.sashimi.ui.tv.components.rememberTvItemMenu
import dev.bitstorm.sashimi.ui.tv.components.rememberTvSlowOpen
import dev.bitstorm.sashimi.ui.wrapped.routeTo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Nothing on a TV asks for a refresh, so Home asks for itself, less often than Apple TV: a load here is dozens of requests. */
private const val REFRESH_MS = 5 * 60_000L

/** Home on a TV: the phone's rows and view model under a hero, driven by a remote. */
@Composable
fun TvHomeScreen(
    onOpenDetail: (itemId: String, libraryName: String?) -> Unit,
    onPlay: (itemId: String, fromBeginning: Boolean) -> Unit,
    onOpenSeerrTarget: (SeerrTarget) -> Unit,
    /** Null is this year's. */
    onOpenWrapped: (year: Int?) -> Unit,
    onOpenChannel: (channelId: String) -> Unit,
) {
    val home: HomeViewModel = viewModel(factory = HomeViewModel.Factory())
    val hero: TvHeroViewModel = viewModel { TvHeroViewModel() }
    val requests: HomeRequestsViewModel = viewModel()
    val state by home.state.collectAsStateWithLifecycle()
    val rows by home.rows.collectAsStateWithLifecycle()
    val recentlyAdded by home.recentlyAdded.collectAsStateWithLifecycle()
    val lists by home.listRows.collectAsStateWithLifecycle()
    val titles by hero.titles.collectAsStateWithLifecycle()
    val requested by requests.model.rows.collectAsStateWithLifecycle()
    val requestsAccount by ServiceLocator.seerr.state.collectAsStateWithLifecycle()
    val servers by ServiceLocator.session.servers.collectAsStateWithLifecycle()
    val activeServerId by ServiceLocator.session.activeServerId.collectAsStateWithLifecycle()
    val account =
        servers
            .firstOrNull { it.id == activeServerId }
            ?.account
            ?.key
            .orEmpty()
    val context = LocalContext.current
    val resources = LocalResources.current

    LaunchedEffect(Unit) { if (state.continueWatching.isEmpty()) home.loadContent() }
    LifecycleResumeEffect(home) {
        home.onScreenResumed()
        requests.load()
        onPauseOrDispose {}
    }
    // The libraries whose rows Home shows: hiding a row takes its titles out of the hero too.
    val heroLibraries =
        remember(rows, state.libraries) {
            val shown = rows.filter { it.isEnabled }.mapNotNull { it.libraryId }.toSet()
            state.libraries.filter { it.id in shown }
        }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(heroLibraries) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                // By itself: working a year out can take the server a while.
                launch { ServiceLocator.wrapped.refreshWhenOld() }
                hero.load(heroLibraries)
                delay(REFRESH_MS)
                home.loadContent()
                requests.load()
            }
        }
    }
    LaunchedEffect(home) {
        home.removals.collect { notice ->
            val text =
                when (notice) {
                    is RemovalNotice.Removed -> resources.getString(R.string.home_removed_from_continue)
                    RemovalNotice.Failed -> resources.getString(R.string.home_remove_continue_failed)
                    RemovalNotice.UndoFailed -> return@collect
                }
            TvToast.show(context, text, isFailure = notice == RemovalNotice.Failed)
        }
    }

    val wrappedNow by ServiceLocator.wrapped.current.collectAsStateWithLifecycle()
    val hiddenYears by ServiceLocator.wrappedHomeRow.dismissedYears.collectAsStateWithLifecycle()
    val wrapped = remember(wrappedNow, hiddenYears) { wrappedNow?.takeIf(ServiceLocator.wrappedHomeRow::showsHomeRow) }
    KeepChannelsCurrent(rows)
    val channels by ServiceLocator.channels.cards.collectAsStateWithLifecycle()
    val use24Hour by ServiceLocator.appSettings.use24HourTime.collectAsStateWithLifecycle()
    val shownRows =
        remember(rows, state, recentlyAdded, lists, requested, requestsAccount, wrapped, channels, resources) {
            tvHomeRows(rows, state, recentlyAdded, lists, tvHomeRequests(requests.model, resources), wrapped?.rowYears.orEmpty(), channels)
        }
    val heroTitles = remember(titles, channels, rows) { titles.withChannels(channels, rows) }
    val open = rememberTvSlowOpen()
    val menu = rememberTvItemMenu(onPlay = onPlay, onChanged = { home.loadContent() })
    Box(Modifier.fillMaxSize()) {
        TvHome(
            account = account,
            rows = shownRows,
            hero = heroTitles,
            isLoading = state.isLoading,
            failure = state.failure.takeIf { state.libraries.isEmpty() },
            onOpen = { onOpenDetail(it.item.id, it.libraryName) },
            onPlay = { card ->
                open {
                    ItemContextActions
                        .playTarget(
                            ServiceLocator.client,
                            card.item,
                        ) { TvToast.show(context, it.words.resolve(resources), isFailure = true) }
                        ?.let { { onPlay(it.itemId, it.fromBeginning) } }
                }
            },
            onRetry = home::loadContent,
            menuRows = { row, card ->
                menu(card.item, if (row.isContinueWatching) ({ home.removeFromContinueWatching(card.item) }) else null)
            },
            onOpenRequest = onOpenSeerrTarget,
            onOpenWrapped = { year ->
                val person = TvToast.person
                open {
                    val route =
                        ServiceLocator.wrapped.routeTo(year, wrapped?.year) {
                            val failed = resources.getString(R.string.home_wrapped_failed, year)
                            TvToast.show(context, failed, isFailure = true, person = person)
                        }
                    route?.let { { onOpenWrapped(it.year) } }
                }
            },
            // All years go, until next year's comes.
            onHideWrapped = { wrapped?.let { ServiceLocator.wrappedHomeRow.dismiss(it.year) } },
            use24Hour = use24Hour,
            onOpenChannel = { card ->
                if (card.isOffAir) {
                    TvToast.show(context, resources.getString(R.string.home_channel_off_air, card.channel.name))
                } else {
                    onOpenChannel(card.channel.id)
                }
            },
        )
    }
}
