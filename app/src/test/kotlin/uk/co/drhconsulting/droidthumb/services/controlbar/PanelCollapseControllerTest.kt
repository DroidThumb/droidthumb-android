package uk.co.drhconsulting.droidthumb.services.controlbar

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The open panel's 4 s auto-collapse timer (A12c): closes 4 s after opening, a button press
 *  restarts the timer, disarm cancels it. Virtual time via the test dispatcher. */
@OptIn(ExperimentalCoroutinesApi::class)
class PanelCollapseControllerTest {
    @Test
    fun `collapses 4 seconds after being armed`() =
        runTest {
            var collapsed = 0
            val controller = PanelCollapseController(backgroundScope, collapseAfterMs = 4_000) { collapsed++ }
            controller.arm()
            advanceTimeBy(3_999)
            runCurrent()
            assertEquals(0, collapsed)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(1, collapsed)
        }

    @Test
    fun `a press - a re-arm - restarts the timer`() =
        runTest {
            var collapsed = 0
            val controller = PanelCollapseController(backgroundScope, collapseAfterMs = 4_000) { collapsed++ }
            controller.arm()
            advanceTimeBy(3_000)
            controller.arm() // the button press
            advanceTimeBy(3_999)
            runCurrent()
            assertEquals(0, collapsed)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(1, collapsed)
        }

    @Test
    fun `disarm cancels the timer`() =
        runTest {
            var collapsed = 0
            val controller = PanelCollapseController(backgroundScope, collapseAfterMs = 4_000) { collapsed++ }
            controller.arm()
            controller.disarm()
            advanceTimeBy(10_000)
            runCurrent()
            assertEquals(0, collapsed)
            assertFalse(controller.isArmed())
        }

    @Test
    fun `arming while already armed restarts rather than doubles the timer`() =
        runTest {
            var collapsed = 0
            val controller = PanelCollapseController(backgroundScope, collapseAfterMs = 4_000) { collapsed++ }
            controller.arm()
            controller.arm()
            advanceTimeBy(4_000)
            runCurrent()
            assertEquals(1, collapsed)
        }
}
