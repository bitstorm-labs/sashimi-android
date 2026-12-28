package dev.bitstorm.sashimi.ui.edit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.edit.ArtworkKind
import dev.bitstorm.sashimi.core.edit.ItemArtwork
import dev.bitstorm.sashimi.core.edit.OfferedArtwork
import dev.bitstorm.sashimi.core.model.ImageRef
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.components.CannotLoad
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.after
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.rememberImageWidth

@Composable
fun EditArtworkScreen(
    itemId: String,
    type: ItemType,
    onBack: () -> Unit,
    vm: EditArtworkViewModel = viewModel(factory = EditArtworkViewModel.Factory(itemId)),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.isOver) { if (state.isOver) onBack() }
    EditArtworkPage(
        itemId,
        ArtworkKind.of(type),
        state,
        ArtworkActions(vm::load, vm::choose, vm::closeOffers, vm::use, vm::delete, vm::clearNotice, onBack),
    )
}

internal class ArtworkActions(
    val onRetry: () -> Unit,
    val onChoose: (kind: ArtworkKind, allLanguages: Boolean) -> Unit,
    val onCloseOffers: () -> Unit,
    val onUse: (OfferedArtwork) -> Unit,
    val onDelete: (ItemArtwork) -> Unit,
    val onNoticeShown: () -> Unit,
    val onBack: () -> Unit,
)

@Composable
internal fun EditArtworkPage(
    itemId: String,
    kinds: List<ArtworkKind>,
    state: EditArtworkState,
    actions: ArtworkActions,
) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.notice) {
        state.notice?.let {
            snackbar.showSnackbar(it.resolve(context.resources))
            actions.onNoticeShown()
        }
    }
    val offers = state.offers
    // Leaving would call a change off halfway, and the page before would show the old picture.
    val leave = {
        when {
            state.isBusy -> Unit
            offers != null -> actions.onCloseOffers()
            else -> actions.onBack()
        }
    }
    BackHandler(enabled = offers != null || state.isBusy, onBack = leave)
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            BackTopBar(
                stringResource(offers?.kind?.words?.choose ?: R.string.detail_edit_artwork),
                onBack = leave,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
            when {
                offers != null -> Offers(offers, state.isBusy, actions)
                state.images != null -> Current(itemId, kinds, state.images, state.isBusy, actions)
                state.failure != null -> CannotLoad(state.failure.after(R.string.edit_pictures_load_failed).asString(), actions.onRetry)
                else -> CircularProgressIndicator()
            }
            if (state.isBusy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter), color = SashimiAccent)
        }
    }
}

/** What the title has, by kind. */
@Composable
private fun Current(
    itemId: String,
    kinds: List<ArtworkKind>,
    images: List<ItemArtwork>,
    isBusy: Boolean,
    actions: ArtworkActions,
) {
    var deleting by remember { mutableStateOf<Pair<ArtworkKind, ItemArtwork>?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        items(kinds) { kind ->
            val own = images.filter { it.type == kind.wire }
            Column(Modifier.padding(bottom = 16.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(kind.words.heading),
                        color = SashimiTextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    TextButton({ actions.onChoose(kind, false) }, enabled = !isBusy) {
                        Text(stringResource(kind.words.ask))
                    }
                }
                if (own.isEmpty()) {
                    Text(stringResource(R.string.detail_art_none), Modifier.padding(horizontal = 16.dp), SashimiTextTertiary)
                }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(own) { image ->
                        val width = minOf(CURRENT_HEIGHT * kind.aspect, 300.dp)
                        val place =
                            image.index
                                ?.takeIf { it > 0 }
                                ?.let { "/$it" }
                                .orEmpty()
                        Box(Modifier.width(width)) {
                            Picture(
                                LocalImageUrls.current.url(ImageRef(itemId, kind.wire + place, image.tag), rememberImageWidth(width)),
                                kind,
                                description = null,
                            )
                            IconButton(
                                { deleting = kind to image },
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(36.dp)
                                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(18.dp)),
                                enabled = !isBusy,
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = stringResource(kind.words.delete),
                                    Modifier.size(20.dp),
                                    Color.White,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    deleting?.let { (kind, image) ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(kind.words.deleteQuestion)) },
            text = { Text(stringResource(R.string.detail_art_deleted_for_everyone)) },
            confirmButton = {
                TextButton({
                    deleting = null
                    actions.onDelete(image)
                }) { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

/** What the providers have, to pick one. */
@Composable
private fun Offers(
    offers: ArtworkOffers,
    isBusy: Boolean,
    actions: ArtworkActions,
) {
    val kind = offers.kind
    var open by remember { mutableStateOf<OfferedArtwork?>(null) }
    LazyVerticalGrid(
        GridCells.Adaptive(if (kind.aspect < 1) 110.dp else 160.dp),
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row {
                FilterChip(
                    offers.allLanguages,
                    { actions.onChoose(kind, !offers.allLanguages) },
                    { Text(stringResource(R.string.detail_art_all_languages)) },
                    enabled = !isBusy,
                )
            }
        }
        if (offers.found.isNullOrEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), Alignment.Center) {
                    when {
                        offers.failure != null ->
                            CannotLoad(
                                offers.failure.after(R.string.edit_choices_load_failed).asString(),
                                { actions.onChoose(kind, offers.allLanguages) },
                                Modifier,
                            )
                        offers.found == null -> CircularProgressIndicator()
                        else -> Text(stringResource(R.string.detail_art_nothing_found), color = SashimiTextTertiary)
                    }
                }
            }
        }
        items(offers.found.orEmpty()) { offer ->
            Column(Modifier.clickable(!isBusy, role = Role.Button) { open = offer }) {
                Picture(offer.thumbnailUrl ?: offer.url, kind, stringResource(kind.words.name))
                Text(
                    offer.details,
                    Modifier.padding(top = 4.dp),
                    SashimiTextTertiary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
    open?.let { offer ->
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(stringResource(kind.words.take)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Picture(offer.url, kind, stringResource(kind.words.name), Modifier.weight(1f, fill = false))
                    Text(offer.details, color = SashimiTextTertiary)
                    if (!kind.isAdded) Text(stringResource(R.string.detail_art_replaces))
                }
            },
            confirmButton = {
                TextButton({
                    open = null
                    actions.onUse(offer)
                }) { Text(stringResource(if (kind.isAdded) R.string.common_add else R.string.detail_art_use)) }
            },
            dismissButton = { TextButton({ open = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

private val CURRENT_HEIGHT = 150.dp

/** All of it, whatever its own shape. */
@Composable
private fun Picture(
    url: String?,
    kind: ArtworkKind,
    description: String?,
    modifier: Modifier = Modifier,
) = AsyncImage(
    model = url,
    contentDescription = description,
    contentScale = ContentScale.Fit,
    modifier =
        modifier
            .fillMaxWidth()
            .aspectRatio(kind.aspect)
            .clip(RoundedCornerShape(8.dp))
            .background(SashimiCard),
)
