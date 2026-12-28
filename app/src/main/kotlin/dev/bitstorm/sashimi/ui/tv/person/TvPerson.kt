package dev.bitstorm.sashimi.ui.tv.person

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.PersonInfo
import dev.bitstorm.sashimi.core.person.ServerMediaGroup
import dev.bitstorm.sashimi.core.person.ServerMediaResult
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.components.LocalShowQualityBadges
import dev.bitstorm.sashimi.ui.nav.PersonRoute
import dev.bitstorm.sashimi.ui.person.FilmographyState
import dev.bitstorm.sashimi.ui.person.PersonViewModel
import dev.bitstorm.sashimi.ui.person.roleLine
import dev.bitstorm.sashimi.ui.person.serverName
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.components.TvCardItem
import dev.bitstorm.sashimi.ui.tv.components.TvPosterCard
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvGrid
import dev.bitstorm.sashimi.ui.tv.focus.TvMenu
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.focus.rememberTvGridState
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.rememberImageWidth
import dev.bitstorm.sashimi.ui.util.rememberServerImages

private const val COLUMNS = 5
private val GridStart = 280.dp

/** Five posters and the gaps between them. */
private val GridWidth = 622.dp

/** Room for the ring and the glow of what has focus. */
private val Glow = 20.dp

/** A cast or crew member on a TV: the phone's view model, with a layout for a remote. */
@Composable
fun TvPersonScreen(
    route: PersonRoute,
    onOpenSource: (ServerMediaResult) -> Unit,
) {
    val vm: PersonViewModel = viewModel(factory = PersonViewModel.Factory(route))
    val state by vm.state.collectAsStateWithLifecycle()
    val servers by ServiceLocator.session.servers.collectAsStateWithLifecycle()
    TvPerson(
        person = vm.person,
        state = state,
        servers = servers,
        onOpen = onOpenSource,
        onRetry = vm::load,
        // An id only means something on the server it came from: the person's, or each title's own.
        images = rememberServerImages(),
        originServerId = route.originServerId,
    )
}

/** The person on the left, and what else they are in beside them, over plain state. */
@Composable
internal fun TvPerson(
    person: PersonInfo,
    state: FilmographyState,
    servers: List<ServerConfig>,
    onOpen: (ServerMediaResult) -> Unit,
    onRetry: () -> Unit,
    images: (serverId: String) -> ImageUrlBuilder? = { null },
    originServerId: String? = null,
) = Box(Modifier.fillMaxSize().background(SashimiBackground)) {
    val severalServers = servers.size > 1
    CompositionLocalProvider(LocalImageUrls provides (originServerId?.let(images) ?: LocalImageUrls.current)) { Portrait(person) }
    val heading: @Composable () -> Unit = { Heading(severalServers, (state as? FilmographyState.Loaded)?.failedServerCount ?: 0) }
    val groups = (state as? FilmographyState.Loaded)?.groups.orEmpty()
    if (groups.isEmpty()) heading()
    val inPlaceOfTitles = Modifier.padding(start = GridStart).width(GridWidth).align(Alignment.CenterStart)
    when (state) {
        FilmographyState.Loading -> Box(inPlaceOfTitles, Alignment.Center) { CircularProgressIndicator(color = SashimiAccent) }
        FilmographyState.Offline ->
            Message(
                stringResource(R.string.detail_person_offline_title),
                stringResource(R.string.detail_person_offline_text),
                onRetry,
                inPlaceOfTitles,
            )
        is FilmographyState.Failed ->
            Message(
                stringResource(R.string.detail_person_failed_title),
                state.message.asString(),
                onRetry,
                inPlaceOfTitles,
            )
        is FilmographyState.Loaded ->
            if (groups.isEmpty()) {
                Message(
                    stringResource(R.string.detail_person_empty_title),
                    stringResource(R.string.detail_person_empty_text),
                    null,
                    inPlaceOfTitles,
                )
            } else {
                Titles(groups, servers, onOpen, images, heading)
            }
    }
}

