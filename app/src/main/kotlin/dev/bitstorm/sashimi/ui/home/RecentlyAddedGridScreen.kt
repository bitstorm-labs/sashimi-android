package dev.bitstorm.sashimi.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.cleanedYouTubeTitle
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.components.CannotLoad
import dev.bitstorm.sashimi.ui.components.PosterGrid
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.failed
import dev.bitstorm.sashimi.ui.util.uiText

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
    val data by produceState<Result<RecentlyAddedData>?>(initialValue = null, libraryId, attempt) {
        value = null
        value =
            runCatchingCancellable { RecentlyAddedLoader.load(ServiceLocator.client, libraryId, libraryName, collectionType) }
    }

    Scaffold(
        topBar = {
            BackTopBar(title = uiText(R.string.home_recently_added, libraryName.cleanedYouTubeTitle()).asString(), onBack = onBack)
        },
    ) { padding ->
        val answer = data
        val loaded = answer?.getOrNull()
        when {
            answer == null ->
                Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }
            // Not an empty grid: that reads as "nothing was added".
            loaded == null ->
                CannotLoad(
                    failed(answer.exceptionOrNull(), R.string.home_recently_added_load_failed).asString(),
                    { attempt += 1 },
                    Modifier.fillMaxSize().padding(padding),
                )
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
