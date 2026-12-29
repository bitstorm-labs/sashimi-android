package dev.bitstorm.sashimi.ui.tv.detail

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddToQueue
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoveToInbox
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.ChannelTitle
import dev.bitstorm.sashimi.core.detail.DetailActions
import dev.bitstorm.sashimi.core.detail.DetailMenuItem
import dev.bitstorm.sashimi.core.herotrailer.HeroTrailerPolicy
import dev.bitstorm.sashimi.core.lists.AddToListTarget
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.seerr.SeerrTarget
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.server.ServerCapabilities
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.herotrailer.HeroTrailerBackdrop
import dev.bitstorm.sashimi.herotrailer.rememberHeroTrailerOwner
import dev.bitstorm.sashimi.themesong.ThemeSongVisitEffect
import dev.bitstorm.sashimi.ui.components.isYouTube
import dev.bitstorm.sashimi.ui.detail.DetailViewModel
import dev.bitstorm.sashimi.ui.detail.goToSeasonWords
import dev.bitstorm.sashimi.ui.detail.isOnActiveServer
import dev.bitstorm.sashimi.ui.detail.isPosterFallback
import dev.bitstorm.sashimi.ui.detail.personRoute
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.PersonRoute
import dev.bitstorm.sashimi.ui.nav.PlayerRoute
import dev.bitstorm.sashimi.ui.requests.rememberMissingSeasons
import dev.bitstorm.sashimi.ui.tv.channels.TvChannelsPanel
import dev.bitstorm.sashimi.ui.tv.components.TvServerUnavailable
import dev.bitstorm.sashimi.ui.tv.components.TvToast
import dev.bitstorm.sashimi.ui.tv.components.rememberTvItemMenu
import dev.bitstorm.sashimi.ui.tv.components.rememberTvSlowOpen
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.lists.TvAddToListPanel
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.ImageUrls
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.blurUnless
import dev.bitstorm.sashimi.ui.util.posterScrim
import dev.bitstorm.sashimi.ui.util.rememberImageWidth
import dev.bitstorm.sashimi.ui.util.rememberIsLowOnMemory
import dev.bitstorm.sashimi.ui.util.uiText

