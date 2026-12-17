# Decisions log

## A9: clickable-parent tap fallback and text/content_desc cross-matching — Dec 2026

A selector tap on a node that isn't clickable now clicks its nearest clickable, enabled ancestor
(the one containing the node's bounds centre) instead of failing "not clickable" — never the window
root or an ancestor whose bounds cover the whole window. When there is no eligible clickable parent,
`click_node` fails with the node's centre coordinates ("tap its centre instead: at {x, y}") rather
than tapping by gesture; degenerate (zero-width/height) bounds report the node as possibly off
screen and suggest `scroll_find`. Separately, `text` and `content_desc` selectors fall back to each
other only when the first field finds nothing, because `read_screen` (via `WebViewNodeMerger`)
shows web content descriptions in the text column, so the AI often sends `{text: X}` for a node
whose raw tree only carries contentDescription X. `wait_for_node` gained `also_other_label`
(default false), which the auto-wait always sets.

## Separate Google Web clients per build type (D2) — 17 Dec 2026

"DroidThumb Dev" (debug) talks to staging (staging.droidthumb.com) and "DroidThumb" (release)
talks to production (mcp.droidthumb.com); each server has its own Google Web OAuth client.
The debug build now uses staging's Web client and the release build uses production's.
Why: the server checks a minted Google id_token's `aud` claim against its own
`GOOGLE_CLIENT_ID`, so a debug build signing in against production (or the reverse) would fail
server-side verification — and production now runs accounts. Overrides:
`-PGOOGLE_SERVER_CLIENT_ID_DEBUG` and `-PGOOGLE_SERVER_CLIENT_ID_RELEASE`. The Android OAuth
clients themselves are unchanged.
