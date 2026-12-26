package dev.bitstorm.sashimi.debug

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.session.PlexServerAddress
import dev.bitstorm.sashimi.core.session.PlexServerInfo
import dev.bitstorm.sashimi.di.ServiceLocator
import kotlinx.coroutines.launch

/**
 * Debug only. Adds the server of `tools/plex-stand-in.py` and opens the app on it, without a Plex account:
 * `adb shell am start -n dev.bitstorm.sashimi/.debug.AddPlexServerActivity --es url http://127.0.0.1:32499`
 *
 * Only an address on the device itself (`adb reverse`) or the emulator's computer is taken.
 */
class AddPlexServerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra("url").orEmpty().trimEnd('/')
        if (url.toUri().host !in LOCAL) {
            Toast.makeText(this, "Only a stand-in on this computer", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val token = intent.getStringExtra("token") ?: "stand-in-token"
        lifecycleScope.launch {
            ServiceLocator.session.addPlexServer(
                name = "Stand-in",
                url = url,
                username = "Tester",
                accountId = "stand-in-account",
                info =
                    PlexServerInfo(
                        "stand-in",
                        addresses = listOf(PlexServerAddress(url, isLocal = true, isRelay = false)),
                        lastGoodUri = url,
                    ),
                credential = Credential(token, ServiceLocator.plexSignIn.clientIdentifier),
            )
            startActivity(packageManager.getLaunchIntentForPackage(packageName)?.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK))
            finish()
        }
    }

    private companion object {
        val LOCAL = setOf("127.0.0.1", "localhost", "10.0.2.2")
    }
}
