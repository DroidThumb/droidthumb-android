# A12c: the control capsule

Roadmap A12 (hq `product/roadmap.md`, decision 17 Dec "controls default to a small capsule like media playback"); target design on the overlay design canvas, "capsule" boards. Replaces the always-open control bar with a small black capsule in the status bar strip that opens into a panel when tapped. The behaviour behind the buttons does not change: Pause gates future steps, Stop ends the session, Done shows the summary with "Back to <app>".

## Collapsed: the capsule (default while a session is Running or Paused)
- A black (`#000000`) pill, 30dp high, corner radius 15dp, 12dp horizontal padding. One row, left to right: the status slot (9dp wide), a 14dp gap, the camera gap, a 14dp gap, the DroidThumb mark (`@drawable/ic_notification`, drawn 16dp wide x 15dp high, white).
- Status slot: Running = a 9dp violet `#7C4DFF` dot. Paused = two grey `#9E9E9E` bars, each 3dp x 10dp with 1dp corner radius, 2dp apart, centred in the slot. No animation.
- Camera gap width = max(12dp, the top cutout's bounding rect width); with no top cutout, 12dp.
- Position: the window's `DisplayCutout` (from the window insets) is checked for a bounding rect on the top edge. With one, the capsule is placed so the camera gap's horizontal centre is the cutout rect's horizontal centre, and the capsule's vertical centre is the cutout rect's vertical centre. Without one (no cutout, or landscape with the cutout on a side), the capsule is centred horizontally, its vertical centre at the middle of the status bar (`WindowInsets.Type.statusBars()` top inset / 2), and never less than 5dp from the top. Either way clamp it 4dp inside the left and right screen edges. Recompute on rotation and insets change.
- The whole capsule is one touch target (its window takes touches, as the bar does today); content description "DroidThumb controls", role button. Tapping it opens the panel.

## Open: the panel
- Opens on a capsule tap. Placed at top 5dp, 10dp from the left and right screen edges, at most 420dp wide (centred when the screen is wider). Black `#000000`, corner radius 28dp, 14dp padding, a column with 12dp gaps, shadow (elevation 8dp).
- Row 1: status slot as above, a 10dp gap, the title (white, 14sp, semi-bold): "Driving" when Running, "Paused" when Paused; then the mark at the end (16dp x 15dp, white). Tapping this row closes the panel.
- Row 2: the current caption (today's caption text), `#D7D7DA`, 15sp, one line, ellipsised at the end.
- Row 3: two buttons with 8dp between, each taking half the width, 64dp high, corner radius 16dp, background `#1F1F24`, a white 22dp icon above a white 12sp label: Pause / Resume (pause bars icon "Pause" while Running; play triangle icon "Resume" while Paused), and Stop (square icon, "Stop"). They call exactly what today's Pause/Resume and Stop buttons call. No Record button (it saves flows, which come after alpha).
- Closes back to the capsule 4 seconds after it opened, or 4 seconds after the last button press (a press restarts the timer). Stop ends the session, so the panel becomes Done (below).

## Done
- When the session ends (`task_done`, Stop, or 3 minutes idle), the panel opens by itself showing today's Done content (the "Done" title in today's green `#9BE39B`, the summary, and "Back to <app>"), styled as the panel above. Today's Done behaviour is unchanged: tap to dismiss, gone by itself after 5 seconds, "Back to <app>" returns to the app that was in front when the session started.

## Unchanged
When the controls appear and go (first step to session end), the bar setting that switches them off, Pause, Stop, captions, Done, "Back to <app>", hiding for screenshots, hiding from the AI's screen reading, keep-awake (A10), and the edge (A12a).

## A11 (taps under the controls)
`droidthumb_bar:` in `read_screen` reports the controls window's current bounds (capsule or panel). The existing hide-for-tap logic stays and applies to whichever is showing.

## Window
`TYPE_ACCESSIBILITY_OVERLAY`, `WRAP_CONTENT`, gravity top-left with the computed x and y, `FLAG_NOT_FOCUSABLE`, `FLAG_LAYOUT_IN_SCREEN`, `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS` (so it can sit in the status bar strip around the camera). Switching between capsule and panel updates the same window (`updateViewLayout`), not a second window.

## Tests
- Capsule position, as a pure function (no views): a top cutout rect at x 500-540 px, y 20-60 px on a 1080 px wide screen at density 2.75 puts the camera gap's centre at x 520 and the capsule's vertical centre at y 40; a 60 px wide cutout widens the camera gap to 60 px; no cutout centres it horizontally with its vertical centre at half the status bar inset; a cutout at x 0-40 clamps the capsule 4dp inside the left edge.
- The panel state: opens on tap, closes after 4 s, a button press restarts the 4 s, Stop leads to Done, the session ending while collapsed opens Done.
- Status slot: Running shows the dot, Paused the bars.
- `droidthumb_bar:` bounds follow the capsule and the panel.

## Decided at plan review
1. Only Row 1 (the title row) closes the panel.
2. The panel's icons are today's Material Pause, PlayArrow and Stop, tinted white.
3. Window width is an explicit px value, never WRAP_CONTENT (round-2 touch dead-zone fix): capsule width = 12 + 9 + 14 + camera gap + 14 + 16 + 12 dp; panel width = screen width minus 20dp, at most 420dp; height WRAP_CONTENT. `CapsuleGeometry` returns x, y and width for both forms; `updateViewLayout` on a form or insets change.
4. Collapsed/open is presentation state in the service, not in `ControlBarState`. A new session starts collapsed. Ended forces the panel open; its 5 s auto-dismiss and tap-to-dismiss are unchanged; the 4 s timer does not run while Ended. A Running/Paused change while open keeps the panel open without restarting the timer.
5. The status slot is a pure function of the state (Running: dot, Paused: bars), unit-tested.
6. The panel sits 5dp from the top of the screen, over the status bar strip.
