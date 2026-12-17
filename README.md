# flusso2 ⚡

> **flusso2** is a fast, local-first, OLED Pure Black RSS and Reddit reader built natively for Android using **Kotlin & Jetpack Compose**, retaining 1:1 UI/UX fidelity with the original Flusso experience.

[![Android CI & Build](https://github.com/malamoffo/flusso2/actions/workflows/android-ci.yml/badge.svg)](https://github.com/malamoffo/flusso2/actions)
[![Android Release](https://github.com/malamoffo/flusso2/actions/workflows/release.yml/badge.svg)](https://github.com/malamoffo/flusso2/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-black.svg)](LICENSE)
[![Android Min SDK](https://img.shields.io/badge/Min%20SDK-26%2B-blue.svg)](https://developer.android.com)
[![Target SDK](https://img.shields.io/badge/Target%20SDK-35-blue.svg)](https://developer.android.com)

---

## ✨ Features

- 🖤 **OLED Pure Black Design**: True `#000000` dark theme with tinted ambient section glows, floating rounded bottom navigation bar with hide-on-scroll behavior, smooth bottom sheet navigation, and edge-to-edge layout.
- 📡 **Universal Feed Engine**: Robust RSS 2.0, Atom 1.0, and RDF parsing with URL auto-discovery, HTTP caching headers (ETag, If-Modified-Since), and live feed health indicators (Green / Yellow / Red).
- 💬 **Reddit Engine**: Integrated Reddit reading with multi-strategy fallback (Reddit JSON API, RSS feeds, and Arctic Shift fallback), custom subreddits, Hot / New sort modes, and collapsible nested comment trees.
- 📖 **Distraction-Free Reader Mode**: Clean typography hierarchy, responsive content extraction, reading time estimation, full-screen pinch-to-zoom image viewer, and Chrome Custom Tabs fallback.
- ⚙️ **Focused Settings & Diagnostics**:
  - Configurable background sync interval (`Manuale` or 1h / 2h / 4h / 12h / 24h via WorkManager).
  - Automatic 3-day retention pruning (never removes favorited articles).
  - Live release update checker and raw XML feed viewer with search and copy.
- 💾 **OPML & JSON Backup**:
  - Full OPML import and export (`outline[xmlUrl]`).
  - Complete JSON database backup & restore across feeds, articles, subreddits, and preferences.
- 🛠️ **Diagnostics & Logs**: In-memory ring-buffer console log modal with level filtering (`LOG`, `INFO`, `WARN`, `ERROR`), real-time search, and one-tap copy/export.
- 🔄 **WorkManager Background Sync**: Periodic battery-friendly background refresh, automatic retention pruning, and native notification alerts.

---

## 📁 Repository Structure

```
.
├── .github/
│   └── workflows/
│       ├── android-ci.yml       # Runs Android Lint, functional unit tests & performance benchmarks
│       ├── release.yml          # Builds signed release APK & publishes GitHub Releases on tags
│       ├── codeql.yml           # Scheduled & manual CodeQL security analysis
│       └── cleanup.yml          # Automated cleanup of old workflow runs and artifacts
├── android-native/              # Complete Android Studio project (Kotlin + Compose)
│   ├── app/
│   │   ├── src/main/java/com/flusso/app/
│   │   │   ├── data/            # Room Database, DAOs, Entities, Models, Repositories
│   │   │   ├── ui/              # Jetpack Compose UI, Themes, Components, Screens, ViewModel
│   │   │   ├── util/            # HtmlParser, NetworkClient, Logger, BrowserHelper
│   │   │   └── worker/          # WorkManager background sync workers & schedulers
│   │   ├── build.gradle.kts     # App-level dependencies & build configuration
│   │   └── proguard-rules.pro   # Optimized release rules for Room, OkHttp, Coil & WorkManager
│   ├── gradle/
│   │   ├── libs.versions.toml   # Central Gradle version catalog
│   │   └── wrapper/             # Gradle wrapper configuration (Gradle 8.14.9)
│   ├── build.gradle.kts         # Root project build configuration
│   ├── settings.gradle.kts      # Project name & module settings
│   ├── gradlew                  # Linux / macOS wrapper script
│   └── gradlew.bat              # Windows wrapper script
├── src/                         # Live Web Studio Interactive Companion
│   ├── components/              # React/Tailwind UI matching native Compose screens
│   ├── utils/                   # Feed parser, Reddit engine, Backup engine, Logger
│   ├── App.tsx                  # Master web preview application
│   └── types.ts                 # Shared data models & TypeScript definitions
├── server.ts                    # Node/Express proxy server for local preview & CORS bypass
└── package.json                 # Web preview scripts and dependencies
```

---

## 🚀 Building & Running

### 📱 Android Native (Kotlin & Jetpack Compose)

1. **Prerequisites**: Android Studio Ladybug (2024.2+) or newer, JDK 17+.
2. **Open the Project**:
   - Open Android Studio.
   - Choose **Open an Existing Project** and select the `android-native/` folder.
   - Let Gradle sync dependencies automatically.
3. **Run from Terminal**:
   ```bash
   cd android-native
   # Run unit tests
   ./gradlew testDebugUnitTest
   
   # Build debug APK
   ./gradlew assembleDebug
   
   # Build production release APK
   ./gradlew assembleRelease
   ```
   The compiled APK will be located at:
   `android-native/app/build/outputs/apk/debug/app-debug.apk`

---

### 🌐 Web Preview Companion

To test the live interactive preview in the AI Studio environment or local browser:

```bash
# Install dependencies
npm install

# Start development preview
npm run dev
```

The preview will be available at `http://localhost:3000`.

---

## 🤖 GitHub Actions CI/CD Workflows

The repository comes pre-configured with automated GitHub workflows:

| Workflow | Trigger | Description |
|---|---|---|
| **`android-ci.yml`** | Push / PR to `main`/`master` | Runs `lintDebug`, functional unit tests, and conditional performance benchmarks. |
| **`release.yml`** | Tag push (`v*`) or manual trigger | Syncs `versionName`, builds and verifies the signed release APK, and publishes `flusso2.apk` + `flusso2.apk.sha256` to GitHub Releases. |
| **`cleanup.yml`** | Sunday 00:00 UTC or manual | Automated cleanup of old workflow runs and build artifacts. |
| **`codeql.yml`** | Saturday 22:26 UTC or manual | Static CodeQL security analysis (Kotlin, JavaScript/TypeScript, GitHub Actions). |

### Setting up Release Signing & Versioning (Required for Releases)

In your GitHub repository settings under **Settings > Secrets and variables > Actions**, configure:
- `KEYSTORE_BASE64`: Base64-encoded Android release keystore.
- `KEYSTORE_PASSWORD`: Keystore password.
- `KEY_ALIAS`: Key alias name (defaults to `flusso2` if omitted).
- `KEY_PASSWORD`: Key password (defaults to `KEYSTORE_PASSWORD` if omitted).

Release builds (`assembleRelease` / `bundleRelease`) fail immediately if signing credentials are missing, while debug builds and local unit tests work without secrets. Each release verifies signing certificate integrity and publishes `flusso2.apk.sha256` alongside `flusso2.apk` (see [`android-native/VERSIONING.md`](android-native/VERSIONING.md)).

---

## 📄 License

This project is licensed under the [MIT License](LICENSE).
