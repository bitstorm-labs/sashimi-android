package dev.bitstorm.sashimi.cast

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.media.CastMediaOptions
import dev.bitstorm.sashimi.core.cast.TvEnd
import dev.bitstorm.sashimi.core.cast.TvState
import dev.bitstorm.sashimi.core.cast.TvStatus
import dev.bitstorm.sashimi.core.cast.TvVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** What the Cast library brings into the app, and what this app lets out through it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CastManifestTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val everything =
        app.packageManager.getPackageInfo(
            app.packageName,
            PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PERMISSIONS or
                PackageManager.GET_META_DATA or PackageManager.MATCH_DISABLED_COMPONENTS,
        )

    @Test
    fun `the service is for playing media, and nobody else's`() {
        val service = everything.services!!.single { it.name == CastService::class.java.name }
        assertFalse(service.exported)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK, service.foregroundServiceType)
        val asked = everything.requestedPermissions!!.toSet()
        assertTrue(Manifest.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK in asked)
    }

    @Test
    fun `no component of the Cast library can be reached from outside or comes back by itself`() {
        val google = (everything.services!!.toList() + everything.receivers!!).filter { it.name.startsWith("com.google.android.") }
        assertEquals(emptyList<String>(), google.filter { it.exported }.map { it.name })
        assertFalse(google.any { it.name.endsWith("ReconnectionService") || it.name.endsWith("MediaIntentReceiver") })
    }

    @Test
    fun `its statistics have nowhere to go`() {
        val name = ComponentName(app, "com.google.android.datatransport.runtime.backends.TransportBackendDiscovery")
        val backends = app.packageManager.getServiceInfo(name, PackageManager.GET_META_DATA).metaData
        assertTrue("${backends?.keySet()}", backends?.keySet().orEmpty().none { it.startsWith("backend:") })
    }

    @Test
    fun `the library shows nothing and plays nothing by itself`() {
        val options = CastSetup().getCastOptions(app)
        assertEquals("CC1AD845", options.receiverApplicationId)
        assertFalse(options.resumeSavedSession)
        assertFalse(options.enableReconnectionService)
        assertNull(options.castMediaOptions?.notificationOptions)
        assertFalse(options.castMediaOptions?.let(CastMediaOptions::getMediaSessionEnabled) ?: true)
        val named = app.packageManager.getApplicationInfo(app.packageName, PackageManager.GET_META_DATA).metaData
        assertEquals(CastSetup::class.java.name, named.getString("com.google.android.gms.cast.framework.OPTIONS_PROVIDER_CLASS_NAME"))
    }

    @Test
    fun `the TV is told the relay's address, the words and the place, and nothing else`() {
        val url = "http://10.0.0.5:4000/key/0.m3u8"
        val request = castRequest(TvVideo(url, "The Show", "S1:E1 · Part 1", startMs = 60_000, durationMs = 1_200_000, plays = true))
        val said = request.toJson()
        assertEquals(setOf("media", "autoplay", "currentTime"), said.keys().asSequence().toSet() - setOf("playbackRate", "requestId"))
        val media = said.getJSONObject("media")
        assertEquals(url, media.getString("contentId"))
        assertEquals("ts", media.getString("hlsSegmentFormat"))
        assertEquals("mpeg2_ts", media.getString("hlsVideoSegmentFormat"))
        assertEquals("BUFFERED", media.getString("streamType"))
        val words = media.getJSONObject("metadata")
        assertEquals(setOf("metadataType", "title", "subtitle"), words.keys().asSequence().toSet())
        assertEquals(
            emptySet<String>(),
            media.keys().asSequence().toSet() -
                setOf("contentId", "streamType", "contentType", "metadata", "duration", "hlsSegmentFormat", "hlsVideoSegmentFormat"),
        )
    }

    @Test
    fun `the library's numbers become what the TV is doing, and why it stopped`() {
        val url = "http://10.0.0.5:4000/key/0.m3u8"
        val states =
            mapOf(
                MediaStatus.PLAYER_STATE_PLAYING to TvState.PLAYING,
                MediaStatus.PLAYER_STATE_PAUSED to TvState.PAUSED,
                MediaStatus.PLAYER_STATE_BUFFERING to TvState.BUFFERING,
                MediaStatus.PLAYER_STATE_LOADING to TvState.BUFFERING,
                MediaStatus.PLAYER_STATE_UNKNOWN to TvState.IDLE,
            )
        states.forEach { (said, state) ->
            // The reason is left over from the video before while the next one is on.
            assertEquals(TvStatus(state, url), tvStatus(said, MediaStatus.IDLE_REASON_NONE, url))
            if (state != TvState.IDLE) assertEquals(TvStatus(state, url), tvStatus(said, MediaStatus.IDLE_REASON_FINISHED, url))
        }
        val ends =
            mapOf(
                MediaStatus.IDLE_REASON_NONE to TvEnd.NONE,
                MediaStatus.IDLE_REASON_FINISHED to TvEnd.FINISHED,
                MediaStatus.IDLE_REASON_CANCELED to TvEnd.STOPPED,
                MediaStatus.IDLE_REASON_ERROR to TvEnd.FAILED,
                MediaStatus.IDLE_REASON_INTERRUPTED to TvEnd.NONE,
            )
        ends.forEach { (said, end) -> assertEquals(TvStatus(TvState.IDLE, url, end), tvStatus(MediaStatus.PLAYER_STATE_IDLE, said, url)) }
        assertEquals("nothing said yet", TvStatus(), tvStatus(null, null, null))
    }

    /** A TV has no Play services module for it, and loading a class of the library there could end the app. */
    @Test
    fun `only the parts behind the seam know the library`() {
        val root = listOf("src/main/kotlin", "app/src/main/kotlin").map(::File).first { it.exists() }
        val uses =
            root
                .walk()
                .filter { it.extension == "kt" }
                .filter { "com.google.android.gms" in it.readText() || "androidx.mediarouter" in it.readText() }
        assertEquals(setOf("CastSetup.kt", "GoogleCastDevices.kt"), uses.map { it.name }.toSet())
    }
}
