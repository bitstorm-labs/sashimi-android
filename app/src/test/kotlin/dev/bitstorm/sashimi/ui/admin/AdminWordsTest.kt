package dev.bitstorm.sashimi.ui.admin

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.admin.AdminText
import dev.bitstorm.sashimi.core.admin.AdminWord
import dev.bitstorm.sashimi.core.admin.words
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The dashboard's words in English, one by one: :core only says which, and its tests read them as here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AdminWordsTest {
    private val resources get() = ApplicationProvider.getApplicationContext<Application>().resources

    private val a = AdminText.Raw("A")
    private val b = AdminText.Raw("B")

    /** A counted word with 2 of them, and A and B for what else goes into it. */
    private fun said(word: AdminWord): String {
        val args =
            when (word) {
                AdminWord.SCAN_AGO, AdminWord.STORAGE_FREE_OF -> arrayOf(a, b)
                in WITH_ONE -> arrayOf(a)
                else -> emptyArray()
            }
        return words(word, *args, count = 2.takeIf { word in COUNTED }).resolve(resources)
    }

    @Test
    fun `every word reads as it did`() {
        val expected =
            mapOf(
                AdminWord.NOW to "now",
                AdminWord.AGE_MINUTES to "2 m",
                AdminWord.AGE_HOURS to "2 h",
                AdminWord.AGE_DAYS to "2 d",
                AdminWord.SCAN_NEVER_RUN to "Never run",
                AdminWord.SCAN_JUST_NOW to "A · just now",
                AdminWord.SCAN_AGO to "A · B ago",
                AdminWord.DIRECT_PLAY to "Direct play",
                AdminWord.CONVERTING_AUDIO to "Converting audio",
                AdminWord.CONVERTING_VIDEO to "Converting video",
                AdminWord.PILL_DIRECT_PLAY to "Direct Play",
                AdminWord.PILL_AUDIO_ONLY to "Audio only",
                AdminWord.PILL_TRANSCODE to "TC",
                AdminWord.PILL_HARDWARE to "HW",
                AdminWord.REMUX to "Remux",
                AdminWord.CONVERTING to "Converting",
                AdminWord.PLAYS_AS_IS to "Plays as-is",
                AdminWord.LOCAL to "Local",
                AdminWord.REMOTE to "Remote",
                AdminWord.MOVIE to "Movie",
                AdminWord.MOVIE_OF_YEAR to "Movie · A",
                AdminWord.PERCENT to "2%",
                AdminWord.NOTHING_PLAYING to "Nothing playing",
                AdminWord.NOBODY_WATCHING to "Nobody's watching",
                AdminWord.STREAMING to "2 streaming",
                AdminWord.CONVERTING_COUNT to "2 converting",
                AdminWord.BITRATE_OUT to "A out",
                AdminWord.USER to "User",
                AdminWord.VIEWER to "Viewer",
                AdminWord.DEVICE to "Device",
                AdminWord.APP to "App",
                AdminWord.PROGRESS to "Progress",
                AdminWord.PLAY_MODE to "Play mode",
                AdminWord.DETAIL to "Detail",
                AdminWord.WHY to "Why",
                AdminWord.BITRATE to "Bitrate",
                AdminWord.SOURCE_VIDEO to "Source video",
                AdminWord.SOURCE_AUDIO to "Source audio",
                AdminWord.SENDING to "Sending",
                AdminWord.SENT_AS to "Sent as",
                AdminWord.HARDWARE to "Hardware",
                AdminWord.POSITION to "Position",
                AdminWord.STATE to "State",
                AdminWord.PAUSED to "Paused",
                AdminWord.REMOTE_CONTROL to "Remote control",
                AdminWord.YES to "Yes",
                AdminWord.NOT_SUPPORTED_BY_APP to "Not supported by this app",
                AdminWord.HARDWARE_OFF to "Off",
                AdminWord.CACHE_STORAGE to "Transcode & cache",
                AdminWord.TASK_FAILED to "A failed",
                AdminWord.SIGN_IN_FAILED to "Failed sign-in for “A”",
                AdminWord.SIGN_INS_FAILED to "2 failed sign-ins for “A”",
                AdminWord.STORAGE_LABEL_FULL to "A 2% full",
                AdminWord.STORAGE_PERCENT_FULL to "2% full",
                AdminWord.STORAGE_FREE_OF to "A free of B",
                AdminWord.LIBRARY_SCAN to "Library scan",
                AdminWord.HARDWARE_TRANSCODING to "Hardware transcoding",
                AdminWord.HARDWARE_TRANSCODING_NAMED to "Hardware transcoding (A)",
                AdminWord.HARDWARE_READY to "Ready",
                AdminWord.REASON_CONTAINER to "Container not supported",
                AdminWord.REASON_VIDEO_FORMAT to "Video format not supported",
                AdminWord.REASON_AUDIO_FORMAT to "Audio format not supported",
                AdminWord.REASON_SUBTITLES to "Subtitles burned in",
                AdminWord.REASON_EXTERNAL_AUDIO to "External audio track",
                AdminWord.REASON_EXTRA_AUDIO to "Extra audio track not supported",
                AdminWord.REASON_VIDEO_PROFILE to "Video profile not supported",
                AdminWord.REASON_VIDEO_LEVEL to "Video level not supported",
                AdminWord.REASON_RESOLUTION to "Resolution too high",
                AdminWord.REASON_BIT_DEPTH to "Bit depth not supported",
                AdminWord.REASON_FRAME_RATE to "Frame rate not supported",
                AdminWord.REASON_REF_FRAMES to "Too many reference frames",
                AdminWord.REASON_ANAMORPHIC to "Anamorphic video not supported",
                AdminWord.REASON_INTERLACED to "Interlaced video",
                AdminWord.REASON_AUDIO_CHANNELS to "Too many audio channels",
                AdminWord.REASON_AUDIO_PROFILE to "Audio profile not supported",
                AdminWord.REASON_SAMPLE_RATE to "Sample rate not supported",
                AdminWord.REASON_AUDIO_BIT_DEPTH to "Audio bit depth not supported",
                AdminWord.REASON_BITRATE_CAP to "Bitrate cap",
                AdminWord.REASON_VIDEO_BITRATE to "Video bitrate too high",
                AdminWord.REASON_AUDIO_BITRATE to "Audio bitrate too high",
                AdminWord.REASON_UNKNOWN_VIDEO to "Unknown video stream",
                AdminWord.REASON_UNKNOWN_AUDIO to "Unknown audio stream",
                AdminWord.REASON_DIRECT_PLAY_ERROR to "Direct play failed",
                AdminWord.REASON_CODEC_TAG to "Video codec tag not supported",
                AdminWord.REASON_STREAM_COUNT to "Too many streams",
                AdminWord.HARDWARE_IN_USE to "In use · 2 streams",
            )
        assertEquals("none left out", AdminWord.entries.toSet(), expected.keys)
        expected.forEach { (word, english) -> assertEquals(word.name, english, said(word)) }
    }

    @Test
    fun `one of a thing reads as one`() {
        assertEquals("In use · 1 stream", words(AdminWord.HARDWARE_IN_USE, count = 1).resolve(resources))
        assertEquals("1 streaming", words(AdminWord.STREAMING, count = 1).resolve(resources))
    }

    @Test
    fun `phrases are joined as they were`() {
        val line = AdminText.join(listOf(words(AdminWord.PILL_TRANSCODE), AdminText.Raw("1.8x")), " ")
        assertEquals("TC 1.8x", line.resolve(resources))
        assertEquals("A · B", AdminText.join(listOf(a, AdminText.EMPTY, b)).resolve(resources))
    }

    @Test
    fun `an age is said in full to a screen reader, and only there`() {
        mapOf(
            words(AdminWord.NOW) to "now",
            words(AdminWord.AGE_MINUTES, count = 16) to "16 minutes",
            words(AdminWord.AGE_HOURS, count = 1) to "1 hour",
            words(AdminWord.AGE_DAYS, count = 3) to "3 days",
            words(AdminWord.SCAN_AGO, a, words(AdminWord.AGE_MINUTES, count = 1)) to "A · 1 minute ago",
        ).forEach { (age, spoken) -> assertEquals(spoken, age.resolve(resources, spoken = true)) }
        assertEquals("16 m", words(AdminWord.AGE_MINUTES, count = 16).resolve(resources))
    }

    private companion object {
        val COUNTED =
            setOf(
                AdminWord.AGE_MINUTES,
                AdminWord.AGE_HOURS,
                AdminWord.AGE_DAYS,
                AdminWord.PERCENT,
                AdminWord.STREAMING,
                AdminWord.CONVERTING_COUNT,
                AdminWord.SIGN_INS_FAILED,
                AdminWord.STORAGE_LABEL_FULL,
                AdminWord.STORAGE_PERCENT_FULL,
                AdminWord.HARDWARE_IN_USE,
            )
        val WITH_ONE =
            setOf(
                AdminWord.SCAN_JUST_NOW,
                AdminWord.MOVIE_OF_YEAR,
                AdminWord.BITRATE_OUT,
                AdminWord.TASK_FAILED,
                AdminWord.SIGN_IN_FAILED,
                AdminWord.SIGN_INS_FAILED,
                AdminWord.STORAGE_LABEL_FULL,
                AdminWord.HARDWARE_TRANSCODING_NAMED,
            )
    }
}
