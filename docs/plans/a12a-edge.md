# A12a: halftone edge

Roadmap A12 (hq `product/roadmap.md`), target design on the overlay design canvas ("Target design" page, "edge detail" board). Replaces today's flat 3dp border. Drawing only: the window never takes touches, as today.

## Look
- Colour: running `#7C4DFF` (brand violet), paused `#9E9E9E` (grey, as today). Fully opaque dots and band.
- A solid band 3dp deep at the very edge of the display, following the display's own rounded corners.
- Inside it, 11 rows of round dots. Row k's dots are centred on a line `insetDp` from the display edge that follows the outline (a rounded rectangle inset by that amount, each corner's radius = that corner's display radius minus the inset, floored at 0). Exact values, as a constant table in the code (dp):

| k | insetDp | diameterDp | pitchDp |
|---|---|---|---|
| 0 | 4.5 | 3.4 | 3.6 |
| 1 | 7.6 | 3.0 | 3.8 |
| 2 | 10.9 | 2.7 | 4.0 |
| 3 | 14.3 | 2.4 | 4.2 |
| 4 | 17.8 | 2.1 | 4.4 |
| 5 | 21.4 | 1.8 | 4.6 |
| 6 | 25.1 | 1.5 | 4.8 |
| 7 | 28.9 | 1.2 | 5.0 |
| 8 | 32.8 | 0.95 | 5.2 |
| 9 | 36.8 | 0.7 | 5.4 |
| 10 | 40.9 | 0.5 | 5.6 |

- Dot placement along a row: build the row's closed path, measure its length L with `PathMeasure`, n = max(1, round(L / pitchPx)), actual pitch = L / n, dots at distances `offset + i * actualPitch` for i in 0 until n, where offset = 0 for even k and actualPitch / 2 for odd k (hexagonal packing: each row sits in the gaps of the last). Start every row's path at the same point (top edge, horizontal centre) so the offsets line up.
- Rounded corners: from the window's `WindowInsets.getRoundedCorner(position)` for the four positions (API 31+; minSdk is 33, so no version check). A null corner means radius 0 (square). Use each corner's radius; position the outline from the window's own bounds (the edge window must cover the whole display, including the status bar, navigation bar and cutout areas: `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS` and whatever flags make it full-screen). Recompute on size, rotation or insets change.
- Draw efficiently: compute the dot centres once per size/insets change and cache them as one `FloatArray` per row; draw each row with a single `Canvas.drawPoints` call using a `Paint` with `Paint.Cap.ROUND`, `strokeWidth` = the row's diameter in px times the current pulse scale, antialiasing on. The band is one stroked path. No bitmaps.

## Motion: a pulse once per step
- Every dot shrinks and grows back together (the band does not move): scale 1.0 -> 0.35 -> 1.0 over 700 ms.
- Played once each time a step other than `read_screen` reaches the overlay code (tap, type_text, key, scroll_find, launch_app, wait_until). A step arriving during a pulse restarts it from scale 1.0. No looping, no animation between steps.
- No pulse while paused, and none when Android's Remove animations is on: check `ValueAnimator.areAnimatorsEnabled()` each time a pulse would start; if false, do nothing (dots stay at scale 1.0).
- Cancel any running pulse when the edge is hidden (session end, screenshot) and when it switches to paused; the scale resets to 1.0.

## Unchanged
When the edge shows and hides, that it is hidden for screenshots, that it never takes touches, that it is hidden from the AI's screen reading, the paused/running switch, and everything about the control bar.

## Tests
- The row geometry: a pure function (no Android views) taking width, height, density and the four corner radii in px and returning the rows' points, tested for: square corners (all radii 0) on a 1080x2400 screen at density 2.75; rounded corners of 100px; that row 1's first dot is offset by half its actual pitch from row 0's start; that each row's dot count is round(L / pitch) and at least 1; that a corner radius smaller than the inset gives a square row corner (no negative radius).
- The pulse trigger: a step other than read_screen requests a pulse; read_screen does not; no pulse while paused; no pulse when animators are disabled (make that check injectable).
- Colours: running is `#7C4DFF`, paused `#9E9E9E`.

## Decided at plan review
1. No pulse on task_done (it ends the session).
2. Pulse on every `beginStep` call, whether or not the caption text changes.
3. The edge gets its own colour constants (`#7C4DFF` running, `#9E9E9E` paused); the bar's `Accent` and `PausedGrey` stay exactly as they are.
4. Fully opaque is intended (today's edge is 0.55 alpha).
5. Each row's outline is a `Path.addRoundRect` with a per-corner radii array.
6. Trigger: `ControlBarCoordinator` gains `stepPulses: SharedFlow<Unit>` (`MutableSharedFlow(extraBufferCapacity = 1, onBufferOverflow = DROP_OLDEST)`), emitted in `beginStep` at the point the caption is set, after any pause gate has let the step through, never while paused. No counter in the coordinator's state. The service collects it and calls the edge view's pulse. Coordinator test: `beginStep` emits one pulse; `touchSession` and `taskDone` emit none.
7. The edge is a plain `View` (not Compose): new `ui/components/controlbar/EdgeGlowView.kt`; pure geometry in `services/controlbar/EdgeGeometry.kt`; pulse logic in `services/controlbar/EdgePulse.kt` (restart from 1.0 on a new step, injectable animators-enabled check, cancel and reset). Insets via `setOnApplyWindowInsetsListener` reading `getRoundedCorner`; size via `onSizeChanged`.
8. Interpolator: the platform `android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)` (same curve as FastOutSlowIn); no androidx interpolator import, no new dependency.
9. The `EdgeGlow` composable is removed once nothing uses it; every bar composable stays untouched. `setOverlayHidden` and the switch to paused cancel the pulse.
