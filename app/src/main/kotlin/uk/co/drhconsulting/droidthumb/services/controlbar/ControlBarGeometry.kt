package uk.co.drhconsulting.droidthumb.services.controlbar

import android.graphics.Rect
import uk.co.drhconsulting.droidthumb.services.accessibility.McpAccessibilityService
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Exposes the floating control bar's on-screen geometry to components that must not depend on the
 * accessibility service directly ([uk.co.drhconsulting.droidthumb.wireprotocol.StepDispatcher]
 * and [uk.co.drhconsulting.droidthumb.mcp.tools.GetScreenStateHandler]).
 *
 * [barBounds] returns the bar view's on-screen rectangle, or `null` when there is no bar view
 * attached and visible. [hideBarFor] temporarily removes the bar from the screen around [block]
 * (e.g. a raw-coordinate gesture dispatch that must not land on the bar itself), restoring it
 * afterwards.
 */
interface ControlBarGeometry {
    suspend fun barBounds(): Rect?

    suspend fun <T> hideBarFor(block: suspend () -> T): T
}

/** Delegates to the live [McpAccessibilityService] instance. With no service connected there are
 *  no bounds and nothing to hide: [barBounds] is `null` and [hideBarFor] just runs [block]. */
@Singleton
class ControlBarGeometryImpl
    @Inject
    constructor() : ControlBarGeometry {
        override suspend fun barBounds(): Rect? = McpAccessibilityService.instance?.controlBarBoundsOnScreen()

        override suspend fun <T> hideBarFor(block: suspend () -> T): T {
            val service = McpAccessibilityService.instance ?: return block()
            return service.hideBarFor(block)
        }
    }

/** Margin (in dp) grown around the bar's bounds when deciding whether a coordinate tap would land
 *  on or right next to the bar - and therefore needs the bar hidden first (A11). */
const val BAR_TAP_MARGIN_DP = 8

/**
 * True when the point ([x], [y]) lies inside [bar] grown by [marginPx] on every side, edges
 * inclusive - i.e. the tap would land on the bar or within [marginPx] of it.
 *
 * Top-level and pure so the decision can be unit-tested without instantiating the service.
 */
fun isNearBar(
    x: Int,
    y: Int,
    bar: Rect,
    marginPx: Int,
): Boolean =
    x >= bar.left - marginPx && x <= bar.right + marginPx &&
        y >= bar.top - marginPx && y <= bar.bottom + marginPx
