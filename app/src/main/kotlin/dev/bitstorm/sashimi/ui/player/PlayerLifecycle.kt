package dev.bitstorm.sashimi.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Tells the player when nobody can see it. The player belongs to the view model
 * and is released only when its route closes, so leaving the app stops nothing
 * by itself, and there is no notification to stop it with. Background playback
 * would be a product decision.
 *
 * ON_STOP, not ON_PAUSE: a picture-in-picture window keeps the activity STARTED.
 * Locking the screen stops it even then, while it still reports being in
 * picture-in-picture, so that must not be asked here.
 */
@Composable
internal fun WhileOutOfSight(
    onLeft: () -> Unit,
    onBack: () -> Unit,
) {
    val left by rememberUpdatedState(onLeft)
    val back by rememberUpdatedState(onBack)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) left()
                if (event == Lifecycle.Event.ON_START) back()
            }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

/**
 * Whether a stop means the viewer has left. A change of dark mode, font size or
 * language stops the activity only to build it again, and its picture-in-picture
 * window stays on screen: a scheduled switch to dark mode must not pause that.
 */
internal fun hasLeft(
    inPictureInPicture: Boolean,
    isChangingConfigurations: Boolean,
): Boolean = !(inPictureInPicture && isChangingConfigurations)

/**
 * Whether to start from the beginning, as the route asks. Set to false once that
 * has been done: when Android ends the app in the background, the route comes
 * back as it was, and would start the title over in the middle of watching it.
 */
@Composable
internal fun rememberStartOver(requested: Boolean): MutableState<Boolean> = rememberSaveable { mutableStateOf(requested) }
