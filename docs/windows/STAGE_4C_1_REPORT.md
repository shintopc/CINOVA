# CINOVA Windows — Stage 4C.1 Report: Embedded libmpv Native Player Proof of Concept

**Branch:** `feature/windows-desktop`  
**Platform:** Windows 11 x64 (`JDK 21`, Compose Multiplatform Desktop `1.13.0`)  
**Status:** Verified with live embedded video rendering

---

## 1. Native Library Selected & Version

- **Distribution:** `shinchiro/mpv-winbuild-cmake` release `20261210` (`mpv-dev-x86_64-20261210-git-afd386480c.7z`)
- **Binary:** `libmpv-2.dll` (`123,267,584` bytes, x86_64)
- **SHA-256 (verified):** `9f7cb0c52e4e1297aa5ab2e33fe59273b81646a8d93b9361042d8d4c875d3af5`
- **Packaging Characteristics:** Self-contained Windows x64 shared library with FFmpeg, `libass`, `dav1d`, D3D11/Vulkan, and WASAPI dependencies statically linked inside `libmpv-2.dll` (no external runtime DLL dependencies required).

---

## 2. JNA Version

- **Version:** `5.19.1` (`net.java.dev.jna:jna` and `net.java.dev.jna:jna-platform` in `gradle/libs.versions.toml`, applied to `:desktopApp` only).

---

## 3. DLL Discovery & Loading Strategy

- `MpvConfiguration.libraryPath` checks `-Dmpv.library.path` and `MPV_LIBRARY_PATH` environment variable, falling back to `Native.load("mpv", ...)` on `java.library.path`/`PATH`.
- For the PoC, `libmpv-2.dll` was installed locally to `%LOCALAPPDATA%\CINOVA\native\win-x64\libmpv-2.dll` (not committed/bundled in Git).
- `MpvEmbeddedPlayer` validates the DLL file path before loading, updates `jna.library.path` and Windows `PATH` (`NativeLibraryPath.ensureWindowsPath`) for transitive DLL resolution, and surfaces clear `PlaybackError` / `PlaybackState.ERROR` diagnostics when missing or uninitialized.

---

## 4. Native HWND Embedding Approach

- `MpvPlayerSurface` hosts a heavyweight `java.awt.Canvas` (with `Color.BLACK` background) inside Compose Desktop's `SwingPanel`.
- `WindowsHwndExtractor.hwndOf(canvas)` prefers JNA's JAWT-backed `Native.getComponentID(component)` (requiring no `--add-opens`) and falls back to `Component.peer.getHWnd()` reflection when needed (`--add-opens` configured on `runPlayerTest` and `compose.desktop.application`).
- `MpvEmbeddedPlayer` passes `wid=<hwnd>` to `mpv_set_option_string` before `mpv_initialize`, serializes all `libmpv` calls under `lock`, and polls `mpv_wait_event(context, 0.1)` on `Dispatchers.IO`.
- `DesktopPlayerPane` uses a single `Layout` composable (replacing a `Column`/`Row` branch) so `SwingPanel` never tears down its `Canvas` / Windows HWND when resizing across the `950.dp` compact/wide breakpoint.

---

## 5. Actual Video Rendering Evidence

- Launched `:desktopApp:runPlayerTest` with `libmpv-2.dll` and a 30s `sample_long.mp4` (`testsrc2` 1280x720 H.264 + AAC).
- **Window/HWND inspection:** `EnumChildWindows` on `"CINOVA Native Player Test"` (`HWND 0x805ac` / `525772`) confirmed `class=mpv` (`hwnd=0x205dc`) was hosted as a child HWND inside `class=SunAwtCanvas` (`hwnd=0x405fa`), with **0** external `mpv` top-level windows.
- **Native mpv logs:** `VO: [gpu] 1280x720 d3d11[nv12]`, `vd: Using hardware decoding (d3d11va)`, `AO: [wasapi] 48000Hz mono 1ch float`.
- **Visual verification:** Captured window screenshots at `800x600` and `1220x840` showing SMPTE color bars, moving timecode (`00:00:16.567`), `Playing` state, and `Decoder: d3d11va` inside the CINOVA window.

---

## 6. Window Resize & Lifecycle Results

