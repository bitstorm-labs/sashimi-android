package dev.bitstorm.sashimi.core.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageMatcherTest {
    @Test
    fun `normalize maps alpha3 to alpha2`() {
        assertEquals("en", LanguageMatcher.normalize("eng"))
        assertEquals("en", LanguageMatcher.normalize("EN"))
        assertEquals("fr", LanguageMatcher.normalize("fre"))
        assertEquals("fr", LanguageMatcher.normalize("fra"))
        assertEquals("xx", LanguageMatcher.normalize("xx")) // unknown passes through
        assertNull(LanguageMatcher.normalize(null))
        assertNull(LanguageMatcher.normalize(""))
    }

    @Test
    fun `matches is tolerant across 639-1 and 639-2`() {
        assertTrue(LanguageMatcher.matches("eng", "en"))
        assertTrue(LanguageMatcher.matches("EN", "eng"))
        assertFalse(LanguageMatcher.matches("en", "spa"))
        assertFalse(LanguageMatcher.matches(null, "en"))
    }
}
