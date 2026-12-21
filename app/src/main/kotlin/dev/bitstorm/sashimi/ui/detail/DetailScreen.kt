package dev.bitstorm.sashimi.ui.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.detail.DetailActions
import dev.bitstorm.sashimi.core.detail.DetailMenuItem
import dev.bitstorm.sashimi.core.detail.DetailRowButton
import dev.bitstorm.sashimi.core.detail.SeasonPage
import dev.bitstorm.sashimi.core.detail.SeasonPageButton
import dev.bitstorm.sashimi.core.detail.SeasonPlayTarget
import dev.bitstorm.sashimi.core.detail.SeasonTabTap
import dev.bitstorm.sashimi.core.detail.SimilarTitles
import dev.bitstorm.sashimi.core.downloads.BulkDownloadAction
import dev.bitstorm.sashimi.core.downloads.BulkDownloadPlanner
import dev.bitstorm.sashimi.core.downloads.KeepNextEpisodesOption
import dev.bitstorm.sashimi.core.herotrailer.HeroTrailerPolicy
import dev.bitstorm.sashimi.core.model.BackdropFade
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ImageSizing
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.PersonInfo
import dev.bitstorm.sashimi.core.model.SeriesStatusBadge
import dev.bitstorm.sashimi.core.model.cleanedYouTubeTitle
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.person.CastOrdering
import dev.bitstorm.sashimi.core.person.ServerMediaGrouping
import dev.bitstorm.sashimi.core.person.displayRole
import dev.bitstorm.sashimi.core.playback.AudioLanguageSummary
import dev.bitstorm.sashimi.core.seerr.SeerrTarget
import dev.bitstorm.sashimi.core.seerr.SeerrTitle
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.herotrailer.HeroTrailerBackdrop
import dev.bitstorm.sashimi.herotrailer.rememberHeroTrailerOwner
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.components.ContextMenuBox
import dev.bitstorm.sashimi.ui.components.PosterCard
import dev.bitstorm.sashimi.ui.components.SpotlightBottomFade
import dev.bitstorm.sashimi.ui.components.SpotlightTopScrim
import dev.bitstorm.sashimi.ui.components.SpotlightWashes
import dev.bitstorm.sashimi.ui.components.isYouTube
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.PersonRoute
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
import dev.bitstorm.sashimi.ui.util.rememberImageWidth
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
    /** A Seerr title's request page ("Request Missing Seasons" on a library show). */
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
    androidx.compose.runtime.LaunchedEffect(state.error) {
        state.error?.let {
            snackbar.showSnackbar(it)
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

    val openPerson: (PersonInfo) -> Unit = { person ->
        item?.let { current -> onOpenPerson(personRoute(person, current, serverId ?: activeServerId)) }
    }

    val onPlayMain: (Boolean) -> Unit = { fromBeginning ->
        vm.playTargetId()?.let { onPlay(it, fromBeginning) }
    }
    val onTrailer: () -> Unit = {
        scope.launch { vm.firstLocalTrailerId()?.let { onPlayTrailer(it) } }
    }

    // "Request Missing Seasons" (Apple SeerrMissingSeasonsOffer): asks Seerr once
    // per show on the active server, and only with a Seerr account.
    val seerrUser by ServiceLocator.seerr.state.collectAsStateWithLifecycle()
    val missingSeasons by androidx.compose.runtime.produceState<SeerrTarget?>(null, item?.id, seerrUser.user?.id, serverId) {
        val show = item
        value = if (show != null && serverId == null) SeerrTitle.missingSeasonsTarget(show, ServiceLocator.seerr) else null
    }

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
                            Box(Modifier.fillMaxSize(), Alignment.Center) {
                                Text("Could not load item.", color = SashimiTextSecondary)
                            }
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
    val client: JellyfinClient,
)

private val LocalItemServer = staticCompositionLocalOf { ItemServer(null, ServiceLocator.client) }

private val LocalOpenPerson = staticCompositionLocalOf<(PersonInfo) -> Unit> { {} }

private val LocalListsAvailable = staticCompositionLocalOf { false }

/** Opens the request page for a library show's missing seasons; null when there are none. */
private val LocalMissingSeasons = androidx.compose.runtime.compositionLocalOf<(() -> Unit)?> { null }

private val LocalDetailSnackbar = staticCompositionLocalOf<SnackbarHostState?> { null }

private fun personRoute(
    person: PersonInfo,
    item: BaseItemDto,
    originServerId: String?,
): PersonRoute {
    // Don't list the title the user came from as "something else they're in".
    // For an episode that is its series (the filmography lists movies and shows).
    val isTitle = item.type == ItemType.MOVIE || item.type == ItemType.SERIES
    return PersonRoute(
        personId = person.id,
        name = person.name,
        role = person.role,
        type = person.type,
        primaryImageTag = person.primaryImageTag,
        originServerId = originServerId,
        excludeItemId = if (isTitle) item.id else item.seriesId,
        excludeTitleKey = if (isTitle) ServerMediaGrouping.titleKey(item) else null,
    )
}

@Composable
private fun ServerUnavailable(onBack: () -> Unit) {
    Scaffold(topBar = { BackTopBar(title = "", onBack = onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Unable to Open Title", color = SashimiTextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "The saved session for this server is unavailable. Reconnect it in Settings, then try again.",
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
                    modifier = Modifier.fillMaxSize().then(if (posterFallback) Modifier.blur(28.dp) else Modifier),
                )
                if (posterFallback) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)))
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
    Box(Modifier.fillMaxSize()) {
        HeroTrailerBackdrop(heroOwner, Modifier.matchParentSize()) { fade ->
            Box(Modifier.matchParentSize().then(fade)) {
                AsyncImage(
                    model = LocalImageUrls.current.detailBackdrop(item, false, rememberImageWidth(screenWidth())),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    // A portrait poster blown up to the page is mush: blur and darken it, as on a phone.
                    modifier = Modifier.fillMaxSize().then(if (posterFallback) Modifier.blur(28.dp) else Modifier),
                )
                if (posterFallback) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)))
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
 * True when the item has no landscape backdrop, so `ItemImages.detailBackdrop`
 * falls back to its portrait poster.
 */
private fun isPosterFallback(item: BaseItemDto): Boolean =
    item.type != ItemType.EPISODE &&
        item.type != ItemType.SEASON &&
        item.backdropImageTags?.isNotEmpty() != true &&
        !(item.parentBackdropImageTags?.isNotEmpty() == true && item.seriesId != null)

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

@Composable
private fun TitleBlock(
    item: BaseItemDto,
    yt: Boolean,
    isCompact: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when (item.type) {
            ItemType.EPISODE -> {
                val seriesName = item.seriesName
                // iOS parity: render the parent series' Logo image above the episode
                // title, falling back to the (cleaned) series name text. YouTube
                // channel episodes keep the plain text (they have no logo).
                val seriesId = item.seriesId
                val seriesNameText: @Composable () -> Unit = {
                    if (seriesName != null) {
                        Text(
                            if (yt) seriesName.cleanedYouTubeTitle() else seriesName,
                            color = SashimiTextSecondary,
                            fontSize = 13.sp,
                        )
                    }
                }
                if (!yt && seriesId != null) {
                    LogoImage(
                        logoUrl = LocalImageUrls.current.seriesLogo(item, rememberImageWidth(250.dp)),
                        fallback = seriesNameText,
                        modifier = Modifier.heightIn(max = 60.dp).widthIn(max = 250.dp),
                    )
                } else {
                    seriesNameText()
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val s = item.parentIndexNumber
                    val e = item.indexNumber
                    if (!yt && s != null && e != null) {
                        Text("S$s:E$e", color = SashimiTextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("•", color = SashimiTextTertiary, fontSize = 22.sp)
                    }
                    Text(
                        item.name,
                        color = SashimiTextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            else ->
                LogoOrTitle(item, yt, isCompact)
        }
    }
}

@Composable
private fun LogoOrTitle(
    item: BaseItemDto,
    yt: Boolean,
    isCompact: Boolean,
) {
    val ytSeries = yt && item.type == ItemType.SERIES
    // iOS parity: render the item's server Logo image as the title, falling back
    // to the bold text title on a missing/failed logo. YouTube channels have no
    // logos, so they show the cleaned channel title: centered under the banner
    // avatar on compact, and inline beside a small circular avatar on expanded
    // (iPad seriesHeaderSection).
    if (ytSeries) {
        val cleaned = item.name.cleanedYouTubeTitle()
        if (isCompact) {
            Text(
                cleaned,
                color = SashimiTextPrimary,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AsyncImage(
                    model = LocalImageUrls.current.primary(item, rememberImageWidth(50.dp)),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(50.dp).clip(CircleShape).background(SashimiCard),
                )
                Text(
                    cleaned,
                    color = SashimiTextPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        return
    }
    val titleText: @Composable () -> Unit = {
        Text(
            item.name,
            color = SashimiTextPrimary,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
    LogoImage(
        logoUrl = LocalImageUrls.current.logo(item, rememberImageWidth(300.dp)),
        fallback = titleText,
        modifier = Modifier.heightIn(max = 100.dp).widthIn(max = 300.dp),
    )
}

/**
 * iOS parity: shows a server Logo image (left-aligned, aspect-fit within the
 * given max bounds) and falls back to [fallback] text when there is no logo URL
 * or Coil fails to load it (e.g. the server has no Logo for this item).
 */
@Composable
private fun LogoImage(
    logoUrl: String?,
    fallback: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (logoUrl == null) {
        fallback()
        return
    }
    var failed by remember(logoUrl) { mutableStateOf(false) }
    if (failed) {
        fallback()
        return
    }
    AsyncImage(
        model = logoUrl,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        alignment = Alignment.CenterStart,
        modifier = modifier,
        onState = { s -> if (s is AsyncImagePainter.State.Error) failed = true },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetadataRow(item: BaseItemDto) {
    val parts = Formatting.detailMetadata(item)
    val use24Hour by ServiceLocator.appSettings.use24HourTime.collectAsStateWithLifecycle()
    val endsAt = item.runTimeTicks?.let { Formatting.endsAt(it, use24Hour) }

    if (parts.isNotEmpty() || endsAt != null) {
        // FlowRow: at a large font scale a plain Row squeezed "Ends at" into a
        // one-word-per-line column at the right edge; now it drops to its own line.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (parts.isNotEmpty()) {
                Text(parts.joinToString(" • "), color = SashimiTextSecondary, fontSize = 13.sp)
            }
            if (endsAt != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (parts.isNotEmpty()) Text("•", color = SashimiTextSecondary, fontSize = 13.sp)
                    Text(endsAt, color = SashimiAccent, fontSize = 13.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RatingsAndMedia(
    state: DetailUiState,
    item: BaseItemDto,
) {
    // FlowRow so the chips wrap on a narrow phone instead of squeezing the last one.
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val community = item.communityRating ?: state.seriesCommunityRating
        val critic = item.criticRating ?: state.seriesCriticRating
        // TMDb community rating: the brand logo (colored, untinted) + score. Port
        // of PhoneDetailView.ratingsRow.
        if (community != null && community > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.tmdb_logo),
                    contentDescription = "TMDb",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.height(16.dp),
                )
                Text("%.1f".format(community), color = SashimiTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (critic != null) {
            Text("🍅 $critic%", color = SashimiTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        if (!state.isSeries) {
            state.mediaInfo?.let { info ->
                info.videoResolution?.let { MediaBadge(it) }
                info.videoCodec?.let { MediaBadge(Formatting.codec(it)) }
                val ac = info.audioCodec
                val ch = info.audioChannels
                if (ac != null && ch != null) AudioBadge(codec = ac, channels = ch)
                // The language that will play, "+N" other languages (#219).
                val preferredAudio by ServiceLocator.appSettings.preferredAudioLanguage.collectAsStateWithLifecycle()
                AudioLanguageSummary.of(info.audioStreams, preferredAudio)?.let { MediaBadge(it.label()) }
            }
        }
        SeriesStatusBadge.from(item, state.seriesStatus)?.let { StatusBadge(it) }
    }
}

private val StatusContinuing = Color(0xFF3FBF7F)
private val StatusEnded = Color(0xFFB8B6C4)
private val StatusUpcoming = Color(0xFF5CADE6)

/**
 * Show-status badge at the end of the info row (series, season, episode): the word
 * in the status colour on that colour at 14% alpha. A rounded rectangle with the
 * same shape, text size/weight, padding and 1dp white (30%) border as the
 * neighbouring MediaBadge (#195, #222).
 */
@Composable
private fun StatusBadge(badge: SeriesStatusBadge) {
    val color =
        when (badge.kind) {
            SeriesStatusBadge.Kind.CONTINUING -> StatusContinuing
            SeriesStatusBadge.Kind.ENDED -> StatusEnded
            SeriesStatusBadge.Kind.UPCOMING -> StatusUpcoming
        }
    Text(
        badge.label,
        color = color,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier =
            Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(color.copy(alpha = 0.14f))
                .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/** Maps an audio codec to its Dolby/DTS wordmark drawable. Port of audioCodecLogoName. */
private fun audioLogoRes(codec: String): Int? =
    when (codec.uppercase(java.util.Locale.US)) {
        "AC3" -> R.drawable.dolby_digital
        "EAC3" -> R.drawable.dolby_digital_plus
        "TRUEHD" -> R.drawable.dolby_truehd
        "DTS", "DCA" -> R.drawable.dts
        else -> null
    }

/**
 * Audio pill: the real Dolby/DTS wordmark + channel string where the codec maps,
 * else a plain text badge. Port of PhoneDetailView.audioInfoBadge. The wordmarks
 * are forced white so the black-on-transparent Dolby TrueHD art stays visible on
 * the dark card (iOS renders it untinted and so shows it dark).
 */
@Composable
private fun AudioBadge(
    codec: String,
    channels: Int,
) {
    val logo = audioLogoRes(codec)
    if (logo == null) {
        MediaBadge("${Formatting.codec(codec)} ${Formatting.channels(channels)}")
        return
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(SashimiCard)
                .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Image(
            painter = painterResource(logo),
            contentDescription = codec,
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(Color.White),
            modifier = Modifier.height(10.dp),
        )
        Text(Formatting.channels(channels), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MediaBadge(text: String) {
    Text(
        text,
        color = Color.White,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier =
            Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(SashimiCard)
                .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun GenresCert(item: BaseItemDto) {
    val cert = item.officialRating
    val genres = item.genres?.take(3)?.joinToString(" • ")
    if (cert != null || !genres.isNullOrEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (cert != null) {
                Text(
                    cert,
                    color = SashimiTextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(SashimiCard).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (!genres.isNullOrEmpty()) {
                Text(genres, color = SashimiTextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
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
            onResult = { message -> scope.launch { snackbar?.showSnackbar(message) } },
        )
    }
    // Wraps rather than scrolls, so every button stays visible on a narrow phone.
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        DetailActions.mainRow(item, online, hasStartOver, listsAvailable).forEach { button ->
            when (button) {
                // Play/Resume: prominent, fixed size so its label never wraps or shrinks.
                DetailRowButton.PLAY ->
                    Button(onClick = { onPlay(false) }) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(playButtonLabel(state, item), maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 4.dp))
                    }
                // A series starts its next episode over.
                DetailRowButton.START_OVER ->
                    FilledTonalIconButton(onClick = { onPlay(true) }) {
                        Icon(Icons.Filled.Replay, contentDescription = "Start Over", modifier = Modifier.size(20.dp))
                    }
                // Only when a local trailer exists, played inline.
                DetailRowButton.TRAILER ->
                    FilledTonalIconButton(onClick = onTrailer) {
                        Icon(Icons.Filled.Movie, contentDescription = "Trailer", modifier = Modifier.size(20.dp))
                    }
                // A plain toggle for this item only.
                DetailRowButton.WATCHED ->
                    FilledTonalIconButton(onClick = vm::toggleWatched) {
                        Icon(
                            if (state.isWatched) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                            contentDescription = "Watched",
                            tint = if (state.isWatched) SashimiAccent else SashimiTextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                // Movies: a single-item download. Episodes: the episode download
                // menu (#181) online, the single-item button offline.
                DetailRowButton.DOWNLOAD ->
                    if (item.type == ItemType.EPISODE && online) {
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
                        Icon(Icons.Filled.Shuffle, contentDescription = "Shuffle", modifier = Modifier.size(20.dp))
                    }
                // Right before More, never inside it (owner decision, 2026-10-27).
                DetailRowButton.ADD_TO_LIST ->
                    FilledTonalIconButton(onClick = { addingToList = true }) {
                        Icon(
                            Icons.AutoMirrored.Filled.PlaylistAdd,
                            contentDescription = "Add to List",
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

    val entries = DetailActions.moreMenu(item, online, isAdmin)
    val requestMissing = LocalMissingSeasons.current
    if (entries.isEmpty() && requestMissing == null) return

    FilledTonalIconButton(onClick = { open = true }) {
        Icon(Icons.Filled.MoreVert, contentDescription = "More", modifier = Modifier.size(20.dp))
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        if (requestMissing != null) {
            DropdownMenuItem(
                text = { Text("Request Missing Seasons") },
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
                    DetailMenuItem.GO_TO_SERIES -> "Go to Series" to Icons.Filled.Tv
                    DetailMenuItem.GO_TO_SEASON -> DetailActions.goToSeasonLabel(item) to Icons.Filled.VideoLibrary
                    DetailMenuItem.FAVORITE ->
                        (if (isFavorite) "Remove from Favorites" else "Add to Favorites") to
                            (if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder)
                    DetailMenuItem.FILE_INFO -> "File Info" to Icons.Filled.Info
                    DetailMenuItem.REFRESH_METADATA -> "Refresh Metadata" to Icons.Filled.Refresh
                    DetailMenuItem.DELETE -> "Delete" to Icons.Filled.Delete
                }
            DropdownMenuItem(
                text = { Text(label) },
                leadingIcon = { Icon(icon, contentDescription = null) },
                onClick = {
                    open = false
                    when (entry) {
                        DetailMenuItem.GO_TO_SERIES -> item.seriesId?.let { onOpenDetail(it, libraryName) }
                        DetailMenuItem.GO_TO_SEASON -> item.seasonId?.let { onOpenDetail(it, libraryName) }
                        DetailMenuItem.FAVORITE -> vm.toggleFavorite()
                        DetailMenuItem.FILE_INFO -> showFileInfo = true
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
            confirmButton = { TextButton(onClick = { showFileInfo = false }) { Text("OK") } },
            title = { Text("File Info") },
            text = { Text(state.mediaInfo?.path ?: item.path ?: "Path not available") },
        )
    }
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Item") },
            text = { Text("Are you sure you want to delete this item? This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    vm.deleteItem()
                }) { Text("Delete", color = Color.Red) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } },
        )
    }
}

private fun playButtonLabel(
    state: DetailUiState,
    item: BaseItemDto,
): String =
    when {
        state.isSeries -> {
            val next = state.nextEpisode
            if (next != null) {
                val progress = (next.userData?.playbackPositionTicks ?: 0) > 0
                val verb = if (progress) "Resume" else "Play"
                val s = next.parentIndexNumber
                val e = next.indexNumber
                if (s != null && e != null) "$verb S$s:E$e" else verb
            } else {
                "Play"
            }
        }
        else -> if (state.hasProgress) "Resume" else "Play"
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
            Text(if (expanded) "Show Less" else "Show More", color = SashimiLink, fontSize = 13.sp)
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
            ContentError(contentError, vm::retryContent)
        } else if (state.episodes.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (state.isEpisode) "More Episodes" else "Episodes",
                    color = SashimiTextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                val online by ServiceLocator.networkMonitor.isOnline.collectAsStateWithLifecycle()
                if (state.isSeries && online) {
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

/** The seasons or episodes did not load: say so where they would be, with a retry. */
@Composable
private fun ContentError(
    message: String,
    onRetry: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = SashimiTextSecondary)
        TextButton(onClick = onRetry) { Text("Try Again", color = SashimiAccent) }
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
    fun stageFresh(select: (List<BaseItemDto>) -> List<BaseItemDto>) {
        scope.launch {
            loading = true
            val fresh = vm.bulkCandidates(BulkDownloadAction.SEASON)
            loading = false
            if (fresh == null) {
                flow.failed("Couldn't load the episodes. Check your connection and try again.")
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
                flow.failed("Couldn't load the episodes. Check your connection and try again.")
            } else {
                flow.stage(BulkDownloadPlanner.select(action, fresh, manager.downloads.value, server.downloadServerId))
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
            Text(BulkDownloadAction.SEASON.label, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 6.dp))
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    } else {
        IconButton(onClick = { menuOpen = true }) {
            Icon(Icons.Filled.Download, contentDescription = "Download episodes", tint = SashimiAccent)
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
                text = { Text("Keep Next Episodes Downloaded", fontWeight = FontWeight.SemiBold) },
                onClick = { keepNextOpen = false },
            )
            HorizontalDivider()
            dev.bitstorm.sashimi.ui.downloads.KeepNextEpisodesMenuItems(flow, seriesId, episodes.first()) {
                menuOpen = false
                keepNextOpen = false
            }
            return@DropdownMenu
        }
        DropdownMenuItem(text = { Text(BulkDownloadAction.SEASON.label) }, onClick = { choose(BulkDownloadAction.SEASON) })
        DropdownMenuItem(
            text = { Text(BulkDownloadAction.SEASON_UNWATCHED.label) },
            onClick = { choose(BulkDownloadAction.SEASON_UNWATCHED) },
        )
        DropdownMenuItem(text = { Text("Custom…") }, onClick = {
            menuOpen = false
            showCustom = true
        })
        if (seasonOnly) return@DropdownMenu
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(BulkDownloadAction.SERIES_UNWATCHED.label) },
            onClick = { choose(BulkDownloadAction.SERIES_UNWATCHED) },
        )
        DropdownMenuItem(text = { Text(BulkDownloadAction.SERIES.label) }, onClick = { choose(BulkDownloadAction.SERIES) })
        if (seriesId != null && episodes.isNotEmpty()) {
            val keeping =
                dev.bitstorm.sashimi.ui.downloads
                    .keepNextCount(flow, seriesId)
            DropdownMenuItem(
                text = { Text(KeepNextEpisodesOption.menuTitle(keeping)) },
                leadingIcon = { Icon(Icons.Filled.Autorenew, contentDescription = null) },
                onClick = { keepNextOpen = true },
            )
        }
    }

    if (showCustom) {
        AlertDialog(
            onDismissRequest = { showCustom = false },
            title = { Text("Download Unwatched Episodes") },
            text = {
                Column {
                    Text("How many unwatched episodes would you like to download?", color = SashimiTextSecondary)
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
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showCustom = false }) { Text("Cancel") } },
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
    Box(
        modifier =
            Modifier
                .heightIn(min = 32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected) SashimiAccent else SashimiCard)
                .combinedClickable(role = Role.Tab, onLongClickLabel = "Open season", onLongClick = onLongClick, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(season.name, color = if (selected) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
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
            SeasonPage.buttons(online).forEach { button ->
                when (button) {
                    SeasonPageButton.PLAY ->
                        Button(onClick = { onPlay(target?.fromBeginning == true) }, enabled = target != null) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(target?.label ?: "Play", maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 4.dp))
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
                                Text("Series", maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 6.dp))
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
                    season.seriesName ?: season.name,
                    color = SashimiTextPrimary,
                    fontSize = if (isCompact) 22.sp else 28.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (episodes.isEmpty()) season.name else SeasonPage.subtitle(season, episodes),
                    color = SashimiTextSecondary,
                    fontSize = 14.sp,
                )
                SeasonInfoRow(state, season)
            }
            actions()
        }
        Text("Episodes", color = SashimiTextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        val contentError = state.contentError
        if (state.isLoadingEpisodes && episodes.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(120.dp), Alignment.Center) { CircularProgressIndicator() }
        } else if (contentError != null && episodes.isEmpty()) {
            ContentError(contentError, onRetry)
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

/** "2026 · TV-MA · [Continuing]" for the season page. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeasonInfoRow(
    state: DetailUiState,
    season: BaseItemDto,
) {
    val parts =
        listOfNotNull(
            (season.productionYear ?: season.premiereDate?.take(4)?.toIntOrNull())?.toString(),
            season.officialRating ?: state.seriesOfficialRating,
        )
    val badge = SeriesStatusBadge.from(season, state.seriesStatus)
    if (parts.isEmpty() && badge == null) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (parts.isNotEmpty()) Text(parts.joinToString(" · "), color = SashimiTextSecondary, fontSize = 13.sp)
        badge?.let { StatusBadge(it) }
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
                    contentDescription = "Watched",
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
                    Text("E$epNum", color = SashimiAccent, fontSize = 12.sp)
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
                Text(Formatting.runtime(it), color = SashimiTextTertiary, fontSize = 12.sp)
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
        Text(if (hasCrew) "Cast & Crew" else "Cast", color = SashimiTextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            people.forEach { person -> CastCard(person, onClick = { openPerson(person) }) }
        }
    }
}

@Composable
private fun CastCard(
    person: PersonInfo,
    onClick: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .width(80.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClickLabel = "Show filmography", onClick = onClick),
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
        person.displayRole?.let {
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
        Text(SimilarTitles.TITLE, color = SashimiTextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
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

/** The window width, for full-width pictures sized before layout. */
@Composable
private fun screenWidth(): Dp =
    with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.width
            .toDp()
    }
