# ⚡ Swift Torrent

![Platform](https://img.shields.io/badge/Platform-Android%208.0--16-3DDC84?style=flat-square&logo=android&logoColor=white)
![Language](https://img.shields.io/badge/Language-Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![UI](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)
![Engine](https://img.shields.io/badge/Engine-libtorrent4j%202.0-00C896?style=flat-square)
![Version](https://img.shields.io/badge/Version-v1.4.0%20(v12)-blue?style=flat-square)

An ad-free, high-speed, pure P2P BitTorrent client for Android built with **Kotlin**, **Jetpack Compose**, and the native C++ **libtorrent** (`libtorrent4j`) engine. Designed for maximum download throughput, rock-solid background stability, large-file handling (25 GB+), and zero background leaks.

---

## ✨ Key Features

### 🚀 High-Speed P2P Engine
- **Native C++ Core:** Powered by `libtorrent4j` (libtorrent 2.0) supporting **Magnet links** and `.torrent` files.
- **Turbo Speed Mode:** Tuned for 5G, 4G+, Wi-Fi, and VPN networks with full TCP + uTP, DHT, LSD, UPnP/NAT-PMP, and protocol encryption.
- **Large File Stability:** Optimized asynchronous disk I/O (`aio_threads = 4`) for Android FUSE storage to handle massive 25 GB+ files smoothly.
- **Auto-Updating Tracker Pool:** Automatically fetches and injects active public trackers alongside custom tracker support.

### 🛡️ Reliability & Persistent State
- **Instant Resume & Atomic Checkpoints:** Periodically saves `.torrent` metadata and `.resume` piece bitfields atomically every 15 seconds so downloads survive restarts without losing progress.
- **Smart Error-Resume Recovery:** Tapping Resume on an errored torrent automatically clears errors and rechecks existing pieces (`clear_error` + `force_recheck`) to continue seamlessly.
- **Auto-Resume on Network Switch:** Detects offline states, displays *Waiting for network*, and automatically reopens sockets and re-announces when connectivity or VPN routes change.
- **Zero Background Leak:** Keeps downloading at full speed when minimized or screen-locked, and performs a clean engine + notification + process shutdown when swiped away from Recents.

### 🎨 Clean Interface & Controls
- **Modern Dark UI:** Material 3 Jetpack Compose interface with search, filter chips (*All*, *Downloading*, *Completed*, *Paused*), and a clean startup loading indicator.
- **Detailed Torrent Inspector:** Live piece availability map, real-time speed history graph, connected peers, active trackers, and per-file progress.
- **Direct Public Downloads:** Saves directly to `/Download/SwiftTorrent` and triggers Android `MediaScanner` automatically upon completion.
- **Chrome-Style Notifications:** Grouped live progress notifications with pause/resume controls and one-time completion alerts.
- **Smart Battery & Seeding Policies:** Auto-stop seeding at 100%, ratio limits, mobile-data seeding block, and automatic pause at 15% battery.
- **Built-in Debug & Crash Logger:** In-app copyable runtime logs with Android 11+ `ApplicationExitInfo` tracking for native crashes and ANRs.

---

## 🛠️ Tech Stack

| Component | Technology |
| :--- | :--- |
| **Language** | Kotlin (JVM 17) |
| **UI Framework** | Jetpack Compose + Material 3 |
| **Torrent Engine** | `org.libtorrent4j:libtorrent4j:2.1.0-31` (ARM64, ARM, x86_64, x86) |
| **Async & State** | Kotlin Coroutines, `StateFlow`, `SharedFlow` |
| **Preferences** | AndroidX DataStore Preferences |
| **Build System** | Gradle 8.9 (Kotlin DSL) + GitHub Actions CI |
| **Compatibility** | `minSdk 26` (Android 8.0) • `compileSdk 35` • Tested on Android 16 (API 36) |

---

## 📂 Project Structure

```text
Zero-App/
├── .github/workflows/
│   └── android-build.yml        # Automated GitHub Actions APK build workflow
├── app/
│   ├── build.gradle.kts         # App dependencies & libtorrent4j native bindings
│   └── src/main/
│       ├── AndroidManifest.xml  # Magnet/.torrent intent filters & foreground service
│       └── java/com/swifttorrent/app/
│           ├── MainActivity.kt              # Navigation, permissions & intent handling
│           ├── SwiftTorrentApp.kt           # Application & CrashLogger bootstrap
│           ├── data/                        # Models & DataStore settings repository
│           ├── engine/                      # TorrentEngineManager, StorageHelper, CrashLogger, TrackerUpdater
│           ├── service/                     # TorrentForegroundService & notification receivers
│           └── ui/                          # Dashboard, Detail, Trackers, Settings screens & Theme
├── gradle/wrapper/
├── build.gradle.kts
├── gradle.properties
└── settings.gradle.kts
```

---

## 🔐 Permissions Used

| Permission | Purpose |
| :--- | :--- |
| **Internet & Network State** | P2P torrent transfers, DHT, tracker announcements, and auto-resume on network changes |
| **Notifications (Android 13+)** | Live foreground download progress bar and one-time completion alerts |
| **All Files Access (Android 11+)** | Direct native C++ saving to `/Download/SwiftTorrent` so files stay intact across updates |
| **Ignore Battery Optimizations** | Prevents Android OEMs from throttling or killing active downloads when the screen locks |
| **Foreground Service & Wake Lock** | Keeps active transfers stable while the app is minimized |

*All permissions can be toggled anytime from **Settings → App Settings & Permissions**.*

---

## 🏗️ Building from Source

### Option 1: GitHub Actions (Automated APK)
1. Push or fork this repository.
2. Open the **Actions** tab on GitHub.
3. Select **Build Swift Torrent APK** and click **Run workflow**.
4. Download the generated APK from the **Artifacts** section once the build finishes.

### Option 2: Android Studio / CLI
```bash
git clone [https://github.com/](https://github.com/)<your-username>/Zero-App.git
cd Zero-App
./gradlew assembleDebug
```
The output APK will be located at:
```text
app/build/outputs/apk/debug/app-debug.apk
```

---

## 🙏 Acknowledgments
- [libtorrent](https://github.com/arvidn/libtorrent) — High-performance C++ BitTorrent implementation
- [libtorrent4j](https://github.com/aldenml/libtorrent4j) — Java/Android SWIG bindings for libtorrent

---

## ⚠️ Disclaimer
Swift Torrent is an open-source P2P BitTorrent client intended for downloading legal, open-source, and authorized content. Users are solely responsible for ensuring they comply with applicable copyright laws in their jurisdiction.
