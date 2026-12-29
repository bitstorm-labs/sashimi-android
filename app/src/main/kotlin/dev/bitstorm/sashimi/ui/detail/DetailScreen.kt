package dev.bitstorm.sashimi.ui.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.AddToQueue
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MoveToInbox
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.ChannelTitle
import dev.bitstorm.sashimi.core.detail.DetailActions
import dev.bitstorm.sashimi.core.detail.DetailMenuItem
import dev.bitstorm.sashimi.core.detail.DetailRowButton
import dev.bitstorm.sashimi.core.detail.SeasonPage
import dev.bitstorm.sashimi.core.detail.SeasonPageButton
import dev.bitstorm.sashimi.core.detail.SeasonPlayTarget
import dev.bitstorm.sashimi.core.detail.SeasonTabTap
import dev.bitstorm.sashimi.core.downloads.BulkDownloadAction
import dev.bitstorm.sashimi.core.downloads.BulkDownloadPlanner
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.core.downloads.key
import dev.bitstorm.sashimi.core.herotrailer.HeroTrailerPolicy
import dev.bitstorm.sashimi.core.model.BackdropFade
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ImageSizing
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.PersonInfo
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.person.CastOrdering
import dev.bitstorm.sashimi.core.seerr.SeerrTarget
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.herotrailer.HeroTrailerBackdrop
import dev.bitstorm.sashimi.herotrailer.rememberHeroTrailerOwner
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.components.CannotLoad
import dev.bitstorm.sashimi.ui.components.ContextMenuBox
import dev.bitstorm.sashimi.ui.components.LocalItemEditors
import dev.bitstorm.sashimi.ui.components.PosterCard
import dev.bitstorm.sashimi.ui.components.SpotlightBottomFade
import dev.bitstorm.sashimi.ui.components.SpotlightTopScrim
import dev.bitstorm.sashimi.ui.components.SpotlightWashes
import dev.bitstorm.sashimi.ui.components.isYouTube
import dev.bitstorm.sashimi.ui.downloads.keepNextTitle
import dev.bitstorm.sashimi.ui.downloads.labelRes
import dev.bitstorm.sashimi.ui.lists.sayOn
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.PersonRoute
import dev.bitstorm.sashimi.ui.person.roleLine
import dev.bitstorm.sashimi.ui.requests.rememberMissingSeasons
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiLink
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.Formatting
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.ImageUrls
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.blurUnless
import dev.bitstorm.sashimi.ui.util.episodeLetters
import dev.bitstorm.sashimi.ui.util.failed
import dev.bitstorm.sashimi.ui.util.posterScrim
import dev.bitstorm.sashimi.ui.util.rememberImageWidth
import dev.bitstorm.sashimi.ui.util.rememberIsLowOnMemory
import kotlinx.coroutines.launch

private val WatchedGreen = Color(red = 0.29f, green = 0.73f, blue = 0.47f)

/**
 * One adaptive detail screen covering both iOS layouts (an explicit improvement
 * over the two drifting Swift copies PhoneDetailView + MobileDetailView):
 * compact = stacked phone layout, expanded = tablet two-column (backdrop right,
 * content left). All sections are shared; only the arrangement differs by width.
 *
 * Play / Resume / Start Over launch the Media3 player; Trailer resolves the first
 * local trailer and plays it from the beginning. Shuffle navigates to a random
 * episode's detail.
 */
