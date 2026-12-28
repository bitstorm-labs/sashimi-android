package dev.bitstorm.sashimi.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MoveToInbox
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.CHANNELS_TITLE
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.channels.rememberHasChannels
import dev.bitstorm.sashimi.ui.components.CannotLoad
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.util.asString

/** Libraries tab: the list of media libraries. Port of PhoneLibrariesTab. */
@Composable
fun LibrariesScreen(
    onOpenLibrary: (libraryId: String, name: String, collectionType: String?) -> Unit,
    /** Requests, the iPhone's place for it: only while a Seerr account is connected or expired. */
    onOpenRequests: () -> Unit,
    /** The channels' guide: only on a server that has some. */
    onOpenGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val seerr by ServiceLocator.seerr.state.collectAsStateWithLifecycle()
    val hasChannels = rememberHasChannels()
    val vm: LibrariesViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()

    Column(modifier = modifier.fillMaxSize()) {
        Text(
            stringResource(R.string.home_libraries),
            style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
            color = SashimiTextPrimary,
            modifier = Modifier.padding(16.dp),
        )
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            if (seerr.showsRequestsEntry) {
                item(key = "requests") {
                    EntryRow(Icons.Filled.MoveToInbox, stringResource(R.string.home_requests), onOpenRequests)
                    HorizontalDivider()
                }
            }
            if (hasChannels) {
                item(key = "channels") {
                    EntryRow(Icons.Filled.LiveTv, CHANNELS_TITLE, onOpenGuide)
                    HorizontalDivider()
                }
            }
            items(state.libraries, key = { it.id }) { library ->
                LibraryRow(library = library, onClick = { onOpenLibrary(library.id, library.name, library.collectionType) })
                HorizontalDivider()
            }
            val error = state.error
            when {
                error != null ->
                    item(key = "error") {
                        CannotLoad(error.asString(), vm::load, Modifier.fillMaxWidth().padding(vertical = 32.dp))
                    }
                state.isLoading && state.libraries.isEmpty() ->
                    item(key = "loading") {
                        Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() }
                    }
            }
        }
    }
}

@Composable
private fun LibraryRow(
    library: JellyfinLibrary,
    onClick: () -> Unit,
) = EntryRow(libraryIcon(library.collectionType), library.name, onClick)

@Composable
private fun EntryRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = SashimiAccent)
        Text(title, color = SashimiTextPrimary, modifier = Modifier.padding(start = 16.dp))
    }
}

internal fun libraryIcon(collectionType: String?): ImageVector =
    when (collectionType) {
        "movies" -> Icons.Filled.Movie
        "tvshows" -> Icons.Filled.Tv
        "music" -> Icons.Filled.MusicNote
        else -> Icons.Filled.Folder
    }
