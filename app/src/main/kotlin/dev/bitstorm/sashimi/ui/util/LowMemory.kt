package dev.bitstorm.sashimi.ui.util

import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.core.content.getSystemService
import coil3.ImageLoader
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.bitstorm.sashimi.core.playback.PlaybackMemory
import dev.bitstorm.sashimi.core.plex.PlexCredential
import dev.bitstorm.sashimi.core.plex.addPlexPictures
import dev.bitstorm.sashimi.di.ServiceLocator
import okhttp3.OkHttpClient

/** Whether this device has too little memory, and with it too little graphics, for decoration. */
fun Context.isLowOnMemory(): Boolean {
    val manager = getSystemService<ActivityManager>() ?: return false
    val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    return PlaybackMemory.isLow(memory.totalMem, manager.isLowRamDevice)
}

@Composable
internal fun rememberIsLowOnMemory(): Boolean {
    val context = LocalContext.current
    return remember(context) { context.isLowOnMemory() }
}

/** A blur is redrawn with everything that moves over it, so a slow device goes without. */
internal fun Modifier.blurUnless(
    isLowOnMemory: Boolean,
    radius: Dp,
): Modifier = if (isLowOnMemory) this else blur(radius)

/** What darkens a portrait poster blown up to a page: more where nothing blurs it. */
internal fun posterScrim(isLowOnMemory: Boolean): Float = if (isLowOnMemory) 0.75f else 0.4f

/**
 * Coil's own loader, with a smaller cache of decoded pictures on a small device. Coil does this only up to 1 GB.
 *
 * A Plex server's pictures get its token here, on their way out: a picture's address is written to disk with it.
 */
internal fun imageLoaderFor(
    context: Context,
    isSavedServer: (host: String) -> Boolean = { ServiceLocator.plexConnections.isSavedServer(it) },
    plexCredentials: () -> List<PlexCredential> = { ServiceLocator.plexConnections.pictureCredentials() },
): ImageLoader =
    ImageLoader
        .Builder(context)
        .components {
            add(
                OkHttpNetworkFetcherFactory(
                    callFactory = { OkHttpClient.Builder().addPlexPictures(isSavedServer, plexCredentials).build() },
                ),
            )
        }.apply {
            if (context.isLowOnMemory()) memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
        }.build()