@Composable
fun DetailScreen(
    itemId: String,
    libraryName: String?,
    isCompact: Boolean,
    onBack: () -> Unit,
    onOpenDetail: (itemId: String, libraryName: String?) -> Unit,
    onPlay: (playItemId: String, startFromBeginning: Boolean) -> Unit,
    onPlayTrailer: (trailerItemId: String) -> Unit,
    onOpenPerson: (PersonRoute) -> Unit,
    /** A Seerr title's request page (stringResource(R.string.detail_request_missing_seasons) on a library show). */
    onOpenSeerrTarget: (SeerrTarget) -> Unit = {},
    /** Pins the screen to one saved server; null = the active server. See [DetailRoute.serverId]. */
    serverId: String? = null,
) {
    // A pinned route reads through that server's own client, so opening a title
    // from another server never repoints the shared client or switches servers.
    val pinnedClient = remember(serverId) { serverId?.let { ServiceLocator.clientForServer(it) } }
    if (serverId != null && pinnedClient == null) {
        ServerUnavailable(onBack)
        return
    }
    val images = remember(pinnedClient) { pinnedClient?.let { c -> ImageUrlBuilder { c } } ?: ImageUrls }
    val activeServerId by ServiceLocator.session.activeServerId.collectAsStateWithLifecycle()
    // Downloads are stamped with the item's server so they (and their later
    // progress sync) keep going there after the user switches servers.
    val itemServer = ItemServer(downloadServerId = serverId ?: activeServerId, client = pinnedClient ?: ServiceLocator.client)

    val vm: DetailViewModel =
        viewModel(
            key = "detail-${serverId ?: "active"}-$itemId",
            factory = DetailViewModel.Factory(itemId, pinnedClient ?: ServiceLocator.client, serverId ?: activeServerId),
        )
    val state by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    androidx.compose.runtime.LaunchedEffect(state.deleted) {
        if (state.deleted) onBack()
    }
    val context = LocalContext.current
    androidx.compose.runtime.LaunchedEffect(state.error) {
        state.error?.let {
            // Without a title, the page itself says why.
            if (state.item != null) snackbar.showSnackbar(it.resolve(context.resources))
            vm.consumeError()
        }
    }
    // Refresh progress/watched state when returning from the player or an
    // episode (the ViewModel skips the first RESUME, which coincides with the
    // initial load in init; the flag lives there because this composition is
    // disposed while another screen is on top, #186).
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        vm.onScreenResumed()
        onPauseOrDispose {}
    }

    val item = state.item

    // Theme songs: report that a detail screen for this show is on the back
    // stack. Reporting only -- every decision (whether to play, the delay, the
    // fades, stopping) belongs to the app-level ThemeSongService, which resolves
    // a title from another server against that server.
    dev.bitstorm.sashimi.themesong
        .ThemeSongVisitEffect(item, serverId = serverId?.takeIf { it != activeServerId }, isCompact = isCompact)

    // Hero trailer: report this screen; HeroTrailerController decides. A
    // YouTube channel's banner hero has no trailer layer.
    val heroOwner =
        rememberHeroTrailerOwner(
            item,
            serverId = serverId,
            isCompact = isCompact,
            hasTrailerLayer = HeroTrailerPolicy.hasTrailerLayer(item, isYouTube(libraryName, item?.path)),
        )

    // Portrait: the Spotlight picture runs up under a transparent top bar that
    // turns solid as the page scrolls over it. A YouTube channel keeps its banner.
    val compactScroll = rememberScrollState()
    val heroUnderBar = isCompact && item != null && !(isYouTube(libraryName, item.path) && item.type == ItemType.SERIES)
    val barSolidAfterPx = with(LocalDensity.current) { 160.dp.toPx() }
    val barAlpha = if (heroUnderBar) (compactScroll.value / barSolidAfterPx).coerceIn(0f, 1f) else 1f

    val showPerson: (PersonInfo) -> Unit = { person ->
        item?.let { current -> onOpenPerson(personRoute(person, current, serverId ?: activeServerId)) }
    }
    val openPerson = showPerson.takeIf { itemServer.client.capabilities.personPages }

    val playLookup = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    val onPlayMain: (Boolean) -> Unit = { fromBeginning ->
        // One at a time: it may have to ask the server for the episode.
        if (playLookup[0]?.isActive != true) {
            playLookup[0] = scope.launch { vm.playTarget()?.let { onPlay(it.itemId, fromBeginning || it.fromBeginning) } }
        }
    }
    val onTrailer: () -> Unit = {
        scope.launch { vm.firstLocalTrailerId()?.let { onPlayTrailer(it) } }
    }

    val missingSeasons = rememberMissingSeasons(item, isOnActiveServer(serverId, activeServerId))

    CompositionLocalProvider(
        LocalMissingSeasons provides missingSeasons?.let { target -> { onOpenSeerrTarget(target) } },
        LocalImageUrls provides images,
        LocalItemServer provides itemServer,
        LocalOpenPerson provides openPerson,
        // Lists live on the active server only (shared lists design).
        LocalListsAvailable provides (serverId == null),
        LocalDetailSnackbar provides snackbar,
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                // Overflow actions now live in the detail action row's single labeled
                // menu (iOS PhoneDetailView parity), so the top bar is just Back.
                // Transparent over the Spotlight picture, so it reaches the top edge.
                BackTopBar(
                    title = "",
                    onBack = onBack,
                    containerColor = if (isCompact) SashimiBackground.copy(alpha = barAlpha) else Color.Transparent,
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize()) {
                // Wide: the picture ignores the Scaffold's padding so it fills the
                // page under the transparent top bar (the Spotlight page's coverage).
                if (!isCompact && item != null) {
                    if (isYouTube(libraryName, item.path) && item.type == ItemType.SERIES) {
                        ExpandedBackdrop(item, heroOwner)
                    } else {
                        WideSpotlightBackdrop(item, heroOwner)
                    }
                }
                // Portrait: the content starts at the top edge; its hero sits under the bar.
                val contentPadding = if (heroUnderBar) PaddingValues(bottom = padding.calculateBottomPadding()) else padding
                Box(Modifier.fillMaxSize().padding(contentPadding)) {
                    when {
                        item == null && state.isLoading ->
                            Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                        item == null ->
                            CannotLoad(
                                failed(state.failure ?: ServerFailure.ERROR, R.string.detail_title_load_failed).asString(),
                                vm::reload,
                            )
                        item.type == ItemType.SEASON ->
                            SeasonContent(state, item, isCompact, vm, onOpenDetail, libraryName, onPlayMain, heroOwner, compactScroll)
                        isCompact ->
                            CompactLayout(state, item, libraryName, vm, onOpenDetail, onPlayMain, onTrailer, heroOwner, compactScroll)
                        else ->
                            ExpandedLayout(state, item, libraryName, vm, onOpenDetail, onPlayMain, onTrailer)
                    }
                }
            }
        }
    }
}

/**
 * The server this detail's item lives on. [downloadServerId] is stamped on new
 * downloads (null only when signed out); [client] is that server's client, for
 * the download quality probe.
 */
private data class ItemServer(
    val downloadServerId: String?,
    val client: MediaServerClient,
)

private val LocalItemServer = staticCompositionLocalOf { ItemServer(null, ServiceLocator.client) }

/** Null where the server has no pages for people. */
private val LocalOpenPerson = staticCompositionLocalOf<((PersonInfo) -> Unit)?> { null }

private val LocalListsAvailable = staticCompositionLocalOf { false }

/** Opens the request page for a library show's missing seasons; null when there are none. */
private val LocalMissingSeasons = androidx.compose.runtime.compositionLocalOf<(() -> Unit)?> { null }

private val LocalDetailSnackbar = staticCompositionLocalOf<SnackbarHostState?> { null }

