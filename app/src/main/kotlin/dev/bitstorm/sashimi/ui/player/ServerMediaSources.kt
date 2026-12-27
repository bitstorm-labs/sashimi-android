package dev.bitstorm.sashimi.ui.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * ExoPlayer's own, which first waits for a Plex server at a plain http address to say who it is:
 * a player fetches by itself, with the sign-in in the address. Every other address goes straight on.
 */
@OptIn(UnstableApi::class)
internal fun serverMediaSources(
    context: Context,
    /** [dev.bitstorm.sashimi.core.server.MediaServerClient.awaitAddress] of whoever the address is from. */
    awaitAddress: (url: String) -> Unit,
): DefaultMediaSourceFactory =
    DefaultMediaSourceFactory(
        ResolvingDataSource.Factory(DefaultDataSource.Factory(context)) { spec ->
            spec.also { if (it.uri.scheme == "http") awaitAddress(it.uri.toString()) }
        },
    )
