package uk.co.drhconsulting.droidthumb.ui.components.controlbar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.RoundedCorner
import android.view.View
import android.view.WindowInsets
import uk.co.drhconsulting.droidthumb.services.controlbar.EdgeDotRow
import uk.co.drhconsulting.droidthumb.services.controlbar.EdgeGeometry
import uk.co.drhconsulting.droidthumb.services.controlbar.EdgePulse

/** The A12a halftone edge shown while an AI session is live (replaces plan 71's flat 3dp Compose
 *  border): a solid 3dp band hugging the display's own rounded corners, inside it 11 rows of
 *  round dots in hexagonal packing, all drawn by this plain `View` (decision 7 - no ComposeView,
 *  no bitmaps). Violet while running, grey while paused (decision 3). The hosting window is
 *  `FLAG_NOT_TOUCHABLE`, so nothing here can ever intercept a touch.
 *
 *  Geometry (dot centres per row, band outline) is recomputed only on size or insets change and
 *  cached - [EdgeGeometry] computes it pure, this view only caches and draws. The pulse
 *  ([EdgePulse]) scales every dot's stroke width together on each dispatched step. */
class EdgeGlowView(
    context: Context,
) : View(context) {
    private val bandPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }

    private val dotPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

    private var paused: Boolean = false

    private var edgeShown: Boolean = false

    private var pulseScale: Float = 1f

    /** The display's four corner radii in px, corner order [EdgeGeometry]'s - all 0 until the
     *  first insets dispatch reports the real ones (a null `RoundedCorner` means square). */
    private var cornerRadiiPx = FloatArray(4)

    private var rows: List<EdgeDotRow> = emptyList()

    private var bandPath: Path? = null

    /** Callback fired on every insets dispatch this window receives. Because this window covers
     *  the whole display from (0,0), its insets always reflect the full screen - the controls
     *  window's own insets cannot (see ControlBarWindowPlacer.updateFromInsets). */
    var onInsetsChanged: ((WindowInsets) -> Unit)? = null

    private val pulse =
        EdgePulse(
            onScale = { scale ->
                pulseScale = scale
                postInvalidateOnAnimation()
            },
        )

    init {
        setOnApplyWindowInsetsListener { _, insets ->
            onInsetsChanged(insets)
            onInsetsChanged?.invoke(insets)
            insets
        }
    }

    /** The edge's own colours (decision 3) - NOT the bar's `Accent`/`PausedGrey`, which stay
     *  exactly as they are. */
    companion object {
        /** Running: brand violet (plan A12a). */
        val RUNNING_COLOR: Int = 0xFF7C4DFF.toInt()

        /** Paused: the same unmistakable grey as today's paused edge. */
        val PAUSED_COLOR: Int = 0xFF9E9E9E.toInt()

        /** The solid band's depth, dp (plan A12a). */
        internal const val BAND_WIDTH_DP = 3f
    }

    /** Whether the edge itself is shown: only while the session is Running or Paused (the Ended
     *  bar shows no edge, matching the old composable's `else -> Unit`). Hiding cancels the
     *  pulse and resets its scale (plan A12a). */
    fun setEdgeShown(shown: Boolean) {
        edgeShown = shown
        if (!shown) pulse.cancel()
        postInvalidateOnAnimation()
    }

    /** Switches the edge's colour and cancels the pulse when pausing (plan A12a). */
    fun setPaused(newPaused: Boolean) {
        paused = newPaused
        pulse.paused = newPaused
        if (newPaused) pulse.cancel()
        postInvalidateOnAnimation()
    }

    /** One per dispatched step (tap, type_text, key, scroll_find, launch_app, wait_until) - the
     *  service collects [uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarCoordinator]'s
     *  `stepPulses` and calls this. No-op while paused or when animators are disabled. */
    fun startPulse() {
        pulse.start()
    }

    /** Cancels any running pulse and resets its scale (session end, screenshot hide). */
    fun cancelPulse() {
        pulse.cancel()
    }

    private fun onInsetsChanged(insets: WindowInsets) {
        cornerRadiiPx =
            floatArrayOf(
                // getRoundedCorner's radius is an int in this SDK; a null corner means square.
                (insets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0).toFloat(),
                (insets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)?.radius ?: 0).toFloat(),
                (insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius ?: 0).toFloat(),
                (insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0).toFloat(),
            )
        rebuildGeometry()
    }

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int,
    ) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildGeometry()
    }

    /** Recomputes the cached dot rows and band outline for the current size + corner radii. */
    private fun rebuildGeometry() {
        if (width == 0 || height == 0) {
            rows = emptyList()
            bandPath = null
            return
        }
        val density = resources.displayMetrics.density
        rows = EdgeGeometry.computeDotRows(width.toFloat(), height.toFloat(), density, cornerRadiiPx)
        bandPath =
            Path().apply {
                val outline =
                    EdgeGeometry.bandOutline(
                        width.toFloat(),
                        height.toFloat(),
                        density,
                        BAND_WIDTH_DP,
                        cornerRadiiPx,
                    )
                addRoundRect(
                    RectF(outline.left, outline.top, outline.right, outline.bottom),
                    outline.cornerRadii,
                    Path.Direction.CW,
                )
            }
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!edgeShown) return
        val color = if (paused) PAUSED_COLOR else RUNNING_COLOR
        bandPaint.color = color
        bandPaint.strokeWidth = BAND_WIDTH_DP * resources.displayMetrics.density
        bandPath?.let { canvas.drawPath(it, bandPaint) }
        dotPaint.color = color
        rows.forEach { row ->
            if (row.points.isEmpty()) return@forEach
            dotPaint.strokeWidth = row.diameterPx * pulseScale
            canvas.drawPoints(row.points, dotPaint)
        }
    }

    override fun onDetachedFromWindow() {
        pulse.cancel()
        super.onDetachedFromWindow()
    }
}