@Composable
private fun ServerUnavailable(onBack: () -> Unit) {
    Scaffold(topBar = { BackTopBar(title = "", onBack = onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.detail_unable_to_open_title),
                color = SashimiTextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.detail_session_unavailable),
                color = SashimiTextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun CompactLayout(
    state: DetailUiState,
    item: BaseItemDto,
    libraryName: String?,
    vm: DetailViewModel,
    onOpenDetail: (String, String?) -> Unit,
    onPlay: (Boolean) -> Unit,
    onTrailer: () -> Unit,
    heroOwner: String,
    scroll: ScrollState,
) {
    val yt = isYouTube(libraryName, item.path)
    val ytSeries = yt && item.type == ItemType.SERIES
    Column(modifier = Modifier.fillMaxSize().verticalScroll(scroll)) {
        if (ytSeries) {
            // YouTube channel page: a compact banner with the circular channel
            // avatar overlapping its bottom edge (iOS PhoneDetailView youtube
            // backdropSection) instead of the regular 220dp backdrop.
            YouTubeChannelBanner(item)
            DetailContent(
                state,
                item,
                libraryName,
                vm,
                onOpenDetail,
                onPlay,
                onTrailer,
                isCompact = true,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            CompactHero(item, heroOwner)
            // The title sits over the hero's faded lower edge, as on the Spotlight page.
            DetailContent(
                state,
                item,
                libraryName,
                vm,
                onOpenDetail,
                onPlay,
                onTrailer,
                isCompact = true,
                modifier = Modifier.offset(y = -CompactHeroOverlap).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            )
        }
    }
}

/**
 * The phone hero in the Spotlight page's portrait form: the picture (and the
 * trailer in the same frame) covers the top of the page, up under the
 * transparent top bar, and fades into the content below it. 16:9 below the
 * bar. Shared by the movie / series / episode page and the season page (#201).
 */
@Composable
private fun CompactHero(
    item: BaseItemDto,
    heroOwner: String,
) {
    // Cropping a portrait poster into this frame shows an ugly middle slice.
    // Blur + darken that fallback so it reads as an intentional ambient
    // backdrop instead of a sliced poster.
    val posterFallback = isPosterFallback(item)
    val isLowOnMemory = rememberIsLowOnMemory()
    val width = screenWidth()
    val underBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + TopBarHeight
    val height = width / ImageSizing.LANDSCAPE_ASPECT + underBar
    Box(Modifier.fillMaxWidth().height(height).background(SashimiCard)) {
        HeroTrailerBackdrop(heroOwner, Modifier.matchParentSize()) { fade ->
            // The picture fades out over the trailer and back in after it.
            Box(Modifier.matchParentSize().then(fade)) {
                AsyncImage(
                    model =
                        LocalImageUrls.current.detailBackdrop(
                            item,
                            false,
                            rememberImageWidth(width, height, ImageSizing.LANDSCAPE_ASPECT),
                        ),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().then(if (posterFallback) Modifier.blurUnless(isLowOnMemory, 28.dp) else Modifier),
                )
                if (posterFallback) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = posterScrim(isLowOnMemory))))
                }
            }
        }
        SpotlightTopScrim()
        SpotlightBottomFade()
    }
}

/** How far the title block rides up over the portrait hero's faded lower edge. */
private val CompactHeroOverlap = 56.dp

/** Material's small top app bar. */
private val TopBarHeight = 64.dp

/**
 * iOS parity (PhoneDetailView backdropSection, YouTube-series branch): a compact
 * full-width Banner image (~120dp) fading into the background, with the circular
 * channel avatar (Primary image) straddling the banner's bottom edge.
 */
@Composable
private fun YouTubeChannelBanner(item: BaseItemDto) {
    val bannerHeight = 120.dp
    val avatarSize = 72.dp
    Box(
        modifier = Modifier.fillMaxWidth().height(bannerHeight + avatarSize / 2),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(bannerHeight)
                .align(Alignment.TopCenter)
                .heroEdgeFade(fadeLeft = false, fadeTop = true)
                .background(SashimiCard),
        ) {
            AsyncImage(
                model = LocalImageUrls.current.banner(item, rememberImageWidth(screenWidth())),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Avatar centered on the banner's bottom edge (top offset = banner - r).
        AsyncImage(
            model = LocalImageUrls.current.primary(item, rememberImageWidth(avatarSize)),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = bannerHeight - avatarSize / 2)
                    .size(avatarSize)
                    .clip(CircleShape)
                    .background(SashimiCard),
        )
    }
}

/**
 * The wide layout's picture, with the Spotlight page's coverage (owner,
 * 2026-11-11): it fills the page, bright across the right two-thirds, and the
 * Spotlight washes fade it into the text on the left and the rows at the
 * bottom. The trailer plays in the same frame, under the same washes.
 */
@Composable
private fun WideSpotlightBackdrop(
    item: BaseItemDto,
    heroOwner: String,
) {
    val posterFallback = isPosterFallback(item)
    val isLowOnMemory = rememberIsLowOnMemory()
    Box(Modifier.fillMaxSize()) {
        HeroTrailerBackdrop(heroOwner, Modifier.matchParentSize()) { fade ->
            Box(Modifier.matchParentSize().then(fade)) {
                AsyncImage(
                    model = LocalImageUrls.current.detailBackdrop(item, false, rememberImageWidth(screenWidth())),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    // A portrait poster blown up to the page is mush: blur and darken it, as on a phone.
                    modifier = Modifier.fillMaxSize().then(if (posterFallback) Modifier.blurUnless(isLowOnMemory, 28.dp) else Modifier),
                )
                if (posterFallback) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = posterScrim(isLowOnMemory))))
            }
        }
        SpotlightWashes()
    }
}

/**
 * A YouTube channel's wide picture: its banner, about two-thirds of the
 * screen, flush to the top and right edges, fading only into the info column
 * on its left and the rows below (a banner cropped to the whole page would be
 * a sliver). It has no trailer layer, so the frame only ever shows the banner.
 */
@Composable
private fun BoxScope.ExpandedBackdrop(
    item: BaseItemDto,
    heroOwner: String,
) {
    val heroFraction = 0.65f
    // Sized by the image; the trailer layer underneath matches it.
    HeroTrailerBackdrop(
        heroOwner,
        Modifier
            .fillMaxWidth(heroFraction)
            .align(Alignment.TopEnd)
            .heroEdgeFade(fadeLeft = true),
    ) { fade ->
        AsyncImage(
            // Fit to a fraction of the screen width (slightly over: the rail is ignored).
            model = LocalImageUrls.current.detailBackdrop(item, true, rememberImageWidth(screenWidth() * heroFraction)),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            alignment = Alignment.TopEnd,
            modifier = Modifier.fillMaxWidth().then(fade),
        )
    }
}

