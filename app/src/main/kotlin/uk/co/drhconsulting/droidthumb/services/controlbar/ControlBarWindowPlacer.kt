package uk.co.drhconsulting.droidthumb.services.controlbar

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Owns the A12c controls window's placement: the captured insets (top cutout rect in screen
 *  coordinates, status bar top inset, camera-gap width as Compose state for the capsule's
 *  composable), the [CapsuleGeometry] calls that turn them into a window placement for the
 *  current form, the window params those produce, and the [updateFromInsets] entry point that
 *  keeps everything recomputed on rotation and insets change.
 *
 *  Extracted from [uk.co.drhconsulting.droidthumb.services.accessibility.McpAccessibilityService]
 *  purely to keep that class under detekt's LargeClass threshold - it holds no state of its own
 *  captured insets and no behaviour beyond sizing/positioning the single window. All
 *  methods must run on the main thread (they touch views). */
class ControlBarWindowPlacer(
    private val context: Context,
) {
    /** The top cutout's bounding rect in SCREEN coordinates; `null` when there is no top cutout
     *  (or the cutout is on a side edge). */
    var cutoutRect: Rect? = null
        private set

    /** The status bar's top inset from the same insets dispatch; `-1` until the first dispatch
     *  delivers it ([statusBarTopPx] falls back to the resource-based height until then). */
    var statusBarTopInsetPx: Int = -1
        private set

    /** The camera gap's width in dp, as Compose state so the capsule's composable recomposes
     *  when the insets change. */
    var cameraGapWidthDp: Float by mutableStateOf(CapsuleGeometry.MIN_CAMERA_GAP_DP.toFloat())
        private set

    /** True when the geometry can place the capsule from real captured insets rather than the
     *  resource-based fallbacks (the very first placement, at window-add time, cannot). */
    fun hasInsets(): Boolean = statusBarTopInsetPx >= 0 || cutoutRect != null

    /** The placement for the window right now: the panel when [panelOpen], otherwise the capsule. */
    fun placement(panelOpen: Boolean): CapsuleGeometry.CapsulePlacement {
        val density = context.resources.displayMetrics.density
        val screenWidthPx = context.resources.displayMetrics.widthPixels
        return if (panelOpen) {
            val panel = CapsuleGeometry.placePanel(screenWidthPx, density)
            CapsuleGeometry.CapsulePlacement(panel.x, panel.y, panel.widthPx, panel.x + panel.widthPx / 2, panel.y)
        } else {
            // android.graphics.Rect's METHODS are stubbed under the unit-test JVM, but this code
            // only ever runs on a device; the field reads are fine here, and the pure geometry
            // takes the plain-number CapsuleCutout.
            CapsuleGeometry.placeCapsule(
                screenWidthPx,
                density,
                statusBarTopPx(),
                cutoutRect?.let { CapsuleGeometry.CapsuleCutout(it.left, it.top, it.right, it.bottom) },
            )
        }
    }

    /** The window's params for [panelOpen]: explicit pixel width (never `WRAP_CONTENT` - the
     *  round-2 touch dead-zone lesson), gravity top-left at the placement's x/y, and
     *  `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS` so the capsule can sit in the status bar strip
     *  around the camera. */
    fun layoutParams(panelOpen: Boolean): WindowManager.LayoutParams {
        val placement = placement(panelOpen)
        return WindowManager
            .LayoutParams(
                placement.widthPx,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = android.view.Gravity.TOP or android.view.Gravity.START
                x = placement.x
                y = placement.y
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
    }

    /** Resizes/repositions the already-added controls window for [panelOpen] and the current
     *  insets. A no-op (no `updateViewLayout`) when the computed placement matches what the
     *  window already has - which is also what keeps the insets listener from looping. */
    fun applyForm(
        windowManager: WindowManager,
        view: View,
        params: WindowManager.LayoutParams,
        panelOpen: Boolean,
    ) {
        val placement = placement(panelOpen)
        if (params.width == placement.widthPx && params.x == placement.x && params.y == placement.y) return
        params.width = placement.widthPx
        params.x = placement.x
        params.y = placement.y
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    /** Updates the captured insets from the full-screen edge window's dispatch. `WindowInsets
     *  .getDisplayCutout()` is only reported to a window that overlaps the cutout, so the
     *  controls window's own insets are useless for a capsule first placed at the screen centre -
     *  the edge window always covers the whole display from (0,0), so its top cutout rect IS in
     *  screen coordinates already (no view translation). @return whether any of the three
     *  captured values changed (used to decide whether to reapply the window form). */
    fun updateFromInsets(insets: WindowInsets): Boolean {
        val topRect = insets.displayCutout?.boundingRectTop
        val newCutoutRect = topRect?.takeIf { it.width() > 0 }
        val newStatusBarTopInsetPx = insets.getInsets(WindowInsets.Type.statusBars()).top
        val density = context.resources.displayMetrics.density
        val newCameraGapWidthDp = CapsuleGeometry.cameraGapDp(newCutoutRect?.width(), density)
        val changed =
            newCutoutRect != cutoutRect ||
                newStatusBarTopInsetPx != statusBarTopInsetPx ||
                newCameraGapWidthDp != cameraGapWidthDp
        cutoutRect = newCutoutRect
        statusBarTopInsetPx = newStatusBarTopInsetPx
        cameraGapWidthDp = newCameraGapWidthDp
        return changed
    }

    /** Forgets the captured insets (the windows were removed; the next attach starts fresh). */
    fun reset() {
        cutoutRect = null
        statusBarTopInsetPx = -1
        cameraGapWidthDp = CapsuleGeometry.MIN_CAMERA_GAP_DP.toFloat()
    }

    private fun statusBarTopPx(): Int = statusBarTopInsetPx.takeIf { it >= 0 } ?: fallbackStatusBarHeightPx()

    /** Classic cross-OEM resource lookup for the status bar's height, with a safe fallback if a
     *  ROM doesn't define it - used only until the edge window's insets dispatch arrives. Expressed in dp
     *  (Android's own status bar height is a near-constant physical size across densities when
     *  expressed this way), converted via the display density. */
    private fun fallbackStatusBarHeightPx(): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        val density = context.resources.displayMetrics.density
        return if (id > 0) {
            context.resources.getDimensionPixelSize(id)
        } else {
            (FALLBACK_STATUS_BAR_HEIGHT_DP * density).toInt()
        }
    }

    private companion object {
        /** The fallback status bar height in dp, used only if a ROM doesn't define the
         *  `status_bar_height` resource. */
        const val FALLBACK_STATUS_BAR_HEIGHT_DP = 24
    }
}
