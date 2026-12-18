package uk.co.drhconsulting.droidthumb.services.controlbar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.roundToInt

/** The A12c capsule/panel geometry and presentation rules (plan `docs/plans/a12c-capsule.md`). */
class CapsuleGeometryTest {
    private val density = 2.75f
    private val screenWidthPx = 1080

    @Test
    fun `a top cutout centres the camera gap on the cutout`() {
        val cutout = CapsuleGeometry.CapsuleCutout(500, 20, 540, 60)
        val placement = CapsuleGeometry.placeCapsule(screenWidthPx, density, statusBarTopPx = 100, cutout = cutout)
        assertEquals(520, placement.centreX)
        assertEquals(40, placement.centreY)
    }

    @Test
    fun `a wider cutout widens the camera gap`() {
        assertEquals(60f / 2.75f, CapsuleGeometry.cameraGapDp(cutoutWidthPx = 60, density = 2.75f))
        // and the capsule's own width follows it
        val wide =
            CapsuleGeometry.placeCapsule(
                screenWidthPx,
                density,
                statusBarTopPx = 100,
                cutout = CapsuleGeometry.CapsuleCutout(500, 20, 560, 60),
            )
        val narrow =
            CapsuleGeometry.placeCapsule(
                screenWidthPx,
                density,
                statusBarTopPx = 100,
                cutout = CapsuleGeometry.CapsuleCutout(500, 20, 540, 60),
            )
        assertTrue(wide.widthPx > narrow.widthPx)
    }

    @Test
    fun `no cutout centres the capsule with its vertical centre at half the status bar inset`() {
        val placement = CapsuleGeometry.placeCapsule(screenWidthPx, density, statusBarTopPx = 120, cutout = null)
        assertEquals(screenWidthPx / 2, placement.centreX)
        assertEquals(60, placement.centreY)
        // the minimum camera gap applies
        assertEquals(CapsuleGeometry.MIN_CAMERA_GAP_DP.toFloat(), CapsuleGeometry.cameraGapDp(null, density))
    }

    @Test
    fun `a left-edge cutout clamps the capsule 4dp inside the left edge`() {
        val placement =
            CapsuleGeometry.placeCapsule(
                screenWidthPx,
                density,
                statusBarTopPx = 100,
                cutout = CapsuleGeometry.CapsuleCutout(0, 20, 40, 60),
            )
        val minXPx = (CapsuleGeometry.EDGE_INSET_DP * density).toInt()
        assertEquals(minXPx, placement.x)
    }

    @Test
    fun `the capsule is clamped inside the right edge too`() {
        val cutout = CapsuleGeometry.CapsuleCutout(1040, 20, 1080, 60)
        val placement = CapsuleGeometry.placeCapsule(screenWidthPx, density, statusBarTopPx = 100, cutout = cutout)
        assertTrue(placement.x + placement.widthPx <= screenWidthPx - (CapsuleGeometry.EDGE_INSET_DP * density).toInt())
    }

    @Test
    fun `the no-cutout capsule never sits closer than 5dp to the top`() {
        val placement = CapsuleGeometry.placeCapsule(screenWidthPx, density, statusBarTopPx = 40, cutout = null)
        assertTrue(placement.y >= (CapsuleGeometry.MIN_TOP_DISTANCE_DP * density).toInt())
    }

    @Test
    fun `the panel sits 5dp from the top, inset 10dp on each side`() {
        val placement = CapsuleGeometry.placePanel(screenWidthPx, density)
        assertEquals((CapsuleGeometry.PANEL_TOP_DP * density).roundToInt(), placement.y)
        assertEquals(
            screenWidthPx - 2 * (CapsuleGeometry.PANEL_SIDE_INSET_DP * density).roundToInt(),
            placement.widthPx,
        )
        assertEquals((screenWidthPx - placement.widthPx) / 2, placement.x)
    }

    @Test
    fun `the panel is capped at 420dp and centred on a wider screen`() {
        val placement = CapsuleGeometry.placePanel(screenWidthPx = 1440, density = density)
        assertEquals((CapsuleGeometry.PANEL_MAX_WIDTH_DP * density).toInt(), placement.widthPx)
        assertEquals((1440 - placement.widthPx) / 2, placement.x)
    }

    @Test
    fun `status slot is a dot while running and bars while paused`() {
        val target = ReturnTarget("com.example", "Example")
        assertEquals(StatusSlot.Dot, statusSlotFor(ControlBarState.Running("caption", target)))
        assertEquals(StatusSlot.Bars, statusSlotFor(ControlBarState.Paused(target)))
        assertNull(statusSlotFor(ControlBarState.Ended(null, target)))
        assertNull(statusSlotFor(ControlBarState.Hidden))
    }

    @Test
    fun `panel open follows state transitions per plan review decision 4`() {
        val target = ReturnTarget("com.example", "Example")
        val running = ControlBarState.Running("c", target)
        // a new session starts collapsed
        assertFalse(panelOpenAfterTransition(wasOpen = true, ControlBarState.Hidden, running))
        // Ended always forces it open - including from Hidden (session ends while collapsed)
        val ended = ControlBarState.Ended(null, target)
        assertTrue(panelOpenAfterTransition(wasOpen = false, running, ended))
        assertTrue(panelOpenAfterTransition(wasOpen = false, ControlBarState.Hidden, ended))
        // Hidden closes it
        assertFalse(panelOpenAfterTransition(wasOpen = true, running, ControlBarState.Hidden))
        // a Running<->Paused change while open keeps it open (and closed stays closed)
        assertTrue(panelOpenAfterTransition(wasOpen = true, running, ControlBarState.Paused(target)))
        assertTrue(panelOpenAfterTransition(wasOpen = true, running, ControlBarState.Running("c2", target)))
        assertFalse(panelOpenAfterTransition(wasOpen = false, running, ControlBarState.Paused(target)))
    }

    @Test
    fun `the collapse timer is armed only while the panel is open and not Ended`() {
        val target = ReturnTarget("com.example", "Example")
        assertTrue(shouldArmPanelCollapseTimer(ControlBarState.Running("c", target), panelOpen = true))
        assertTrue(shouldArmPanelCollapseTimer(ControlBarState.Paused(target), panelOpen = true))
        assertFalse(shouldArmPanelCollapseTimer(ControlBarState.Ended(null, target), panelOpen = true))
        assertFalse(shouldArmPanelCollapseTimer(ControlBarState.Running("c", target), panelOpen = false))
    }
}