/**
 * Fades the hero (picture and trailer together) to transparent: the left edge
 * from transparent to opaque when [fadeLeft], the top edge the same way when
 * [fadeTop], and the bottom edge from opaque to transparent. The right edge never
 * fades. An alpha mask rather than a gradient of the page colour, so it holds
 * over whatever is behind the hero.
 *
 * [fadeTop] is for a phone, where the hero starts under the solid top bar and
 * would otherwise end in a hard line there (#208). The wide hero runs off the
 * top of the screen, so it keeps a square top.
 */
private fun Modifier.heroEdgeFade(
    fadeLeft: Boolean,
    fadeTop: Boolean = false,
): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            if (fadeLeft) {
                drawRect(
                    Brush.horizontalGradient(0f to Color.Transparent, BackdropFade.LEFT_FADE_END to Color.Black),
                    blendMode = BlendMode.DstIn,
                )
            }
            drawRect(
                Brush.verticalGradient(
                    *BackdropFade
                        .verticalStops(fadeTop)
                        .map { (at, opaque) ->
                            at to if (opaque) Color.Black else Color.Transparent
                        }.toTypedArray(),
                ),
                blendMode = BlendMode.DstIn,
            )
        }

@Composable
private fun ExpandedLayout(
    state: DetailUiState,
    item: BaseItemDto,
    libraryName: String?,
    vm: DetailViewModel,
    onOpenDetail: (String, String?) -> Unit,
    onPlay: (Boolean) -> Unit,
    onTrailer: () -> Unit,
) {
    // The picture is drawn by DetailScreen, outside the Scaffold padding. As on
    // the Spotlight page, the title, facts and buttons sit on the dark left
    // side, and the rows (episodes, cast) run across the faded lower part.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pageHeight = maxHeight
        DetailContent(
            state,
            item,
            libraryName,
            vm,
            onOpenDetail,
            onPlay,
            onTrailer,
            isCompact = false,
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = WideSideMargin, end = 24.dp, top = 8.dp, bottom = 24.dp),
            headerModifier = Modifier.fillMaxWidth(WIDE_TEXT_FRACTION).heightIn(min = pageHeight * WIDE_HEADER_MIN_FRACTION),
        )
    }
}

/** The Spotlight page's text column: its left margin and share of the width. */
private val WideSideMargin = 48.dp
private const val WIDE_TEXT_FRACTION = 0.5f

/** The rows start at least this far down, over the picture's faded lower part. */
private const val WIDE_HEADER_MIN_FRACTION = 0.5f

@Composable
private fun DetailContent(
    state: DetailUiState,
    item: BaseItemDto,
    libraryName: String?,
    vm: DetailViewModel,
    onOpenDetail: (String, String?) -> Unit,
    onPlay: (Boolean) -> Unit,
    onTrailer: () -> Unit,
    isCompact: Boolean,
    modifier: Modifier = Modifier,
    /** The title-to-overview block; wide, it keeps to the dark left side. */
    headerModifier: Modifier = Modifier,
) {
    val yt = isYouTube(libraryName, item.path)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(headerModifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            TitleBlock(item, yt, isCompact)
            MetadataRow(item)
            RatingsAndMedia(state, item)
            if (item.type == ItemType.MOVIE) GenresCert(item)
            ActionButtons(state, item, vm, onOpenDetail, libraryName, onPlay, onTrailer)
            OverviewSection(item)
        }
        if (state.isSeries || state.isEpisode) SeasonsSection(state, vm, onOpenDetail, libraryName)
        CastSection(item)
        SimilarSection(state.similar, vm, onOpenDetail)
    }
}

/**
 * The detail action row, in the same order on every Sashimi client (#198):
 * Play/Resume (prominent, cannot shrink), Start Over, Shuffle, Trailer,
 * Watched, Download, then More (Go to Series / Go to Season and the item
 * block). [DetailActions] decides which. Wraps onto a second line on a narrow
 * phone instead of scrolling buttons off-screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionButtons(
    state: DetailUiState,
    item: BaseItemDto,
    vm: DetailViewModel,
    onOpenDetail: (String, String?) -> Unit,
    libraryName: String?,
    onPlay: (Boolean) -> Unit,
    onTrailer: () -> Unit,
) {
    val resources = LocalContext.current.resources
    val scope = rememberCoroutineScope()
    val online by ServiceLocator.networkMonitor.isOnline.collectAsStateWithLifecycle()
    val server = LocalItemServer.current
    val adminGateOpen by ServiceLocator.adminGate.isAdmin.collectAsStateWithLifecycle()
    // The admin gate is the active server's: an item opened from another server gets no Refresh.
    val isAdmin = adminGateOpen && server.client === ServiceLocator.client
    val hasStartOver =
        state.hasProgress || (state.isSeries && (state.nextEpisode?.userData?.playbackPositionTicks ?: 0) > 0)
    val listsAvailable = LocalListsAvailable.current
    val snackbar = LocalDetailSnackbar.current
    var addingToList by remember { mutableStateOf(false) }
    if (addingToList) {
        dev.bitstorm.sashimi.ui.lists.AddToListDialog(
            target =
                dev.bitstorm.sashimi.core.lists.AddToListTarget
                    .Library(item),
            onDismiss = { addingToList = false },
            onResult = { scope.sayOn(snackbar, it, resources) },
        )
    }
    val capabilities = server.client.capabilities
    val downloads by ServiceLocator.downloadManager.downloads.collectAsStateWithLifecycle()
    val hasDownload = downloads.any { it.key == DownloadKey.of(server.downloadServerId, item.id) }
    // Wraps rather than scrolls, so every button stays visible on a narrow phone.
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        DetailActions.mainRow(item, online, hasStartOver, listsAvailable, capabilities, hasDownload).forEach { button ->
            when (button) {
                // Play/Resume: prominent, fixed size so its label never wraps or shrinks.
                DetailRowButton.PLAY ->
                    Button(onClick = { onPlay(false) }) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(
                            playButtonLabel(state, item).asString(),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                // A series starts its next episode over.
                DetailRowButton.START_OVER ->
                    FilledTonalIconButton(onClick = { onPlay(true) }) {
                        Icon(
                            Icons.Filled.Replay,
                            contentDescription = stringResource(R.string.detail_start_over),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                // Only when a local trailer exists, played inline.
                DetailRowButton.TRAILER ->
                    FilledTonalIconButton(onClick = onTrailer) {
                        Icon(
                            Icons.Filled.Movie,
                            contentDescription = stringResource(R.string.detail_trailer),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                // A plain toggle for this item only.
                DetailRowButton.WATCHED ->
                    FilledTonalIconButton(onClick = vm::toggleWatched) {
                        Icon(
                            if (state.isWatched) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                            contentDescription = stringResource(R.string.detail_watched),
                            tint = if (state.isWatched) SashimiAccent else SashimiTextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                // Movies: a single-item download. Episodes: the episode download
                // menu (#181) online, the single-item button offline.
                DetailRowButton.DOWNLOAD ->
                    if (item.type == ItemType.EPISODE && online && capabilities.downloads) {
                        dev.bitstorm.sashimi.ui.downloads
                            .EpisodeDownloadMenu(episode = item, serverId = server.downloadServerId, client = server.client)
                    } else {
                        dev.bitstorm.sashimi.ui.downloads
                            .DownloadButton(item = item, serverId = server.downloadServerId, client = server.client)
                    }
                DetailRowButton.SHUFFLE ->
                    FilledTonalIconButton(onClick = {
                        scope.launch { vm.randomEpisode()?.let { onOpenDetail(it.id, libraryName) } }
                    }) {
                        Icon(
                            Icons.Filled.Shuffle,
                            contentDescription = stringResource(R.string.common_shuffle),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                // Right before More, never inside it (owner decision, 2026-10-27).
                DetailRowButton.ADD_TO_LIST ->
                    FilledTonalIconButton(onClick = { addingToList = true }) {
                        Icon(
                            Icons.AutoMirrored.Filled.PlaylistAdd,
                            contentDescription = stringResource(R.string.detail_add_to_list),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                DetailRowButton.MORE ->
                    DetailActionOverflow(state, item, vm, onOpenDetail, libraryName, online, isAdmin)
            }
        }
    }
}

/**
 * The "⋮" More menu for the action row. Contents come from
 * [DetailActions.moreMenu]; the item management block sits after a divider.
 * Hosts its own File Info / Delete dialogs.
 */
