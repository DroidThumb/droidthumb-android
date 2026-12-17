# A9: tap falls through to the nearest clickable parent

## 1. Clickable-parent fallback (tap only)
New pure function in `SelectorMatching.kt`:
`fun findClickTarget(windows: List<WindowData>, nodeId: String): ClickTarget`
returning one of:
- `ClickTarget.Node(id)`: the matched node itself if its parsed `clickable` is true; otherwise the nearest ancestor (walking up from its parent) for which ALL hold: `clickable`, `enabled`, its bounds contain the matched node's bounds centre (same half-open rule as `containsPoint`), it is not the window's root node, and its bounds are not equal to the window root's bounds.
- `ClickTarget.None(centreX, centreY, emptyBounds)`: no such node. Centre = ((left+right)/2, (top+bottom)/2) with integer division. `emptyBounds` = width <= 0 or height <= 0.
- If `nodeId` isn't in any window: throw `McpToolException.NodeNotFound("Node '$nodeId' not found in accessibility tree")`.

`ClickNodeTool.execute`: after resolving `nodeId` (selector or explicit `node_id`, unchanged), call `findClickTarget` on the same `windows`, then:
- `Node(id)`: `actionExecutor.clickNode(id, windows)`; failures mapped as today with `mapNodeActionException(e, id)`. When `id != nodeId`, `Log.d` once: `click_node: '<nodeId>' not clickable, clicked parent '<id>'` (ids only, never text).
- `None`: throw `McpToolException.ActionFailed` with exactly
  - `Node '<nodeId>' is not clickable and has no clickable parent; tap its centre instead: at {x: <cx>, y: <cy>}`, or when `emptyBounds`
  - `Node '<nodeId>' is not clickable and has no clickable parent; it may be off screen: scroll_find it first`.
`StepDispatcher.tap` is unchanged: its existing `at` fallback on `ActionFailed` still applies.
`LongClickNodeTool`, type tools and `ScrollToNodeTool` are unchanged by this section.

## 2. text / content_desc fall back to each other
- `resolveSelectorNodeId`: when the picked field is `TEXT` and `findElements` returns no matches, search again by `CONTENT_DESC` with the same value and `exactMatch = false`; when it is `CONTENT_DESC`, search again by `TEXT`. Only when the first search found nothing. `index` applies to whichever list is used. `RESOURCE_ID` and `CLASS_NAME` never fall back. When both are empty, the error becomes `No node matched selector {text: "X"} (also checked content_desc)` (or `{content_desc: "X"} (also checked text)`), keeping the existing ` at index N (M match(es) found)` suffix rule for the list searched last.
- `WaitForNodeTool`: new optional boolean argument `also_other_label` (default false; ignored for resource_id and class_name). When true and `by` is text or content_desc, a node counts as found if either its text or its contentDescription contains the value (case-insensitive), both in `rawNodeExists` and in the full-parse check. Default behaviour unchanged.
- `StepDispatcher.awaitSelectorPresent` passes `also_other_label: true`. Its "never appeared" message is unchanged.
This reaches `tap`, `type_text`, `wait_until` and `scroll_find` (all resolve through these two paths).

## Tests
- `SelectorMatchingTest`: `findClickTarget` returns the node itself when clickable; a label inside a clickable row returns the row; with two clickable ancestors returns the nearer; skips a disabled clickable ancestor; skips a clickable ancestor whose bounds don't contain the node's centre; never returns the window root and skips an ancestor with the root's bounds; returns `None` with the right centre; returns `None` with `emptyBounds = true` for zero-height bounds; throws `NodeNotFound` for an unknown id.
- `SelectorMatchingTest`: text selector falls back to content_desc; content_desc falls back to text; no fallback when the primary field matches (primary wins even if the other field would match a different node); resource_id never falls back; error message for both empty.
- `NodeActionToolsTest`: `ClickNodeTool` clicks the parent's id (verify `clickNode` called with the parent id, not the label's); `None` throws `ActionFailed` with the exact centre message; the off-screen message.
- `UtilityToolsTest` (WaitForNodeTool): `also_other_label = true` finds a node whose contentDescription matches a `text` search; without it, it does not (existing behaviour).
- `StepDispatcherTest`: `awaitSelectorPresent` sends `also_other_label = true`.

## Docs
`docs/decisions-log.md`: one entry "A9 (Dec 2026)": tap clicks the nearest clickable, enabled parent containing the node's centre, never the window root or a whole-window parent; no clickable parent fails with the node's centre coordinates rather than tapping by gesture; text and content_desc fall back to each other only when the first finds nothing, because read_screen shows web content descriptions in the text column.

## Out of bounds
No changes to: the protocol, the server, step output shapes, `WebViewNodeMerger`, `CompactTreeFormatter`, `findNodeAtPoint`, `ActionExecutorImpl`, `pickSelectorCandidate`'s field priority, how many selector fields are used (still only the first present one), `.github/`, Gradle files, `CLAUDE.md`. No gesture/coordinate tap as a fallback. No new dependencies.
