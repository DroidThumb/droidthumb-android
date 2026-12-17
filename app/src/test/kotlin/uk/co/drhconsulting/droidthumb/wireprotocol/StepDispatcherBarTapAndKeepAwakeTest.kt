package uk.co.drhconsulting.droidthumb.wireprotocol

import android.graphics.Rect
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import uk.co.drhconsulting.droidthumb.mcp.McpToolException
import uk.co.drhconsulting.droidthumb.mcp.tools.GetScreenStateHandler
import uk.co.drhconsulting.droidthumb.mcp.tools.McpToolUtils
import uk.co.drhconsulting.droidthumb.mcp.tools.OpenAppHandler
import uk.co.drhconsulting.droidthumb.mcp.tools.TapTool
import uk.co.drhconsulting.droidthumb.mcp.tools.ToolContent
import uk.co.drhconsulting.droidthumb.mcp.tools.ToolResult
import uk.co.drhconsulting.droidthumb.mcp.tools.WaitForIdleTool
import uk.co.drhconsulting.droidthumb.mcp.tools.WaitForNodeTool
import uk.co.drhconsulting.droidthumb.services.accessibility.AccessibilityNodeCache
import uk.co.drhconsulting.droidthumb.services.accessibility.AccessibilityServiceProvider
import uk.co.drhconsulting.droidthumb.services.accessibility.AccessibilityTreeParser
import uk.co.drhconsulting.droidthumb.services.accessibility.ImeSubmitController
import uk.co.drhconsulting.droidthumb.services.accessibility.ScreenInfo
import uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarCoordinator
import uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarGeometry
import uk.co.drhconsulting.droidthumb.services.lockscreen.LockStateProvider
import uk.co.drhconsulting.droidthumb.services.power.KeepAwakeController

/** The A10/A11 bar-and-power wiring of [StepDispatcher]: `read_screen` as session activity, the
 *  keep-awake lock-state reports, and the hide-the-bar wrapping of coordinate taps near the bar.
 *  Split out of [StepDispatcherTest] to keep both classes within detekt's size limits. */
class StepDispatcherBarTapAndKeepAwakeTest {
    private lateinit var getScreenState: GetScreenStateHandler
    private lateinit var tapTool: TapTool
    private lateinit var openAppHandler: OpenAppHandler
    private lateinit var waitForNodeTool: WaitForNodeTool
    private lateinit var waitForIdleTool: WaitForIdleTool
    private lateinit var accessibilityServiceProvider: AccessibilityServiceProvider
    private lateinit var lockStateProvider: LockStateProvider
    private lateinit var controlBarCoordinator: ControlBarCoordinator
    private lateinit var keepAwakeController: KeepAwakeController
    private lateinit var controlBarGeometry: ControlBarGeometry
    private lateinit var dispatcher: StepDispatcher

    private val ok = ToolResult(content = listOf(ToolContent.Text("ok")))
    private val foundTrueJson = """{"found":true,"elapsedMs":1,"attempts":1,"node":{}}"""
    private val foundTrue =
        ToolResult(content = listOf(ToolContent.Text("${McpToolUtils.UNTRUSTED_CONTENT_WARNING}\n$foundTrueJson")))
    private val idleOk = ToolResult(content = listOf(ToolContent.Text("UI is idle")))

    @BeforeEach
    fun setUp() {
        getScreenState = mockk()
        tapTool = mockk()
        openAppHandler = mockk()
        waitForNodeTool = mockk()
        waitForIdleTool = mockk()
        accessibilityServiceProvider = mockk()
        lockStateProvider = mockk()
        controlBarCoordinator = mockk(relaxed = true)
        keepAwakeController = mockk(relaxed = true)
        controlBarGeometry = mockk()
        coEvery { controlBarGeometry.barBounds() } returns null
        dispatcher =
            StepDispatcher(
                getScreenState = getScreenState,
                tapTool = tapTool,
                clickNodeTool = mockk(),
                typeAppendTextTool = mockk(),
                typeClearTextTool = mockk(),
                scrollToNodeTool = mockk(),
                pressBackHandler = mockk(),
                pressHomeHandler = mockk(),
                pressRecentsHandler = mockk(),
                dismissKeyboardHandler = mockk(),
                openAppHandler = openAppHandler,
                waitForNodeTool = waitForNodeTool,
                waitForIdleTool = waitForIdleTool,
                treeParser = mockk(),
                accessibilityServiceProvider = accessibilityServiceProvider,
                nodeCache = mockk(relaxed = true),
                imeSubmitController = mockk(),
                lockStateProvider = lockStateProvider,
                controlBarCoordinator = controlBarCoordinator,
                keepAwakeController = keepAwakeController,
                controlBarGeometry = controlBarGeometry,
            )

        coEvery { waitForNodeTool.execute(any()) } returns foundTrue
        coEvery { waitForIdleTool.execute(any()) } returns idleOk
        every { lockStateProvider.isLocked() } returns false
    }

    private fun step(
        op: String,
        params: JsonObject = JsonObject(emptyMap()),
    ) = Step(stepId = "s1", op = op, params = params)

    private fun atParams(
        x: Int,
        y: Int,
    ): JsonObject =
        buildJsonObject {
            put(
                "at",
                buildJsonObject {
                    put("x", x)
                    put("y", y)
                },
            )
        }

    /** A real [Rect] with the given bounds - the android.jar stub's constructor body is empty
     *  under the unit-test JVM, so the public fields are assigned directly. */
    private fun barRect(
        l: Int,
        t: Int,
        r: Int,
        b: Int,
    ): Rect =
        Rect().apply {
            left = l
            top = t
            right = r
            bottom = b
        }

