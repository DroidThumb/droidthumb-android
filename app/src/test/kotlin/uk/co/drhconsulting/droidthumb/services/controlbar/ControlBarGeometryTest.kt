package uk.co.drhconsulting.droidthumb.services.controlbar

import android.graphics.Rect
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** [isNearBar] is pure; the [Rect] is built directly because the android.jar stub's constructor
 *  body is empty under the unit-test JVM. */
class ControlBarGeometryTest {
    private val bar: Rect =
        Rect().apply {
            left = 100
            top = 130
            right = 1170
            bottom = 290
        }
    private val margin = 8

    @Test
    fun `a point inside the bar is near`() {
        assertTrue(isNearBar(600, 200, bar, margin))
    }

    @Test
    fun `a point on each bar edge is near (edges inclusive)`() {
        assertTrue(isNearBar(100, 200, bar, margin)) // left edge
        assertTrue(isNearBar(1170, 200, bar, margin)) // right edge
        assertTrue(isNearBar(600, 130, bar, margin)) // top edge
        assertTrue(isNearBar(600, 290, bar, margin)) // bottom edge
    }

    @Test
    fun `a point just inside the margin is near`() {
        assertTrue(isNearBar(92, 200, bar, margin)) // margin left of the left edge
        assertTrue(isNearBar(1178, 200, bar, margin)) // margin right of the right edge
        assertTrue(isNearBar(600, 122, bar, margin)) // margin above the top edge
        assertTrue(isNearBar(600, 298, bar, margin)) // margin below the bottom edge
    }

    @Test
    fun `a point just outside the margin is not near`() {
        assertFalse(isNearBar(91, 200, bar, margin))
        assertFalse(isNearBar(1179, 200, bar, margin))
        assertFalse(isNearBar(600, 121, bar, margin))
        assertFalse(isNearBar(600, 299, bar, margin))
    }

    @Test
    fun `the margin constant is 8dp`() {
        assertEquals(8, BAR_TAP_MARGIN_DP)
    }
}
