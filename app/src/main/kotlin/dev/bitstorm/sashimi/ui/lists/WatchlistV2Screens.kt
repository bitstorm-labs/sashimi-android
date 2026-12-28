package dev.bitstorm.sashimi.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.WatchlistSearchHit
import dev.bitstorm.sashimi.core.lists.WatchlistTitleRef
import dev.bitstorm.sashimi.core.lists.WatchlistV2
import dev.bitstorm.sashimi.core.model.ImageRef
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrSeasonPlan
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.components.SpotlightBottomFade
import dev.bitstorm.sashimi.ui.components.SpotlightTopScrim
import dev.bitstorm.sashimi.ui.components.SpotlightWashes
import dev.bitstorm.sashimi.ui.requests.SeasonPickerDialog
import dev.bitstorm.sashimi.ui.requests.SeerrActionArea
import dev.bitstorm.sashimi.ui.requests.color
import dev.bitstorm.sashimi.ui.requests.words
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.ImageUrls
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.rememberImageWidth

/** "✓ Added": a title already on the Watchlist. */
private val AddedGreen = Color(0xFF9FDCB2)

/**
 * ＋ Add (watchlist v2 §2, mockup screen 2): one search, two groups. ＋ adds
 * a title straight from the list; tapping it opens its page (the library page
 * on the server, else the title page).
 */
@Composable
fun WatchlistAddScreen(
    onBack: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onOpenTitle: (WatchlistTitleRef) -> Unit,
) {
    val vm: WatchlistAddViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it.resolve(context.resources)) } }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LifecycleResumeEffect(vm) {
        vm.onScreenResumed()
        onPauseOrDispose {}
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            BackTopBar(title = stringResource(R.string.lists_add_to_watchlist), onBack = onBack)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    Modifier.fillMaxSize().widthIn(max = 720.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    item {
                        OutlinedTextField(
                            value = state.text,
                            onValueChange = vm::onTextChange,
                            placeholder = { Text(stringResource(R.string.lists_search_placeholder)) },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        )
                    }
                    when {
                        state.unavailable ->
                            item { Note(stringResource(R.string.lists_cannot_search)) }
                        state.error != null ->
                            item {
                                Column(Modifier.padding(top = 16.dp)) {
                                    Text(state.error?.asString().orEmpty(), color = SashimiTextTertiary)
                                    TextButton(
                                        onClick = vm::retry,
                                    ) { Text(stringResource(R.string.common_try_again), color = SashimiAccent) }
                                }
                            }
                        state.result == null && state.isSearching ->
                            item { Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() } }
                        else ->
                            state.result?.let { result ->
                                group(R.string.lists_on_your_server, result.onServer, state, vm, onOpenDetail, onOpenTitle)
                                group(R.string.lists_not_on_server, result.notOnServer, state, vm, onOpenDetail, onOpenTitle)
                            }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.group(
    title: Int,
    hits: List<WatchlistSearchHit>,
    state: WatchlistAddUiState,
    vm: WatchlistAddViewModel,
    onOpenDetail: (String) -> Unit,
    onOpenTitle: (WatchlistTitleRef) -> Unit,
) {
    item(key = "h-$title") {
        Text(
            stringResource(title).uppercase(LocalConfiguration.current.locales[0]),
            color = SashimiTextTertiary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(top = 20.dp, bottom = 6.dp),
        )
    }
    if (hits.isEmpty()) {
        item(key = "e-$title") { Text(stringResource(R.string.lists_no_results), color = SashimiTextTertiary) }
    }
    items(hits, key = { "$title-${WatchlistV2.key(it)}" }) { hit ->
        val itemId = hit.itemId
        HitRow(
            hit = hit,
            added = state.isAdded(hit),
            adding = WatchlistV2.key(hit) in state.adding,
            onAdd = { vm.add(hit) },
            onOpen = { if (itemId != null) onOpenDetail(itemId) else onOpenTitle(WatchlistTitleRef.of(hit)) },
        )
    }
}

@Composable
private fun HitRow(
    hit: WatchlistSearchHit,
    added: Boolean,
    adding: Boolean,
    onAdd: () -> Unit,
    onOpen: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onOpen)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val px = rememberImageWidth(48.dp)
        // On the server: Jellyfin's own picture (posterUrl is only there when a remote hit had one).
        val poster = hit.itemId?.let { ImageUrls.url(ImageRef(it, "Primary", null), px) } ?: hit.posterUrl
        AsyncImage(
            model = poster,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .width(48.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(4.dp))
                    .background(SashimiCard),
        )
        Column(Modifier.weight(1f)) {
            Text(hit.title, color = SashimiTextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val facts = WatchlistV2.hitFacts(hit).map { it.words().asString() }
            Text(facts.joinToString(" · "), color = SashimiTextTertiary, fontSize = 13.sp)
        }
        when {
            added ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = AddedGreen, modifier = Modifier.size(16.dp))
                    Text(stringResource(R.string.lists_added), color = AddedGreen, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            adding -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            else ->
                IconButton(onClick = onAdd) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = stringResource(R.string.lists_add_named_to_watchlist, hit.title),
                        tint = SashimiAccent,
                    )
                }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = SashimiTextTertiary, modifier = Modifier.padding(top = 16.dp))
}

/**
 * A title the server doesn't have (watchlist v2 §3, mockup screens 3 and 4):
 * backdrop, poster and facts from the server's metadata providers, the
 * Watchlist toggle, and Request (signed into Requests) or Sign in to
 * Requests. Once the title is in the library, the library page takes over.
 */
