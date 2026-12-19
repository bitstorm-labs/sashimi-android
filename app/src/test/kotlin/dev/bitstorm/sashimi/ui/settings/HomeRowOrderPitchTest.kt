package dev.bitstorm.sashimi.ui.settings

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeRowOrderPitchTest {
    @Test
    fun `a drag steps by the row height plus the gap between rows`() {
        // 56 dp rows, 8 dp apart: the next row starts 64 dp further down.
        assertEquals(64.dp, RowPitch)
        assertEquals(RowHeight + RowGap, RowPitch)
    }
}
