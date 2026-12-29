# Swift Torrent (v12 — Clean Startup Loading Bar, One-Time Completion Alerts & Error-Resume)

Ad-free, high-speed P2P BitTorrent client for Android 8.0–16 (Kotlin + Jetpack Compose + native `libtorrent4j`).

## What's Fixed in v12
- **Simple Startup Loading Bar (Zero Empty-Screen Flash):** Shows a clean minimal loading bar (`Loading torrents...`) while restoring saved downloads on app launch, then immediately displays all torrent cards once ready.
- **One-Time Completion Toast & Notification:** Persists `notifiedCompleted` state in `registry.json` so completed downloads notify only once when finished — never repeating the toast or "Download complete" notification on future launches.
- **Smart Error-Resume Recovery:** Tapping Resume on a red Error torrent automatically executes `clear_error()` + `force_recheck()` so existing downloaded pieces are verified and resumed cleanly.
- **Large File (27GB+) FUSE Stability:** Tuned `aio_threads = 4` in Turbo mode to prevent Android FUSE disk I/O stalls on massive files while maintaining top speed.
