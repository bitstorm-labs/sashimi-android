package dev.bitstorm.sashimi.core.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class LanguageNameTest {
    @Test
    fun `a code becomes the language's name, in the reader's language`() {
        for (code in listOf("deu", "ger", "de")) assertEquals(code, "German", languageName(code, Locale.ENGLISH))
        assertEquals("Allemand", languageName("deu", Locale.FRENCH))
    }

    @Test
    fun `none is made up for a track that doesn't say`() {
        for (code in listOf(null, "", " ", "und")) assertNull(languageName(code, Locale.ENGLISH))
        assertEquals("one nobody knows is shown as it is", "QQX", languageName("qqx", Locale.ENGLISH))
    }
}
