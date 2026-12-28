package dev.bitstorm.sashimi.ui.wrapped

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class WrappedHomeRowTest {
    @Test
    fun `the card title matches Roku and the Apple apps`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Your 2026, wrapped", context.getString(R.string.wrapped_home_title, 2026))
    }
}
