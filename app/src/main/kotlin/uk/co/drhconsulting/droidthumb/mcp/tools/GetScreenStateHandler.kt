@file:Suppress("MatchingDeclarationName")

package uk.co.drhconsulting.droidthumb.mcp.tools

import android.graphics.Bitmap
import android.graphics.Rect
import android.util.Log
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import uk.co.drhconsulting.droidthumb.mcp.McpToolException
import uk.co.drhconsulting.droidthumb.services.accessibility.AccessibilityNodeCache
import uk.co.drhconsulting.droidthumb.services.accessibility.AccessibilityNodeData
import uk.co.drhconsulting.droidthumb.services.accessibility.AccessibilityServiceProvider
import uk.co.drhconsulting.droidthumb.services.accessibility.AccessibilityTreeParser
import uk.co.drhconsulting.droidthumb.services.accessibility.CompactTreeFormatter
import uk.co.drhconsulting.droidthumb.services.accessibility.MultiWindowResult
import uk.co.drhconsulting.droidthumb.services.accessibility.ScreenInfo
import uk.co.drhconsulting.droidthumb.services.accessibility.ScreenStateSnapshot
import uk.co.drhconsulting.droidthumb.services.accessibility.ScreenStateSnapshotCache
import uk.co.drhconsulting.droidthumb.services.accessibility.WebViewNodeMerger
import uk.co.drhconsulting.droidthumb.services.accessibility.WindowData
import uk.co.drhconsulting.droidthumb.services.accessibility.countKeptNodes
import uk.co.drhconsulting.droidthumb.services.accessibility.formatMultiWindowPage
import uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarGeometry
import uk.co.drhconsulting.droidthumb.services.screencapture.ScreenCaptureProvider
import uk.co.drhconsulting.droidthumb.services.screencapture.ScreenshotAnnotator
import uk.co.drhconsulting.droidthumb.services.screencapture.ScreenshotEncoder
import javax.inject.Inject

// ─────────────────────────────────────────────────────────────────────────────
// get_screen_state
// ─────────────────────────────────────────────────────────────────────────────

/**
 * MCP tool handler for `get_screen_state`.
 *
 * Returns consolidated screen state: app metadata, screen info, and a compact
 * flat TSV-formatted list of UI elements. Optionally includes a low-resolution screenshot.
 *
 * Replaces: get_accessibility_tree, capture_screenshot, get_current_app, get_screen_info.
 */
