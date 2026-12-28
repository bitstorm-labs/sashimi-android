package dev.bitstorm.sashimi.cast

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.bitstorm.sashimi.MainActivity
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.cast.CastPlayback
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.episodeLetters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Runs from when a TV is picked until nothing plays on it any more: the notification and the lock screen's controls, and
 * what keeps this device up and awake, as the TV gets its video through it. On its own screen the app needs none of this and
 * pauses when it is left.
 */
@OptIn(UnstableApi::class)
class CastService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaSession? = null
    private var player: CastSessionPlayer? = null
    private lateinit var awake: PowerManager.WakeLock
    private lateinit var wifi: WifiManager.WifiLock

    private val stopCommand = SessionCommand(STOP, Bundle.EMPTY)

    override fun onCreate() {
        super.onCreate()
        val name = "$packageName:cast"
        awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, name)
        awake.setReferenceCounted(false)
        // The one that replaces it only works for an app that is on screen.
        @Suppress("DEPRECATION")
        wifi = applicationContext.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, name)
        wifi.setReferenceCounted(false)
        val notification =
            DefaultMediaNotificationProvider
                .Builder(this)
                .setChannelId("cast")
                .setChannelName(R.string.cast_channel)
                .build()
        notification.setSmallIcon(R.drawable.ic_cast)
        setMediaNotificationProvider(notification)
        ServiceLocator.casting?.playback?.let(::follow)
    }

    private fun follow(playback: CastPlayback) {
        val player =
            CastSessionPlayer(playback, mainLooper, { getString(R.string.cast_connecting, it) }) { resources.episodeLetters() }.also {
                this.player =
                    it
            }
        val stop =
            CommandButton
                .Builder(CommandButton.ICON_STOP)
                .setDisplayName(getString(R.string.cast_stop))
                .setSessionCommand(stopCommand)
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .build()
        val controls = Intent(this, MainActivity::class.java).setAction(ACTION_CONTROLS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val session =
            MediaSession
                .Builder(this, player)
                .setId("sashimi-cast")
                .setSessionActivity(PendingIntent.getActivity(this, 0, controls, PendingIntent.FLAG_IMMUTABLE))
                .setMediaButtonPreferences(listOf(stop))
                .setCallback(StopButton(playback))
                .build()
                .also { this.session = it }
        addSession(session)
        scope.launch {
            playback.isInUse.collect { if (!it) end() }
        }
        scope.launch {
            combine(playback.state, playback.connectingTo) { state, name -> state != null || name != null }.collect { player.refresh() }
        }
        scope.launch {
            combine(playback.state, playback.connectingTo) { state, name ->
                name != null || state?.isPlaying == true || state?.isLoading == true
            }.distinctUntilChanged().collectLatest { isBusy ->
                if (!isBusy) delay(PAUSED_AWAKE_MS)
                stayAwake(isBusy)
            }
        }
        scope.launch {
            playback.state
                .map { state -> state?.item?.let { state.serverId to it } }
                .filterNotNull()
                .distinctUntilChanged()
                .collectLatest { (serverId, item) -> player.show(item.id, pictureOf(serverId, item)) }
        }
    }

    /** As it is, and not where it is: that would tell the system the server's address, and on Plex the sign-in. */
    private suspend fun pictureOf(
        serverId: String,
        item: BaseItemDto,
    ): ByteArray? {
        val client = ServiceLocator.clientForServer(serverId) ?: return null
        val address = ImageUrlBuilder { client }.cardPoster(item, PICTURE_WIDTH) ?: return null
        val request =
            ImageRequest
                .Builder(this)
                .data(address)
                .allowHardware(false)
                .build()
        val picture = (applicationContext.imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap() ?: return null
        return withContext(Dispatchers.Default) {
            ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, PICTURE_QUALITY, it) }.toByteArray()
        }
    }

    // Until the end, however long that is: it is let go of in onDestroy, whatever ends this.
    @android.annotation.SuppressLint("WakelockTimeout")
    private fun stayAwake(isBusy: Boolean) {
        if (isBusy) {
            awake.acquire()
            wifi.acquire()
        } else {
            awake.release()
            wifi.release()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** In front also while the TV is paused: it goes on with a remote too, and asks this device for the rest. */
    override fun onUpdateNotification(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ) = super.onUpdateNotification(
        session,
        ServiceLocator.casting
            ?.playback
            ?.isInUse
            ?.value == true,
    )

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        super.onStartCommand(intent, flags, startId)
        // Nothing to come back to once the app was ended: the relay went with it.
        if (ServiceLocator.casting
                ?.playback
                ?.isInUse
                ?.value != true
        ) {
            end()
        }
        return START_NOT_STICKY
    }

    /** Swiped away, it still plays on the TV. */
    override fun onTaskRemoved(rootIntent: Intent?) = Unit

    private fun end() {
        session?.let {
            removeSession(it)
            it.release()
        }
        session = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.release()
        session = null
        player?.release()
        stayAwake(isBusy = false)
        super.onDestroy()
    }

    private inner class StopButton(
        private val playback: CastPlayback,
    ) : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult
                .AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                        .buildUpon()
                        .add(stopCommand)
                        .build(),
                ).build()

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == STOP) playback.stop(bringsBack = false)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    companion object {
        /** Of the intent that opens the app at the controls. */
        const val ACTION_CONTROLS = "dev.bitstorm.sashimi.CAST_CONTROLS"
        private const val STOP = "dev.bitstorm.sashimi.STOP_CASTING"
        private const val PAUSED_AWAKE_MS = 10 * 60_000L
        private const val PICTURE_WIDTH = 400
        private const val PICTURE_QUALITY = 85

        /** Only works while the app is on screen, where a TV is picked. */
        fun start(context: Context) {
            val service = Intent(context, CastService::class.java)
            try {
                context.startService(service)
            } catch (_: IllegalStateException) {
                // The app was left in that very moment. MainActivity asks again when it is back.
            }
        }
    }
}