@Composable
private fun DetailActionOverflow(
    state: DetailUiState,
    item: BaseItemDto,
    vm: DetailViewModel,
    onOpenDetail: (String, String?) -> Unit,
    libraryName: String?,
    online: Boolean,
    isAdmin: Boolean,
) {
    var open by remember { mutableStateOf(false) }
    var showFileInfo by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val editors = LocalItemEditors.current
    val mayManageChannels by ServiceLocator.channelManagement.isOffered.collectAsStateWithLifecycle()
    val entries =
        DetailActions.moreMenu(
            item,
            online,
            isAdmin,
            hasEditor = editors != null,
            LocalItemServer.current.client.capabilities,
            // The channels are the active server's, as [isAdmin] is.
            managesChannels = isAdmin && mayManageChannels && editors != null,
        )
    val requestMissing = LocalMissingSeasons.current
    if (entries.isEmpty() && requestMissing == null) return

    FilledTonalIconButton(onClick = { open = true }) {
        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.common_more), modifier = Modifier.size(20.dp))
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        if (requestMissing != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.detail_request_missing_seasons)) },
                leadingIcon = { Icon(Icons.Filled.MoveToInbox, contentDescription = null) },
                onClick = {
                    open = false
                    requestMissing()
                },
            )
        }
        entries.forEachIndexed { index, entry ->
            if (entry.isItemManagement && index > 0 && !entries[index - 1].isItemManagement) HorizontalDivider()
            val isFavorite = item.userData?.isFavorite == true
            val (label, icon) =
                when (entry) {
                    DetailMenuItem.GO_TO_SERIES -> stringResource(R.string.detail_go_to_series) to Icons.Filled.Tv
                    DetailMenuItem.GO_TO_SEASON -> goToSeasonWords(item).asString() to Icons.Filled.VideoLibrary
                    DetailMenuItem.ADD_TO_CHANNEL -> stringResource(R.string.channels_add_title) to Icons.Filled.AddToQueue
                    DetailMenuItem.FAVORITE ->
                        (
                            if (isFavorite) {
                                stringResource(
                                    R.string.detail_remove_from_favorites,
                                )
                            } else {
                                stringResource(R.string.detail_add_to_favorites)
                            }
                        ) to
                            (if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder)
                    DetailMenuItem.FILE_INFO -> stringResource(R.string.detail_file_info) to Icons.Filled.Info
                    DetailMenuItem.EDIT_METADATA -> stringResource(R.string.detail_edit_metadata) to Icons.Filled.Edit
                    DetailMenuItem.EDIT_ARTWORK -> stringResource(R.string.detail_edit_artwork) to Icons.Filled.Image
                    DetailMenuItem.REFRESH_METADATA -> stringResource(R.string.detail_refresh_metadata) to Icons.Filled.Refresh
                    DetailMenuItem.DELETE -> stringResource(R.string.common_delete) to Icons.Filled.Delete
                }
            DropdownMenuItem(
                text = { Text(label) },
                leadingIcon = { Icon(icon, contentDescription = null) },
                onClick = {
                    open = false
                    when (entry) {
                        DetailMenuItem.GO_TO_SERIES -> item.seriesId?.let { onOpenDetail(it, libraryName) }
                        DetailMenuItem.GO_TO_SEASON -> item.seasonId?.let { onOpenDetail(it, libraryName) }
                        DetailMenuItem.ADD_TO_CHANNEL -> ChannelTitle.of(item)?.let { editors?.channel?.invoke(it) }
                        DetailMenuItem.FAVORITE -> vm.toggleFavorite()
                        DetailMenuItem.FILE_INFO -> showFileInfo = true
                        DetailMenuItem.EDIT_METADATA -> editors?.metadata?.invoke(item)
                        DetailMenuItem.EDIT_ARTWORK -> editors?.artwork?.invoke(item)
                        DetailMenuItem.REFRESH_METADATA -> vm.refreshMetadata()
                        DetailMenuItem.DELETE -> showDeleteConfirm = true
                    }
                },
            )
        }
    }

    if (showFileInfo) {
        AlertDialog(
            onDismissRequest = { showFileInfo = false },
            confirmButton = { TextButton(onClick = { showFileInfo = false }) { Text(stringResource(R.string.common_ok)) } },
            title = { Text(stringResource(R.string.detail_file_info)) },
            text = { Text(state.mediaInfo?.path ?: item.path ?: stringResource(R.string.detail_path_unavailable)) },
        )
    }
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.detail_delete_item_title)) },
            text = { Text(stringResource(R.string.detail_delete_item_text)) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    vm.deleteItem()
                }) { Text(stringResource(R.string.common_delete), color = Color.Red) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun OverviewSection(item: BaseItemDto) {
    val clean = Formatting.stripUrls(item.overview ?: "")
    if (clean.isEmpty()) return
    var expanded by remember(item.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            clean,
            color = SashimiTextSecondary,
            fontSize = 15.sp,
            maxLines = if (expanded) 50 else 3,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(
            onClick = { expanded = !expanded },
            contentPadding =
                androidx.compose.foundation.layout
                    .PaddingValues(0.dp),
        ) {
            Text(
                stringResource(if (expanded) R.string.detail_show_less else R.string.detail_show_more),
                color = SashimiLink,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun SeasonsSection(
    state: DetailUiState,
    vm: DetailViewModel,
    onOpenDetail: (String, String?) -> Unit,
    libraryName: String?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.seasons.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.seasons.forEach { season ->
                    SeasonTab(
                        season = season,
                        selected = season.id == state.selectedSeasonId,
                        onClick = {
                            when (SeasonPage.onTabTap(season.id, state.selectedSeasonId)) {
                                SeasonTabTap.OPEN -> onOpenDetail(season.id, libraryName)
                                SeasonTabTap.SELECT -> vm.selectSeason(season.id)
                            }
                        },
                        onLongClick = { if (SeasonPage.canOpen(season.id)) onOpenDetail(season.id, libraryName) },
                    )
                }
            }
        }
        val contentError = state.contentError
        if (state.isLoadingEpisodes) {
            Box(Modifier.fillMaxWidth().height(120.dp), Alignment.Center) { CircularProgressIndicator() }
        } else if (contentError != null && state.episodes.isEmpty()) {
            CannotLoad(contentError.asString(), vm::retryContent, Modifier.fillMaxWidth().padding(vertical = 24.dp))
        } else if (state.episodes.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (state.isEpisode) R.string.detail_more_episodes_heading else R.string.detail_episodes_heading),
                    color = SashimiTextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                val online by ServiceLocator.networkMonitor.isOnline.collectAsStateWithLifecycle()
                if (state.isSeries && online && LocalItemServer.current.client.capabilities.downloads) {
                    BulkDownloadMenu(episodes = state.episodes, seriesId = state.item?.id, vm = vm)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.episodes.forEach { episode ->
                    EpisodeRow(
                        episode = episode,
                        isCurrent = episode.id == state.currentEpisodeId,
                        onClick = { onOpenDetail(episode.id, libraryName) },
                    )
                }
            }
        }
    }
}

/**
 * Bulk download menu on a series page (#68, parity with sashimi-apple#112):
 * the selected season (all, or unwatched, or the first N unwatched), the
 * whole series (unwatched regular episodes, or every episode) and "Keep next
 * episodes downloaded". Which episodes, and what gets skipped, is decided by
 * [BulkDownloadPlanner]; the quality / confirm / queue tail is
 * [dev.bitstorm.sashimi.ui.downloads.BulkDownloadFlow], shared with the
 * episode download menu.
 */
@Composable
private fun BulkDownloadMenu(
    episodes: List<BaseItemDto>,
    /** The show, for "Keep next episodes downloaded". */
    seriesId: String?,
    vm: DetailViewModel,
    /**
     * The season page's labeled "Download Season" button (#195): only the
     * season entries, no series-wide ones.
     */
    seasonOnly: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val server = LocalItemServer.current
    val manager = ServiceLocator.downloadManager
    val flow =
        dev.bitstorm.sashimi.ui.downloads
            .rememberBulkDownloadFlow(server.downloadServerId)
    var menuOpen by remember { mutableStateOf(false) }
    var keepNextOpen by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var showCustom by remember { mutableStateOf(false) }
    var customCount by remember { mutableStateOf("") }

    /** Season and series actions both choose from a fresh server list (#186). */
    val loadFailed = stringResource(R.string.detail_episodes_load_retry)

    fun stageFresh(select: (List<BaseItemDto>) -> List<BaseItemDto>) {
        scope.launch {
            loading = true
            val fresh = vm.bulkCandidates(BulkDownloadAction.SEASON)
            loading = false
            if (fresh == null) {
                flow.failed(loadFailed)
            } else {
                flow.stage(select(fresh))
            }
        }
    }

    fun choose(action: BulkDownloadAction) {
        menuOpen = false
        scope.launch {
            loading = true
            val fresh = vm.bulkCandidates(action)
            loading = false
            if (fresh == null) {
                flow.failed(loadFailed)
            } else {
                flow.stage(
                    BulkDownloadPlanner.select(action, fresh, manager.downloads.value, server.downloadServerId),
                    chosen = BulkDownloadPlanner.select(action, fresh, emptyList(), server.downloadServerId),
                )
            }
        }
    }

    if (loading) {
        Box(Modifier.size(48.dp), Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        }
    } else if (seasonOnly) {
        FilledTonalButton(onClick = { menuOpen = true }) {
            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                stringResource(BulkDownloadAction.SEASON.labelRes),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 6.dp),
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    } else {
        IconButton(onClick = { menuOpen = true }) {
            Icon(Icons.Filled.Download, contentDescription = stringResource(R.string.detail_download_episodes), tint = SashimiAccent)
        }
    }
    DropdownMenu(
        expanded = menuOpen,
        onDismissRequest = {
            menuOpen = false
            keepNextOpen = false
        },
    ) {
        if (keepNextOpen && seriesId != null && episodes.isNotEmpty()) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.downloads_keep_next), fontWeight = FontWeight.SemiBold) },
                onClick = { keepNextOpen = false },
            )
            HorizontalDivider()
            dev.bitstorm.sashimi.ui.downloads.KeepNextEpisodesMenuItems(flow, seriesId, episodes.first()) {
                menuOpen = false
                keepNextOpen = false
            }
            return@DropdownMenu
        }
        DropdownMenuItem(
            text = { Text(stringResource(BulkDownloadAction.SEASON.labelRes)) },
            onClick = { choose(BulkDownloadAction.SEASON) },
        )
        DropdownMenuItem(
            text = { Text(stringResource(BulkDownloadAction.SEASON_UNWATCHED.labelRes)) },
            onClick = { choose(BulkDownloadAction.SEASON_UNWATCHED) },
        )
        DropdownMenuItem(text = { Text(stringResource(R.string.detail_download_custom)) }, onClick = {
            menuOpen = false
            showCustom = true
        })
        if (seasonOnly) return@DropdownMenu
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(stringResource(BulkDownloadAction.SERIES_UNWATCHED.labelRes)) },
            onClick = { choose(BulkDownloadAction.SERIES_UNWATCHED) },
        )
        DropdownMenuItem(
            text = { Text(stringResource(BulkDownloadAction.SERIES.labelRes)) },
            onClick = { choose(BulkDownloadAction.SERIES) },
        )
        if (seriesId != null && episodes.isNotEmpty() && server.client.capabilities.keepNextEpisodes) {
            val keeping =
                dev.bitstorm.sashimi.ui.downloads
                    .keepNextCount(flow, seriesId)
            DropdownMenuItem(
                text = { Text(keepNextTitle(keeping).asString()) },
                leadingIcon = { Icon(Icons.Filled.Autorenew, contentDescription = null) },
                onClick = { keepNextOpen = true },
            )
        }
    }

    if (showCustom) {
        AlertDialog(
            onDismissRequest = { showCustom = false },
            title = { Text(stringResource(R.string.detail_download_unwatched_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.detail_download_unwatched_question), color = SashimiTextSecondary)
                    androidx.compose.material3.OutlinedTextField(
                        value = customCount,
                        onValueChange = { customCount = it.filter(Char::isDigit) },
                        singleLine = true,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val n = customCount.toIntOrNull() ?: 0
                    showCustom = false
                    customCount = ""
                    if (n > 0) {
                        stageFresh { fresh ->
                            BulkDownloadPlanner
                                .select(
                                    BulkDownloadAction.SEASON_UNWATCHED,
                                    fresh,
                                    manager.downloads.value,
                                    server.downloadServerId,
                                ).take(n)
                        }
                    }
                }) { Text(stringResource(R.string.common_ok)) }
            },
            dismissButton = { TextButton(onClick = { showCustom = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    dev.bitstorm.sashimi.ui.downloads
        .BulkDownloadDialogs(flow, server.downloadServerId, server.client)
}

/**
 * A season tab on a series or episode page. Selecting the already-selected
 * tab again (tap, or select on a D-pad) opens the season page, and so does a
 * long press on any tab (#195).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeasonTab(
    season: BaseItemDto,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val openSeason = stringResource(R.string.detail_open_season)
    Box(
        modifier =
            Modifier
                .heightIn(min = 32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected) SashimiAccent else SashimiCard)
                .combinedClickable(role = Role.Tab, onLongClickLabel = openSeason, onLongClick = onLongClick, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            seasonTitle(season).asString(),
            color = if (selected) Color.Black else Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/**
 * The season page (#195): poster, series name, "Season N · X episodes · Y of
 * X watched", the info row, then Play / Mark Season Watched / Download Season
 * / Series and the season's episodes. [SeasonPage] decides the rules.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeasonContent(
    state: DetailUiState,
    season: BaseItemDto,
    isCompact: Boolean,
    vm: DetailViewModel,
    onOpenDetail: (String, String?) -> Unit,
    libraryName: String?,
    onPlay: (Boolean) -> Unit,
    heroOwner: String,
    compactScroll: ScrollState,
) {
    val online by ServiceLocator.networkMonitor.isOnline.collectAsStateWithLifecycle()
    val episodes = state.episodes
    val target = SeasonPage.playTarget(episodes)
    val actions: @Composable () -> Unit = {
        // Wraps rather than scrolls, so Series is never pushed off-screen.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            SeasonPage.buttons(online, LocalItemServer.current.client.capabilities).forEach { button ->
                when (button) {
                    SeasonPageButton.PLAY ->
                        // Also without its episodes, still loading or failed: Play then asks the server for one.
                        Button(onClick = { onPlay(target?.fromBeginning == true) }) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                target?.words?.asString() ?: stringResource(R.string.common_play),
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                        }
                    SeasonPageButton.MARK_SEASON ->
                        SeasonWatchedButton(season = season, episodes = episodes, onConfirm = vm::setSeasonPlayed)
                    SeasonPageButton.DOWNLOAD_SEASON ->
                        if (episodes.isNotEmpty()) {
                            BulkDownloadMenu(episodes = episodes, seriesId = season.seriesId, vm = vm, seasonOnly = true)
                        }
                    SeasonPageButton.SERIES ->
                        season.seriesId?.let { seriesId ->
                            FilledTonalButton(onClick = { onOpenDetail(seriesId, libraryName) }) {
                                Icon(Icons.Filled.Tv, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(
                                    stringResource(R.string.detail_series),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                        }
                }
            }
        }
    }
    // The series hero sits behind the header like on the series page (#201):
    // above it, up under the top bar, on a phone; filling the page behind it
    // when wide (drawn by DetailScreen), with the text on the dark left side.
    if (isCompact) {
        Column(Modifier.fillMaxSize().verticalScroll(compactScroll)) {
            CompactHero(season, heroOwner)
            SeasonBody(
                state,
                season,
                isCompact,
                episodes,
                target,
                actions,
                onOpenDetail,
                libraryName,
                vm::retryContent,
                Modifier.offset(y = -CompactHeroOverlap).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            )
        }
    } else {
        SeasonBody(
            state,
            season,
            isCompact,
            episodes,
            target,
            actions,
            onOpenDetail,
            libraryName,
            vm::retryContent,
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = WideSideMargin, end = 24.dp, top = 8.dp, bottom = 24.dp),
        )
    }
}

@Composable
private fun SeasonBody(
    state: DetailUiState,
    season: BaseItemDto,
    isCompact: Boolean,
    episodes: List<BaseItemDto>,
    target: SeasonPlayTarget?,
    actions: @Composable () -> Unit,
    onOpenDetail: (String, String?) -> Unit,
    libraryName: String?,
    onRetry: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // No poster beside the title: the Spotlight picture behind is the art (owner, 2026-11-11).
        Column(Modifier.fillMaxWidth(if (isCompact) 1f else WIDE_TEXT_FRACTION), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    season.seriesName ?: seasonTitle(season).asString(),
                    color = SashimiTextPrimary,
                    fontSize = if (isCompact) 22.sp else 28.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (episodes.isEmpty()) seasonTitle(season).asString() else seasonSummary(season, episodes).asString(),
                    color = SashimiTextSecondary,
                    fontSize = 14.sp,
                )
                SeasonInfoRow(state, season)
            }
            actions()
        }
        Text(stringResource(R.string.detail_episodes_heading), color = SashimiTextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        val contentError = state.contentError
        if (state.isLoadingEpisodes && episodes.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(120.dp), Alignment.Center) { CircularProgressIndicator() }
        } else if (contentError != null && episodes.isEmpty()) {
            CannotLoad(contentError.asString(), onRetry, Modifier.fillMaxWidth().padding(vertical = 24.dp))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                episodes.forEach { episode ->
                    EpisodeRow(
                        episode = episode,
                        isCurrent = episode.id == target?.episode?.id,
                        onClick = { onOpenDetail(episode.id, libraryName) },
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    episode: BaseItemDto,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(if (isCurrent) SashimiCard else Color.Transparent)
                .clickable(onClick = onClick)
                .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .width(120.dp)
                .height(68.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(SashimiCard),
        ) {
            AsyncImage(
                model = LocalImageUrls.current.primary(episode, rememberImageWidth(120.dp, 68.dp, ImageSizing.LANDSCAPE_ASPECT)),
                contentDescription = episode.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (episode.userData?.played == true) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = stringResource(R.string.detail_watched),
                    tint = WatchedGreen,
                    modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(14.dp),
                )
            }
            if (episode.progressPercent > 0) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(episode.progressPercent.toFloat().coerceIn(0f, 1f))
                        .height(3.dp)
                        .background(SashimiAccent),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            val epNum = episode.indexNumber
            val aired = Formatting.shortAirDate(episode.premiereDate)
            if (epNum != null) {
                Row {
                    Text(episodeLetters().episode(epNum), color = SashimiAccent, fontSize = 12.sp)
                    if (aired != null) Text(" • $aired", color = SashimiTextTertiary, fontSize = 12.sp)
                }
            }
            Text(
                episode.name,
                color = SashimiTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            episode.runTimeTicks?.let {
                Text(Formatting.runtime(it).asString(), color = SashimiTextTertiary, fontSize = 12.sp)
            }
        }
    }
}

/**
 * Actors first, then crew, each tappable through to the person's filmography.
 * Crew used to be dropped entirely; sashimi-apple keeps them behind the actors.
 */
@Composable
private fun CastSection(item: BaseItemDto) {
    val people = CastOrdering.sortedForDisplay(item.people.orEmpty())
    if (people.isEmpty()) return
    val hasCrew = people.any { !CastOrdering.isCast(it) }
    val openPerson = LocalOpenPerson.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(if (hasCrew) R.string.detail_cast_and_crew else R.string.detail_cast),
            color = SashimiTextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            people.forEach { person -> CastCard(person, onClick = openPerson?.let { { it(person) } }) }
        }
    }
}

@Composable
private fun CastCard(
    person: PersonInfo,
    onClick: (() -> Unit)?,
) {
    val showFilmography = stringResource(R.string.detail_show_filmography)
    Column(
        modifier =
            Modifier
                .width(80.dp)
                .clip(RoundedCornerShape(8.dp))
                .then(
                    if (onClick == null) {
                        Modifier
                    } else {
                        Modifier.clickable(role = Role.Button, onClickLabel = showFilmography, onClick = onClick)
                    },
                ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(70.dp).clip(CircleShape).background(SashimiCard)) {
            if (person.primaryImageTag != null) {
                AsyncImage(
                    model = LocalImageUrls.current.person(person, rememberImageWidth(70.dp)),
                    contentDescription = person.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Text(
            person.name,
            color = SashimiTextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
        person.roleLine?.asString()?.let {
            Text(it, color = SashimiTextTertiary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * "More Like This" (#253): the server's similar titles as poster cards, last
 * on a movie or series page. Absent when there are none (or the call failed).
 * A card opens that title's detail; long-press gives the usual card menu,
 * except on a page pinned to another server, whose items that menu (bound to
 * the active server's client) cannot act on.
 */
@Composable
private fun SimilarSection(
    similar: List<BaseItemDto>,
    vm: DetailViewModel,
    onOpenDetail: (String, String?) -> Unit,
) {
    if (similar.isEmpty()) return
    val onActiveServer = LocalItemServer.current.client === ServiceLocator.client
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.detail_more_like_this), color = SashimiTextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(similar, key = { it.id }) { title ->
                // A similar title may sit in another library, so no libraryName.
                val open = { onOpenDetail(title.id, null) }
                if (onActiveServer) {
                    ContextMenuBox(item = title, onClick = open, onAction = vm::refreshSimilar) {
                        PosterCard(item = title, width = SimilarCardWidth)
                    }
                } else {
                    PosterCard(
                        item = title,
                        width = SimilarCardWidth,
                        modifier = Modifier.clickable(role = Role.Button, onClick = open),
                    )
                }
            }
        }
    }
}

private val SimilarCardWidth = 110.dp
