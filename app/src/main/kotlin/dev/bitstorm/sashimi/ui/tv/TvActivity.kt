package dev.bitstorm.sashimi.ui.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.herotrailer.DetailAmbience
import dev.bitstorm.sashimi.ui.tv.focus.setTvContent
import dev.bitstorm.sashimi.ui.tv.shell.TvShell

/**
 * The Android TV app (#164). Declared in the debug manifest only, so release
 * builds neither start it nor carry its code.
 */
class TvActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTvContent { SashimiTvTheme { TvApp(ServiceLocator.session) { TvShell(ServiceLocator.session, signInAgain = it) } } }
    }

    // The session socket is wanted while the app is on screen, as on the phone.
    override fun onStart() {
        super.onStart()
        ServiceLocator.remotePresence.setForeground(true)
    }

    // A TV resumes from sleep with a stale idea of the network.
    override fun onResume() {
        super.onResume()
        ServiceLocator.networkMonitor.refresh()
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        DetailAmbience.onAppBackgrounded()
        ServiceLocator.remotePresence.setForeground(false)
    }
}
