package dev.bitstorm.sashimi.core.plex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlexSubtitlesTest {
    private fun vtt(
        text: String,
        codec: String? = "srt",
    ) = PlexSubtitles.toVtt(text.encodeToByteArray(), codec)

    @Test
    fun `SRT`() {
        val srt =
            "﻿1\n0:00:01,5 --> 00:00:03,000 X1:40\n<font color=\"red\">One</font>\n<i>more</i>\n\n" +
                "2\n00:01:00,000 --> 00:01:02,250\n{\\an8}Up --> here\n\n3\n01:00:00,000 --> 01:00:01,000\n\n"
        assertEquals(
            "WEBVTT\n\n00:00:01.500 --> 00:00:03.000\nOne\n<i>more</i>\n\n00:01:00.000 --> 00:01:02.250\nUp -> here\n",
            vtt(srt),
        )
    }

    @Test
    fun `cues without a blank line or a number between them`() {
        val srt = "00:00:01,000 --> 00:00:02,000\nOne\n00:00:02,000 --> 00:00:03,000\nTwo\n\n1984\n"
        assertEquals("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nOne\n\n00:00:02.000 --> 00:00:03.000\nTwo\n1984\n", vtt(srt))
    }

    @Test
    fun `ASS keeps its words and loses its looks`() {
        val ass =
            """
            [Script Info]
            Title: x
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:05.10,0:00:06.00,Default,,0,0,0,,Later
            Dialogue: 0,0:00:01.00,0:00:02.50,Default,,0,0,0,,{\i1}Hello, you{\i0}\Nthere
            Dialogue: 0,0:00:03.00,0:00:04.00,Default,,0,0,0,,{\p1}m 0 0 l 5 5{\p0}
            """.trimIndent()
        assertEquals(
            "WEBVTT\n\n00:00:01.000 --> 00:00:02.500\nHello, you\nthere\n\n00:00:05.100 --> 00:00:06.000\nLater\n",
            vtt(ass, "ass"),
        )
    }

    @Test
    fun `an old file in the Western alphabet`() {
        val bytes = "1\n00:00:01,000 --> 00:00:02,000\nça va\n".toByteArray(charset("windows-1252"))
        assertEquals("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nça va\n", PlexSubtitles.toVtt(bytes, "srt"))
    }

    @Test
    fun `a mark at the beginning of the file is not part of it`() {
        assertEquals("WEBVTT\n\nx", vtt("\uFEFFWEBVTT\r\n\r\nx"))
        val ass = "\uFEFF[Events]\nDialogue: 0,0:00:01.00,0:00:02.00,Default,,0,0,0,,Hi"
        assertEquals("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nHi\n", vtt(ass, null))
    }

    @Test
    fun `UTF-16, either way round and with or without its mark`() {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\nПривет\n"
        val expected = "WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nПривет\n"
        for (text in listOf(srt, "\uFEFF" + srt)) {
            assertEquals(expected, PlexSubtitles.toVtt(text.toByteArray(Charsets.UTF_16LE), "srt"))
            assertEquals(expected, PlexSubtitles.toVtt(text.toByteArray(Charsets.UTF_16BE), "srt"))
        }
    }

    @Test
    fun `WebVTT stays, and what is no subtitle is nothing`() {
        assertEquals("WEBVTT\n\nx", vtt("WEBVTT\n\nx"))
        assertNull(vtt("<html>not found</html>"))
    }
}