class GetScreenStateHandler
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val treeParser: AccessibilityTreeParser,
        private val accessibilityServiceProvider: AccessibilityServiceProvider,
        private val screenCaptureProvider: ScreenCaptureProvider,
        private val compactTreeFormatter: CompactTreeFormatter,
        private val screenshotAnnotator: ScreenshotAnnotator,
        private val screenshotEncoder: ScreenshotEncoder,
        private val nodeCache: AccessibilityNodeCache,
        private val screenStateSnapshotCache: ScreenStateSnapshotCache,
        private val webViewNodeMerger: WebViewNodeMerger,
        private val controlBarGeometry: ControlBarGeometry,
    ) {
        suspend fun execute(arguments: JsonObject?): ToolResult {
            val includeScreenshot = parseIncludeScreenshot(arguments)
            val cursorElement = arguments?.get("cursor")
            // Absent, JSON null, or a blank string ⇒ fresh cursorless capture (settled behavior 1).
            // A present, non-blank value (INCLUDING a non-primitive object/array) ⇒ paged path,
            // where an unusable value yields INVALID_CURSOR_MESSAGE guidance rather than throwing.
            val isFresh =
                cursorElement == null ||
                    cursorElement is JsonNull ||
                    ((cursorElement as? JsonPrimitive)?.contentOrNull?.isBlank() == true)
            return if (isFresh) {
                handleFreshRequest(includeScreenshot)
            } else {
                McpToolUtils.untrustedTextResult(buildPagedText(cursorElement, includeScreenshot))
            }
        }

        private fun parseIncludeScreenshot(arguments: JsonObject?): Boolean =
            arguments?.get("include_screenshot")?.jsonPrimitive?.booleanOrNull ?: false

        private suspend fun handleFreshRequest(includeScreenshot: Boolean): ToolResult {
            // Read the bar's on-screen bounds BEFORE any screenshot capture - the capture may
            // hide the overlay, which would leave nothing to report (A11/A10).
            val barBounds = controlBarGeometry.barBounds()
            // getFreshWindows clears the framework accessibility cache before reading (see there),
            // so this fresh capture — and the node cache it populates for element/action tools —
            // round-trips live even for stale-prone WebView content.
            // The node cache (used by element/action tools) is populated by getFreshWindows from the
            // original tree; the merge only collapses the tree shown to the LLM. Merged anchors keep
            // their original ids, so taps still resolve.
            val result =
                webViewNodeMerger.merge(getFreshWindows(treeParser, accessibilityServiceProvider, nodeCache))
            val screenInfo = accessibilityServiceProvider.getScreenInfo()
            val totalKept = compactTreeFormatter.countKeptNodes(result)
            val totalPages = ceilDiv(totalKept, CompactTreeFormatter.PAGE_SIZE)
            val compactOutput = buildFreshPageText(result, screenInfo, totalKept, totalPages, barBounds)
            Log.d(TAG, "get_screen_state: includeScreenshot=$includeScreenshot pages=$totalPages")
            return if (includeScreenshot) {
                buildScreenshotResult(result, screenInfo, compactOutput)
            } else {
                McpToolUtils.untrustedTextResult(compactOutput)
            }
        }

        private fun buildFreshPageText(
            result: MultiWindowResult,
            screenInfo: ScreenInfo,
            totalKept: Int,
            totalPages: Int,
            barBounds: Rect?,
        ): String =
            if (totalPages <= 1) {
                screenStateSnapshotCache.clear()
                compactTreeFormatter.formatMultiWindow(result, screenInfo, barBounds)
            } else {
                val snapshot =
                    ScreenStateSnapshot(
                        System.currentTimeMillis().toString(CURSOR_RADIX),
                        result,
                        screenInfo,
                        totalKept,
                        totalPages,
                    )
                screenStateSnapshotCache.store(snapshot)
                compactTreeFormatter.formatMultiWindowPage(snapshot, 1, barBounds)
            }

        private fun buildPagedText(
            cursorElement: JsonElement?,
            includeScreenshot: Boolean,
        ): String {
            // Non-primitive (object/array) ⇒ contentOrNull is null ⇒ parsed is null ⇒ invalid-cursor guidance.
            val parsed = (cursorElement as? JsonPrimitive)?.contentOrNull?.let { parseCursor(it) }
            val snapshot = parsed?.let { screenStateSnapshotCache.get(it.first) }
            val body =
                when {
                    parsed == null -> {
                        INVALID_CURSOR_MESSAGE
                    }

                    snapshot == null -> {
                        SNAPSHOT_GONE_MESSAGE
                    }

                    parsed.second < 1 || parsed.second > snapshot.totalPages -> {
                        noSuchPageMessage(parsed.first, parsed.second, snapshot.totalPages)
                    }

                    else -> {
                        compactTreeFormatter.formatMultiWindowPage(snapshot, parsed.second)
                    }
                }
            // include_screenshot is ignored on ANY cursor call; when it was requested, append the
            // note to EVERY cursor response — valid page OR guidance — per agreed design point 9.
            return if (includeScreenshot) "$body\n$SCREENSHOT_ONLY_PAGE1_NOTE" else body
        }

        /**
         * Captures, annotates, and encodes the screenshot, returning a text+image result.
         *
         * NOTE: There is an inherent timing gap between tree parsing and screenshot capture.
         * If the UI changes in between, bounding boxes may reference stale element positions.
         * Atomic capture is not possible with the current Android accessibility APIs.
         */
        @Suppress("ThrowsCount", "LongMethod", "TooGenericExceptionCaught")
        private suspend fun buildScreenshotResult(
            result: MultiWindowResult,
            screenInfo: ScreenInfo,
            compactOutput: String,
        ): ToolResult {
            if (!screenCaptureProvider.isScreenCaptureAvailable()) {
                throw McpToolException.PermissionDenied(
                    "Screen capture not available. Please enable the accessibility " +
                        "service in Android Settings.",
                )
            }

            // The focused APPLICATION window's id, when known - lets captureScreenshotBitmap
            // exclude DroidThumb's own overlay via a per-window capture rather than whole-display
            // (plan 71, D-39). Same focused-APPLICATION-window lookup activityName resolution
            // already uses in NodeActionTools.kt's getFreshWindowsLocked.
            val focusedWindowId = result.windows.firstOrNull { it.focused && it.windowType == "APPLICATION" }?.windowId
            val bitmapResult =
                screenCaptureProvider.captureScreenshotBitmap(
                    maxWidth = SCREENSHOT_MAX_SIZE,
                    maxHeight = SCREENSHOT_MAX_SIZE,
                    windowId = focusedWindowId,
                )
            val resizedBitmap =
                bitmapResult.getOrElse { exception ->
                    Log.e(TAG, "Screenshot capture failed", exception)
                    throw McpToolException.ActionFailed(
                        "Screenshot capture failed",
                    )
                }

            var annotatedBitmap: Bitmap? = null
            try {
                // Collect on-screen elements from ALL windows' trees
                val onScreenElements = collectOnScreenElements(result.windows)

                // Annotate the screenshot with bounding boxes
                annotatedBitmap =
                    screenshotAnnotator.annotate(
                        resizedBitmap,
                        onScreenElements,
                        screenInfo.width,
                        screenInfo.height,
                    )

                // Encode annotated bitmap to base64 JPEG
                val screenshotData =
                    screenshotEncoder.bitmapToScreenshotData(
                        annotatedBitmap,
                        ScreenCaptureProvider.DEFAULT_QUALITY,
                    )

                return McpToolUtils.untrustedTextAndImageResult(
                    compactOutput,
                    screenshotData.data,
                    "image/jpeg",
                )
            } catch (e: McpToolException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Screenshot annotation failed", e)
                throw McpToolException.ActionFailed(
                    "Screenshot annotation failed",
                )
            } finally {
                annotatedBitmap?.recycle()
                resizedBitmap.recycle()
            }
        }

        /**
         * Collects elements from all windows that should be annotated on the screenshot:
         * nodes that pass the formatter's keep filter AND are visible (on-screen).
         */
        private fun collectOnScreenElements(windows: List<WindowData>): List<AccessibilityNodeData> {
            val result = mutableListOf<AccessibilityNodeData>()
            for (windowData in windows) {
                collectOnScreenElementsFromTree(windowData.tree, result)
            }
            return result
        }

        private fun collectOnScreenElementsFromTree(
            node: AccessibilityNodeData,
            result: MutableList<AccessibilityNodeData>,
        ) {
            if (compactTreeFormatter.shouldKeepNode(node) && node.visible) {
                result.add(node)
            }
            for (child in node.children) {
                collectOnScreenElementsFromTree(child, result)
            }
        }

        companion object {
            const val TOOL_NAME = "get_screen_state"
            internal const val SCREENSHOT_MAX_SIZE = 700
            private const val TAG = "MCP:ScreenIntrospection"
            internal const val CURSOR_RADIX = 36
            internal const val INVALID_CURSOR_MESSAGE =
                "note:invalid cursor. Call get_screen_state without a cursor to get a fresh " +
                    "screen-state snapshot starting at page 1."
            internal const val SNAPSHOT_GONE_MESSAGE =
                "note:this screen-state snapshot is no longer available (the screen state was " +
                    "refreshed since this cursor was issued). Call get_screen_state without a " +
                    "cursor to get a fresh snapshot."
            internal const val SCREENSHOT_ONLY_PAGE1_NOTE =
                "note:a screenshot can only be requested on page 1 (call get_screen_state without " +
                    "a cursor / without specifying a page)."

            internal fun noSuchPageMessage(
                id: String,
                page: Int,
                totalPages: Int,
            ): String =
                "note:page $page does not exist — snapshot $id has $totalPages page(s). Call " +
                    "get_screen_state without a cursor for a fresh snapshot, or request a valid page."
        }
    }

// ─────────────────────────────────────────────────────────────────────────────
// Cursor and paging helpers
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Parses a pagination cursor "<id>.<page>" into (id, page). Validates FORMAT only (id present, page
 * parses as an integer); the page RANGE (1..totalPages) is validated by the caller, so that page < 1
 * yields the no-such-page guidance — NOT the invalid-cursor guidance. Returns null if malformed.
 */
private fun parseCursor(cursor: String): Pair<String, Int>? {
    val dot = cursor.lastIndexOf('.')
    val page = cursor.substringAfterLast('.', "").toIntOrNull()
    return if (dot <= 0 || dot == cursor.length - 1 || page == null) {
        null
    } else {
        cursor.substring(0, dot) to page
    }
}

private fun ceilDiv(
    a: Int,
    b: Int,
): Int = if (a <= 0) 1 else (a + b - 1) / b
