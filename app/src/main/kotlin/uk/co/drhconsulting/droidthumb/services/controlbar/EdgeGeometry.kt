package uk.co.drhconsulting.droidthumb.services.controlbar

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** One halftone row's computed drawing data (plan A12a): the dot centres in view pixels as a
 *  flat `[x0, y0, x1, y1, ...]` array (what `Canvas.drawPoints` takes directly), plus the row's
 *  dot diameter in pixels (the pulse scales it via the paint's stroke width). */
data class EdgeDotRow(
    val points: FloatArray,
    val diameterPx: Float,
) {
    override fun equals(other: Any?): Boolean =
        other is EdgeDotRow &&
            points.contentEquals(other.points) &&
            diameterPx == other.diameterPx

    override fun hashCode(): Int = points.contentHashCode() * 31 + diameterPx.hashCode()
}

/** Pure geometry for A12a's halftone edge - no Android views, no `android.graphics` calls, so it
 *  is fully unit-testable on the JVM (plan A12a §Tests). The row outlines ARE rounded rectangles
 *  (what `Path.addRoundRect` builds in [uk.co.drhconsulting.droidthumb.ui.components.controlbar.EdgeGlowView]),
 *  but their length and the point-at-distance walk are computed analytically here: straight edges
 *  plus quarter-circle arcs, which is exactly the length `PathMeasure` would report for that path.
 *  Every row's outline starts at the top edge's horizontal centre and runs CLOCKWISE, so the
 *  hexagonal half-pitch offsets line up row to row. */
object EdgeGeometry {
    /** One row's design constants, in dp (plan A12a table). */
    data class RowSpec(
        val insetDp: Float,
        val diameterDp: Float,
        val pitchDp: Float,
    )

    /** The 11 halftone rows, outermost first (plan A12a table). */
    val ROWS: List<RowSpec> =
        listOf(
            RowSpec(4.5f, 3.4f, 3.6f),
            RowSpec(7.6f, 3.0f, 3.8f),
            RowSpec(10.9f, 2.7f, 4.0f),
            RowSpec(14.3f, 2.4f, 4.2f),
            RowSpec(17.8f, 2.1f, 4.4f),
            RowSpec(21.4f, 1.8f, 4.6f),
            RowSpec(25.1f, 1.5f, 4.8f),
            RowSpec(28.9f, 1.2f, 5.0f),
            RowSpec(32.8f, 0.95f, 5.2f),
            RowSpec(36.8f, 0.7f, 5.4f),
            RowSpec(40.9f, 0.5f, 5.6f),
        )

    /** Corner order used by every corner-radius argument here: top-left, top-right, bottom-right,
     *  bottom-left - `WindowInsets.getRoundedCorner`'s four positions in clockwise order. */
    internal const val CORNER_TOP_LEFT = 0
    internal const val CORNER_TOP_RIGHT = 1
    internal const val CORNER_BOTTOM_RIGHT = 2
    internal const val CORNER_BOTTOM_LEFT = 3

    /** Computes all 11 rows' dot centres for a view of [widthPx] x [heightPx] at [density],
     *  with the display's four corner radii in px in [cornerRadiiPx] (corner order above; a
     *  radius smaller than the row's inset yields a square row corner - floored at 0). */
    fun computeDotRows(
        widthPx: Float,
        heightPx: Float,
        density: Float,
        cornerRadiiPx: FloatArray,
    ): List<EdgeDotRow> =
        ROWS.mapIndexed { k, spec ->
            val insetPx = spec.insetDp * density
            val radii = cornerRadii(insetPx, widthPx, heightPx, cornerRadiiPx)
            EdgeDotRow(
                points = dotCentres(k, widthPx, heightPx, insetPx, radii, spec.pitchDp * density),
                diameterPx = spec.diameterDp * density,
            )
        }

    /** The band path's own geometry: a rounded rectangle inset by [insetPx] whose per-corner
     *  radii are the display radii minus that inset, floored at 0 - the caller strokes this path
     *  with `Paint.Style.STROKE`, so the stroke fills exactly the outermost [2 * insetPx] of the
     *  display. Returns the rect (l, t, r, b) and the 8-float per-corner radii array
     *  (`Path.addRoundRect`'s rx,ry-per-corner form). */
    fun bandOutline(
        widthPx: Float,
        heightPx: Float,
        density: Float,
        bandWidthDp: Float,
        cornerRadiiPx: FloatArray,
    ): BandOutline {
        val insetPx = bandWidthDp / 2f * density
        val radii = cornerRadii(insetPx, widthPx, heightPx, cornerRadiiPx)
        return BandOutline(
            left = insetPx,
            top = insetPx,
            right = widthPx - insetPx,
            bottom = heightPx - insetPx,
            cornerRadii =
                floatArrayOf(
                    radii[CORNER_TOP_LEFT],
                    radii[CORNER_TOP_LEFT],
                    radii[CORNER_TOP_RIGHT],
                    radii[CORNER_TOP_RIGHT],
                    radii[CORNER_BOTTOM_RIGHT],
                    radii[CORNER_BOTTOM_RIGHT],
                    radii[CORNER_BOTTOM_LEFT],
                    radii[CORNER_BOTTOM_LEFT],
                ),
        )
    }

    /** The band outline's pieces, kept Android-free so tests can assert on them. */
    data class BandOutline(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val cornerRadii: FloatArray,
    ) {
        override fun equals(other: Any?): Boolean =
            other is BandOutline && left == other.left && top == other.top && right == other.right &&
                bottom == other.bottom && cornerRadii.contentEquals(other.cornerRadii)

        override fun hashCode(): Int = listOf(left, top, right, bottom).hashCode() * 31 + cornerRadii.contentHashCode()
    }

    /** Row k's per-corner radii: display radius minus the inset, floored at 0 (a display corner
     *  radius smaller than the inset means that row's corner is square - plan A12a). */
    private fun cornerRadii(
        insetPx: Float,
        widthPx: Float,
        heightPx: Float,
        cornerRadiiPx: FloatArray,
    ): FloatArray {
        val rectW = widthPx - 2 * insetPx
        val rectH = heightPx - 2 * insetPx
        return FloatArray(CORNER_COUNT) { c ->
            // Never let two adjacent radii exceed the edge they share (a rect's own constraint);
            // keeps the outline walk well-defined on any input.
            min3(max(0f, cornerRadiiPx[c] - insetPx), rectW, rectH)
        }
    }

    private fun min3(
        a: Float,
        b: Float,
        c: Float,
    ): Float = minOf(a, b, c)

    private const val CORNER_COUNT = 4

    /** The dot count rule (plan A12a): n = max(1, round(L / pitch)); actual pitch = L / n. */
    internal fun dotCount(
        outlineLengthPx: Float,
        pitchPx: Float,
    ): Int = max(1, (outlineLengthPx / pitchPx).roundToInt())

    /** Dot centres for one row: the row's rounded-rect outline inset [insetPx] from the view
     *  bounds, walked clockwise from the top edge's horizontal centre; n dots spaced the actual
     *  pitch apart, starting at 0 (even row) or half the actual pitch (odd row - hexagonal
     *  packing). Returns `[x0, y0, x1, y1, ...]`. */
    private fun dotCentres(
        row: Int,
        widthPx: Float,
        heightPx: Float,
        insetPx: Float,
        radii: FloatArray,
        pitchPx: Float,
    ): FloatArray {
        val segments = outlineSegments(widthPx, heightPx, insetPx, radii)
        val length = segments.sumOf { it.length.toDouble() }.toFloat()
        if (length <= 0f) return FloatArray(0)

        val n = dotCount(length, pitchPx)
        val actualPitch = length / n
        val offset = if (row % 2 == 0) 0f else actualPitch / 2f
        val centres = FloatArray(2 * n)
        for (i in 0 until n) {
            val point = pointAtDistance(segments, length, offset + i * actualPitch)
            centres[2 * i] = point[0]
            centres[2 * i + 1] = point[1]
        }
        return centres
    }

    /** One piece of the clockwise outline walk from the top edge's horizontal centre. */
    private abstract class Segment {
        abstract val length: Float

        /** Point at [t] in [0, length] along this segment. */
        abstract fun pointAt(t: Float): FloatArray
    }

    private class Straight(
        private val from: FloatArray,
        private val to: FloatArray,
    ) : Segment() {
        private val dx: Float = to[0] - from[0]

        private val dy: Float = to[1] - from[1]

        override val length: Float = sqrt(dx * dx + dy * dy)

        override fun pointAt(t: Float): FloatArray {
            val f = if (length == 0f) 0f else t / length
            return floatArrayOf(from[0] + f * dx, from[1] + f * dy)
        }
    }

    /** Quarter-circle arc, clockwise from angle [startAngle] to [endAngle] (radians) around
     *  ([cx], [cy]). Length = radius * sweep, exactly what `PathMeasure` reports. */
    private class Arc(
        private val cx: Float,
        private val cy: Float,
        private val radius: Float,
        private val startAngle: Float,
        private val endAngle: Float,
    ) : Segment() {
        override val length: Float = radius * (endAngle - startAngle)

        override fun pointAt(t: Float): FloatArray {
            val angle = startAngle + (if (length == 0f) 0f else t / length) * (endAngle - startAngle)
            return floatArrayOf(cx + radius * cos(angle), cy + radius * sin(angle))
        }
    }

    /** The row outline's clockwise segment list, starting at the top edge's horizontal centre:
     *  top-right half-edge, TR arc, right edge, BR arc, bottom edge, BL arc, left edge, TL arc,
     *  top-left half-edge (plan A12a: every row starts at the same point so offsets line up). */
    private fun outlineSegments(
        widthPx: Float,
        heightPx: Float,
        insetPx: Float,
        radii: FloatArray,
    ): List<Segment> {
        val l = insetPx
        val t = insetPx
        val r = widthPx - insetPx
        val b = heightPx - insetPx
        val rTl = radii[CORNER_TOP_LEFT]
        val rTr = radii[CORNER_TOP_RIGHT]
        val rBr = radii[CORNER_BOTTOM_RIGHT]
        val rBl = radii[CORNER_BOTTOM_LEFT]
        val halfW = widthPx / 2f

        val halfPi = (PI / 2).toFloat()
        return listOf(
            Straight(floatArrayOf(halfW, t), floatArrayOf(r - rTr, t)),
            Arc(r - rTr, t + rTr, rTr, -halfPi, 0f),
            Straight(floatArrayOf(r, t + rTr), floatArrayOf(r, b - rBr)),
            Arc(r - rBr, b - rBr, rBr, 0f, halfPi),
            Straight(floatArrayOf(r - rBr, b), floatArrayOf(l + rBl, b)),
            Arc(l + rBl, b - rBl, rBl, halfPi, PI.toFloat()),
            Straight(floatArrayOf(l, b - rBl), floatArrayOf(l, t + rTl)),
            Arc(l + rTl, t + rTl, rTl, PI.toFloat(), halfPi + PI.toFloat()),
            Straight(floatArrayOf(l + rTl, t), floatArrayOf(halfW, t)),
        )
    }

    /** The point [distancePx] along the closed outline (total [totalLengthPx]); distances wrap. */
    private fun pointAtDistance(
        segments: List<Segment>,
        totalLengthPx: Float,
        distancePx: Float,
    ): FloatArray {
        var remaining = distancePx % totalLengthPx
        if (remaining < 0f) remaining += totalLengthPx
        for (segment in segments) {
            if (remaining <= segment.length) return segment.pointAt(remaining)
            remaining -= segment.length
        }
        // Numerical safety: exact wraparound lands here with remaining == 0.
        return segments.first().pointAt(0f)
    }
}
