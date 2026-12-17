# ZenX Launcher

An original, gaming-focused Android home app (`id.zenx.launcher`) with a dark
interface and red accent aesthetic inspired by the look of performance phones —
built from scratch, using no proprietary assets.

This directory is a **self-contained Gradle project** nested inside the
ZenX-Launcher repository (which also contains the Lawnchair 16 fork used as a
long-term technical foundation — that build is untouched by this module).

## Features

- **Home workspace** — paged, draggable app grid (3–6 columns, 3–7 rows),
  long-press item menus, dock with drag & drop between dock/grid/drawer.
- **Folders** — drop an app onto another to create a folder (app-on-folder
  adds, folder-on-app absorbs); tap to open, rename, add/remove apps,
  delete; contents persist across restarts.
- **App drawer** — slide-up panel with live search, web-independent, fast.
- **Gaming dashboard** — custom-drawn widget: glowing dynamic clock (12/24 h),
  live battery / CPU / memory / storage bars (CPU via /proc/stat where the
  OS allows it), CPU cores, uptime and a quick-launch row (manually picked
  apps or auto-detected games). Refreshes are change-driven, not busy-loops.
  Removable/movable like any home item.
- **Adaptive accent (optional)** — extracts a color from the current
  wallpaper and retunes it for readable contrast on the dark theme; falls
  back to ZenX Red.
- **Icon packs** — ADW/Nova-style packs (`org.adw.launcher.THEMES` +
  `appfilter.xml`), parsed off the main thread.
- **Widgets** — hosts third-party app widgets with the standard system bind
  flow.
- **Settings** — accent colors, adaptive-accent toggle, grid size, labels,
  dashboard, clock format, icon pack picker, wallpaper, default-home
  helper, layout reset.
- Dark theme, transparent system bars, smooth snap/fling paging, lean memory
  footprint (zero third-party dependencies — Android SDK + Kotlin only).

## Requirements

- Android 8.0+ (`minSdk 26`); built and tested against Android 13/14
  (`compileSdk`/`targetSdk` 34).
- JDK 17, Android Gradle Plugin 8.5.2, Gradle 8.9 (wrapper included).

## Build

```bash
cd zenx-launcher
./gradlew assembleDebug
# → app/build/outputs/apk/debug/app-debug.apk
```

CI: `.github/workflows/zenx-build.yml` builds and uploads a debug APK on
every push touching `zenx-launcher/**` (Artifacts → `ZenX-Launcher-debug-apk`).

## Install & activate

1. Install the APK.
2. Long-press the home screen → **Set as default home**, or Android Settings →
   Apps → Default apps → Home app → **ZenX Launcher**.

## Architecture

```
app/src/main/java/id/zenx/launcher/
├── ZenXApp.kt              # process singletons
├── model/                  # AppEntry, HomeItem, HomeLayoutIO (JSON persistence)
├── prefs/ZenXPrefs.kt      # settings + layout storage
├── repo/AppRepository.kt   # app list, package events, launching
├── icons/                  # IconCache, IconPackManager (appfilter.xml)
├── util/                   # Ui helpers + WallpaperTinter (accent extraction)
└── ui/
    ├── MainActivity.kt     # home: orchestration, folders, menus, widgets, drops
    ├── WorkspaceView.kt    # paged workspace (fling + snap), DropRegion
    ├── HomeCellLayout.kt   # cell grid math + drag highlight
    ├── DockView.kt         # dock row, DropRegion
    ├── DragController.kt   # long-press drag ghost + drop routing
    ├── DashboardView.kt    # custom-drawn gaming dashboard
    ├── DrawerPanel.kt      # slide-up drawer + search adapter
    ├── FolderIconView.kt   # folder tile with 2x2 preview
    ├── PageIndicatorView.kt
    ├── AppIconView.kt
    └── SettingsActivity.kt
```

## License & attribution

- ZenX Launcher code in this directory: original work, **Apache License 2.0**
  (see the repository `LICENSE.txt`).
- The surrounding repository contains **Lawnchair** and **Launcher3 (AOSP)**
  code, both Apache-2.0 — all attribution notices are preserved upstream.
- ZenX Launcher is **not affiliated with REDMAGIC or Nubia**; no REDMAGIC
  assets, trademarks or proprietary artwork are used. The launcher icon and
  all visuals here are original vector artwork created for ZenX.