@Composable
fun WatchlistTitleScreen(
    ref: WatchlistTitleRef,
    isCompact: Boolean,
    onBack: () -> Unit,
    onOpenLibraryItem: (String) -> Unit,
    onOpenRequestsSettings: () -> Unit,
    vm: WatchlistTitleViewModel =
        viewModel(
            key = "wl-title-${ref.type}-${ref.tmdbId}-${ref.tvdbId}-${ref.imdbId}",
            factory = viewModelFactory { initializer { WatchlistTitleViewModel(ref) } },
        ),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var picking by remember { mutableStateOf<SeerrSeasonPlan?>(null) }
    val context = LocalContext.current
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it.resolve(context.resources)) } }
    LaunchedEffect(state.libraryItemId) { state.libraryItemId?.let(onOpenLibraryItem) }
    LifecycleResumeEffect(vm) {
        vm.refreshRequest()
        onPauseOrDispose {}
    }

    val details = (state.details as? TitleDetailsState.Ready)?.details
    val title = details?.title ?: ref.title
    val poster = details?.posterUrl ?: ref.posterUrl

    // A poster standing in for a missing backdrop is dimmed, as in the Spotlight list.
    val backdrop = details?.backdropUrl
    val picture = backdrop ?: poster
    val dimmed = backdrop == null
    val body: @Composable ColumnScope.() -> Unit = {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold, color = SashimiTextPrimary)
        val facts =
            details?.let(WatchlistV2::facts)?.map { it.words().asString() } ?: listOfNotNull(ref.year?.toString())
        if (facts.isNotEmpty()) Text(facts.joinToString(" · "), color = SashimiTextSecondary)
        Text(stringResource(R.string.lists_not_on_your_server), color = SashimiTextTertiary)
        when (val d = state.details) {
            TitleDetailsState.Loading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            TitleDetailsState.Unavailable -> Text(stringResource(R.string.lists_details_unavailable), color = SashimiTextTertiary)
            is TitleDetailsState.Failed ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(d.message.asString(), color = SashimiTextTertiary, modifier = Modifier.weight(1f))
                    // The Watchlist's own Try Again asks for both.
                    if (!state.canCheckAgain) {
                        TextButton(
                            onClick = vm::load,
                        ) { Text(stringResource(R.string.common_try_again), color = SashimiAccent) }
                    }
                }
            is TitleDetailsState.Ready -> d.details.overview?.let { Text(it, color = SashimiTextSecondary) }
        }
        Actions(vm, state, onOpenRequestsSettings, onChooseSeasons = { picking = it })
        details?.source?.let { Text(stringResource(R.string.lists_details_from, it), color = SashimiTextTertiary, fontSize = 12.sp) }
        Box(Modifier.height(24.dp))
    }

    // The Spotlight page's backdrop (owner, 2026-11-11), with no poster beside the title.
    Box(Modifier.fillMaxSize()) {
        if (isCompact) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val underBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 64.dp
                    Box(Modifier.fillMaxWidth().height(maxWidth * 9f / 16f + underBar)) {
                        SpotlightPicture(picture, dimmed)
                        SpotlightTopScrim()
                        SpotlightBottomFade()
                    }
                }
                Column(
                    Modifier.offset(y = (-56).dp).fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = body,
                )
            }
        } else {
            SpotlightPicture(picture, dimmed)
            SpotlightWashes()
            Column(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.5f)
                    .verticalScroll(rememberScrollState())
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(start = 48.dp, end = 16.dp, top = 64.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = body,
            )
        }
        BackTopBar(title = "", onBack = onBack, containerColor = Color.Transparent)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    picking?.let { plan ->
        SeasonPickerDialog(
            initial = plan,
            title = title,
            onDismiss = { picking = null },
            onRequest = {
                vm.requestSeasons(it)
                picking = null
            },
        )
    }
}

@Composable
private fun Actions(
    vm: WatchlistTitleViewModel,
    state: WatchlistTitleUiState,
    onOpenRequestsSettings: () -> Unit,
    onChooseSeasons: (SeerrSeasonPlan) -> Unit,
) {
    val request by vm.request.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.canCheckAgain) Text(stringResource(R.string.lists_could_not_check), color = SashimiTextTertiary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val on = state.entryId != null
            val canRetry = state.canCheckAgain
            FilledTonalButton(
                onClick = if (canRetry) vm::load else vm::toggleWatchlist,
                enabled = canRetry || (state.watchlistKnown && !state.saving),
            ) {
                if (canRetry) {
                    Text(stringResource(R.string.common_try_again))
                } else if (on) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = AddedGreen, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.lists_on_watchlist), modifier = Modifier.padding(start = 4.dp))
                } else {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.lists_add_to_watchlist), modifier = Modifier.padding(start = 4.dp))
                }
            }
            if (request == null) {
                if (vm.ref.seerrTarget() !=
                    null
                ) {
                    Button(onClick = onOpenRequestsSettings) { Text(stringResource(R.string.requests_sign_in_to_requests)) }
                }
            }
        }
        request?.let { model ->
            val seerrState by model.state.collectAsStateWithLifecycle()
            SeerrActionArea(seerrState, onRequestMovie = vm::requestMovie, onChooseSeasons = { model.seasonPlan()?.let(onChooseSeasons) })
            seerrState.quotaNote?.let {
                Text(
                    it.words().asString(),
                    color = SashimiTextTertiary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            seerrState.errorMessage?.let { Text(it.words().asString(), color = SeerrBadge.DECLINED.color()) }
        }
    }
}

@Composable
private fun SpotlightPicture(
    model: String?,
    dimmed: Boolean,
) {
    AsyncImage(
        model = model,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alignment = Alignment.TopCenter,
        colorFilter = if (dimmed) NotOnServerFilter else null,
        modifier = Modifier.fillMaxSize(),
    )
}