/** A title's page on a TV: the phone's view model, with a layout for a remote. */
@Composable
fun TvDetailScreen(
    route: DetailRoute,
    onBack: () -> Unit,
    onOpen: (DetailRoute) -> Unit,
    onOpenPerson: (PersonRoute) -> Unit,
    onPlay: (PlayerRoute) -> Unit,
    onOpenSeerrTarget: (SeerrTarget) -> Unit,
    clientForServer: (String) -> MediaServerClient? = ServiceLocator::clientForServer,
) {
    // As on the phone, a title from another saved server is read through that server's own client.
    val serverId = route.serverId
    val pinned = remember(serverId) { serverId?.let(clientForServer) }
    if (serverId != null && pinned == null) {
        TvServerUnavailable(onBack)
        return
    }
    val images = remember(pinned) { pinned?.let { client -> ImageUrlBuilder { client } } ?: ImageUrls }
    val activeServerId by ServiceLocator.session.activeServerId.collectAsStateWithLifecycle()
    val vm: DetailViewModel =
        viewModel(factory = DetailViewModel.Factory(route.itemId, pinned ?: ServiceLocator.client, serverId ?: activeServerId))
    val state by vm.state.collectAsStateWithLifecycle()
    val preferredAudio by ServiceLocator.appSettings.preferredAudioLanguage.collectAsStateWithLifecycle()
    val use24Hour by ServiceLocator.appSettings.use24HourTime.collectAsStateWithLifecycle()
    val isAdmin by ServiceLocator.adminGate.isAdmin.collectAsStateWithLifecycle()
    val mayManageChannels by ServiceLocator.channelManagement.isOffered.collectAsStateWithLifecycle()
    val open = rememberTvSlowOpen()
    val context = LocalContext.current

    LaunchedEffect(state.deleted) { if (state.deleted) onBack() }
    LaunchedEffect(state.error) {
        state.error?.let {
            // Without a title, the page itself says why.
            if (state.item != null) TvToast.show(context, it.resolve(context.resources), isFailure = true)
            vm.consumeError()
        }
    }
    LifecycleResumeEffect(vm) {
        vm.onScreenResumed()
        onPauseOrDispose {}
    }

    val capabilities = (pinned ?: ServiceLocator.client).capabilities
    val item = state.item
    val isVideoChannel = isYouTube(route.libraryName, item?.path)
    ThemeSongVisitEffect(item, serverId = serverId?.takeIf { it != activeServerId }, isCompact = false)
    val trailerOwner =
        rememberHeroTrailerOwner(
            item,
            serverId = serverId,
            isCompact = false,
            hasTrailerLayer = HeroTrailerPolicy.hasTrailerLayer(item, isVideoChannel),
        )

    fun play(
        itemId: String,
        fromBeginning: Boolean,
    ) = onPlay(PlayerRoute(itemId = itemId, startFromBeginning = fromBeginning, serverId = serverId))

    val missingSeasons = rememberMissingSeasons(item, isOnActiveServer(serverId, activeServerId))
    // The card menu speaks to the active server, so another server's cards have none.
    val cardMenu = rememberTvItemMenu(onPlay = ::play, onChanged = { vm.reload() })
    // Read so that the menu's rows are in the language of the moment.
    LocalConfiguration.current
    val resources = LocalContext.current.resources
    val actions =
        TvDetailActions(
            onPlay = { fromBeginning ->
                open { vm.playTarget()?.let { { play(it.itemId, fromBeginning || it.fromBeginning) } } }
            },
            onPlayItem = { play(it.id, fromBeginning = false) },
            onTrailer = {
                open {
                    vm.firstLocalTrailerId()?.let { { onPlay(PlayerRoute(itemId = it, trailerItemId = it, serverId = serverId)) } }
                }
            },
            onShuffle = { open { vm.randomEpisode()?.let { { onOpen(DetailRoute(it.id, route.libraryName, serverId)) } } } },
            onToggleWatched = vm::toggleWatched,
            onSetSeasonPlayed = vm::setSeasonPlayed,
            onSelectSeason = vm::selectSeason,
            onOpen = { onOpen(DetailRoute(it, route.libraryName, serverId)) },
            onOpenPerson = { person ->
                if (capabilities.personPages) item?.let { onOpenPerson(personRoute(person, it, serverId ?: activeServerId)) }
            },
            onRetry = vm::retryContent,
            onBack = onBack,
            onDelete = vm::deleteItem,
            moreRows = { title, prompts ->
                tvMoreRows(
                    resources,
                    title,
                    isAdmin && pinned == null,
                    missingSeasons?.let { { onOpenSeerrTarget(it) } },
                    capabilities,
                    managesChannels = mayManageChannels && pinned == null,
                ) { entry ->
                    when (entry) {
                        DetailMenuItem.GO_TO_SERIES -> title.seriesId?.let { onOpen(DetailRoute(it, route.libraryName, serverId)) }
                        DetailMenuItem.GO_TO_SEASON -> title.seasonId?.let { onOpen(DetailRoute(it, route.libraryName, serverId)) }
                        DetailMenuItem.ADD_TO_CHANNEL -> prompts.onAddToChannel()
                        DetailMenuItem.FAVORITE -> vm.toggleFavorite()
                        DetailMenuItem.FILE_INFO -> prompts.onFileInfo()
                        // Typing is for a phone: this page has no editor, and the menu no such entry.
                        DetailMenuItem.EDIT_METADATA, DetailMenuItem.EDIT_ARTWORK -> Unit
                        DetailMenuItem.REFRESH_METADATA -> vm.refreshMetadata()
                        DetailMenuItem.DELETE -> prompts.onDelete()
                    }
                }
            },
            cardRows = { card -> if (pinned == null) cardMenu(card, null) else emptyList() },
            addToChannel = { title, onDone -> ChannelTitle.of(title)?.let { TvChannelsPanel(it, onDone) } },
            // The lists are the active server's.
            addToList =
                if (pinned == null &&
                    capabilities.lists
                ) {
                    ({ title, onDone -> TvAddToListPanel(AddToListTarget.Library(title), onDone) })
                } else {
                    null
                },
        )
    CompositionLocalProvider(LocalImageUrls provides images) {
        TvDetail(
            state = state,
            isYouTube = isVideoChannel,
            settings = TvDetailSettings(preferredAudio, use24Hour),
            actions = actions,
            backdrop = { if (item != null) TvDetailBackdrop(item, isVideoChannel, trailerOwner) },
        )
    }
}

