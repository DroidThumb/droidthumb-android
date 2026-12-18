package uk.co.drhconsulting.droidthumb.services.controlbar

import android.graphics.Rect
import kotlin.math.roundToInt

/** Pure geometry and presentation decisions for the A12c control capsule (plan
 *  `docs/plans/a12c-capsule.md`): where the collapsed capsule and the open panel windows sit and
 *  how wide they are, which status slot a state shows, and how the panel's collapsed/open
 *  presentation state follows [ControlBarState] transitions. Everything here is a pure function of
 *  its arguments so the placement maths and the presentation rules can be unit-tested without any
 *  View, Window or Android framework object beyond a plain [Rect]. */
object CapsuleGeometry {
    /** The collapsed capsule's own chrome (all dp): black pill, one row. */
    const val CAPSULE_HEIGHT_DP = 30
    const val CAPSULE_CORNER_RADIUS_DP = 15
    const val CAPSULE_HORIZONTAL_PADDING_DP = 12

    /** The capsule row, left to right: status slot, gap, camera gap, gap, mark. */
    const val STATUS_SLOT_WIDTH_DP = 9
    const val ROW_GAP_DP = 14
    const val MIN_CAMERA_GAP_DP = 12
    const val MARK_WIDTH_DP = 16
    const val MARK_HEIGHT_DP = 15

    /** The capsule is clamped this far inside the left/right screen edges. */
    const val EDGE_INSET_DP = 4

    /** The capsule never sits closer than this to the top of the screen (no-cutout case). */
    const val MIN_TOP_DISTANCE_DP = 5

    /** The open panel's placement (all dp): top inset, side inset, max width. */
    const val PANEL_TOP_DP = 5
    const val PANEL_SIDE_INSET_DP = 10
    const val PANEL_MAX_WIDTH_DP = 420

    /** The capsule's total width in dp for a camera gap of [cameraGapDp] (decision 3 of the plan
     *  review): horizontal padding on both sides, the slot, both gaps, and the mark. */
    fun capsuleWidthDp(cameraGapDp: Float): Float =
        CAPSULE_HORIZONTAL_PADDING_DP + STATUS_SLOT_WIDTH_DP +
            ROW_GAP_DP + cameraGapDp + ROW_GAP_DP + MARK_WIDTH_DP + CAPSULE_HORIZONTAL_PADDING_DP

    /** The camera gap's width in dp: at least [MIN_CAMERA_GAP_DP], otherwise the top cutout's
     *  bounding-rect width converted with [density]; with no top cutout, exactly the minimum. */
    fun cameraGapDp(
        cutoutWidthPx: Int?,
        density: Float,
    ): Float =
        if (cutoutWidthPx == null || cutoutWidthPx <= 0) {
            MIN_CAMERA_GAP_DP.toFloat()
        } else {
            maxOf(MIN_CAMERA_GAP_DP.toFloat(), cutoutWidthPx / density)
        }

    /** Where the collapsed capsule window goes. [cutout] is the top edge's bounding rect in SCREEN
     *  coordinates (the service translates the window-relative rect the insets deliver); `null`
     *  means no top cutout (or the cutout is on a side edge in landscape). It is a plain
     *  [CapsuleCutout], NOT `android.graphics.Rect`: the android.jar stub's `Rect` methods have
     *  empty bodies under the unit-test JVM (the same reason `ControlBarGeometryTest` sets
     *  `Rect` fields directly), so the geometry must be a pure function of plain numbers.
     *  [statusBarTopPx] is the `WindowInsets.Type.statusBars()` top inset.
     *
     *  With a top cutout the camera gap's centre sits on the cutout rect's centre and the
     *  capsule's vertical centre on the cutout's vertical centre. Without one the capsule is
     *  centred horizontally with its vertical centre at half the status bar inset, its top never
     *  closer than [MIN_TOP_DISTANCE_DP] to the screen top. Either way [x] is clamped
     *  [EDGE_INSET_DP] inside both screen edges. */
    fun placeCapsule(
        screenWidthPx: Int,
        density: Float,
        statusBarTopPx: Int,
        cutout: CapsuleCutout?,
    ): CapsulePlacement {
        val gapDp = cameraGapDp(cutout?.widthPx(), density)
        val widthPx = (capsuleWidthDp(gapDp) * density).roundToInt()
        val heightPx = (CAPSULE_HEIGHT_DP * density).roundToInt()
        // Horizontal distance from the capsule's left edge to the camera gap's centre:
        // padding + slot + gap + half the camera gap.
        val gapCentreOffsetPx =
            ((CAPSULE_HORIZONTAL_PADDING_DP + STATUS_SLOT_WIDTH_DP + ROW_GAP_DP + gapDp / 2f) * density).roundToInt()

        val hasTopCutout = cutout != null && cutout.widthPx() > 0
        val centreX: Int
        val centreY: Int
        if (hasTopCutout) {
            centreX = (cutout!!.left + cutout.right) / 2
            centreY = (cutout.top + cutout.bottom) / 2
        } else {
            centreX = screenWidthPx / 2
            centreY = statusBarTopPx / 2
        }

        val minX = (EDGE_INSET_DP * density).roundToInt()
        var x = centreX - gapCentreOffsetPx
        x = x.coerceIn(minX, (screenWidthPx - widthPx - minX).coerceAtLeast(minX))
        // The 5dp top floor applies to the no-cutout case only: with a cutout the capsule follows
        // the cutout's vertical centre exactly (it is allowed to draw into the cutout strip).
        val y =
            if (hasTopCutout) {
                centreY - heightPx / 2
            } else {
                (centreY - heightPx / 2).coerceAtLeast((MIN_TOP_DISTANCE_DP * density).roundToInt())
            }
        return CapsulePlacement(x = x, y = y, widthPx = widthPx, centreX = centreX, centreY = centreY)
    }

