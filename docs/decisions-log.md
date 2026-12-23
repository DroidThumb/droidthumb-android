# Decisions log

## Kotlin package renamed to uk.co.drhconsulting.droidthumb — 17 Dec 2026

The repo has left the fork network, so the Kotlin package and Gradle `namespace` move from the
fork's `com.danielealbano.androidremotecontrolmcp` to `uk.co.drhconsulting.droidthumb`. The
`applicationId` (`uk.co.drhconsulting.droidthumb`, `.debug` suffix for debug) is unchanged, so
installs, signing, Google sign-in, Keystore keys (device identity) and DataStore survive the
update. Manifest components are named relative to `namespace`, so the accessibility service and
the notification listener get new component names: Android treats them as new services and
both must be enabled again after updating. Intent action strings now use the new prefix (all
explicit, to non-exported receivers). Release APK assets are now `droidthumb-*.apk`. Old plans
in `docs/plans/` keep the old package name as history. The original author's copyright line
stays in LICENSE.md, as the MIT licence requires.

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

## Keep the screen on for the session; hide the bar for taps near it (A10/A11) — 17 Dec 2026

During a session the screen is held on with a `FLAG_KEEP_SCREEN_ON` accessibility-overlay
window (1x1, transparent, non-touchable, non-focusable), owned by the accessibility service and
driven by `KeepAwakeController`: held while the control bar's state is Running or Paused, released
when the session ends (task_done, the bar's Stop, or 3 minutes with no step — `read_screen` now
counts as a step), when the owner turns the screen off, or when the phone is locked. The screen is
never woken: no wake locks, no `ACQUIRE_CAUSES_WAKEUP`, no `turnScreenOn`. Separately, a
coordinate tap near the bar now hides the bar (`View.GONE` + `FLAG_NOT_TOUCHABLE` on its window,
two Choreographer frames plus a 50 ms settle) instead of toggling touchability, because the
touchable flag change wasn't applied before the gesture landed (15 Dec, OnePlus). Fresh
`read_screen` output reports the bar's on-screen rectangle on a `droidthumb_bar:` line so the AI
knows where the bar sits.

## Releases carry one asset, `droidthumb.apk` — 19 Dec 2026

Releases carry one asset, `droidthumb.apk`, signed with the release key (signer SHA-1 checked in
`release.yml`); no debug APK on tagged releases, since it points at staging. v0.1.0 is the first
DroidThumb release (DroidThumb/hq roadmap D3).

## Release signer check reads both apksigner formats — 23 Dec 2026

The release signer check in `release.yml` reads both apksigner formats (`Signer #1 certificate …`
and build tools 37's `V2 Signer: certificate …`), ignores a source stamp, and still fails if there
is no signer, a different key, or more than one key.
