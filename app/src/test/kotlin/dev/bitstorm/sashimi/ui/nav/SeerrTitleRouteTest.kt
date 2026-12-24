package dev.bitstorm.sashimi.ui.nav

import dev.bitstorm.sashimi.core.seerr.SeerrMediaKind
import dev.bitstorm.sashimi.core.seerr.SeerrTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class SeerrTitleRouteTest {
    @Test
    fun `a request page opens for all that it was asked for`() {
        val target = SeerrTarget(SeerrMediaKind.TV, 77, "Night Desk", "/p.jpg", isForMissingSeasons = true)
        assertEquals(target, SeerrTitleRoute(target).target())
    }
}
