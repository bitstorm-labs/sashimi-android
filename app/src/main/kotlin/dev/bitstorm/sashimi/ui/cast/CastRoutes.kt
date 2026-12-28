package dev.bitstorm.sashimi.ui.cast

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.bitstorm.sashimi.core.cast.CastRequest
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.nav.PlayerRoute
import dev.bitstorm.sashimi.ui.util.rememberImageWidth
import dev.bitstorm.sashimi.ui.util.rememberServerImages

/** What the app's pages need of casting, around the parts that know nothing of the rest of the app. */
@Composable
internal fun rememberIsCasting(): Boolean {
    val casting = remember { ServiceLocator.casting } ?: return false
    val state by casting.playback.state.collectAsStateWithLifecycle()
    return state != null
}

/**
 * [player], or the TV when something plays there already: a title opened then is meant for it. A channel and a trailer
 * always play here.
 */
@Composable
internal fun PlayHereOrOnTv(
    route: PlayerRoute,
    onTv: () -> Unit,
    requestOf: (PlayerRoute) -> CastRequest? = ::castRequest,
    player: @Composable () -> Unit,
) {
    val isCasting = rememberIsCasting()
    // Or the player here has handed its title over. Kept when the screen is built again: the TV isn't to start over then.
    val wasCasting = rememberSaveable { isCasting }
    val request =
        remember {
            val isTitle = route.channelId == null && route.trailerItemId == null
            if (isCasting && wasCasting && isTitle) requestOf(route) else null
        }
    val goes = isCasting && route.channelId == null && route.trailerItemId == null && (request != null || !wasCasting)
    val go by rememberUpdatedState(onTv)
    LaunchedEffect(goes) {
        if (!goes) return@LaunchedEffect
        request?.let { ServiceLocator.casting?.playback?.play(it) }
        go()
    }
    if (request == null) player()
}

/** Null for a title that no server can be asked for. */
private fun castRequest(route: PlayerRoute): CastRequest? {
    val downloadFrom = route.downloadServerId ?: if (route.serverId == null) ServiceLocator.downloadServerFor(route.itemId) else null
    val serverId = ServiceLocator.playbackServerId(route.serverId, downloadFrom) ?: return null
    val client = ServiceLocator.playbackClientFor(route.serverId, downloadFrom) ?: return null
    if (!ServiceLocator.serverClients.isFor(client, serverId)) return null
    return CastRequest(client.forThisAccount(), serverId, route.itemId, startMs = if (route.startFromBeginning) 0 else null)
}

@Composable
internal fun CastRouteScreen(
    onClose: () -> Unit,
    onBackHere: (PlayerRoute) -> Unit,
) {
    val casting = ServiceLocator.casting
    if (casting == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val showsEpisodes by ServiceLocator.appSettings.showEpisodeButtons.collectAsStateWithLifecycle()
    val images = rememberServerImages()
    val width = rememberImageWidth(PICTURE_WIDTH)
    CastScreen(
        playback = casting.playback,
        showsEpisodes = showsEpisodes,
        onClose = onClose,
        onBackHere = { back ->
            val isActive = back.serverId == ServiceLocator.session.activeServerId.value
            onBackHere(PlayerRoute(back.itemId, serverId = back.serverId.takeIf { !isActive }, downloadServerId = back.serverId))
        },
        pictureOf = { serverId, item -> images(serverId)?.wide(item, width) },
    )
}

@Composable
internal fun CastRouteBar(
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playback = ServiceLocator.casting?.playback ?: return
    val state by playback.state.collectAsStateWithLifecycle()
    val current = state ?: return
    val images = rememberServerImages()
    val width = rememberImageWidth(BAR_PICTURE_WIDTH)
    val picture = remember(current.serverId, current.item) { current.item?.let { images(current.serverId)?.wide(it, width) } }
    CastBar(
        state = current,
        positionMs = remember(playback) { { playback.positionMs } },
        onOpen = onOpen,
        onPlayPause = playback::playPause,
        onStop = { playback.stop(bringsBack = false) },
        modifier = modifier,
        picture = picture,
    )
}

/** From the notification. */
@Composable
internal fun OpenCastControls(
    isCasting: Boolean,
    onOpen: () -> Unit,
) {
    val wanted by ServiceLocator.wantsCastControls.collectAsStateWithLifecycle()
    val open by rememberUpdatedState(onOpen)
    LaunchedEffect(wanted) {
        if (!wanted) return@LaunchedEffect
        ServiceLocator.wantsCastControls.value = false
        if (isCasting) open()
    }
}

/** Says why it isn't on the TV any more, where the player that takes over doesn't. */
@Composable
internal fun CastEndMessages(isAtControls: () -> Boolean) {
    val playback = ServiceLocator.casting?.playback ?: return
    val context = LocalContext.current
    val resources by rememberUpdatedState(LocalResources.current)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val atControls by rememberUpdatedState(isAtControls)
    LaunchedEffect(playback) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            playback.ends.collect { end ->
                if (atControls() && playback.handedBack() != null) return@collect
                castMessage(resources, end.tvName, end.trouble)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
            }
        }
    }
}

private val PICTURE_WIDTH = 640.dp
private val BAR_PICTURE_WIDTH = 71.dp
