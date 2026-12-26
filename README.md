# flusso2 ⚡

> **flusso2** is a fast, local-first, OLED dark **RSS, Podcast, and Reddit** reader built natively for Android using **Kotlin & Jetpack Compose** (with **Media3** and **Android Auto** integration), paired with a live Web Preview companion with 1:1 UI/UX fidelity.

[![Android CI & Build](https://github.com/malamoffo/flusso2/actions/workflows/android-ci.yml/badge.svg)](https://github.com/malamoffo/flusso2/actions)
[![Android Release](https://github.com/malamoffo/flusso2/actions/workflows/release.yml/badge.svg)](https://github.com/malamoffo/flusso2/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-black.svg)](LICENSE)
[![Android Min SDK](https://img.shields.io/badge/Min%20SDK-26%2B-blue.svg)](https://developer.android.com)
[![Target SDK](https://img.shields.io/badge/Target%20SDK-35-blue.svg)](https://developer.android.com)
[![Compile SDK](https://img.shields.io/badge/Compile%20SDK-36-indigo.svg)](https://developer.android.com)

---

## 📸 Screenshots

*Captured directly with Playwright headless Chromium from the live flusso2 Web Companion (mobile viewport `390×844 @2x`).*

| Inbox | Saved | Podcasts |
|:---:|:---:|:---:|
| ![Inbox view](docs/screenshots/inbox.jpg) | ![Saved view](docs/screenshots/saved.jpg) | ![Podcasts view](docs/screenshots/podcasts.jpg) |

| Reddit | Article Reader | Subscriptions |
|:---:|:---:|:---:|
| ![Reddit view](docs/screenshots/reddit.jpg) | ![Article Reader](docs/screenshots/reader.jpg) | ![Subscriptions view](docs/screenshots/settings.jpg) |

---

## ✨ Features

### Core Reading Experience
- 🎨 **Section-Tinted OLED Dark Design**: Deep dark ambient themes tailored to each section (Blue/Indigo for **Inbox**, Amber/Gold for **Saved**, Emerald/Green for **Podcasts**, Purple/Violet for **Reddit**) with frosted glass cards, tight spacing, and scroll-triggered fade transitions.
- 🧭 **Synchronized Floating Navigation & Controls**:
  - Floating rounded bottom navigation bar slides away when scrolling down and returns when scrolling up.
  - Floating action buttons (**Search**, **Refresh**, **Mark All as Read**) slide out in sync with the bottom bar.
  - Restores focus to the exact item when closing an expanded article, podcast episode, or Reddit post.
- ⏱️ **Smart Unread Tracking (RSS Inbox)**:
  - Unread RSS articles become read **immediately** once scrolled completely past the top edge of the screen (only for items previously seen at or below the viewport — newly prepended items on refresh are never falsely marked read).
  - Alternatively, unread RSS articles become read after **3 continuous seconds** completely visible inside the viewport (including when parked at the top of the list or during refresh).
  - The **Mark All as Read** button is always available in RSS Inbox, Podcasts, and Reddit.
- 🔄 **Manual & Startup-Only Refresh**:
  - Feed refreshes run strictly on **app startup** or when triggered manually (pull-to-refresh or Refresh button).
  - Periodic background RSS polling and new-content push notifications have been removed to keep behavior predictable and battery-friendly (media playback notifications and Android Auto remain active).
- 📡 **Universal Feed Engine**: RSS 2.0, Atom 1.0, and RDF parsing with URL auto-discovery, HTTP caching headers (`ETag`, `If-Modified-Since`), and live health indicators.
- 💬 **Reddit Engine**: Integrated Reddit reading with multi-strategy fallback, custom subreddits, `Hot` / `New` sorting, and collapsible nested comment trees.
- 📖 **Distraction-Free Reader Mode**: Clean typography hierarchy, responsive content extraction, reading time estimation, full-screen pinch-to-zoom image viewer, and in-app browser fallback.

### 🎧 Podcasts & Android Auto
- 🎵 **Self-Contained Podcast Module**: Full search across **Apple Podcasts** and **Spreaker**, direct RSS import, show notes, chapter markers, variable playback speed, seek bar, mini-player, and expanded episode cards.
- 🔎 **Automatic RSS → Directory Upgrade on Startup**: Subscriptions added from raw RSS URLs are automatically checked against Apple Podcasts / Spreaker at startup and enriched with official metadata and source tagging.
- 📦 **Persistent Latest-10 Episode Metadata Cache**:
  - Room table `podcast_recent_cache` (Android, schema v6 with non-destructive `MIGRATION_5_6`) and `flusso2_podcast_recent_cache_v1` (Web).
  - Opening a podcast's detail dialog in Subscriptions displays the latest 10 episodes instantly (even offline) and refreshes them silently in the background without ever wiping cached data on error (shows a subtle `RIPROVA` / `Riprova` button).
- 📱 **In-App Episode Details from Subscriptions**: Clicking any episode in a subscribed podcast's **Ultimi 10 episodi** list opens its full expandable card directly inside the **Podcasts** section (including playback, chapters, and favorite toggle) instead of launching an external web page. Non-unread episodes are displayed transiently without polluting the unread queue.
- ⭐ **Consistent Yellow Favorite Accents**: Favorited podcast episodes consistently use the amber/yellow accent across Saved cards, badges, progress bars, and the expanded media controls panel.
- 🚗 **Hardened Android Auto Integration (`Media3` `MediaLibraryService`)**:
  - **Cache-first `Recenti` folder**: Serves the latest 10 published episodes across subscribed shows immediately offline, with non-blocking background refresh when stale (> 5 min).
  - **Protected Pinned Artwork Provider (`PodcastArtworkProvider`)**: Favorites, subscribed shows, and cached latest-10 episode covers live in `filesDir/podcast_artwork_pinned` (immune to OS cache purge and LRU eviction) so covers always render offline on Android Auto. Uses a fixed 32-stripe lock array, atomic temp-file writes, magic-byte MIME detection, single URI decoding, and `OpenableColumns` support.
  - **Voice search & resumption**: Merged DB + cache search (`onSearch` / `onGetSearchResult`), voice query playback (`requestMetadata.searchQuery`), live DB-backed folder counts, `COMPLETION_PERCENTAGE` playback bars, safe `onPlaybackResumption`, and call-interruption auto-resume.

### ⚙️ Settings, Backup & Diagnostics
- **Subscriptions Hub**: Collapsible accordions for **Articles**, **Subreddits**, and **Podcasts**, plus quick-add actions, related podcast discovery, and OPML import/export.
- **Retention & Diagnostics**: Automatic retention pruning (never removes favorites), live GitHub release update checker, raw XML feed viewer, JSON database backup/restore, and in-memory ring-buffer console logs.

---

## 📁 Repository Structure

```
.
├── .github/workflows/           # Android CI, Release signing, CodeQL, cleanup
├── android-native/              # Native Android project (Kotlin + Jetpack Compose + Media3)
│   └── app/src/main/java/com/flusso/app/
│       ├── data/                # Room DB, Entities, DAOs, HTTP client, RSS/Reddit repositories
│       ├── features/podcasts/   # Self-contained Podcast module ([PODCASTS-MODULE] markers)
│       │   ├── data/            # PodcastDatabase (v6), PodcastRepository, Parser, Search, Chapters
│       │   ├── playback/        # PodcastPlaybackService (Android Auto), PodcastArtworkProvider, AudioCache
│       │   └── ui/              # PodcastViewModel, PodcastsSection, EpisodeCard, MiniPlayer, Settings
│       ├── ui/                  # MainShellScreen, FlussoViewModel, Reader screens, Themes
│       ├── util/                # BrowserHelper, ImagePreloader, Logger, FaviconPaletteExtractor
│       └── widget/              # Home-screen latest items widget
├── docs/screenshots/            # Real Playwright screenshots (Inbox, Saved, Podcasts, Reddit, Reader, Settings)
├── src/                         # Live Web Preview Companion (React 19 + Tailwind v4)
│   ├── components/              # Shared RSS, Reddit, Reader & Settings UI
│   ├── features/podcasts/       # Self-contained Web Podcast module (1:1 parity with Android)
│   ├── services/                # RSS & Reddit client engines
│   ├── utils/                   # Backup engine, image preloader, storage hooks
│   ├── App.tsx                  # Master Web companion shell
│   └── types.ts                 # Shared TypeScript models
├── server.ts                    # Express dev/proxy server for local CORS bypass
└── package.json                 # Web preview scripts and dependencies
```

---

## 🧠 Architecture Notes (For Maintainers & AI Agents)

Key invariants are also documented directly in the headers of the core files (`MainShellScreen.kt`, `FlussoViewModel.kt`, `PodcastViewModel.kt`, `PodcastRepository.kt`, `PodcastDatabase.kt`, `PodcastArtworkProvider.kt`, `PodcastPlaybackService.kt`, `PodcastsSettingsSection.kt`, `src/App.tsx`, `usePodcastsFeature.ts`, `podcastEngine.ts`, `PodcastInfoModal.tsx`):

1. **Modular Podcasts**: All host-file hooks into the Podcast feature are wrapped in balanced `[PODCASTS-MODULE:BEGIN]` / `[PODCASTS-MODULE:END]` markers. Keep pairs balanced.
2. **Room Schema Strictness**: Never use destructive fallback in `PodcastDatabase`. Manual `MIGRATION_*` SQL must match Room's generated defaults verbatim (e.g., no `DEFAULT ''` on `description` in `podcast_recent_cache`).
3. **Read/Unread Policy**:
   - **RSS Inbox**: Mark read immediately when exiting the top edge (if in `eligibleForTopPass`) OR after `3000 ms` continuously fully visible on screen. Do not key the Compose `LaunchedEffect` on `isRefreshing`, and do not ignore `scrollTop <= 4` on Web Inbox.
   - **Podcasts**: Opening, scrolling, or playing an episode NEVER marks it as read. Only **Mark All** or **favoriting** changes read status.
4. **Transient `inspectedEpisode`**: Clicking an older/read episode inside a subscribed podcast's latest-10 list surfaces it transiently at the top of `visibleEpisodes` without changing its DB read state or `unreadCount`. Favoriting it persists it as a read favorite (`isFavorite = true, isRead = true`).
5. **Artwork Provider Decoding**: `Uri.getQueryParameter("url")` already decodes once; never call `URLDecoder.decode` a second time.

---

## 🚀 Building & Running

### 📱 Android Native (Kotlin & Jetpack Compose)

1. **Prerequisites**: Android Studio (AGP 9.x compatible), JDK 17+.
2. Open the `android-native/` folder in Android Studio and let Gradle sync.
3. Build from terminal:
   ```bash
   cd android-native
   ./gradlew testDebugUnitTest
   ./gradlew assembleDebug
   ./gradlew assembleRelease
   ```
   Debug APK path: `android-native/app/build/outputs/apk/debug/app-debug.apk`

### 🌐 Web Preview Companion

```bash
npm install
npm run dev
```

Available at `http://localhost:3000`.

---

## 🤖 GitHub Actions CI/CD Workflows

| Workflow | Trigger | Description |
|---|---|---|
| **`android-ci.yml`** | Push / PR to `main`/`master` | Runs `lintDebug`, unit tests, and conditional benchmarks. |
| **`release.yml`** | Tag push (`v*`) or manual | Builds & verifies signed release APK (`flusso2.apk` + `.sha256`). |
| **`cleanup.yml`** | Sunday 00:00 UTC or manual | Cleans up old workflow runs and artifacts. |
| **`codeql.yml`** | Saturday 22:26 UTC or manual | Static CodeQL security analysis (Kotlin, JS/TS, Actions). |

Release signing requires `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` (defaults to `flusso2`), and `KEY_PASSWORD` in repository secrets (see [`android-native/VERSIONING.md`](android-native/VERSIONING.md)).

---

## 📄 License

This project is licensed under the [MIT License](LICENSE).