    private fun stubNothingAtPoint() {
        coEvery { accessibilityServiceProvider.isReady() } returns true
        coEvery { accessibilityServiceProvider.getAccessibilityWindows() } returns emptyList()
        coEvery { accessibilityServiceProvider.getRootNode() } returns null
    }

    // ── read_screen as session activity (A10) ───────────────────────────────

    @Test
    fun `read_screen calls touchSession and never controlBarCoordinator beginStep`() =
        runTest {
            coEvery { getScreenState.execute(any()) } returns ToolResult(content = listOf(ToolContent.Text("tree")))
            dispatcher.dispatch(step("read_screen"))
            coVerify(exactly = 0) { controlBarCoordinator.beginStep(any(), any()) }
            coVerify { controlBarCoordinator.touchSession(any()) }
        }

    // ── keep-awake wiring (A10) ─────────────────────────────────────────────

    @Test
    fun `a locked step reports onLockedStep and fails with device_locked`() =
        runTest {
            every { lockStateProvider.isLocked() } returns true
            val result = dispatcher.dispatch(step("launch_app", buildJsonObject { put("package", "com.x") }))
            assertTrue(result is StepError)
            assertEquals("device_locked", (result as StepError).code)
            coVerify { keepAwakeController.onLockedStep() }
            coVerify(exactly = 0) { keepAwakeController.onUnlockedStep() }
        }

    @Test
    fun `an unlocked step reports onUnlockedStep`() =
        runTest {
            coEvery { openAppHandler.execute(any()) } returns ok
            dispatcher.dispatch(step("launch_app", buildJsonObject { put("package", "com.x") }))
            coVerify { keepAwakeController.onUnlockedStep() }
            coVerify(exactly = 0) { keepAwakeController.onLockedStep() }
        }

    @Test
    fun `read_screen while locked reports onLockedStep (its locked true output covers the same case)`() =
        runTest {
            every { lockStateProvider.isLocked() } returns true
            coEvery { getScreenState.execute(any()) } returns ToolResult(content = listOf(ToolContent.Text("tree")))
            val result = dispatcher.dispatch(step("read_screen"))
            assertTrue(result is StepResult)
            coVerify { keepAwakeController.onLockedStep() }
        }

    @Test
    fun `a locked read_screen does not touchSession and still reports locked true`() =
        runTest {
            every { lockStateProvider.isLocked() } returns true
            coEvery { getScreenState.execute(any()) } returns ToolResult(content = listOf(ToolContent.Text("tree")))
            val result = dispatcher.dispatch(step("read_screen")) as StepResult
            coVerify(exactly = 0) { controlBarCoordinator.touchSession(any()) }
            assertEquals(true, (result.output as? JsonObject)?.get("locked")?.jsonPrimitive?.booleanOrNull)
        }

    // ── taps under the control bar (A11) ────────────────────────────────────

    @Test
    fun `a coordinate tap near the bar runs inside hideBarFor`() =
        runTest {
            coEvery { accessibilityServiceProvider.getScreenInfo() } returns
                ScreenInfo(width = 1200, height = 2400, densityDpi = 420, orientation = "portrait")
            coEvery { controlBarGeometry.barBounds() } returns barRect(100, 130, 1170, 290)
            coEvery { controlBarGeometry.hideBarFor(any<suspend () -> ToolResult>()) } coAnswers {
                firstArg<suspend () -> ToolResult>().invoke()
            }
            stubNothingAtPoint()
            coEvery { tapTool.execute(any()) } returns ok
            val result = dispatcher.dispatch(step("tap", atParams(600, 200)))
            assertTrue(result is StepResult)
            coVerify(exactly = 1) { controlBarGeometry.hideBarFor(any<suspend () -> ToolResult>()) }
            coVerify { tapTool.execute(any()) }
        }

    @Test
    fun `a coordinate tap away from the bar does not hide the bar`() =
        runTest {
            coEvery { accessibilityServiceProvider.getScreenInfo() } returns
                ScreenInfo(width = 1200, height = 2400, densityDpi = 420, orientation = "portrait")
            coEvery { controlBarGeometry.barBounds() } returns barRect(100, 130, 1170, 290)
            stubNothingAtPoint()
            coEvery { tapTool.execute(any()) } returns ok
            dispatcher.dispatch(step("tap", atParams(10, 900)))
            coVerify(exactly = 0) { controlBarGeometry.hideBarFor(any<suspend () -> ToolResult>()) }
            coVerify { tapTool.execute(any()) }
        }

    @Test
    fun `a coordinate tap with null bar bounds does not hide the bar`() =
        runTest {
            stubNothingAtPoint()
            coEvery { tapTool.execute(any()) } returns ok
            dispatcher.dispatch(step("tap", atParams(600, 200)))
            coVerify(exactly = 0) { controlBarGeometry.hideBarFor(any<suspend () -> ToolResult>()) }
            coVerify { tapTool.execute(any()) }
        }

    @Test
    fun `a tap failure inside hideBarFor still propagates as this step's error`() =
        runTest {
            coEvery { accessibilityServiceProvider.getScreenInfo() } returns
                ScreenInfo(width = 1200, height = 2400, densityDpi = 420, orientation = "portrait")
            coEvery { controlBarGeometry.barBounds() } returns barRect(100, 130, 1170, 290)
            coEvery { controlBarGeometry.hideBarFor(any<suspend () -> ToolResult>()) } coAnswers {
                firstArg<suspend () -> ToolResult>().invoke()
            }
            stubNothingAtPoint()
            coEvery { tapTool.execute(any()) } throws McpToolException.ActionFailed("gesture failed")
            val result = dispatcher.dispatch(step("tap", atParams(600, 200))) as StepError
            assertEquals("ActionFailed", result.code)
        }
}
