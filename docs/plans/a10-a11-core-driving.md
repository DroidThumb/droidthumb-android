# A10 + A11: screen stays on for the whole session; taps work under the control bar

Roadmap A10 and A11, needed for the alpha (decided 17 Dec 2026). Android only: no protocol or
server change.

## Session length (Daniel's decisions, 17 Dec)
- A session ends on a real `task_done` step, the bar's Stop, or **3 minutes (180 000 ms) with
  no step** from the AI.
- The control bar (and edge glow) stays up for the whole session, not 30 s.

## Part 1: one session length for the bar (`ControlBarCoordinator`)
1. Replace `SESSION_IDLE_THRESHOLD_MS` (120 s) and `SESSION_FALLBACK_END_MS` (30 s) with one
   constant `SESSION_IDLE_TIMEOUT_MS = 180_000L`, used for both the new-session heuristic and
   the fallback end timer (coroutine and AlarmManager backstop). Update existing tests to the
   new constant; their meaning stays the same.
2. `read_screen` now counts as session activity. Add `fun touchSession(nowMs: Long =
   System.currentTimeMillis())`: if a session is `Running`, keep its caption and return target
   and just do what `beginStep` does to timers and `lastStepAtMs`; if none is running, start
   one exactly like `beginStep` does, with caption `"Looking at the screen…"`.
   `StepDispatcher.dispatchOp` calls `controlBarCoordinator.touchSession()` for `read_screen`
   (before reading, after the lock check) and keeps calling `beginStep` for action ops.
   Update `stepCaption`'s doc comment accordingly (no caption change for other ops).

## Part 2: keep the screen on (A10)
New `services/power/KeepAwakeController.kt` (`@Singleton`, injected), independent of whether
the bar's overlay is enabled in settings.

- Rule: the screen is held on while the coordinator's `state` is `Running` or `Paused` **and**
  the controller isn't blocked. `Ended` and `Hidden` release it.
- Blocked: set by `onScreenOff()` (the owner pressed power, or the screen timed out) and by
  `onLockedStep()`; cleared by `onUnlockedStep()`. Blocked always releases.
- `StepDispatcher.dispatch`: when the phone is locked (the existing `device_locked` branch,
  which also covers `read_screen` returning `locked: true`), call `keepAwake.onLockedStep()`;
  otherwise call `keepAwake.onUnlockedStep()` before dispatching the op.
- The controller collects `ControlBarCoordinator.state` on its `@ApplicationScope` and
  recomputes on every state change and every `on…` call. It calls a registered toggle
  `(Boolean) -> Unit` only when the wanted value changes (no repeated adds/removes); a
  `registerToggle` like `ControlBarCoordinator.registerBarTouchToggle`. Toggle calls run on
  `Dispatchers.Main`.
- `McpAccessibilityService` registers the toggle in `onServiceConnected` (always, not only when
  the bar is enabled) and implements it with a dedicated window:
  `WindowManager.LayoutParams(1, 1, TYPE_ACCESSIBILITY_OVERLAY,
  FLAG_NOT_TOUCHABLE or FLAG_NOT_FOCUSABLE or FLAG_KEEP_SCREEN_ON, PixelFormat.TRANSLUCENT)`,
  gravity `TOP or START`, content a plain `View` with a transparent background. `true` adds it
  if not present; `false` removes it if present. `BadTokenException` on add and any exception
  on remove are caught and logged (same pattern as `ensureOverlayWindows`/`removeOverlayWindows`).
  Removed in `onDestroy` too.
- The service registers a receiver for `Intent.ACTION_SCREEN_OFF` in `onServiceConnected`
  (dynamic `registerReceiver`, `RECEIVER_NOT_EXPORTED`) that calls `keepAwake.onScreenOff()`;
  unregistered in `onDestroy`.
- Never wake the screen: no wake locks, no `ACQUIRE_CAUSES_WAKEUP`, no `turnScreenOn`.

## Part 3: taps under the control bar (A11)
- `McpAccessibilityService` gets `suspend fun controlBarBoundsOnScreen(): Rect?` (on
  `Dispatchers.Main`): the bar view's on-screen rectangle from `getLocationOnScreen` plus its
  width and height; `null` when there is no bar view, it isn't attached, it isn't `VISIBLE`, or
  its width or height is 0.
