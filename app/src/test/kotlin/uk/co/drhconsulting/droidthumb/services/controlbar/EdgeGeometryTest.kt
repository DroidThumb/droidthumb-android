package uk.co.drhconsulting.droidthumb.services.controlbar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import uk.co.drhconsulting.droidthumb.ui.components.controlbar.EdgeGlowView
import kotlin.math.PI
import kotlin.math.roundToInt

/** Plan A12a §Tests: the pure row geometry (no Android views, no android.graphics). The expected
 *  dot counts here are computed independently of [EdgeGeometry] - straight from the rounded-rect
 *  perimeter formula - so the test cannot pass by construction. */
@DisplayName("EdgeGeometry")
class EdgeGeometryTest {
    private val width = 1080f
    private val height = 2400f
    private val density = 2.75f

    /** The perimeter of a rounded rectangle inset `d` from a w x h display, per-corner radii
     *  floored at 0 - straights plus four quarter-circle arcs. */
    private fun expectedOutlineLength(
        insetPx: Float,
        radiiPx: FloatArray,
    ): Float {
        val rTl = maxOf(0f, radiiPx[0] - insetPx)
        val rTr = maxOf(0f, radiiPx[1] - insetPx)
        val rBr = maxOf(0f, radiiPx[2] - insetPx)
        val rBl = maxOf(0f, radiiPx[3] - insetPx)
        val radiusSum = rTl + rTr + rBr + rBl
        return 2 * (width + height) - 8 * insetPx - 2 * radiusSum + (PI.toFloat() / 2f) * radiusSum
    }

    private fun dotCountFor(
        insetPx: Float,
        pitchDp: Float,
        radiiPx: FloatArray,
    ): Int = maxOf(1, (expectedOutlineLength(insetPx, radiiPx) / (pitchDp * density)).roundToInt())

    @Test
    fun `square corners on a 1080x2400 screen at density 2_75 produce all 11 rows on-spec counts`() {
        val rows = EdgeGeometry.computeDotRows(width, height, density, floatArrayOf(0f, 0f, 0f, 0f))
        assertEquals(11, rows.size)
        EdgeGeometry.ROWS.forEachIndexed { k, spec ->
            val expectedCount = dotCountFor(spec.insetDp * density, spec.pitchDp, FloatArray(4))
            assertEquals(expectedCount, rows[k].points.size / 2, "row $k dot count")
            assertTrue(rows[k].points.size / 2 >= 1)
            assertEquals(spec.diameterDp * density, rows[k].diameterPx, "row $k diameter px")
            // Square corners: every dot sits exactly on its row's inset rectangle.
            val inset = spec.insetDp * density
            for (i in rows[k].points.indices step 2) {
                val x = rows[k].points[i]
                val y = rows[k].points[i + 1]
                assertTrue(
                    (x == inset || x == width - inset || y == inset || y == height - inset) &&
                        x >= inset && x <= width - inset && y >= inset && y <= height - inset,
                    "row $k dot $i at ($x, $y) is not on the inset rectangle",
                )
            }
        }
    }

    @Test
    fun `rounded corners of 100px keep every dot inside the display and on the inset outline`() {
        val radii = floatArrayOf(100f, 100f, 100f, 100f)
        val rows = EdgeGeometry.computeDotRows(width, height, density, radii)
        assertEquals(11, rows.size)
        EdgeGeometry.ROWS.forEachIndexed { k, spec ->
            val expectedCount = dotCountFor(spec.insetDp * density, spec.pitchDp, radii)
            assertEquals(expectedCount, rows[k].points.size / 2, "row $k dot count")
            val inset = spec.insetDp * density
            for (i in rows[k].points.indices step 2) {
                val x = rows[k].points[i]
                val y = rows[k].points[i + 1]
                assertTrue(x >= 0f && x <= width && y >= 0f && y <= height, "row $k dot $i off-display")
                assertTrue(
                    x >= inset && x <= width - inset && y >= inset && y <= height - inset,
                    "row $k dot $i outside its row",
                )
            }
        }
    }

    @Test
    fun `row 1's first dot is offset by half its actual pitch from row 0's start`() {
        val rows = EdgeGeometry.computeDotRows(width, height, density, FloatArray(4))
        val row0 = rows[0].points
        val row1 = rows[1].points
        assertEquals(EdgeGeometry.ROWS[0].insetDp * density, row0[1])
        // Both rows start at the top edge's horizontal centre; row 1 (odd) sits half a pitch in.
        val length1 = expectedOutlineLength(EdgeGeometry.ROWS[1].insetDp * density, FloatArray(4))
        val actualPitch1 = length1 / (rows[1].points.size / 2)
        assertEquals(width / 2f + actualPitch1 / 2f, row1[0], 1e-3f)
        assertEquals(EdgeGeometry.ROWS[1].insetDp * density, row1[1])
    }

    @Test
    fun `each row's dot count is round of length over pitch and at least 1`() {
        val roundedRadii = floatArrayOf(100f, 100f, 100f, 100f)
        val rows = EdgeGeometry.computeDotRows(width, height, density, roundedRadii)
        EdgeGeometry.ROWS.forEachIndexed { k, spec ->
            val length = expectedOutlineLength(spec.insetDp * density, roundedRadii)
            val expected = maxOf(1, (length / (spec.pitchDp * density)).roundToInt())
            assertEquals(expected, rows[k].points.size / 2)
            assertTrue(expected >= 1)
        }
    }

    @Test
    fun `a corner radius smaller than the inset gives a square row corner`() {
        val tinyRadii = floatArrayOf(10f, 10f, 10f, 10f)
        val withTiny = EdgeGeometry.computeDotRows(width, height, density, tinyRadii)
        val withSquare = EdgeGeometry.computeDotRows(width, height, density, FloatArray(4))
        // Every row's radius floors to 0 (10px < every row's inset), so the rows are identical
        // to the all-square display's - no negative radius, no out-of-bounds point.
        assertEquals(withSquare, withTiny)
    }

    @Test
    fun `band outline insets half the band width and floors corner radii at zero`() {
        val tinyRadii = floatArrayOf(2f, 2f, 2f, 2f)
        val outline = EdgeGeometry.bandOutline(width, height, density, EdgeGlowView.BAND_WIDTH_DP, tinyRadii)
        val halfBand = EdgeGlowView.BAND_WIDTH_DP / 2f * density
        assertEquals(halfBand, outline.left)
        assertEquals(halfBand, outline.top)
        assertEquals(width - halfBand, outline.right)
        assertEquals(height - halfBand, outline.bottom)
        // 2px display radius < the 1.5dp (= 4.125px) half-band inset -> square corners.
        outline.cornerRadii.forEach { assertEquals(0f, it) }
    }
}
