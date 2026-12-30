package dev.bitstorm.sashimi.core.settingssync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.lists.StubServer
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.playback.VideoViewMode
import dev.bitstorm.sashimi.core.settings.AppSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.EmptyCoroutineContext

/** Several people on one device: what one of them chooses is never shown, or written, as another's. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsSyncAccountsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val stub = StubServer()
    private val client =
        JellyfinClient(deviceId = "test", httpClient = OkHttpClient.Builder().addInterceptor(stub).build())
    private val get = "GET /DisplayPreferences/sashimi-settings"
    private val post = "POST /DisplayPreferences/sashimi-settings"

    private val saved = mutableListOf("s1/ann", "s2/bob")
    private var account: String? = null
    private var clock = 7_000L
    private val pushes = mutableListOf<Job?>()
    private lateinit var service: SettingsSyncService
    private lateinit var device: SettingsAccounts
    private val state = PrefsSettingsSyncState(context) { account }

    @Before
    fun setUp() {
        prefs().edit().clear().commit()
        rowPrefs().edit().clear().commit()
    }

    private fun prefs() = context.getSharedPreferences(AppSettings.PREFS, Context.MODE_PRIVATE)

    private fun rowPrefs() = context.getSharedPreferences("sashimi_home_rows", Context.MODE_PRIVATE)

    private fun TestScope.launchApp() {
        device =
            SettingsAccounts(context, { account }, { saved }) { key ->
                pushes += service.localChanged(key)
            }
        service =
            SettingsSyncService(
                JellyfinSettingsSyncTransport(client),
                device.synced,
                state,
                backgroundScope,
                EmptyCoroutineContext,
                now = { clock },
            )
    }

    /** What the app does at a sign-in or switch, with [entry] as what the server has for that user. */
    private fun signIn(
        who: String,
        vararg entry: Pair<String, StampedValue>,
    ) {
        account = who
        client.configure(serverUrl = "http://${who.substringBefore('/')}.local", accessToken = "t-$who", userId = who.substringAfter('/'))
        serve(*entry)
        device.accountChanged()
    }

    private fun serve(vararg entry: Pair<String, StampedValue>) {
        val custom = JsonObject(entry.associate { (key, value) -> key to JsonPrimitive(StampedValueCodec.encode(value)) })
        stub.routes[get] = 200 to """{"Id":"sashimi-settings","CustomPrefs":$custom}"""
        stub.routes[post] = 204 to ""
    }

    private suspend fun settle() {
        pushes.forEach { it?.join() }
        pushes.clear()
    }

    private fun on(t: Long) = StampedValue(JsonPrimitive(true), t)

    private fun writtenFor(user: String): List<JsonObject> =
        stub.calls(post).filter { "userId=$user" in it.call }.map {
            Json.parseToJsonElement(it.body!!).jsonObject["CustomPrefs"]!!.jsonObject
        }

    @Test
    fun `an account with nothing stored gets the defaults, and none of the last one's settings are written to it`() =
        runTest {
            launchApp()
            signIn("s1/ann")
            device.settings.setAutoSkipIntro(true)
            device.settings.setPreferredAudioLanguage("fi")
            device.settings.videoViewModes.setDefault(VideoViewMode.ZOOM)
            device.settings.setShowLists(false)
            settle()

            signIn("s2/bob")
            service.reconcile()

            assertFalse(device.settings.autoSkipIntro.value)
            assertEquals("", device.settings.preferredAudioLanguage.value)
            assertEquals(VideoViewMode.NORMAL, device.settings.videoViewModes.defaultMode.value)
            assertTrue(device.settings.showLists.value)
            assertTrue(writtenFor("bob").isEmpty())
        }

    @Test
    fun `going back brings the first account's settings back, whatever the other one has`() =
        runTest {
            launchApp()
            signIn("s1/ann")
            device.settings.setResumeThresholdSeconds(600)
            settle()

            signIn("s2/bob", "resumeThresholdSeconds" to StampedValue(JsonPrimitive(60), 9_000))
            service.reconcile()
            assertEquals(60, device.settings.resumeThresholdSeconds.value)

            signIn("s1/ann", "resumeThresholdSeconds" to StampedValue(JsonPrimitive(600), 7_000))
            assertEquals(600, device.settings.resumeThresholdSeconds.value)
            service.reconcile()
            assertEquals(600, device.settings.resumeThresholdSeconds.value)
            assertEquals(1, writtenFor("ann").size)
        }

    @Test
    fun `a change made offline is sent when its account is back, with its own value`() =
        runTest {
            launchApp()
            signIn("s1/ann")
            stub.unreachable += get
            device.settings.setAutoSkipIntro(true)
            settle()
            stub.unreachable -= get

            signIn("s2/bob", "autoSkipIntro" to StampedValue(JsonPrimitive(false), 9_000))
            service.reconcile()
            assertTrue(writtenFor("bob").isEmpty())

            signIn("s1/ann")
            service.reconcile()

            assertEquals(on(7_000), StampedValueCodec.decode(writtenFor("ann").single()["autoSkipIntro"]))
        }

    @Test
    fun `a push that starts after the switch writes nothing to the next account`() =
        runTest {
            launchApp()
            signIn("s1/ann")
            device.settings.setAutoSkipIntro(true)
            // Not run yet: the scope's work starts when this test waits.
            signIn("s2/bob")
            settle()

            assertTrue(stub.calls(post).isEmpty())
        }

    @Test
    fun `a change right after a switch, before the app noticed it, is the new account's alone`() =
        runTest {
            launchApp()
            signIn("s1/ann")
            device.settings.setAutoSkipCredits(true)
            settle()

            account = "s2/bob"
            client.configure(serverUrl = "http://s2.local", accessToken = "t", userId = "bob")
            serve()
            device.settings.setAutoSkipIntro(true)
            settle()

            assertEquals(setOf("autoSkipIntro", "schema"), writtenFor("bob").single().keys)
            assertFalse(device.settings.autoSkipCredits.value)
            signIn("s1/ann")
            assertFalse(device.settings.autoSkipIntro.value)
            assertTrue(device.settings.autoSkipCredits.value)
        }

    @Test
    fun `after the upgrade every account keeps seeing the settings, and nothing is written`() =
        runTest {
            // As versions before this left it: one value for the device, and stamps from whoever.
            prefs()
                .edit()
                .putBoolean("autoSkipIntro", true)
                .putInt("resumeThresholdSeconds", 600)
                .putString("settingsSyncStamps", """{"autoSkipIntro":5000}""")
                .putString("settingsSyncStamps.s1/ann", """{"resumeThresholdSeconds":6000}""")
                .commit()
            launchApp()

            signIn("s1/ann")
            service.reconcile()
            assertTrue(device.settings.autoSkipIntro.value)
            assertEquals(600, device.settings.resumeThresholdSeconds.value)

            signIn(
                "s2/bob",
                "resumeThresholdSeconds" to StampedValue(JsonPrimitive(60), 300),
                "autoSkipIntro" to StampedValue(JsonPrimitive(false), 1),
            )
            service.reconcile()
            assertTrue(device.settings.autoSkipIntro.value)
            assertEquals("what the account has stored wins", 60, device.settings.resumeThresholdSeconds.value)

            assertTrue(stub.calls(post).isEmpty())
        }

    @Test
    fun `an upgrade changes nothing for a person who never shared the device`() =
        runTest {
            // Each device had seeded its own value at 1, and passed over the entry's ever since.
            saved.remove("s2/bob")
            val rows = listOf(HomeRowConfig.library(id = "m", name = "Movies"), HomeRowConfig.continueWatching(isEnabled = false))
            rowPrefs().edit().putString("homeRowOrder.s1/ann", Json.encodeToString(rows)).commit()
            prefs()
                .edit()
                .putBoolean("autoSkipIntro", true)
                .putInt("resumeThresholdSeconds", 600)
                .putBoolean("showListsInSideMenu", false)
                .putString(
                    "settingsSyncStamps.s1/ann",
                    """{"autoSkipIntro":1,"resumeThresholdSeconds":6000,"homeRows":1,"sideMenu":5000}""",
                ).commit()
            launchApp()
            val order = Json.parseToJsonElement("""[{"id":"continueWatching","on":true},{"id":"library:m","on":false}]""")
            val menu = Json.parseToJsonElement("""[{"id":"lists","menu":true},{"id":"library:m","menu":false}]""")
            signIn(
                "s1/ann",
                "autoSkipIntro" to StampedValue(JsonPrimitive(false), 1),
                "resumeThresholdSeconds" to StampedValue(JsonPrimitive(60), 5_000),
                "homeRows" to StampedValue(order, 1),
                "sideMenu" to StampedValue(menu, 5_000),
            )
            val before = device.rows.rows.value
            service.reconcile()

            assertTrue(device.settings.autoSkipIntro.value)
            assertEquals(600, device.settings.resumeThresholdSeconds.value)
            assertFalse(device.settings.showLists.value)
            assertFalse(continueWatching().isEnabled)
            assertEquals(before, device.rows.rows.value)
            assertTrue("what was seen is no reason to write", stub.calls(post).isEmpty())

            // A change made elsewhere since then still arrives.
            serve(
                "autoSkipIntro" to StampedValue(JsonPrimitive(false), 9_000),
                "homeRows" to StampedValue(order, 9_000),
                "sideMenu" to StampedValue(menu, 9_000),
            )
            service.reconcile()
            assertFalse(device.settings.autoSkipIntro.value)
            assertTrue(continueWatching().isEnabled)
            assertTrue(device.settings.showLists.value)
            assertTrue(stub.calls(post).isEmpty())
        }

    @Test
    fun `an upgrade from before sync keeps what was set`() =
        runTest {
            saved.remove("s2/bob")
            prefs().edit().putBoolean("autoSkipIntro", true).commit()
            launchApp()
            signIn(
                "s1/ann",
                "autoSkipIntro" to StampedValue(JsonPrimitive(false), 1),
                "autoSkipCredits" to on(1),
            )
            service.reconcile()

            assertTrue(device.settings.autoSkipIntro.value)
            assertTrue("never set here", device.settings.autoSkipCredits.value)
            assertTrue(stub.calls(post).isEmpty())
        }

    @Test
    fun `after the upgrade a change writes that setting alone`() =
        runTest {
            prefs().edit().putBoolean("autoSkipIntro", true).commit()
            launchApp()
            signIn("s1/ann")
            device.settings.setAutoSkipCredits(true)
            settle()

            service.reconcile()

            assertEquals(listOf(setOf("autoSkipCredits", "schema")), writtenFor("ann").map { it.keys }.distinct())
        }

    @Test
    fun `an account added after the upgrade starts from the defaults`() =
        runTest {
            prefs().edit().putBoolean("autoSkipIntro", true).commit()
            launchApp()
            signIn("s1/ann")

            saved += "s3/cat"
            signIn("s3/cat")
            service.reconcile()

            assertFalse(device.settings.autoSkipIntro.value)
            assertTrue(stub.calls(post).isEmpty())
        }

    @Test
    fun `an account added after the upgrade does not get somebody's Home order`() =
        runTest {
            launchApp()
            device.rows.updateLibraries(listOf(JellyfinLibrary(id = "m", name = "Movies")))
            device.rows.toggleRow(HomeRowConfig.CONTINUE_WATCHING_ID)
            settle()
            signIn("s1/ann")
            assertFalse(continueWatching().isEnabled)
            signIn("s2/bob")
            assertFalse(continueWatching().isEnabled)

            saved += "s3/cat"
            signIn("s3/cat")

            assertTrue(continueWatching().isEnabled)
        }

    private fun continueWatching() =
        device.rows.rows.value
            .first { it.kind == HomeRowConfig.Kind.CONTINUE_WATCHING }

    @Test
    fun `signing out and in again keeps the settings, and what was not sent yet`() =
        runTest {
            launchApp()
            signIn("s1/ann")
            stub.unreachable += get
            device.settings.setAutoSkipIntro(true)
            settle()
            stub.unreachable -= get

            // The entry is gone, and signing in makes a new one.
            saved -= "s1/ann"
            account = null
            device.accountChanged()
            saved += "s9/ann"
            signIn("s9/ann")
            service.reconcile()

            assertTrue(device.settings.autoSkipIntro.value)
            assertNotNull(writtenFor("ann").single()["autoSkipIntro"])
            assertNull(prefs().getString("settingsSyncStamps.s1/ann", null))
        }

    @Test
    fun `signing out and in again keeps the Home order, and a change to it not sent yet`() =
        runTest {
            launchApp()
            signIn("s1/ann")
            device.rows.updateLibraries(listOf(JellyfinLibrary(id = "m", name = "Movies"), JellyfinLibrary(id = "t", name = "TV")))
            stub.unreachable += get
            device.rows.moveRow("t", "m")
            device.rows.toggleRow(HomeRowConfig.CONTINUE_WATCHING_ID)
            settle()
            stub.unreachable -= get
            val order = device.rows.rows.value

            saved -= "s1/ann"
            account = null
            device.accountChanged()
            saved += "s9/ann"
            signIn("s9/ann")
            assertEquals(order, device.rows.rows.value)
            service.reconcile()

            assertEquals(order, device.rows.rows.value)
            assertEquals(7_000L, StampedValueCodec.decode(writtenFor("ann").single()["homeRows"])?.t)
            assertFalse(rowPrefs().contains("homeRowOrder.s1/ann"))
        }

    @Test
    fun `another user of the same server does not get the Home order of one who signed out`() =
        runTest {
            launchApp()
            signIn("s1/ann")
            device.rows.toggleRow(HomeRowConfig.CONTINUE_WATCHING_ID)
            settle()
            saved -= "s1/ann"
            saved += "s9/cat"
            signIn("s9/cat")

            assertTrue(continueWatching().isEnabled)
        }

    @Test
    fun `the settings are the account's after a restart`() =
        runTest {
            launchApp()
            signIn("s1/ann")
            device.settings.setUse24HourTime(true)
            settle()
            signIn("s2/bob")

            launchApp()
            assertFalse(device.settings.use24HourTime.value)
            signIn("s1/ann")

            assertTrue(device.settings.use24HourTime.value)
        }
}
