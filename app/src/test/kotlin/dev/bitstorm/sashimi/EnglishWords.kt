package dev.bitstorm.sashimi

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.ui.util.UiText

/** The words as the viewer reads them in English. Robolectric tests only: it reads the resources. */
fun UiText.english(): String = resolve(ApplicationProvider.getApplicationContext<Context>().resources)
