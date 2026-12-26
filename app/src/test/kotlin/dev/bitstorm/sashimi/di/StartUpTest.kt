package dev.bitstorm.sashimi.di

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.Security
import java.security.cert.Certificate
import java.util.Collections
import java.util.Date
import java.util.concurrent.CopyOnWriteArrayList

/** Where the keystore was opened from, which the store of the tokens needs first. */
private val openedOnMain = CopyOnWriteArrayList<Boolean>()

/** A keystore that can't be used, as on a phone that isn't ready. */
class NoKeystore : KeyStoreSpi() {
    init {
        openedOnMain += Looper.myLooper() == Looper.getMainLooper()
    }

    override fun engineLoad(
        stream: InputStream?,
        password: CharArray?,
    ) = error("no keystore")

    override fun engineGetKey(
        alias: String?,
        password: CharArray?,
    ): Key? = null

    override fun engineGetCertificateChain(alias: String?): Array<Certificate>? = null

    override fun engineGetCertificate(alias: String?): Certificate? = null

    override fun engineGetCreationDate(alias: String?): Date? = null

    override fun engineSetKeyEntry(
        alias: String?,
        key: Key?,
        password: CharArray?,
        chain: Array<out Certificate>?,
    ) = Unit

    override fun engineSetKeyEntry(
        alias: String?,
        key: ByteArray?,
        chain: Array<out Certificate>?,
    ) = Unit

    override fun engineSetCertificateEntry(
        alias: String?,
        cert: Certificate?,
    ) = Unit

    override fun engineDeleteEntry(alias: String?) = Unit

    override fun engineAliases() = Collections.emptyEnumeration<String>()

    override fun engineContainsAlias(alias: String?) = false

    override fun engineSize() = 0

    override fun engineIsKeyEntry(alias: String?) = false

    override fun engineIsCertificateEntry(alias: String?) = false

    override fun engineGetCertificateAlias(cert: Certificate?): String? = null

    override fun engineStore(
        stream: OutputStream?,
        password: CharArray?,
    ) = Unit
}

@Suppress("DEPRECATION")
private class Keystores : Provider("AndroidKeyStore", 1.0, "for a test") {
    init {
        putService(Service(this, "KeyStore", "AndroidKeyStore", NoKeystore::class.java.name, null, null))
    }
}

/** The app's own objects, made as they are at launch. A sandbox of its own: they stay for as long as the process does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, instrumentedPackages = ["dev.bitstorm.sashimi.startup"])
class StartUpTest {
    @Before
    fun setUp() {
        Security.addProvider(Keystores())
    }

    @After
    fun tearDown() = Security.removeProvider("AndroidKeyStore")

    @Test
    fun `the store of the tokens isn't opened on the thread that starts the app`() {
        val app: Application = ApplicationProvider.getApplicationContext()
        WorkManager.initialize(app, Configuration.Builder().build())
        ServiceLocator.init(app)
        assertEquals(emptyList<Boolean>(), openedOnMain.filter { it })
        // It is what opens it: with Plex signed in to, and not before.
        ServiceLocator.plexAccount.token()
        assertTrue("this would have been noticed", openedOnMain.any { it })
    }
}