- Expose it to `StepDispatcher` and `GetScreenStateHandler` through a small interface
  `ControlBarGeometry { suspend fun barBounds(): Rect?; suspend fun hideBarFor(block: suspend () -> Unit) }`
  implemented by an injectable class that delegates to the live service instance (null bounds
  and just running `block` when there is no service).
- `hideBarFor(block)`: on Main, set the bar view `View.GONE` and set `FLAG_NOT_TOUCHABLE` on
  its window params (`updateViewLayout`); then wait for two Choreographer frames
  (`Choreographer.postFrameCallback`, twice) and until at least `BAR_HIDE_SETTLE_MS = 50L` has
  passed since the hide; run `block` (off Main); in `finally`, on Main, restore `VISIBLE` and
  clear `FLAG_NOT_TOUCHABLE` if the bar view still exists (the session may have ended during
  the tap: then do nothing).
- Pure, unit-tested function `isNearBar(x: Int, y: Int, bar: Rect, marginPx: Int): Boolean`
  (true when the point is inside `bar` grown by `marginPx` on every side; edges inclusive).
  Margin `BAR_TAP_MARGIN_DP = 8`, converted with the display density.
- `StepDispatcher.tapAtCoordinate(at)`: read `barBounds()`; if non-null and `isNearBar` is
  true for the tap point, run the tap inside `hideBarFor { tapTool.execute(at) }`; otherwise
  call `tapTool.execute(at)` directly. Remove the old `setBarTouchable(false/true)` wrapping
  and, if nothing else uses them, `ControlBarCoordinator.setBarTouchable`,
  `registerBarTouchToggle`, `barTouchToggle` and `McpAccessibilityService.setBarTouchable`.
  `discoverSelectorAt` still runs before the tap, unchanged. The tap's output is unchanged.

## Part 4: tell the AI where the bar is
- In every fresh (non-cursor) `read_screen` text, directly after the `screen:` line, when
  `barBounds()` is non-null, add one line:
  `droidthumb_bar:<left>,<top>,<right>,<bottom> (DroidThumb's control bar: drawn over the app, not in screenshots; taps there still reach the app)`
  Example: `droidthumb_bar:100,130,1170,290 (DroidThumb's control bar: drawn over the app, not in screenshots; taps there still reach the app)`.
  No line when the bounds are null. Read the bounds before any screenshot capture (which may
  hide the overlay). Pass them into `CompactTreeFormatter` as an optional parameter (default
  null) so its existing callers and tests are unaffected; update its header doc comment.
  Cursor pages are unchanged.

## Tests (unit, JVM)
- `KeepAwakeController`: holds on `Running`; holds on `Paused`; releases on `Ended` and on
  `Hidden`; `onScreenOff` releases while `Running` and the next `onUnlockedStep` holds again;
  `onLockedStep` releases; repeated `Running` emissions call the toggle once.
- `ControlBarCoordinator`: fallback end fires at 180 s, not before (179 s still `Running`);
  `touchSession` starts a session with "Looking at the screen…" when none is running; on a
  running session it keeps the caption and pushes the fallback end out by another 180 s.
- `StepDispatcher`: `read_screen` calls `touchSession` (not `beginStep`); a locked step calls
  `onLockedStep` and an unlocked one `onUnlockedStep`; a coordinate tap near the bar runs inside
  `hideBarFor`; a tap away from the bar or with null bounds doesn't; `hideBarFor`'s block still
  propagates a tap failure.
- `isNearBar`: inside, on each edge, just inside the margin, just outside the margin.
- `CompactTreeFormatter`: the bar line appears after `screen:` with the given bounds; absent
  with null bounds.

## Decisions log
Add an entry to `docs/decisions-log.md` (17 Dec 2026): screen held on with a
`FLAG_KEEP_SCREEN_ON` accessibility-overlay window for the session (task_done, Stop or 3 min
idle), released when the owner turns the screen off or the phone is locked, never waking it;
the bar hides for coordinate taps near it instead of toggling touchability, because the
touchable flag change wasn't applied before the gesture landed (15 Dec, OnePlus).
