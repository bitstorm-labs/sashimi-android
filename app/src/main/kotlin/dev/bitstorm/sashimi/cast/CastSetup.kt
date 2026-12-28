package dev.bitstorm.sashimi.cast

import android.content.Context
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions

/**
 * How the Cast library is to behave, which it reads the name of from the manifest. It is only the line to the TV: the
 * notification, the way back to a TV and what is played are the app's own, so everything it does of that is off.
 */
class CastSetup : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions =
        CastOptions
            .Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            // The relay is gone with the app, so there is no going back to what the TV played.
            .setResumeSavedSession(false)
            .setEnableReconnectionService(false)
            .setRemoteToLocalEnabled(false)
            .setSessionTransferEnabled(false)
            .setStopReceiverApplicationWhenEndingSession(true)
            .setCastMediaOptions(
                CastMediaOptions
                    .Builder()
                    .setNotificationOptions(null)
                    .setMediaSessionEnabled(false)
                    .build(),
            ).build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}
