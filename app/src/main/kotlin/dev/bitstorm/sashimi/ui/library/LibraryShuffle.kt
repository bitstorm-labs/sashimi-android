package dev.bitstorm.sashimi.ui.library

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.shuffle.JellyfinTvShuffleSource
import dev.bitstorm.sashimi.core.shuffle.TvShuffle
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
import dev.bitstorm.sashimi.core.util.runCatchingCancellable

/** What a library's Shuffle leads to. Null when there is none; [say] then gets the reason. */
internal suspend fun JellyfinClient.shuffled(
    libraryId: String,
    collectionType: String?,
    mode: TvShuffleMode,
    say: (String) -> Unit,
): BaseItemDto? =
    runCatchingCancellable {
        inThisSession {
            TvShuffle.fromLibrary(libraryId, collectionType, mode, JellyfinTvShuffleSource(this@shuffled)).also { checkSession() }
        }
    }.onSuccess { if (it == null) say("There's nothing to shuffle here.") }
        .onFailure { say(ServerFailure.of(it).after("Couldn't start Shuffle.")) }
        .getOrNull()
