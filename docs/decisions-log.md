# Decisions log

## Separate Google Web clients per build type (D2) — 17 Dec 2026

"DroidThumb Dev" (debug) talks to staging (staging.droidthumb.com) and "DroidThumb" (release)
talks to production (mcp.droidthumb.com); each server has its own Google Web OAuth client.
The debug build now uses staging's Web client and the release build uses production's.
Why: the server checks a minted Google id_token's `aud` claim against its own
`GOOGLE_CLIENT_ID`, so a debug build signing in against production (or the reverse) would fail
server-side verification — and production now runs accounts. Overrides:
`-PGOOGLE_SERVER_CLIENT_ID_DEBUG` and `-PGOOGLE_SERVER_CLIENT_ID_RELEASE`. The Android OAuth
clients themselves are unchanged.
