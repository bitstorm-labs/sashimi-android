package dev.bitstorm.sashimi.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.core.model.cleanedYouTubeTitle
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.components.PosterGrid
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary

/**
 * "See All" grid for a Home Recently Added row. Reuses [RecentlyAddedLoader] so
 * the dedupe/cap/badge rules match the row exactly. Port of
 * MobileRecentlyAddedGridView.
 */
@Composable
fun RecentlyAddedGridScreen(
    libraryId: String,
    libraryName: String,
    collectionType: String?,
    isCompact: Boolean,
    onBack: () -> Unit,
    onOpenDetail: (itemId: String, libraryName: String?) -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    val data by produceState<RecentlyAddedData?>(initialValue = null, libraryId, attempt) {
        value =
            runCatchingCancellable { RecentlyAddedLoader.load(ServiceLocator.client, libraryId, libraryName, collectionType) }
                .getOrElse { RecentlyAddedData(failed = true) }
    }

    Scaffold(
        topBar = {
            BackTopBar(title = "Recently Added $libraryName".cleanedYouTubeTitle(), onBack = onBack)
        },
    ) { padding ->
        val loaded = data
        when {
            loaded == null ->
                Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }
            // Not an empty grid: that reads as "nothing was added".
            loaded.failed ->
                Column(
                    Modifier.fillMaxSize().padding(padding).padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Couldn't reach your server.", color = SashimiTextTertiary, textAlign = TextAlign.Center)
                    TextButton(onClick = { attempt += 1 }) { Text("Try Again", color = SashimiAccent) }
                }
            else ->
                PosterGrid(
                    items = loaded.items,
                    isCompact = isCompact,
                    libraryName = libraryName,
                    badgeCounts = loaded.badgeCounts,
                    onOpenDetail = onOpenDetail,
                    modifier = Modifier.padding(padding),
                )
        }
    }
}
