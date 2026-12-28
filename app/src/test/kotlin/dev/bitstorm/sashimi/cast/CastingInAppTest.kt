package dev.bitstorm.sashimi.cast

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.core.cast.CastConnection
import dev.bitstorm.sashimi.core.cast.CastPlayback
import dev.bitstorm.sashimi.core.cast.CastRequest
import dev.bitstorm.sashimi.core.cast.FakeCastDevices
import dev.bitstorm.sashimi.core.cast.InMemoryCastLedger
import dev.bitstorm.sashimi.core.remote.RemoteCommand
import dev.bitstorm.sashimi.core.session.PrefsServerStore
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.cast.PlayHereOrOnTv
import dev.bitstorm.sashimi.ui.nav.PlayerRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * What the app does around casting: the service that keeps it up, and the player that makes way for the TV.
 * A sandbox of its own: the app's own objects stay for as long as the process does.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, instrumentedPackages = ["dev.bitstorm.sashimi.casting"])
class CastingInAppTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val devices = FakeCastDevices().apply { answers = false }

    /** The server never says what the title is, so that it stays on its way to the TV. */
    private val silence = CountDownLatch(1)
    private val client =
        StubJellyfin()
            .apply {
                answer = {
                    silence.await(20, TimeUnit.SECONDS)
                    null
                }
            }.client()
    private val playback: CastPlayback get() = ServiceLocator.casting!!.playback
    private var service: ServiceController<CastService>? = null

    @Before
    fun setUp() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
        // Read by the first of these tests, and kept.
        PrefsServerStore(app).run {
            saveServers(listOf(ServerConfig("home", "Home", "http://home.test", "Me", "u")))
            setActiveServerId("home")
        }
        ServiceLocator.init(app)
        ServiceLocator.startCasting(app, devices, InMemoryCastLedger()) { commands }
        settle()
        while (shadowOf(app).nextStartedService != null) Unit
    }

    @After
    fun tearDown() {
        playback.stop(bringsBack = false)
        silence.countDown()
        settle()
        service?.destroy()
    }

    private fun settle() = repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }

    private var serverId = "server"
    private val commands = MutableSharedFlow<RemoteCommand>()

    private fun pick() {
        playback.castTo("tv", this) { CastRequest(client, serverId, "e1", startMs = 0) }
        settle()
    }

    private fun connects() {
        devices.connection.value = CastConnection.Connected(devices.tv)
        settle()
        assertEquals("e1", playback.state.value?.itemId)
    }

    private fun startedService() = shadowOf(app).nextStartedService?.component?.className

    private fun runService(): CastService {
        val running = Robolectric.buildService(CastService::class.java).create().startCommand(0, 1)
        service = running
        settle()
        return running.get()
    }

    private fun CastService.notificationTitle() =
        shadowOf(this)
            .lastForegroundNotification
            ?.extras
            ?.getCharSequence("android.title")
            ?.toString()

    @Test
    fun `the service begins when the TV is picked, while the app is still on screen`() {
        pick()
        assertNull(playback.state.value)
        assertEquals(CastService::class.java.name, startedService())
        connects()
        assertNull("and not again from out of sight", startedService())
    }

    @Test
    fun `it is in front while the TV is being connected, and stays for what plays`() {
        pick()
        val service = runService()
        assertEquals("Connecting to Living Room TV", service.notificationTitle())
        assertTrue(ShadowPowerManager.getLatestWakeLock().isHeld)
        connects()
        assertFalse(shadowOf(service).isStoppedBySelf)
        assertFalse(shadowOf(service).isForegroundStopped)
        playback.stop(bringsBack = false)
        settle()
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertTrue(shadowOf(service).isForegroundStopped)
        this.service?.destroy()
        this.service = null
        assertFalse(ShadowPowerManager.getLatestWakeLock().isHeld)
    }

    @Test
    fun `it stops when the TV can't be reached`() {
        pick()
        val service = runService()
        assertFalse(shadowOf(service).isStoppedBySelf)
        devices.connection.value = CastConnection.Failed("Living Room TV")
        settle()
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertTrue(shadowOf(service).isForegroundStopped)
    }

    @Test
    fun `with nothing to play it stops at once`() = assertTrue(shadowOf(runService()).isStoppedBySelf)

    private var wentToTv = 0
    private var askedForTv = 0

    private fun open(route: PlayerRoute): StateRestorationTester {
        val screen = StateRestorationTester(compose)
        screen.setContent {
            PlayHereOrOnTv(route, onTv = { wentToTv++ }, requestOf = {
                askedForTv++
                CastRequest(client, "server", it.itemId, startMs = 0)
            }) { Text("player") }
        }
        compose.waitForIdle()
        return screen
    }

    private fun showsPlayer() = compose.onNodeWithText("player").assertExists()

    @Test
    fun `the player makes way once its title is on the TV, also when the screen is built again`() {
        val screen = open(PlayerRoute("e1", startFromBeginning = true))
        showsPlayer()
        pick()
        compose.waitForIdle()
        assertEquals("it plays here until then", 0, wentToTv)
        connects()
        compose.waitForIdle()
        assertEquals(1, wentToTv)
        val before = playback.state.value
        screen.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals(before, playback.state.value)
        assertEquals("the TV just goes on", 0, askedForTv)
        assertEquals(2, wentToTv)
    }

    @Test
    fun `a title opened while the TV plays goes to the TV`() {
        pick()
        connects()
        open(PlayerRoute("47673"))
        compose.onNodeWithText("player").assertDoesNotExist()
        assertEquals(1, wentToTv)
        assertEquals("47673", playback.state.value?.itemId)
    }

    @Test
    fun `a trailer stays here while the TV plays`() {
        pick()
        connects()
        open(PlayerRoute("47673", trailerItemId = "t"))
        showsPlayer()
        assertEquals(0, wentToTv)
        assertNotNull(playback.state.value)
    }

    @Test
    fun `signed out of its server it ends, and so it does on Stop from its server's dashboard`() {
        pick()
        connects()
        runBlocking { ServiceLocator.session.restoreSession() }
        settle()
        assertNull("nobody is signed in", playback.state.value)

        // The socket is the active server's.
        listOf("another" to false, "home" to true).forEach { (server, ends) ->
            serverId = server
            pick()
            connects()
            stopsOnDashboard()
            assertEquals(server, ends, playback.state.value == null)
            playback.stop(bringsBack = false)
            settle()
        }
    }

    private fun stopsOnDashboard() {
        CoroutineScope(Dispatchers.Main).launch { commands.emit(RemoteCommand.Stop) }
        settle()
    }
}
