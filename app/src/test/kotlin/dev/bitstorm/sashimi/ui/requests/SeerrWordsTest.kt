package dev.bitstorm.sashimi.ui.requests

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrDay
import dev.bitstorm.sashimi.core.seerr.SeerrDiscoverSlider
import dev.bitstorm.sashimi.core.seerr.SeerrError
import dev.bitstorm.sashimi.core.seerr.SeerrMediaInfo
import dev.bitstorm.sashimi.core.seerr.SeerrMediaKind
import dev.bitstorm.sashimi.core.seerr.SeerrMessage
import dev.bitstorm.sashimi.core.seerr.SeerrQuotaLine
import dev.bitstorm.sashimi.core.seerr.SeerrRequest
import dev.bitstorm.sashimi.core.seerr.SeerrRequestAction
import dev.bitstorm.sashimi.core.seerr.SeerrRequestCount
import dev.bitstorm.sashimi.core.seerr.SeerrRequestEvent
import dev.bitstorm.sashimi.core.seerr.SeerrRequestFilter
import dev.bitstorm.sashimi.core.seerr.SeerrRequestRow
import dev.bitstorm.sashimi.core.seerr.SeerrRequestScope
import dev.bitstorm.sashimi.core.seerr.SeerrRequestSubtitle
import dev.bitstorm.sashimi.core.seerr.SeerrRequestUser
import dev.bitstorm.sashimi.core.seerr.SeerrSeasonPlan
import dev.bitstorm.sashimi.core.seerr.SeerrSeasonRequest
import dev.bitstorm.sashimi.core.seerr.SeerrSeriesStatus
import dev.bitstorm.sashimi.core.seerr.SeerrTitleCache
import dev.bitstorm.sashimi.core.seerr.SeerrTitleStatus
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.util.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SeerrWordsTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    private fun text(id: Int) = resources.getString(id)

    @Test
    fun `badges read as the pills did`() {
        assertEquals(
            listOf("Request", "Pending", "Coming", "Declined", "On server"),
            SeerrBadge.entries.map { text(it.labelRes) },
        )
    }

    @Test
    fun `subtitles read like the mockup`() {
        fun words(
            event: SeerrRequestEvent,
            day: SeerrDay?,
            percent: Int? = null,
        ) = SeerrRequestSubtitle.Dated(event, day, percent).words().english()

        assertEquals("Requested today", words(SeerrRequestEvent.REQUESTED, SeerrDay.Today))
        assertEquals(
            "Approved Tue · 62% downloaded",
            words(SeerrRequestEvent.APPROVED, SeerrDay.Weekday(LocalDate.of(2026, 11, 3)), 62),
        )
        assertEquals("Arrived yesterday", words(SeerrRequestEvent.ARRIVED, SeerrDay.Yesterday))
        assertEquals("Requested Oct 1", words(SeerrRequestEvent.REQUESTED, SeerrDay.MonthDay(LocalDate.of(2026, 10, 1))))
        assertEquals("Approved", words(SeerrRequestEvent.APPROVED, null))
        assertEquals("Approved, but it couldn't be sent for download", SeerrRequestSubtitle.SendFailed.words().english())
        assertEquals(
            "Approved yesterday",
            SeerrRequestSubtitle.Dated(SeerrRequestEvent.APPROVED, SeerrDay.Yesterday, 46).dayWords().english(),
        )
        val requested = SeerrRequestSubtitle.Dated(SeerrRequestEvent.REQUESTED, SeerrDay.Today)
        assertEquals("Requested today by Kurt", requestedByWords(requested, UiText.Raw("Kurt")).english())
    }

    @Test
    fun `rows describe the request`() {
        val request =
            SeerrRequest(
                id = 8,
                status = 2,
                type = "tv",
                seasons = listOf(SeerrSeasonRequest(1), SeerrSeasonRequest(2), SeerrSeasonRequest(3)),
                media = SeerrMediaInfo(tmdbId = 5, mediaType = "tv", status = 3),
                requestedBy = SeerrRequestUser(3),
            )
        val row = SeerrRequestRow.of(request, SeerrTitleCache())!!
        assertEquals("Series · S1–3", row.kindWords().english())
        assertEquals("Unknown title · S1–3", row.displayTitleWords().english())
        assertEquals("User 3", row.requesterWords().english())
        assertEquals("Movie", row.copy(kind = SeerrMediaKind.MOVIE).kindWords().english())
    }

    @Test
    fun `counts, quota and seasons`() {
        assertEquals(
            "493 requests · 0 pending · 78 processing · 56 available",
            SeerrRequestCount(total = 493, pending = 0, processing = 78, available = 56).parts().joinToString(" · ") { it.english() },
        )
        assertEquals(
            "3 of 5 movie requests left · resets over 7 days",
            SeerrQuotaLine(SeerrMediaKind.MOVIE, left = 3, limit = 5, resetDays = 7).words().english(),
        )
        assertEquals(
            "You've used all 4 of your season requests · resets over 1 day",
            SeerrQuotaLine(SeerrMediaKind.TV, left = 0, limit = 4, resetDays = 1).words().english(),
        )
        val row = SeerrSeasonPlan.Row("a", listOf(1, 2, 3), SeerrSeasonPlan.Detail.OnServer, isIn4k = true, isPickable = false)
        assertEquals("Seasons 1–3", row.titleWords().english())
        assertEquals("On server · In 4K", row.detailWords()?.english())
        val one = row.copy(seasons = listOf(10), detail = SeerrSeasonPlan.Detail.Episodes(12), isIn4k = false)
        assertEquals("Season 10", one.titleWords().english())
        assertEquals("12 episodes · In 4K", one.copy(isIn4k = true).detailWords()?.english())
        assertEquals("12 episodes", one.detailWords()?.english())
        assertEquals("Not aired", one.copy(detail = SeerrSeasonPlan.Detail.NotAired).detailWords()?.english())
        assertEquals("Requested", one.copy(detail = SeerrSeasonPlan.Detail.Requested).detailWords()?.english())
        assertNull(one.copy(detail = null).detailWords())
    }

    @Test
    fun `titles of rows, filters and actions`() {
        assertEquals(
            listOf("Cancel Request", "Approve", "Decline", "Delete Request").sorted(),
            SeerrRequestAction.entries.map { text(it.labelRes) }.sorted(),
        )
        assertEquals("All", text(SeerrRequestFilter.ALL.labelRes))
        assertEquals("Mine", text(SeerrRequestScope.MINE.labelRes))
        assertEquals("Requests from: Everyone", text(SeerrRequestScope.EVERYONE.describedRes))
        assertEquals("Trending", text(SeerrDiscoverSlider.TRENDING.titleRes))
        assertEquals("Continuing", text(SeerrSeriesStatus.CONTINUING.labelRes))
        assertEquals("Requested · waiting for approval", text(SeerrTitleStatus.WAITING_APPROVAL.labelRes))
    }

    @Test
    fun `failures say what they did`() {
        fun words(cause: Throwable) = SeerrMessage.Failed(cause).words().english()

        assertEquals("That email and password didn't work.", words(SeerrError.InvalidCredentials))
        assertEquals("No permission.", words(SeerrError.Server(403, "No permission.")))
        assertEquals("The request server answered with an error (500).", words(SeerrError.Server(500, null)))
        assertEquals("Couldn't reach plex.tv.", words(SeerrError.Network(SeerrError.Problem.PLEX_UNREACHABLE)))
        assertEquals("Couldn't reach the request server.", words(SeerrError.Network(SeerrError.Problem.UNREACHABLE)))
        assertEquals("That Plex account doesn't have access to Seerr.", SeerrMessage.PlexNoAccess("Seerr").words().english())
        assertEquals("boom", words(IOException("boom")))
        assertEquals("Couldn't load this title.", SeerrMessage.TitleLoadFailed(IOException()).words().english())
        assertEquals(
            "Couldn't save the sign-in on this device. Try again.",
            SeerrMessage.CouldNotSave.words().english(),
        )
        assertEquals(
            "Couldn't start Plex sign-in. Couldn't reach the request server.",
            SeerrMessage.PlexStartFailed(SeerrError.Network(SeerrError.Problem.UNREACHABLE)).words().english(),
        )
    }
}
