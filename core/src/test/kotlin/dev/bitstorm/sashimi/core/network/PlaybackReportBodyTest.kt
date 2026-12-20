package dev.bitstorm.sashimi.core.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackReportBodyTest {
    private fun parse(body: String) = Json.parseToJsonElement(body).jsonObject

    @Test
    fun `a digits-only id and session id stay strings`() {
        val o = parse(playbackReportBody("12345", 7L, "987", isPaused = false))
        assertTrue(o.getValue("ItemId").jsonPrimitive.isString)
        assertEquals("12345", o.getValue("ItemId").jsonPrimitive.content)
        assertTrue(o.getValue("PlaySessionId").jsonPrimitive.isString)
        assertEquals(7L, o.getValue("PositionTicks").jsonPrimitive.long)
        assertFalse(o.getValue("IsPaused").jsonPrimitive.boolean)
    }

    @Test
    fun `quotes and backslashes in a value are escaped`() {
        val o = parse(playbackReportBody("a\\b\"c", 0L, null))
        assertEquals("a\\b\"c", o.getValue("ItemId").jsonPrimitive.content)
        assertNull(o["PlaySessionId"])
        assertNull(o["IsPaused"])
    }
}