    /** Where the open panel window goes: [PANEL_SIDE_INSET_DP] from the left and right screen
     *  edges, at most [PANEL_MAX_WIDTH_DP] wide, centred when the screen is wider than that, and
     *  [PANEL_TOP_DP] from the top of the screen. */
    fun placePanel(
        screenWidthPx: Int,
        density: Float,
    ): PanelPlacement {
        val sideInsetPx = (PANEL_SIDE_INSET_DP * density).roundToInt()
        val widthPx = minOf(screenWidthPx - 2 * sideInsetPx, (PANEL_MAX_WIDTH_DP * density).roundToInt())
        val x = (screenWidthPx - widthPx) / 2
        return PanelPlacement(x = x, y = (PANEL_TOP_DP * density).roundToInt(), widthPx = widthPx)
    }

    data class CapsulePlacement(
        val x: Int,
        val y: Int,
        val widthPx: Int,
        val centreX: Int,
        val centreY: Int,
    )

    data class PanelPlacement(
        val x: Int,
        val y: Int,
        val widthPx: Int,
    )

    /** A plain-number stand-in for the top cutout's bounding rect - see the note on
     *  [placeCapsule]. */
    data class CapsuleCutout(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    ) {
        fun widthPx(): Int = right - left
    }
}

/** The capsule/panel's status slot, as a pure function of the bar state (plan review decision 5):
 *  Running shows the violet dot, Paused the two grey bars; no slot is shown for any other state
 *  (Ended renders the Done panel, which has no slot). */
sealed interface StatusSlot {
    data object Dot : StatusSlot

    data object Bars : StatusSlot
}

fun statusSlotFor(state: ControlBarState): StatusSlot? =
    when (state) {
        is ControlBarState.Running -> StatusSlot.Dot
        is ControlBarState.Paused -> StatusSlot.Bars
        is ControlBarState.Ended, ControlBarState.Hidden -> null
    }

/** Whether the panel should be open after the bar state moved from [previous] to [next], given it
 *  was [wasOpen] before (plan review decision 4): Ended always forces it open (Done), a new
 *  session (Hidden to Running/Paused) starts collapsed, Hidden closes it, and any other
 *  transition (including Running to Paused) leaves it exactly as it was. */
fun panelOpenAfterTransition(
    wasOpen: Boolean,
    previous: ControlBarState,
    next: ControlBarState,
): Boolean =
    when {
        next is ControlBarState.Ended -> true
        next is ControlBarState.Hidden -> false
        previous is ControlBarState.Hidden -> false
        else -> wasOpen
    }

/** Whether the 4 s panel auto-collapse timer should be armed for [state] while the panel is open:
 *  never while Ended (its own 5 s auto-dismiss runs instead), and never while the panel is closed. */
fun shouldArmPanelCollapseTimer(
    state: ControlBarState,
    panelOpen: Boolean,
): Boolean = panelOpen && state !is ControlBarState.Ended
