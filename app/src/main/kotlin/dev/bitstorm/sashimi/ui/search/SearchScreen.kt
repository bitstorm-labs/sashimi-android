package dev.bitstorm.sashimi.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.person.ServerMediaGroup
import dev.bitstorm.sashimi.core.person.ServerMediaResult
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.components.ContextMenuBox
import dev.bitstorm.sashimi.ui.components.PosterCard
import dev.bitstorm.sashimi.ui.components.PosterCells
import dev.bitstorm.sashimi.ui.person.SourcePicker
import dev.bitstorm.sashimi.ui.person.serverName
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.rememberServerImages

/**
 * Search tab: poster-grid results (same card + column math as the library) with
 * a results count, year/type captions, and recent-search chips. Port of
 * MobileSearchView.
 */
@Composable
fun SearchScreen(
    isCompact: Boolean,
    /** The server is null for the active one. */
    onOpenDetail: (itemId: String, serverId: String?) -> Unit,
    onOpenSeerrTarget: (dev.bitstorm.sashimi.core.seerr.SeerrTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: SearchViewModel = viewModel(factory = SearchViewModel.Factory())
    val state by vm.state.collectAsStateWithLifecycle()
    val recent by vm.recentSearches.collectAsStateWithLifecycle()
    val servers by ServiceLocator.session.servers.collectAsStateWithLifecycle()
    val seerrItems by vm.seerr.items.collectAsStateWithLifecycle()
    val seerrAnswer by vm.seerr.answer.collectAsStateWithLifecycle()
    val seerrRow: (@Composable (androidx.compose.ui.unit.Dp) -> Unit)? =
        if (seerrItems.isEmpty()) {
            null
        } else {
            { padding ->
                dev.bitstorm.sashimi.ui.requests.SeerrPosterRow(
                    title = vm.seerr.sectionTitle,
                    items = seerrItems,
                    key = { it.id },
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalPadding = padding,
                ) { item, width ->
                    dev.bitstorm.sashimi.ui.requests.SeerrPosterCard(
                        title = item.result.title,
                        posterPath = item.result.posterPath,
                        width = width,
                        onClick = { onOpenSeerrTarget(item.target) },
                        pill =
                            dev.bitstorm.sashimi.core.seerr
                                .SeerrStatusLabel(item.badge.label, item.badge),
                        subtitle = item.result.year?.toString(),
                    )
                }
            }
        }

    Column(modifier = modifier.fillMaxSize()) {
        Text(
            "Search",
            style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
            color = SashimiTextPrimary,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp),
        )
        OutlinedTextField(
            value = state.searchText,
            onValueChange = vm::onSearchTextChange,
            placeholder = { Text("Movies, shows, and more") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )

        when {
            state.searchText.isEmpty() ->
                if (recent.isEmpty()) {
                    CenteredMessage("Search for movies, shows, and more.")
                } else {
                    RecentSearches(
                        recent = recent,
                        onApply = vm::applyRecentSearch,
                        onClear = vm::clearRecentSearches,
                    )
                }
            state.isStillEmpty(hasMore = seerrRow != null) ->
                Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            state.error != null ->
                Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(state.error ?: "", color = SashimiTextTertiary, textAlign = TextAlign.Center)
                    TextButton(onClick = vm::retry) { Text("Try Again", color = SashimiAccent) }
                }
            state.titles.isEmpty() && seerrRow != null ->
                Column(Modifier.padding(top = 8.dp)) {
                    Text(
                        "Nothing in your library${state.stillWaiting}",
                        color = SashimiTextTertiary,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    state.missing?.let { Text(it, color = SashimiTextTertiary, modifier = Modifier.padding(horizontal = 16.dp)) }
                    seerrRow(16.dp)
                }
            state.titles.isEmpty() -> {
                val nothing = if (vm.seerr.hasSearched(state.searchText, seerrAnswer)) "No results found" else "Nothing in your library"
                CenteredMessage(listOfNotNull("$nothing for \"${state.searchText}\"", state.missing).joinToString("\n"))
            }
            else ->
                SearchResults(
                    state = state,
                    servers = servers,
                    isCompact = isCompact,
                    onOpen = { onOpenDetail(it.item.id, it.serverId.takeIf { id -> id != state.activeServerId }) },
                    footer = seerrRow?.let { row -> { row(0.dp) } },
                    modifier = Modifier.weight(1f),
                )
        }
    }
}

/** Each title once. One that several servers have asks where to open it, as on a person's page. */
@Composable
internal fun SearchResults(
    state: SearchUiState,
    servers: List<ServerConfig>,
    isCompact: Boolean,
    onOpen: (ServerMediaResult) -> Unit,
    modifier: Modifier = Modifier,
    footer: (@Composable () -> Unit)? = null,
    images: (serverId: String) -> ImageUrlBuilder? = rememberServerImages(),
) {
    var choosing by remember { mutableStateOf<ServerMediaGroup?>(null) }
    val count = state.titles.size
    PosterCells(
        items = state.titles,
        key = { it.key },
        isCompact = isCompact,
        modifier = modifier,
        headerText = listOfNotNull("$count result${if (count == 1) "" else "s"}${state.stillWaiting}", state.missing).joinToString("\n"),
        footer = footer,
    ) { title, width ->
        val item = title.primary.item
        val open = { if (title.sources.size == 1) onOpen(title.primary) else choosing = title }
        if (state.hasMenu(title)) {
            ContextMenuBox(item = item, onClick = open) { PosterCard(item = item, width = width) }
        } else {
            CompositionLocalProvider(LocalImageUrls provides (images(title.primary.serverId) ?: LocalImageUrls.current)) {
                PosterCard(item = item, width = width, modifier = Modifier.clickable(role = Role.Button, onClick = open))
            }
        }
        Text(
            subtitleText(item),
            color = SashimiTextTertiary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp).width(width),
        )
        whereItIs(title, state, servers)?.let { where ->
            Row(
                Modifier.padding(top = 2.dp).width(width),
                Arrangement.spacedBy(4.dp),
                Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Dns, contentDescription = null, tint = SashimiAccent, modifier = Modifier.size(12.dp))
                Text(where, color = SashimiTextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
        }
    }
    choosing?.let { title ->
        SourcePicker(title, servers, onDismiss = { choosing = null }, onPick = {
            choosing = null
            onOpen(it)
        })
    }
}

/** Nothing for a title that is only where the viewer is: that is what they expect. */
internal fun whereItIs(
    title: ServerMediaGroup,
    state: SearchUiState,
    servers: List<ServerConfig>,
): String? =
    when {
        title.sources.size > 1 -> "${title.sources.size} servers"
        !state.severalServers || state.hasMenu(title) -> null
        else -> serverName(title.primary, servers)
    }

@Composable
private fun RecentSearches(
    recent: List<String>,
    onApply: (String) -> Unit,
    onClear: () -> Unit,
) {
    Column(modifier = Modifier.padding(16.dp)) {
        Text("Recent Searches", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = SashimiTextPrimary)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            recent.forEach { query ->
                AssistChip(onClick = { onApply(query) }, label = { Text(query) })
            }
            AssistChip(onClick = onClear, label = { Text("Clear") })
        }
    }
}

@Composable
private fun CenteredMessage(message: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
        Text(message, color = SashimiTextSecondary, textAlign = TextAlign.Center)
    }
}

/** "2024 · Movie" secondary line under each result. Port of subtitleText. */
private fun subtitleText(item: BaseItemDto): String {
    val parts = mutableListOf<String>()
    item.productionYear?.let { parts.add(it.toString()) }
    when (item.type) {
        ItemType.MOVIE -> parts.add("Movie")
        ItemType.SERIES -> parts.add("Series")
        ItemType.EPISODE -> parts.add("Episode")
        ItemType.BOX_SET -> parts.add("Collection")
        else -> {}
    }
    return parts.joinToString(" · ")
}
