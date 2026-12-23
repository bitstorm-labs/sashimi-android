package dev.bitstorm.sashimi.ui.tv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import dev.bitstorm.sashimi.MainActivity
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.forgetIntent
import dev.bitstorm.sashimi.herotrailer.DetailAmbience
import dev.bitstorm.sashimi.ui.tv.focus.setTvContent
import dev.bitstorm.sashimi.ui.tv.shell.TvShell
import dev.bitstorm.sashimi.ui.util.isTelevision

/** The Android TV app (#164), started from a TV's home screen or by the phone's MainActivity on a TV. */
class TvActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // MainActivity has read the link already.
        forgetIntent()
        // Made for a remote: a phone or tablet that ends up here belongs in the phone app.
        if (!isTelevision(this)) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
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
