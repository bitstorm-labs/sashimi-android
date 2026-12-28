package dev.bitstorm.sashimi.ui.requests

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.AddToListTarget
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrImages
import dev.bitstorm.sashimi.core.seerr.SeerrSeasonPlan
import dev.bitstorm.sashimi.core.seerr.SeerrStatusLabel
import dev.bitstorm.sashimi.core.seerr.SeerrTarget
import dev.bitstorm.sashimi.core.seerr.SeerrTitle
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.lists.AddToListDialog
import dev.bitstorm.sashimi.ui.lists.sayOn
import dev.bitstorm.sashimi.ui.lists.words
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.asString

/**
 * A Seerr title's request page (Apple mockup C): the backdrop, poster and
 * facts, then the main button: Request (a movie, one press), Request
 * seasons (the season picker), or a status line once asked for. An
 * available title offers its library page.
 */
@Composable
fun SeerrTitleScreen(
    target: SeerrTarget,
    onBack: () -> Unit,
    onOpenLibraryItem: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: SeerrTitleViewModel =
        viewModel(key = "seerr-${target.id}", factory = viewModelFactory { initializer { SeerrTitleViewModel(target) } })
    val state by vm.model.state.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<SeerrSeasonPlan?>(null) }
    val context = LocalContext.current
    val details = state.details
    val watchlistAvailable by vm.watchlistAvailable.collectAsStateWithLifecycle()
    var addingToList by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalContext.current.resources
    val scope = rememberCoroutineScope()

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(220.dp)) {
                SeerrImages.backdrop(details?.backdropPath)?.let {
                    AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, SashimiBackground))))
            }
            Column(
                Modifier.fillMaxWidth().widthIn(max = 720.dp).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(
                        Modifier
                            .width(110.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(SashimiCard),
                    ) {
                        SeerrImages.poster(details?.posterPath ?: target.posterPath, width = 342)?.let {
                            AsyncImage(
                                model = it,
                                contentDescription = target.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            seerrTitleWords(details?.title ?: target.title).asString(),
                            style = MaterialTheme.typography.headlineSmall,
                            color = SashimiTextPrimary,
                        )
                        val facts =
                            listOfNotNull(
                                details?.year?.toString(),
                                details?.contentRating,
                                details?.seriesStatus?.let { stringResource(it.labelRes) },
                            ).joinToString(" · ")
                        if (facts.isNotEmpty()) Text(facts, color = SashimiTextSecondary)
                        if (!details?.genres.isNullOrEmpty()) Text(details.genres.joinToString(", "), color = SashimiTextTertiary)
                        // No "Request" pill over a Request button: only a state worth saying.
                        if (details != null &&
                            vm.model.badge != SeerrBadge.REQUEST
                        ) {
                            StatusPill(SeerrStatusLabel.of(vm.model.badge))
                        }
                    }
                }
                SeerrActionArea(state, onRequestMovie = vm::requestMovie, onChooseSeasons = { picking = vm.model.seasonPlan() })
                state.quotaNote?.let {
                    Text(
                        it.words().asString(),
                        color = SashimiTextTertiary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                state.errorMessage?.let { Text(it.words().asString(), color = SeerrBadge.DECLINED.color()) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.libraryItem?.let { item ->
                        Button(
                            onClick = { onOpenLibraryItem(item.id) },
                            colors = ButtonDefaults.buttonColors(containerColor = SeerrBadge.AVAILABLE.color()),
                        ) {
                            Text(stringResource(R.string.requests_open_in_library))
                        }
                    }
                    details?.trailerUrl?.let { url ->
                        OutlinedButton(onClick = {
                            runCatchingCancellable {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, url.toUri()),
                                )
                            }
                        }) { Text(stringResource(R.string.requests_trailer)) }
                    }
                    if (details != null && watchlistAvailable) {
                        OutlinedButton(onClick = { addingToList = true }) { Text(stringResource(R.string.requests_add_to_list)) }
                    }
                }
                details?.overview?.takeIf { it.isNotBlank() }?.let { Text(it, color = SashimiTextSecondary) }
                if (!details?.cast.isNullOrEmpty()) {
                    Text(stringResource(R.string.requests_cast), style = MaterialTheme.typography.titleMedium, color = SashimiTextPrimary)
                    Text(details.cast.take(10).joinToString(", ") { it.name }, color = SashimiTextTertiary)
                }
                Box(Modifier.height(24.dp))
            }
        }
        BackTopBar(title = "", onBack = onBack, containerColor = Color.Transparent)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    if (addingToList && details != null) {
        AddToListDialog(
            target = AddToListTarget.Seerr(details),
            onDismiss = { addingToList = false },
            onResult = { scope.sayOn(snackbar, it, resources) },
        )
    }

    picking?.let { plan ->
        SeasonPickerDialog(
            initial = plan,
            title = details?.title ?: target.title,
            onDismiss = { picking = null },
            onRequest = {
                vm.requestSeasons(it)
                picking = null
            },
        )
    }
}

@Composable
internal fun SeerrActionArea(
    state: SeerrTitle.State,
    onRequestMovie: () -> Unit,
    onChooseSeasons: () -> Unit,
) {
    when (val action = state.action) {
        SeerrTitle.Action.Loading -> CircularProgressIndicator(color = SashimiAccent, modifier = Modifier.size(28.dp))
        SeerrTitle.Action.Request ->
            Button(onClick = onRequestMovie, enabled = !state.isSubmitting, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (state.isSubmitting) R.string.requests_requesting else R.string.requests_request))
            }
        SeerrTitle.Action.ChooseSeasons ->
            Button(onClick = onChooseSeasons, enabled = !state.isSubmitting, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (state.isSubmitting) R.string.requests_requesting else R.string.requests_request_seasons))
            }
        is SeerrTitle.Action.Status ->
            Text(
                stringResource(action.status.labelRes),
                color = SashimiTextSecondary,
                style = MaterialTheme.typography.titleMedium,
            )
        is SeerrTitle.Action.Failed -> Text(action.message.words().asString(), color = SashimiTextTertiary)
    }
}

/** The season picker (Apple mockup D): missing seasons ticked, the server's seasons listed but locked. */
@Composable
internal fun SeasonPickerDialog(
    initial: SeerrSeasonPlan,
    title: String,
    onDismiss: () -> Unit,
    onRequest: (SeerrSeasonPlan) -> Unit,
) {
    var plan by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.requests_request_named, title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (plan.missing.size > 1 && plan.partialRequestsEnabled) {
                    SeasonLine(
                        title = stringResource(R.string.requests_all_missing_seasons),
                        detail = "",
                        checked = plan.allMissingSelected,
                        enabled = true,
                        onToggle = { plan = plan.setAllMissing(!plan.allMissingSelected) },
                    )
                }
                plan.rows.forEach { row ->
                    SeasonLine(
                        title = row.titleWords().asString(),
                        detail = row.detailWords()?.asString().orEmpty(),
                        // Seasons on the server read as had, not as unticked.
                        checked = row.id.startsWith("server-") || row.seasons.all { it in plan.selected },
                        enabled = row.isPickable,
                        onToggle = { row.seasons.forEach { plan = plan.toggle(it) } },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onRequest(plan) }, enabled = plan.requestSeasons.isNotEmpty()) { Text(plan.buttonWords().asString()) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun SeasonLine(
    title: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onToggle).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() }, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) SashimiTextPrimary else SashimiTextTertiary)
            if (detail.isNotEmpty()) Text(detail, color = SashimiTextTertiary, style = MaterialTheme.typography.bodySmall)
        }
    }
}
