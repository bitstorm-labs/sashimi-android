package dev.bitstorm.sashimi.ui.tv.requests

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.AddToListTarget
import dev.bitstorm.sashimi.core.lists.SpotlightFact
import dev.bitstorm.sashimi.core.lists.SpotlightInfo
import dev.bitstorm.sashimi.core.seerr.SeerrImages
import dev.bitstorm.sashimi.core.seerr.SeerrSeasonPlan
import dev.bitstorm.sashimi.core.seerr.SeerrTarget
import dev.bitstorm.sashimi.core.seerr.SeerrTitle
import dev.bitstorm.sashimi.ui.lists.SpotlightContent
import dev.bitstorm.sashimi.ui.requests.SeerrTitleViewModel
import dev.bitstorm.sashimi.ui.requests.labelRes
import dev.bitstorm.sashimi.ui.requests.seerrTitleWords
import dev.bitstorm.sashimi.ui.requests.words
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.detail.PLAY_KEY
import dev.bitstorm.sashimi.ui.tv.detail.TvButtonRow
import dev.bitstorm.sashimi.ui.tv.detail.TvDetailButton
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.lists.TvAddToListPanel
import dev.bitstorm.sashimi.ui.tv.lists.TvSpotlightBackdrop
import dev.bitstorm.sashimi.ui.tv.lists.TvSpotlightText
import dev.bitstorm.sashimi.ui.util.asString

/** A title from Seerr: what it is, and asking for it. */
@Composable
fun TvRequestTitleScreen(
    target: SeerrTarget,
    onOpenLibraryItem: (itemId: String) -> Unit,
) {
    val vm: SeerrTitleViewModel =
        viewModel(key = "seerr-${target.id}", factory = viewModelFactory { initializer { SeerrTitleViewModel(target) } })
    val state by vm.model.state.collectAsStateWithLifecycle()
    val hasWatchlist by vm.watchlistAvailable.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val trailer = remember(state.details?.trailerUrl) { state.details?.trailerUrl?.let { trailerIntent(context, it) } }
    TvRequestTitle(
        target = target,
        state = state,
        actions =
            TvRequestTitleActions(
                onOpenLibraryItem = onOpenLibraryItem,
                onRequestMovie = vm::requestMovie,
                seasonPlan = vm.model::seasonPlan,
                onRequestSeasons = vm::requestSeasons,
                onRetry = vm::load,
                onTrailer = trailer?.let { { context.open(it) } },
            ),
        addToList =
            state.details?.takeIf { hasWatchlist }?.let { details ->
                { onDone -> TvAddToListPanel(remember(details) { AddToListTarget.Seerr(details) }, onDone) }
            },
    )
}

/** What the page can do, so it can be tested without a server. */
internal class TvRequestTitleActions(
    val onOpenLibraryItem: (itemId: String) -> Unit = {},
    val onRequestMovie: () -> Unit = {},
    val seasonPlan: () -> SeerrSeasonPlan? = { null },
    val onRequestSeasons: (SeerrSeasonPlan) -> Unit = {},
    val onRetry: () -> Unit = {},
    /** Null where nothing but a browser could play it. */
    val onTrailer: (() -> Unit)? = null,
)

/**
 * Opens [url] in an app that can play it. Null when only a browser could, or
 * nothing: a TV has no use for a web page. The app has to be named, or Android
 * could still offer the browser.
 */
internal fun trailerIntent(
    context: Context,
    url: String,
): Intent? {
    val packages = context.packageManager

    fun appsFor(link: String): Set<String> =
        packages
            .queryIntentActivities(Intent(Intent.ACTION_VIEW, link.toUri()).addCategory(Intent.CATEGORY_BROWSABLE), 0)
            .map { it.activityInfo.packageName }
            .toSet()
    val app = (appsFor(url) - appsFor("https://example.com")).firstOrNull() ?: return null
    return Intent(Intent.ACTION_VIEW, url.toUri()).setPackage(app)
}

private fun Context.open(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // Taken off the TV since the page was opened.
    }
}

internal const val REQUEST_KEY = "REQUEST"

/**
 * The button that asks for a title, or says where the request stands. Always
 * there, so the focus has a place, and one that only says something does nothing.
 */
