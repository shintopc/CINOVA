# CINOVA Windows Technology Decisions

> Architectural evaluation of candidate technologies for CINOVA on Windows 11 x64, grounded in the current repository stack (`Kotlin 2.4.21`, `JDK 21`, `OkHttp 5.5.1`, `Compose BOM 2026.09.00`).

---

## 1. Shared Code Strategy: Kotlin JVM vs. Kotlin Multiplatform (KMP)

| Criterion | Kotlin JVM (`org.jetbrains.kotlin.jvm`) | Kotlin Multiplatform (`kotlin("multiplatform")`) |
| :--- | :--- | :--- |
| **Compatibility with `:app` (`AGP 9.5.1`)** | Seamless — Android `:app` can depend directly on a `:shared-core` JVM module with zero KMP source-set refactoring. | Requires restructuring `src/main` into `commonMain` / `androidMain` / `jvmMain` and configuring KMP-compatible dependencies. |
| **Existing Dependencies** | `OkHttp 5.5.1`, `NewPipeExtractor v0.26.5`, `smbj 0.15.0`, `jackson 2.18.11`, `NanoHTTPD 2.3.1`, `kotlinx.serialization 1.11.0`, `coroutines 1.11.0` all work natively on JVM. | Several existing libraries (`OkHttp` DoH/Brotli, `NewPipeExtractor`, `smbj`, `Jackson`) are JVM-only and cannot live in `commonMain` anyway. |
| **Build Speed & CI Risk** | Minimal impact on existing `ci.yml` and `release.yml`. | Higher Gradle configuration complexity and risk to AGP 9.5.1 + R8 release builds. |

**Decision**: Use **Kotlin JVM (`org.jetbrains.kotlin.jvm`)** for `:shared-core` initially. Since both Android and Windows Desktop run on JVM, `:shared-core` gives immediate 100% code sharing with zero risk to Android builds, while keeping the door open to KMP later if iOS/Web are ever added.

---

## 2. Desktop UI Framework: Compose Multiplatform Desktop

- **Decision**: **Compose Multiplatform Desktop** (`org.jetbrains.compose` + Material 3).
- **Rationale**:
  - `:app` is written entirely in Jetpack Compose Material 3 (`ui/screens/*`, `ui/components/*`, `ui/theme/*`).
  - Compose Desktop allows direct reuse of CINOVA's design tokens (dark charcoal palette, CINOVA orange `#FF7A00`, typography, card layouts, `DeveloperMarqueeBanner` animation patterns) with desktop adaptations (window titlebar, mouse hover states, right-click context menus, keyboard shortcuts, and multi-column responsive grids).
  - Ships self-contained Windows x64 `.msi` / `.exe` installers via `jpackage` (bundling a trimmed JRE 21).

---

## 3. Local Persistence: SafeJsonFile + KeyValueStore vs. SQLDelight / SQLite JDBC

- **Current Repo Reality**: CINOVA does **not** use Room or SQLite anywhere (`0` occurrences in `com.shintopc.cinova`). It uses `SafeJsonFile` (atomic temp-file + `.bad` recovery) and `SharedPreferences`.
- **Decision**: **Keep `SafeJsonFile` + `KeyValueStore` abstraction** for `:shared-core` and `:desktopApp` (Phase 1–3), rather than introducing SQLDelight or SQLite JDBC prematurely.
- **Rationale**:
  - Preserves exact data format compatibility with CINOVA's existing JSON stores (`OnlineHistory`, `OnlineBookmarks`, `PlayCounts`, `Profiles`, `StreamRepository`) and backup/restore structure.
  - Zero native SQLite JDBC driver packaging issues on Windows.
  - On Windows, `KeyValueStore` writes atomic JSON/Properties files under `%LOCALAPPDATA%\CINOVA\profiles\<id>\`.
  - *Future option*: If desktop library size grows to tens of thousands of local video files, SQLite JDBC or SQLDelight can be added specifically for local media indexing without blocking initial desktop delivery.

---

## 4. Networking: Existing OkHttp 5.5.1 Stack vs. Ktor

- **Decision**: **Keep `OkHttp 5.5.1`** (`okhttp`, `okhttp-dnsoverhttps`, `okhttp-brotli`, `okhttp-zstd`) in `:shared-core`.
- **Rationale**:
  - `NetworkClient`, `SmartDns`, `AppProxy`, `AutoBypassInterceptor`, `SessionCookies`, `TrackerHttp`, and `NewPipeDownloader` are already built and battle-tested on OkHttp 5.5.1.
  - Rewriting the HTTP/DoH/cookie/bypass layer in Ktor would add unnecessary bugs and duplicate effort with zero benefit on Windows JVM.

---

## 5. Desktop Media Playback: `libmpv` via JNA/JNI

- **Decision**: **Integrate `libmpv` (`mpv-2.dll` for Windows x64)** via a lightweight **JNA (or JNI) wrapper** + OpenGL/Direct3D render surface or embedded native window handle (`HWND` / Swing `Canvas` / Compose `SwingPanel`).
- **Rationale**:
  - Windows has no Media3/ExoPlayer.
  - `libmpv` natively handles every format CINOVA supports on Android (MP4, MKV, HLS, DASH, RTSP, SMB/HTTP streams, AC-3, E-AC-3, DTS, TrueHD, Opus, ASS/SRT/VTT subtitles, hardware decoding via `hwdec=auto-safe` / D3D11VA, and **Anime4K GLSL shaders** matching Android's `Anime4kEffect`!).
  - Keeps playback controls (play/pause, seek, speed, audio/subtitle track selection, volume boost, aspect/zoom) cleanly behind a `DesktopPlayerController` interface.

---

## 6. Windows Casting: DLNA vs. Google Cast

- **Windows DLNA (`DlnaCaster` port)**: **Feasible & Recommended**.
  - Android's `DlnaCaster.kt` already implements raw SSDP (`239.255.255.250:1900`) and UPnP `AVTransport:1` SOAP actions (`SetAVTransportURI`, `Play`) over `OkHttp`, paired with `CastSubtitleServer` (`NanoHTTPD 2.3.1`).
  - Only Android-specific pieces (`WifiManager.MulticastLock`, `org.xmlpull.v1.XmlPullParser`) need replacement with standard JDK `NetworkInterface` + `javax.xml.parsers`.
- **Google Cast (Chromecast)**: **Not currently feasible**.
  - `com.google.android.gms:play-services-cast-framework` is closed-source Google Play Services for Android. No official Windows JVM SDK exists. Documented as out-of-scope for Desktop v1.

---

## 7. Extension Ecosystem Compatibility on Windows

- **CloudStream (`.cs3`) & Aniyomi/Mihon (`.apk`)**: **Incompatible on Windows**.
  - Both ship Android DEX bytecode (`DexClassLoader`) and call Android framework classes (`Activity`, `Fragment`, `WebView`, `SharedPreferences`).
- **Supported Windows Content Sources**:
  1. **Live TV / IPTV** (`M3uParser`, `EpgGuide`, `LiveChannelFeed`, Malayalam/country/genre filters)
  2. **YouTube** (`NewPipeExtractor v0.26.5`)
  3. **Stremio Addons** (`sources/stremio` HTTP JSON addons)
  4. **Local Videos & SMB Home Shares** (`smbj 0.15.0`)
  5. **Direct Links / Cloud Hosts** (`StreamResolver`, `LinkHosts`, `TeraBoxApi`, `DiskWalaApi`)
  6. **Cross-platform JS Sources** (investigate Rhino `1.8.1` / GraalJS for Mangayomi-style scripts)
