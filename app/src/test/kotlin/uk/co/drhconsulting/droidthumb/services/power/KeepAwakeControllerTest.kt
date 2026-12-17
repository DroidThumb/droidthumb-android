package uk.co.drhconsulting.droidthumb.services.power

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarCoordinator
import uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarState
import uk.co.drhconsulting.droidthumb.services.controlbar.ReturnTarget

/**
 * The controller collects [ControlBarCoordinator.state] on the injected scope and calls the
 * registered toggle via `Dispatchers.Main`; [UnconfinedTestDispatcher] stands in for Main so every
 * toggle invocation runs eagerly.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class KeepAwakeControllerTest {
    private val stateFlow = MutableStateFlow<ControlBarState>(ControlBarState.Hidden)
    private val target = ReturnTarget(packageName = "com.app", label = "App")
    private val toggles = mutableListOf<Boolean>()
    private lateinit var controller: KeepAwakeController

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val coordinator = mockk<ControlBarCoordinator> { every { state } returns stateFlow }
        controller = KeepAwakeController(coordinator, MainScope())
        controller.registerToggle { toggles.add(it) }
        toggles.clear() // the registration recompute itself reported the initial Hidden state
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `holds on Running`() =
        runTest {
            stateFlow.value = ControlBarState.Running("Working…", target)
            runCurrent()
            assertEquals(listOf(true), toggles)
        }

    @Test
    fun `holds on Paused`() =
        runTest {
            stateFlow.value = ControlBarState.Paused(target)
            runCurrent()
            assertEquals(listOf(true), toggles)
        }

    @Test
    fun `releases on Ended`() =
        runTest {
            stateFlow.value = ControlBarState.Running("Working…", target)
            runCurrent()
            stateFlow.value = ControlBarState.Ended(null, target)
            runCurrent()
            assertEquals(listOf(true, false), toggles)
        }

    @Test
    fun `releases on Hidden`() =
        runTest {
            stateFlow.value = ControlBarState.Running("Working…", target)
            runCurrent()
            stateFlow.value = ControlBarState.Hidden
            runCurrent()
            assertEquals(listOf(true, false), toggles)
        }

    @Test
    fun `onScreenOff releases while Running and the next onUnlockedStep holds again`() =
        runTest {
            stateFlow.value = ControlBarState.Running("Working…", target)
            runCurrent()
            controller.onScreenOff()
            runCurrent()
            assertEquals(listOf(true, false), toggles)
            controller.onUnlockedStep()
            runCurrent()
            assertEquals(listOf(true, false, true), toggles)
        }

    @Test
    fun `onLockedStep releases`() =
        runTest {
            stateFlow.value = ControlBarState.Running("Working…", target)
            runCurrent()
            controller.onLockedStep()
            runCurrent()
            assertEquals(listOf(true, false), toggles)
        }

    @Test
    fun `repeated Running recomputes call the toggle only once`() =
        runTest {
            stateFlow.value = ControlBarState.Running("Working…", target)
            runCurrent()
            controller.onUnlockedStep() // already unblocked - the wanted value did not change
            controller.onUnlockedStep()
            runCurrent()
            assertEquals(listOf(true), toggles)
        }

    @Test
    fun `registerToggle while Running re-applies the hold on the new toggle`() =
        runTest {
            stateFlow.value = ControlBarState.Running("Working…", target)
            runCurrent()
            // Simulate a service restart: a fresh toggle registers mid-session and must be
            // called immediately even though the wanted value never changed.
            val reconnectedToggles = mutableListOf<Boolean>()
            controller.registerToggle { reconnectedToggles.add(it) }
            runCurrent()
            assertEquals(listOf(true), reconnectedToggles)
        }

    @Test
    fun `after unregisterToggle a new registerToggle while Running re-applies the hold`() =
        runTest {
            stateFlow.value = ControlBarState.Running("Working…", target)
            runCurrent()
            controller.unregisterToggle()
            toggles.clear()
            val newToggles = mutableListOf<Boolean>()
            controller.registerToggle { newToggles.add(it) }
            runCurrent()
            assertEquals(listOf(true), newToggles)
        }
}
