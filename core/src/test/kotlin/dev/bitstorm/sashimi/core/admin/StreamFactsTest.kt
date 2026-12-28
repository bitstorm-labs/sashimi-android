package dev.bitstorm.sashimi.core.admin

import dev.bitstorm.sashimi.core.en
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.MediaStream
import org.junit.Assert.assertEquals
import org.junit.Test

class StreamFactsTest {
    private val item =
        BaseItemDto(
            id = "m",
            name = "The Glass Orchard",
            runTimeTicks = 72_000_000_000,
            mediaStreams =
                listOf(
                    MediaStream(type = "Video", width = 3840, height = 2160, videoRangeType = "DOVI"),
                    MediaStream(type = "Audio", index = 1, displayTitle = "English - TrueHD - 7.1"),
                ),
        )

    private fun session(info: TranscodingInfoDto?) =
        SessionInfoDto(
            id = "s",
            userName = "Augie",
            client = "Sashimi",
            applicationVersion = "0.38.0",
            deviceName = "Phone",
            nowPlayingItem = item,
            playState = PlayStateDto(positionTicks = 36_000_000_000, isPaused = true),
            transcodingInfo = info,
            remoteEndPoint = "203.0.113.9",
        )

    @Test
    fun `a stream that is converted says why, and what is sent`() {
        val info =
            TranscodingInfoDto(
                videoCodec = "h264",
                audioCodec = "aac",
                bitrate = 8_000_000,
                width = 1920,
                height = 1080,
                hardwareAccelerationType = "qsv",
                transcodeReasons = listOf("ContainerBitrateExceedsLimit"),
            )
        assertEquals(
            listOf(
                "Viewer" to "Augie",
                "Device" to "Phone · Remote",
                "App" to "Sashimi 0.38.0",
                "Progress" to "1:00:00 / 2:00:00 · Paused",
                "Play mode" to "Converting video",
                "Why" to "Bitrate cap",
                "Source video" to "4K Dolby Vision",
                "Source audio" to "English - TrueHD - 7.1",
                "Sent as" to "1080p · H264 · AAC · 8 Mbps",
                "Hardware" to "Intel Quick Sync",
            ),
            facts(info),
        )
    }

    @Test
    fun `one that plays as it is leaves the rest out, and never gives an address`() {
        val facts = facts(null)
        assertEquals(listOf("Viewer", "Device", "App", "Progress", "Play mode", "Source video", "Source audio"), facts.map { it.first })
        assertEquals(emptyList<String>(), facts.map { it.second }.filter { "203" in it })
    }

    @Test
    fun `a copied picture doesn't claim the hardware the server names`() {
        val info = TranscodingInfoDto(isVideoDirect = true, isAudioDirect = false, hardwareAccelerationType = "qsv")
        assertEquals(null, facts(info).toMap()["Hardware"])
    }

    private fun facts(info: TranscodingInfoDto?) = StreamFacts.of(session(info)).map { it.first.en to it.second.en }
}
