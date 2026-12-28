package dev.bitstorm.sashimi

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import dev.bitstorm.sashimi.cast.CastService
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.herotrailer.DetailAmbience
import dev.bitstorm.sashimi.ui.shell.MainScreen
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import dev.bitstorm.sashimi.ui.tv.TvActivity
import dev.bitstorm.sashimi.ui.util.isTelevision
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Links and launchers that only know a phone's entry end up here on a TV too.
        if (isTelevision(this)) {
            readLink(savedInstanceState != null)
            startActivity(Intent(this, TvActivity::class.java))
            finish()
            return
        }
        // Built again inside the small window, and nothing else will say so for a while.
        _isInPip.value = isInPictureInPictureMode
        // Sashimi is dark whatever the phone's theme is; left to itself, this goes by the phone's.
        // The second colour is what Android puts behind the back, home and recents buttons of a dark app.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.argb(0x80, 0x1b, 0x1b, 0x1b)) { true },
        )
        // Stash any launch deep link; AppShell resolves it once authenticated.
        // Only on a fresh launch: a recreation (rotation, density, theme,
        // language) or a relaunch from Recents carries the same old intent, and
        // re-stashing it reopened the linked item every time.
        readLink(savedInstanceState != null)
        setContent {
            SashimiTheme {
                val windowSizeClass = calculateWindowSizeClass(this)
                MainScreen(
                    session = ServiceLocator.session,
                    widthSizeClass = windowSizeClass.widthSizeClass,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        stashDeepLink(intent)
        forgetIntent()
    }

    private fun readLink(hasSavedState: Boolean) {
        if (isFreshLaunch(hasSavedState, intent?.flags ?: 0)) stashDeepLink(intent)
        forgetIntent()
    }

    /**
     * Whether the activity is currently in a PiP window.
     *
     * The player draws its own chrome (close button, title, 40dp seek icons,
     * 56dp play button, scrubber) sized for a full screen. Nothing tracked PiP,
     * so all of that stayed composited over a thumbnail-sized window until the
     * 5-second auto-hide happened to fire.
     */
    val isInPip: StateFlow<Boolean> get() = _isInPip

    private val _isInPip = MutableStateFlow(false)

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        _isInPip.value = isInPictureInPictureMode
        // Not from the screen: that stands still once the window is closed.
        ServiceLocator.reminders.isInSmallWindow = isInPictureInPictureMode
    }

    // The session socket (#161) is wanted while the app is visible. A PiP window
    // keeps the activity STARTED, so PiP playback stays reachable.
    override fun onStart() {
        super.onStart()
        ServiceLocator.remotePresence.setForeground(true)
        if (ServiceLocator.casting
                ?.playback
                ?.isInUse
                ?.value == true
        ) {
            CastService.start(this)
        }
    }

    override fun onResume() {
        super.onResume()
        // Re-check connectivity on every foreground so a stale offline state (e.g.
        // from background network blocking) can't survive a minimize→return cycle.
        ServiceLocator.networkMonitor.refresh()
        // Second chance for progress stashed while offline: isOnline only fires
        // on a transition, so a device already online at process start never
        // triggers a sync on its own.
        ServiceLocator.downloadManager.syncNow()
        // Keep next episodes downloaded: catch up on what was watched elsewhere.
        ServiceLocator.keepNextSync.scheduleSync()
    }

    /**
     * Theme songs and hero trailers stop when the app leaves the foreground.
     *
     * ON_STOP rather than ON_PAUSE, per the player lesson: a PiP window keeps
     * the activity STARTED, and pausing on ON_PAUSE would also silence the
     * theme for a transient dialog. `isChangingConfigurations` excludes the
     * rotate/fold case, where the activity is torn down and immediately rebuilt
     * and the user never actually left.
     */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            DetailAmbience.onAppBackgrounded()
            ServiceLocator.remotePresence.setForeground(false)
        }
    }

    private fun stashDeepLink(intent: Intent?) {
        if (intent?.action == CastService.ACTION_CONTROLS) ServiceLocator.wantsCastControls.value = true
        val data = intent?.data ?: return
        if (data.scheme == "sashimi") ServiceLocator.setPendingDeepLink(data.toString())
    }
}

/**
 * Links are read in one place: [ServiceLocator.setPendingDeepLink]. The navigation
 * library looks for routes in the starting intent as well, so it gets an empty
 * one, before any content is shown.
 */
internal fun Activity.forgetIntent() {
    intent = Intent()
}

/**
 * Whether onCreate should act on the launch intent's deep link: not when the
 * activity is being recreated from saved state, and not when Android replays
 * the original intent because the app was reopened from Recents.
 */
internal fun isFreshLaunch(
    hasSavedState: Boolean,
    intentFlags: Int,
): Boolean = !hasSavedState && intentFlags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
