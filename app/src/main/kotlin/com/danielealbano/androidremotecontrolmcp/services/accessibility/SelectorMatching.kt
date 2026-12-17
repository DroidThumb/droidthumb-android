package com.danielealbano.androidremotecontrolmcp.services.accessibility

import com.danielealbano.androidremotecontrolmcp.mcp.McpToolException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Picks which field of a wire selector object (`{resource_id?, content_desc?, text?, class_name?,
 * index?}`, plan 01 §5.1.1) to search by: first present field wins, in the §7.3 priority order
 * `resource_id` -> `content_desc` -> `text` -> `class_name`. `exactMatch = true` for
 * `resource_id`/`class_name` (identifiers — a substring match risks a wrong node), `false`
 * (case-insensitive contains) for `content_desc`/`text` (human-readable labels, where an
 * LLM-supplied partial label should still resolve). This split is this build's own judgment call —
 * mvp-handover's selector shape doesn't specify match semantics.
 *
 * Shared by [resolveSelectorNodeId] (every selector-taking tool) and `StepDispatcher.waitUntil`
 * (`WaitForNodeTool`'s `by`/`value` shape) so the two never drift apart.
 */
@Suppress("ReturnCount") // one early return per selector field, in priority order — clearer than nesting
fun pickSelectorCandidate(selector: JsonObject): Triple<FindBy, String, Boolean> {
    selector["resource_id"]?.jsonPrimitive?.contentOrNull?.let { return Triple(FindBy.RESOURCE_ID, it, true) }
    selector["content_desc"]?.jsonPrimitive?.contentOrNull?.let { return Triple(FindBy.CONTENT_DESC, it, false) }
    selector["text"]?.jsonPrimitive?.contentOrNull?.let { return Triple(FindBy.TEXT, it, false) }
    selector["class_name"]?.jsonPrimitive?.contentOrNull?.let { return Triple(FindBy.CLASS_NAME, it, true) }
    throw McpToolException.InvalidParams(
        "selector must have at least one of resource_id, content_desc, text, class_name",
    )
}

/**
 * Resolves a wire selector object to a `node_id`, against an already-fetched [windows] snapshot —
 * never fetches its own. This is the fix for the M3 staleness bug (droidthumb-server's
 * docs/m3-results.md): every selector-taking tool (`click_node`, `type_append_text`,
 * `type_clear_text`, `scroll_to_node`) now resolves its own selector as the very next thing after
 * its own single `getFreshWindows()` call, immediately before acting — there is no longer a
 * separate earlier resolve step (the old `SelectorResolver` class, which did its own independent
 * fresh parse) whose `node_id` could go stale by the time a second, later parse looked it up.
 *
 * @throws McpToolException.NodeNotFound if nothing in [windows] matches.
 * @throws McpToolException.InvalidParams if [selector] has none of the four field candidates.
 */
@Suppress("ThrowsCount")
fun resolveSelectorNodeId(
    windows: List<WindowData>,
    elementFinder: ElementFinder,
    selector: JsonObject,
): String {
    val (by, value, exact) = pickSelectorCandidate(selector)
    val index = selector["index"]?.jsonPrimitive?.intOrNull ?: 0
    val matches = elementFinder.findElements(windows, by, value, exact)
    if (matches.isNotEmpty()) {
        return matches.getOrNull(index)?.id
            ?: throw nodeNotFoundForSelector(by, value, index, matches.size)
    }
    // A9 fallback: `read_screen` routes a web node's contentDescription into its text column
    // (WebViewNodeMerger), so an LLM often sends {text: X} for a node that only has
    // contentDescription X in the raw tree. Only when the primary field found nothing at all,
    // and only for the two human-readable label fields, retry with the other one. The label
    // fields always search case-insensitive contains (`exactMatch = false`), like their primary
    // search — the third element of `pickSelectorCandidate` is only `true` for identifiers.
    val fallbackBy =
        when (by) {
            FindBy.TEXT -> FindBy.CONTENT_DESC
            FindBy.CONTENT_DESC -> FindBy.TEXT
            else -> throw nodeNotFoundForSelector(by, value, index, 0)
        }
    val fallbackMatches = elementFinder.findElements(windows, fallbackBy, value, false)
    return fallbackMatches.getOrNull(index)?.id
        ?: throw McpToolException.NodeNotFound(
            "No node matched selector {${by.name.lowercase()}: \"$value\"} " +
                "(also checked ${fallbackBy.name.lowercase()})" +
                if (index != 0) " at index $index (${fallbackMatches.size} match(es) found)" else "",
        )
}

private fun nodeNotFoundForSelector(
    by: FindBy,
    value: String,
    index: Int,
    matchCount: Int,
): McpToolException.NodeNotFound =
    McpToolException.NodeNotFound(
        "No node matched selector {${by.name.lowercase()}: \"$value\"}" +
            if (index != 0) " at index $index ($matchCount match(es) found)" else "",
    )

/**
 * Builds a wire selector object describing [node], using the same field priority
 * [pickSelectorCandidate] resolves by — the reverse direction, for M3's "selectors from
 * coordinates" fix (droidthumb-server/docs/decisions-log.md): when a live session taps by raw
 * coordinate, the device describes whatever it actually tapped as a selector, so `save_flow` can
 * prefer that selector over the coordinate on replay. Returns null only if [node] has none of the
 * four candidate fields at all (in practice this basically never happens — `class_name` is always
 * populated for a real Android view — but an anonymous node is possible in principle).
 */
fun selectorForNode(node: AccessibilityNodeData): JsonObject? {
    val (key, value) =
        when {
            !node.resourceId.isNullOrEmpty() -> "resource_id" to node.resourceId
            !node.contentDescription.isNullOrEmpty() -> "content_desc" to node.contentDescription
            !node.text.isNullOrEmpty() -> "text" to node.text
            !node.className.isNullOrEmpty() -> "class_name" to node.className
            else -> return null
        }
    return buildJsonObject { put(key, value) }
}

/**
 * Hit-tests [windows] (in their existing z-order) for the node at ([x], [y]), walking down to the
 * deepest node whose bounds contain the point, then back up to the nearest ancestor (inclusive)
 * that is actually clickable — a selector built from a non-clickable descendant (e.g. a label
 * `TextView` inside a clickable row) would just fail `click_node`'s own "not clickable" check on
 * replay. Falls back to the deepest node found if nothing on the path is clickable, so a selector
 * is still recorded (better than nothing, and `tap`'s `at` coordinate stays as the replay fallback
 * either way).
 *
 * @return null if [x], [y] isn't inside any window's tree at all.
 */
fun findNodeAtPoint(
    windows: List<WindowData>,
    x: Int,
    y: Int,
): AccessibilityNodeData? {
    for (window in windows) {
        val path = mutableListOf<AccessibilityNodeData>()
        collectPathAtPoint(window.tree, x, y, path)
        if (path.isNotEmpty()) {
            return path.lastOrNull { it.clickable } ?: path.last()
        }
    }
    return null
}

/**
 * The node a `click_node` tap should act on: either the resolved node itself, or the nearest
 * clickable ancestor to fall through to (plan A9) — or nothing, with the resolved node's own
 * centre so the caller's error can point the agent at a coordinate tap.
 */
sealed class ClickTarget {
    /** Click this node: either the resolved node itself (when clickable) or its nearest eligible clickable ancestor. */
    data class Node(
        val id: String,
    ) : ClickTarget()

    /** No clickable node to act on; [emptyBounds] when the resolved node's width or height is zero. */
    data class None(
        val centreX: Int,
        val centreY: Int,
        val emptyBounds: Boolean,
    ) : ClickTarget()
}

/**
 * Picks the node [nodeId]'s tap should actually click: [nodeId] itself when its parsed `clickable`
 * is true (unchanged behaviour), otherwise the nearest ancestor (walking up from the parent) for
 * which ALL hold — `clickable`, `enabled`, its bounds contain the matched node's bounds centre
 * (same half-open rule as [containsPoint]), it is not the window's root node, and its bounds are
 * not equal to the window root's bounds (a full-window clickable container would click the whole
 * screen). Plan A9.
 *
 * @return [ClickTarget.None] carrying the node's bounds centre (integer division) when no
 *   eligible ancestor exists; [emptyBounds] is true when the node's own bounds are degenerate.
 * @throws McpToolException.NodeNotFound if [nodeId] isn't in any window's tree.
 */
@Suppress("ReturnCount", "ComplexCondition")
fun findClickTarget(
    windows: List<WindowData>,
    nodeId: String,
): ClickTarget {
    for (window in windows) {
        val path = mutableListOf<AccessibilityNodeData>()
        if (!findPathToNode(window.tree, nodeId, path)) continue

        val target = path.last()
        val centreX = (target.bounds.left + target.bounds.right) / 2
        val centreY = (target.bounds.top + target.bounds.bottom) / 2

        if (target.clickable) return ClickTarget.Node(target.id)

        // path[0] is the window root; skip it by index, and skip any ancestor whose bounds
        // equal the root's (a container covering the whole window).
        for (i in path.size - 2 downTo 1) {
            val ancestor = path[i]
            if (ancestor.clickable &&
                ancestor.enabled &&
                containsPoint(ancestor.bounds, centreX, centreY) &&
                ancestor.bounds != window.tree.bounds
            ) {
                return ClickTarget.Node(ancestor.id)
            }
        }

        return ClickTarget.None(
            centreX = centreX,
            centreY = centreY,
            emptyBounds =
                target.bounds.right - target.bounds.left <= 0 ||
                    target.bounds.bottom - target.bounds.top <= 0,
        )
    }
    throw McpToolException.NodeNotFound("Node '$nodeId' not found in accessibility tree")
}

/** Builds the path from [root] to the node with [targetId]; true when found, with [path] root → target. */
@Suppress("ReturnCount")
private fun findPathToNode(
    root: AccessibilityNodeData,
    targetId: String,
    path: MutableList<AccessibilityNodeData>,
): Boolean {
    path.add(root)
    if (root.id == targetId) return true
    for (child in root.children) {
        if (findPathToNode(child, targetId, path)) return true
    }
    path.removeAt(path.size - 1)
    return false
}

private fun collectPathAtPoint(
    node: AccessibilityNodeData,
    x: Int,
    y: Int,
    path: MutableList<AccessibilityNodeData>,
): Boolean {
    if (!containsPoint(node.bounds, x, y)) return false
    path.add(node)
    for (child in node.children) {
        if (collectPathAtPoint(child, x, y, path)) break
    }
    return true
}

private fun containsPoint(
    bounds: BoundsData,
    x: Int,
    y: Int,
): Boolean {
    val withinX = x >= bounds.left && x < bounds.right
    val withinY = y >= bounds.top && y < bounds.bottom
    return withinX && withinY
}