/** More's rows. [onRequestMissing] is null unless aired seasons are missing and nobody has asked for them. */
internal fun tvMoreRows(
    resources: Resources,
    item: BaseItemDto,
    isAdmin: Boolean,
    onRequestMissing: (() -> Unit)?,
    capabilities: ServerCapabilities = ServerCapabilities.JELLYFIN,
    managesChannels: Boolean = false,
    onEntry: (DetailMenuItem) -> Unit,
): List<TvMenuRow> {
    val entries = DetailActions.moreMenu(item, online = true, isAdmin, capabilities = capabilities, managesChannels = managesChannels)
    return listOfNotNull(
        onRequestMissing?.let {
            TvMenuRow(resources.getString(R.string.detail_request_missing_seasons), Icons.Filled.MoveToInbox, onClick = it)
        },
    ) +
        entries.mapIndexed { index, entry ->
            val (label, icon) = entry.look(item)
            val words = label.resolve(resources)
            val isFirstManaged = index > 0 && entry.isItemManagement && !entries[index - 1].isItemManagement
            TvMenuRow(words, icon, startsGroup = isFirstManaged || (index == 0 && onRequestMissing != null)) { onEntry(entry) }
        }
}

private fun DetailMenuItem.look(item: BaseItemDto): Pair<UiText, ImageVector> {
    val isFavorite = item.userData?.isFavorite == true
    return when (this) {
        DetailMenuItem.GO_TO_SERIES -> uiText(R.string.detail_go_to_series) to Icons.Filled.Tv
        DetailMenuItem.GO_TO_SEASON -> goToSeasonWords(item) to Icons.Filled.VideoLibrary
        DetailMenuItem.ADD_TO_CHANNEL -> uiText(R.string.channels_add_title) to Icons.Filled.AddToQueue
        DetailMenuItem.FAVORITE ->
            if (isFavorite) {
                uiText(R.string.detail_remove_from_favorites) to Icons.Filled.Favorite
            } else {
                uiText(R.string.detail_add_to_favorites) to Icons.Filled.FavoriteBorder
            }
        DetailMenuItem.FILE_INFO -> uiText(R.string.detail_file_info) to Icons.Filled.Info
        DetailMenuItem.EDIT_METADATA -> uiText(R.string.detail_edit_metadata) to Icons.Filled.Edit
        DetailMenuItem.EDIT_ARTWORK -> uiText(R.string.detail_edit_artwork) to Icons.Filled.Image
        DetailMenuItem.REFRESH_METADATA -> uiText(R.string.detail_refresh_metadata) to Icons.Filled.Refresh
        DetailMenuItem.DELETE -> uiText(R.string.common_delete) to Icons.Filled.Delete
    }
}

/** The picture, or the trailer playing in its place, across the right two-thirds and fading out to the left and below. */
@Composable
private fun TvDetailBackdrop(
    item: BaseItemDto,
    isYouTube: Boolean,
    trailerOwner: String,
) = Box(Modifier.fillMaxSize()) {
    val width = 672.dp
    val isPoster = isPosterFallback(item)
    val isLowOnMemory = rememberIsLowOnMemory()
    HeroTrailerBackdrop(trailerOwner, Modifier.align(Alignment.TopEnd).size(width, 432.dp).fadedIntoPage()) { fade ->
        Box(Modifier.fillMaxSize().then(fade)) {
            AsyncImage(
                model =
                    LocalImageUrls.current.detailBackdrop(
                        item,
                        isYouTube && item.type == ItemType.SERIES,
                        rememberImageWidth(width, 432.dp, imageAspect = 16f / 9f),
                    ),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                // A portrait poster blown up to the page is mush: blur and darken it, as on the phone.
                modifier = Modifier.fillMaxSize().then(if (isPoster) Modifier.blurUnless(isLowOnMemory, 28.dp) else Modifier),
            )
            if (isPoster) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = posterScrim(isLowOnMemory))))
        }
    }
}

private fun Modifier.fadedIntoPage(): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.45f to Color.Black), blendMode = BlendMode.DstIn)
        drawRect(Brush.verticalGradient(0.5f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
    }
