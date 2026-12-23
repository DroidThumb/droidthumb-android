# Alpha launch: website copy and release pipeline (D3, D7, D8, alpha label)

Launch is a public alpha on Wed 23 Dec 2026 (DroidThumb/hq `decisions.md`, 18 Dec). Two
milestones, one commit each, branch `hermes/alpha-launch` in both repos.

## W — droidthumb-web (all pages)

W1. Alpha banner, every page that has it. Replace
`<p class="preview-banner">Early preview: it works, but expect rough edges.</p>`
with
`<p class="preview-banner">Public alpha: it works, but expect rough edges. <a href="/install.html#problems">Report a problem</a></p>`
Don't add the banner to a page that doesn't already have it.

W2. Footer, every page. In the footer nav, insert
` <a href="/install.html#problems">Report a problem</a>` directly after the
`<a href="/terms.html">Terms</a>` link. Everything else in the footer stays.

W3. `index.html` hero badge: the text `Early preview · Android` becomes `Alpha · Android`
(keep the dot span before it).

W4. `index.html`, "Open source" feature (the `<div>` with the code icon): keep the `<svg>`;
the `<h3>` becomes `<h3>Open source, coming soon</h3>` and the `<p>` becomes
`<p>We’re preparing an open-source edition of DroidThumb that you can run on your own server.</p>`
(the "Source code" link inside that card goes; the footer's "Source code" link stays).

W5. `index.html`, "Do it once, replay it" feature: keep the `<svg>`; the `<h3>` becomes
`<h3>Coming soon: flows and more phones</h3>` and the `<p>` becomes
`<p>Save a task as a flow and replay it without an AI, use several phones together, and call other AIs inside a flow.</p>`

W6. `install.html`, download (D3). The download button's `href` becomes
`https://github.com/DroidThumb/droidthumb-android/releases/latest/download/droidthumb.apk`
(button text unchanged). Replace `<p class="placeholder">[D3] Version number and file size</p>`
with
`<p class="small">Version 0.1.0 (alpha). Older versions and release notes are on <a href="https://github.com/DroidThumb/droidthumb-android/releases">GitHub</a>.</p>`
If `scripts/check.mjs` or its tests hold an expected placeholder count for install.html, lower
it by one for this placeholder only.

W7. `install.html`, setup steps (D7). In step 1 ("Install it."), append after its last
sentence, inside the same `<li>`:
` If Google Play Protect offers to scan the app, either choice is fine.`
After step 5's `<li>` (id `account`), add a sixth step:
`<li><strong>Keep it on.</strong> While your AI works, a small bar at the top of the screen shows what it’s doing. Tap it to pause or stop.</li>`

W8. `install.html`, new section (D7 + D8). Directly after the "Why these permissions?" list
(the `<ul>` after `<h2 id="permissions">`), before `</main>`, add exactly:

```html
  <h2 id="problems">If something isn’t working</h2>
  <ul>
    <li><strong>An app won’t open while DroidThumb is on.</strong> Some banking and phone-network apps refuse to run while any accessibility service is switched on. Pause DroidThumb’s permission from its Home screen while you use them, then switch it back on.</li>
    <li><strong>Your AI says the phone is locked.</strong> Unlock it. DroidThumb can never unlock your phone for your AI.</li>
    <li><strong>Accessibility keeps switching off.</strong> Some phones turn it off to save battery. Allow background use (step 4) and switch accessibility back on.</li>
  </ul>
  <h3>Report a problem</h3>
  <p>DroidThumb is in public alpha, so things will go wrong. Tell us: email <a href="mailto:danielray97.harris@gmail.com">danielray97.harris@gmail.com</a> or <a href="https://github.com/DroidThumb/droidthumb-android/issues/new">open an issue on GitHub</a>. Include your phone model, its Android version and what you asked your AI to do. Please don’t send screenshots showing personal information.</p>
```

W9. `docs/decisions-log.md`: add an entry "19 Dec 2026 — Alpha launch copy: 'alpha' label
and a Report a problem link on every page; open-source edition, flows and multiple phones shown
as coming soon; install page downloads the newest published release's `droidthumb.apk`
directly; written setup and problem reporting on install.html (DroidThumb/hq decisions.md,
18 Dec)."

Done when: `npm test` passes with no fewer passing tests than the baseline, and
`git diff --stat` lists only the HTML pages, `docs/decisions-log.md`,
`docs/plans/06_alpha_launch.md`, and `scripts/check.mjs` / `scripts/check.test.mjs` only if W6
needed it.

## A — droidthumb-android (`.github/workflows/release.yml` only; approved by Daniel 19 Dec)

Pushing a `v*` tag already builds a signed draft release (`release.yml`). Change it so the
release carries exactly one asset, the signed release APK under the fixed name
`droidthumb.apk` (so the website can link `releases/latest/download/droidthumb.apk`), and so an
unsigned or wrongly signed APK can never be published.

A1. Replace steps 7 and 8 (from the line `# ── 7. Build APKs` up to, not including, the line
`# ── 9. Create draft release`) with exactly:

```yaml
      # ── 7. Build the release APK with the version name from the tag (versionCode derived by Gradle from git) ──
      - name: Build release APK
        env:
          VERSION_NAME: ${{ steps.parse-tag.outputs.version }}
        run: ./gradlew assembleRelease -PVERSION_NAME="$VERSION_NAME"

      # ── 8. Check the APK is signed with the DroidThumb release key, then give it its fixed name ──
      #      The website links releases/latest/download/droidthumb.apk, so the name never changes.
      - name: Verify signature and name the APK
        env:
          EXPECTED_SHA1: E5599C90870247DFF23A849486D3276FA06D2DC4
        run: |
          apk="app/build/outputs/apk/release/app-release.apk"
          if [ ! -f "$apk" ]; then
            echo "::error::Signed release APK not found at $apk; an unsigned build is never published"
            exit 1
          fi
          apksigner="$(ls -1 "$ANDROID_HOME"/build-tools/*/apksigner | sort -V | tail -n 1)"
          actual="$("$apksigner" verify --print-certs "$apk" | sed -n 's/^Signer #1 certificate SHA-1 digest: //p' | tr 'a-f' 'A-F')"
          if [ "$actual" != "$EXPECTED_SHA1" ]; then
            echo "::error::Release APK signer SHA-1 is '$actual', expected '$EXPECTED_SHA1'"
            exit 1
          fi
          mkdir -p release-assets
          cp "$apk" release-assets/droidthumb.apk
          {
            echo "### Release asset"
            echo ""
            echo '```'
            ls -lh release-assets/
            echo '```'
            echo "Signer SHA-1: $actual"
          } >> "$GITHUB_STEP_SUMMARY"
```

Step 9 is unchanged (it uploads `release-assets/*.apk`, now only `droidthumb.apk`). Nothing
else in the file changes.

A2. `docs/decisions-log.md`: add an entry "19 Dec 2026 — Releases carry one asset,
`droidthumb.apk`, signed with the release key (signer SHA-1 checked in `release.yml`); no debug
APK on tagged releases, since it points at staging. v0.1.0 is the first DroidThumb release
(DroidThumb/hq roadmap D3)."

Done when: `git diff --stat` lists only `.github/workflows/release.yml`,
`docs/decisions-log.md` and `docs/plans/d3-release-v0.1.0.md`; if `python3 -c "import yaml"`
works, `release.yml` parses with `yaml.safe_load` (say whether you could check it). No Gradle
run is needed.