- **Initial Resize Defect Found & Fixed:** Resizing from `800x600` (`compact`) to `1220x840` (`!compact`) originally caused `SwingPanel` to detach/recreate `Canvas`, triggering `mpv event id=1 name=shutdown`. Replacing `if (compact) Column else Row` with a single `Layout` in `DesktopPlayerPane.kt` eliminated the teardown; playback continued uninterrupted across `800x600` -> minimize -> restore -> `1220x840`.
- **Repeated Lifecycle:** `MpvCompatibilityIntegrationTest` verified 3 consecutive `initialize() -> load() -> play() -> release()` cycles without crashes or leaks.

---

## 7. Format Compatibility Results (`MpvCompatibilityIntegrationTest`)

Verified against `libmpv-2.dll` (`20261210`) using legal `ffmpeg-9.1`-generated test media and `MockWebServer`:

| Format / Feature | Result | Notes |
| --- | --- | --- |
| MP4 / H.264 + AAC | Passed | Plays with `d3d11va` hardware decoding |
| MKV (multi-audio + SRT subtitles) | Passed | Enumerated >=2 audio & >=2 subtitle tracks; `selectAudioTrack` / `selectSubtitleTrack` succeeded |
| HLS / M3U8 (`index.m3u8`) | Passed | Plays local segmented `.m3u8` |
| MPEG-TS (`sample.ts`) | Passed | Plays directly and over HTTP |
| HTTP stream + custom `User-Agent` & headers | Passed | `MockWebServer` verified `User-Agent: CINOVA-PoC-UA/4.3` and `X-Cinova-Token: poc-123` |
| Software decoding fallback (`hwdec=no`) | Passed | Plays with software decoder |

---

## 8. Build & Test Results

Executed:
```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
Remove-Item Env:http_proxy, Env:https_proxy -ErrorAction SilentlyContinue
$env:no_proxy = 'localhost,127.0.0.1'
d:\CINOVA\gradlew.bat -p d:\CINOVA --no-daemon :shared-core:build :desktopApp:build :app:assembleMobileDebug
```

| Check / Suite | Result | Details |
| --- | --- | --- |
| `:shared-core:build` | Passed | 13 XML files: 45 tests, 45 passed, 0 failed, 0 skipped |
| `:desktopApp:build` | Passed | 10 XML files: 31 tests, 27 passed, 0 failed, 4 skipped (`MpvLocalHttpIntegrationTest` requires `CINOVA_MPV_INTEGRATION=1`; all `DesktopPlayerTest` and `MpvCompatibilityIntegrationTest` cases passed) |
| `:app:assembleMobileDebug` | Passed | Android APK assembled cleanly; Android playback untouched |
| `shared-core` Android/JNA import scan | Passed | 0 `android.*` / `androidx.*` / `com.google.android.*` / `com.sun.jna.*` imports |

---

## 9. Native Library Licensing & Redistribution

- CINOVA is licensed under **GNU GPL v3.0 or later** (`LICENSE`).
- `shinchiro/mpv-winbuild-cmake` builds of `libmpv-2.dll` (with FFmpeg) are GPL-compatible with CINOVA's GPL-3.0-or-later license.
- No native binaries are committed to the repository in Stage 4C.1. When packaging `libmpv-2.dll` into Windows installers (Stage 4C.2 / release), include the corresponding `mpv` / `FFmpeg` license notices and source-offer compliance under GPLv3.

---

## 10. Known Limitations

- `libmpv-2.dll` is loaded from `%LOCALAPPDATA%\CINOVA\native\win-x64\` or `-Dmpv.library.path`; installer bundling (`nativeDistributions`) is not yet configured.
- `ffmpeg`/`curl` inside `libmpv` honors process `http_proxy` environment variables unless overridden (`no_proxy` or cleared proxy).
- Widevine/PlayReady hardware DRM is not supported by `libmpv`.
- Live TV / IPTV UI is not yet wired to `DesktopPlayerPane` (deferred to Stage 4C.2).

---

## 11. Recommendation for Stage 4C.2

Proceed to **Stage 4C.2 — Desktop Player UI Integration**:
1. Connect `DesktopLiveTvScreen` channel selection to `DesktopPlayerPane` / `DesktopPlaybackController` using `PlaybackRequest.from(channel)`.
2. Add user-friendly native DLL status/setup guidance in Desktop Settings when `libmpv-2.dll` is not yet installed.
3. Wire keyboard shortcuts (Space play/pause, M mute, F fullscreen, Left/Right seek) and package `libmpv-2.dll` with license notices for Windows distribution.
