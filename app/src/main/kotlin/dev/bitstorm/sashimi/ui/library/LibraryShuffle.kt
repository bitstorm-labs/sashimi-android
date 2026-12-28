package dev.bitstorm.sashimi.ui.library

import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.shuffle.JellyfinTvShuffleSource
import dev.bitstorm.sashimi.core.shuffle.TvShuffle
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.after
import dev.bitstorm.sashimi.ui.util.uiText

/** What a library's Shuffle leads to. Null when there is none; [say] then gets the reason. */
internal suspend fun MediaServerClient.shuffled(
    libraryId: String,
    collectionType: String?,
    mode: TvShuffleMode,
    say: (UiText) -> Unit,
): BaseItemDto? =
    runCatchingCancellable {
        inThisSession {
            TvShuffle.fromLibrary(libraryId, collectionType, mode, JellyfinTvShuffleSource(this@shuffled))
        }
    }.onSuccess { if (it == null) say(uiText(R.string.common_nothing_to_shuffle)) }
        .onFailure { say(ServerFailure.of(it).after(R.string.common_start_shuffle_failed)) }
        .getOrNull()