@Composable
internal fun requestButton(
    state: SeerrTitle.State,
    onRequestMovie: () -> Unit,
    onChooseSeasons: () -> Unit,
    onRetry: () -> Unit,
): TvDetailButton {
    if (state.isSubmitting) return TvDetailButton(REQUEST_KEY, stringResource(R.string.requests_requesting), Icons.Filled.Schedule) {}
    return when (val action = state.action) {
        SeerrTitle.Action.Loading -> TvDetailButton(REQUEST_KEY, stringResource(R.string.requests_checking), Icons.Filled.Schedule) {}
        SeerrTitle.Action.Request ->
            TvDetailButton(
                REQUEST_KEY,
                stringResource(R.string.requests_request),
                Icons.Filled.Add,
                onClick = onRequestMovie,
            )
        SeerrTitle.Action.ChooseSeasons ->
            TvDetailButton(
                REQUEST_KEY,
                stringResource(R.string.requests_request_seasons),
                Icons.Filled.Add,
                onClick = onChooseSeasons,
            )
        is SeerrTitle.Action.Status ->
            TvDetailButton(
                REQUEST_KEY,
                stringResource(action.status.labelRes),
                Icons.Filled.Check,
                isOn = true,
            ) {}
        is SeerrTitle.Action.Failed ->
            TvDetailButton(
                REQUEST_KEY,
                stringResource(R.string.common_try_again),
                Icons.Filled.Refresh,
                onClick = onRetry,
            )
    }
}

@Composable
internal fun TvRequestTitle(
    target: SeerrTarget,
    state: SeerrTitle.State,
    actions: TvRequestTitleActions,
    addToList: (@Composable (onDone: () -> Unit) -> Unit)? = null,
) = Box(Modifier.fillMaxSize().background(SashimiBackground)) {
    val details = state.details
    val backdrop = SeerrImages.backdrop(details?.backdropPath)
    val content =
        SpotlightContent(
            info =
                SpotlightInfo(
                    title = seerrTitleWords(details?.title ?: target.title).asString(),
                    facts =
                        listOfNotNull(
                            details?.year?.toString(),
                            details?.contentRating,
                            details?.seriesStatus?.let { stringResource(it.labelRes) },
                            details
                                ?.genres
                                ?.take(3)
                                ?.joinToString(", ")
                                ?.takeIf { it.isNotEmpty() },
                        ).map { SpotlightFact.Text(it) },
                    overview = details?.overview,
                ),
            backdrop = backdrop,
            poster = SeerrImages.poster(details?.posterPath ?: target.posterPath),
            // A poster standing in for a backdrop.
            dimmed = backdrop == null,
        )
    TvSpotlightBackdrop(content)
    val buttons = remember { FocusRequester() }
    var picking by remember { mutableStateOf<SeerrSeasonPlan?>(null) }
    var isAdding by remember { mutableStateOf(false) }

    fun closed() {
        picking = null
        isAdding = false
        // Now, not a frame later: Android has moved the focus by then, and asking again ends at the first button.
        buttons.requestFocus()
    }
    TvFirstFocus(buttons)
    Column(Modifier.padding(top = 60.dp)) {
        val words = Modifier.padding(start = 70.dp).width(480.dp)
        Column(words) { TvSpotlightText(null, content, overviewLines = 7) }
        val notes =
            listOfNotNull(
                (state.action as? SeerrTitle.Action.Failed)?.message?.words()?.asString(),
                state.quotaNote?.words()?.asString(),
                state.errorMessage?.words()?.asString(),
                details?.cast?.takeIf { it.isNotEmpty() }?.let { cast ->
                    stringResource(R.string.requests_with_cast, cast.take(4).joinToString(", ") { it.name })
                },
            )
        notes.forEach { Text(it, words.padding(top = 7.dp), color = SashimiTextTertiary, fontSize = 13.sp, lineHeight = 17.sp) }
        val library = state.libraryItem
        TvButtonRow(
            listOfNotNull(
                library?.let { item ->
                    TvDetailButton(
                        PLAY_KEY,
                        stringResource(R.string.requests_open_in_library),
                        Icons.Filled.PlayArrow,
                    ) { actions.onOpenLibraryItem(item.id) }
                },
                // Not a status beside "Open in Library", which says as much.
                requestButton(
                    state,
                    actions.onRequestMovie,
                    onChooseSeasons = { picking = actions.seasonPlan() },
                    actions.onRetry,
                ).takeUnless { library != null && state.action is SeerrTitle.Action.Status },
                actions.onTrailer?.let {
                    TvDetailButton(
                        "TRAILER",
                        stringResource(R.string.requests_trailer),
                        Icons.Filled.Movie,
                        onClick = it,
                    )
                },
                addToList?.let {
                    TvDetailButton("ADD", stringResource(R.string.requests_add_to_list), Icons.AutoMirrored.Filled.PlaylistAdd) {
                        isAdding =
                            true
                    }
                },
            ),
            buttons,
        )
    }
    picking?.let { plan ->
        TvSeasonPicker(
            title = stringResource(R.string.requests_request_named, details?.title ?: target.title),
            initial = plan,
            onDismiss = ::closed,
            onRequest = {
                actions.onRequestSeasons(it)
                closed()
            },
        )
    }
    if (isAdding) addToList?.invoke(::closed)
}
