package dev.bitstorm.sashimi.core.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the server makes of the limits we send. Its rules, from Jellyfin 10.11's
 * StreamBuilder: a film plays directly when it meets every profile of its own codec.
 * Converting it applies every profile of ANY codec the conversion may carry, and
 * the smallest size and rate among them bind the whole stream.
 */
class ServerRulesTest {
    private class Film(
        val codec: String,
        val width: Int,
        val height: Int,
        val framesPerSecond: Double = 24.0,
    )

    private data class Conversion(
        val maxWidth: Double?,
        val maxFrameRate: Double?,
        val copiesPicture: Boolean,
    )

    private fun ProfileCondition.isMetBy(film: Film): Boolean {
        val actual =
            when (property) {
                "Width" -> film.width.toDouble()
                "Height" -> film.height.toDouble()
                "VideoFramerate" -> film.framesPerSecond
                "IsAvc" -> return (film.codec == "h264") == (condition == "Equals")
                else -> return true
            }
        return if (condition == "LessThanEqual") actual <= value.toDouble() else actual >= value.toDouble()
    }

    private fun DeviceProfile.bindingOn(
        film: Film,
        codecs: List<String>,
    ) = codecProfiles
        .filter { it.type == "Video" && (it.codec == null || it.codec in codecs) && it.applyConditions.all { c -> c.isMetBy(film) } }
        .flatMap { it.conditions }

    private fun DeviceProfile.playsDirectly(film: Film) = bindingOn(film, listOf(film.codec)).all { it.isMetBy(film) }

    private fun DeviceProfile.converted(film: Film): Conversion {
        val codecs = transcodingProfiles.single().videoCodec.split(",")
        val binding = bindingOn(film, codecs)

        fun least(property: String) = binding.filter { it.property == property }.minOfOrNull { it.value.toDouble() }
        val sizesAndRates = binding.filter { it.property in setOf("Width", "Height", "VideoFramerate") }
        return Conversion(least("Width"), least("VideoFramerate"), film.codec in codecs && sizesAndRates.all { it.isMetBy(film) })
    }

    private fun decoder(
        isSoftware: Boolean = false,
        at4K: Double? = null,
    ) = VideoDecoder(isSoftware, 4096, 2304, { width, _ -> at4K.takeIf { width == 3840 } })

    private fun device(
        h264: VideoDecoder,
        hevc: VideoDecoder,
        isTelevision: Boolean = true,
    ): DeviceProfile {
        fun support(decoder: VideoDecoder) =
            VideoDecoderLimits.of(listOf(decoder), isTelevision).let {
                VideoDecodeSupport(it.maxWidth, it.maxHeight, true, setOf(VideoRanges.SDR), it.isSoftware, it.max4KFrameRate)
            }
        val video = mapOf(CodecCapabilities.MimeTypes.H264 to support(h264), CodecCapabilities.MimeTypes.HEVC to support(hevc))
        return DeviceProfileBuilder(FixedCodecCapabilities(emptySet(), video)).build(100_000_000)
    }

    /** H.264 level 5.1 is 30.3 frames a second at 4K, which is all many decoders state. */
    private val level51 = decoder(at4K = 30.3)

    @Test
    fun `HEVC in software slows no conversion down, and shrinks none but its own`() {
        val device = device(h264 = decoder(at4K = 60.0), hevc = decoder(isSoftware = true, at4K = 15.4))
        val h264 = Film("h264", 3840, 2160)
        assertTrue(device.playsDirectly(h264))
        assertEquals("only its sound needs converting", Conversion(4096.0, null, copiesPicture = true), device.converted(h264))

        val hevc = Film("hevc", 3840, 2160)
        assertFalse(device.playsDirectly(hevc))
        assertEquals(Conversion(1920.0, null, copiesPicture = false), device.converted(hevc))
        assertTrue(device.playsDirectly(Film("hevc", 1920, 1080)))
    }

    @Test
    fun `a TV device that does H264 at 4K30 gets faster 4K converted, and nothing else`() {
        val device = device(h264 = level51, hevc = decoder(at4K = 60.0))
        val fast = Film("h264", 3840, 2160, framesPerSecond = 59.94)
        assertFalse(device.playsDirectly(fast))
        assertEquals(31.0, device.converted(fast).maxFrameRate!!, 0.0)

        assertTrue(device.playsDirectly(Film("h264", 3840, 2160)))
        assertTrue("it does 68 a second at this size", device.playsDirectly(Film("h264", 2560, 1440, framesPerSecond = 60.0)))
        assertTrue(device.playsDirectly(Film("h264", 2560, 1080, framesPerSecond = 60.0)))
        val hevc = Film("hevc", 3840, 2160, framesPerSecond = 60.0)
        assertTrue(device.playsDirectly(hevc))
        assertEquals(Conversion(4096.0, null, copiesPicture = true), device.converted(hevc))
    }

    @Test
    fun `a phone with the same decoder keeps its 4K at 60`() {
        val phone = device(h264 = level51, hevc = level51, isTelevision = false)
        for (codec in listOf("h264", "hevc")) {
            val film = Film(codec, 3840, 2160, framesPerSecond = 60.0)
            assertTrue(codec, phone.playsDirectly(film))
            assertTrue(codec, phone.converted(film).copiesPicture)
        }
    }
}
