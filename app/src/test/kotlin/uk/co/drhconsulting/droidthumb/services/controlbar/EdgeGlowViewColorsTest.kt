package uk.co.drhconsulting.droidthumb.services.controlbar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import uk.co.drhconsulting.droidthumb.ui.components.controlbar.EdgeGlowView

/** Plan A12a §Tests: the edge's own colour constants (decision 3 - NOT the bar's `Accent` and
 *  `PausedGrey`, which stay exactly as they are). */
@DisplayName("EdgeGlowView colours")
class EdgeGlowViewColorsTest {
    @Test
    fun `running is brand violet 7C4DFF`() {
        assertEquals(0xFF7C4DFF.toInt(), EdgeGlowView.RUNNING_COLOR)
    }

    @Test
    fun `paused is grey 9E9E9E`() {
        assertEquals(0xFF9E9E9E.toInt(), EdgeGlowView.PAUSED_COLOR)
    }
}