@Composable
private fun Heading(
    severalServers: Boolean,
    failedServers: Int,
) = Column(Modifier.padding(start = GridStart, top = 32.dp).width(GridWidth)) {
    Text(
        stringResource(if (severalServers) R.string.detail_person_filmography_all else R.string.detail_person_filmography),
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.Bold,
    )
    if (failedServers > 0) {
        Text(
            pluralStringResource(R.plurals.detail_person_servers_unreached, failedServers, failedServers),
            color = SashimiTextSecondary,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun Portrait(person: PersonInfo) =
    Column(Modifier.padding(start = 50.dp, top = 55.dp).width(200.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val size = 150.dp
        Box(Modifier.size(size).clip(CircleShape).background(SashimiCard), Alignment.Center) {
            Icon(Icons.Filled.Person, contentDescription = null, Modifier.size(62.dp), tint = SashimiTextTertiary)
            if (person.primaryImageTag != null) {
                AsyncImage(
                    model = LocalImageUrls.current.person(person, rememberImageWidth(size)),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Text(
            person.name,
            Modifier.padding(top = 14.dp),
            fontSize = 22.sp,
            lineHeight = 27.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            person.roleLine?.asString() ?: stringResource(R.string.detail_cast_and_crew),
            Modifier.padding(top = 5.dp),
            color = SashimiTextSecondary,
            fontSize = 15.sp,
            lineHeight = 19.sp,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }

@Composable
private fun Titles(
    groups: List<ServerMediaGroup>,
    servers: List<ServerConfig>,
    onOpen: (ServerMediaResult) -> Unit,
    images: (serverId: String) -> ImageUrlBuilder?,
    heading: @Composable () -> Unit,
) = Box(Modifier.fillMaxSize()) {
    val grid = rememberTvGridState()
    var choosing by remember { mutableStateOf<ServerMediaGroup?>(null) }
    TvFirstFocus(grid.focusRequester)
    // Below the heading however tall it is, so posters scrolling up never cover it.
    Column {
        heading()
        TvGrid(
            items = groups,
            key = { it.key },
            columns = COLUMNS,
            state = grid,
            modifier = Modifier.weight(1f).padding(start = GridStart - Glow, top = 2.dp).width(GridWidth + Glow * 2),
            contentPadding = PaddingValues(start = Glow, end = Glow, top = 14.dp, bottom = 27.dp),
            columnSpacing = 18.dp,
            rowSpacing = 17.dp,
        ) { group, modifier ->
            val source = group.primary
            CompositionLocalProvider(LocalImageUrls provides (images(source.serverId) ?: LocalImageUrls.current)) {
                TvPosterCard(
                    TvCardItem(source.item),
                    onClick = { if (group.sources.size == 1) onOpen(source) else choosing = group },
                    modifier = modifier,
                    isHeld = choosing?.key == group.key,
                    note = facts(source.item, group.sources.size),
                )
            }
        }
    }
    choosing?.let { group ->
        TvServerMenu(group, servers, onOpen, onClose = {
            choosing = null
            grid.requestFocus()
        }, Modifier.align(Alignment.Center))
    }
}

/** "Choose a Server" for a title that several have. [onClose] puts the focus back on its card. */
@Composable
internal fun TvServerMenu(
    group: ServerMediaGroup,
    servers: List<ServerConfig>,
    onOpen: (ServerMediaResult) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val showsQuality = LocalShowQualityBadges.current
    TvMenu(
        title = stringResource(R.string.detail_person_choose_server),
        rows =
            group.sources.map { source ->
                val quality = source.item.qualityBadge?.takeIf { showsQuality }
                TvMenuRow(listOfNotNull(serverName(source, servers), quality).joinToString(" · "), Icons.Filled.Dns) {
                    // Focus first: Back from the title returns to this card.
                    onClose()
                    onOpen(source)
                }
            },
        onDismiss = onClose,
        modifier = modifier.width(300.dp),
    )
}

/** "2025 · Movie", or "2025 · 2 servers" when that is a choice to make: a poster has no room for all three. */
@Composable
internal fun facts(
    item: BaseItemDto,
    servers: Int,
): String? =
    listOfNotNull(
        item.displayYear?.toString(),
        when {
            servers > 1 -> pluralStringResource(R.plurals.detail_person_servers, servers, servers)
            item.type == ItemType.SERIES -> stringResource(R.string.detail_person_show)
            item.type == ItemType.MOVIE -> stringResource(R.string.detail_person_movie)
            else -> null
        },
    ).joinToString(" · ").ifEmpty { null }

@Composable
private fun Message(
    title: String,
    text: String,
    onRetry: (() -> Unit)?,
    modifier: Modifier,
) = Column(modifier, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
    Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    Text(text, color = SashimiTextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center)
    if (onRetry != null) {
        val retry = remember { FocusRequester() }
        TvFirstFocus(retry)
        TvButton(
            stringResource(R.string.common_try_again),
            onRetry,
            Modifier.padding(top = 6.dp).focusRequester(retry),
            style = TvButtonStyle.Large,
        )
    }
}
