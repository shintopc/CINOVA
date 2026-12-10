# CINOVA Windows 11 Implementation Roadmap

> **Rule**: Every stage must keep `./gradlew assembleMobileDebug assembleTvDebug testMobileDebugUnitTest` green on Android. No mass package moves or AGP/Gradle upgrades.

---

## Stage 1 — `:shared-core` Module Bootstrap & Pure Utilities
- **Objective**: Create `:shared-core` (`kotlin("jvm")`, JDK 21) and extract zero-dependency pure-Kotlin logic without breaking `:app`.
- **Files / Modules Involved**:
  - `settings.gradle.kts` (include `:shared-core`)
  - `shared-core/build.gradle.kts`
  - Pure classes: `SafeJsonFile`, `M3uParser`, `LiveChannelFeed` (models/filtering), `LiveCountry`, `LiveFind`, `SrtToVtt`, `AdultContent` keyword/URL rules, `Profiles.ContentMode`.
- **Dependencies**: Kotlin stdlib, `kotlinx-coroutines-core`, `kotlinx-serialization-json`, `org.json` (or `kotlinx-serialization`).
- **Risks**: Subtle behavior differences if `android.net.Uri` or `java.util.Locale` defaults differ between Android and Desktop JVM.
- **Tests**: Pure JUnit 4 unit tests in `shared-core/src/test` covering `SafeJsonFile`, `M3uParser` (including `tvg-language`), `LiveChannelFeed`, and `AdultContent`.
- **Build Commands**:
  - `./gradlew :shared-core:test`
  - `./gradlew :app:testMobileDebugUnitTest`
- **Acceptance Criteria**: `:shared-core:test` passes; `:app` builds and passes unit tests with zero Android regressions.

---

## Stage 2 — Platform Abstractions (`AppPaths`, `KeyValueStore`) & Shared Networking / Stores
- **Objective**: Abstract `Context` / `SharedPreferences` behind `AppPaths` + `KeyValueStore` so `NetworkClient`, `SmartDns`, `OnlineHistory`, `OnlineBookmarks`, `PlayCounts`, `Profiles`, `StreamRepository`, `NewPipeDownloader`, and Trackers (`Trakt`, `Simkl`, `Kitsu`) run on Windows JVM.
- **Files / Modules Involved**:
  - `:shared-core` storage/network adapters
  - `:desktopApp` Windows `%LOCALAPPDATA%\CINOVA` `AppPaths` & `KeyValueStore` implementation
  - `:app` thin Android adapter wrappers (keeping existing `SharedPreferences` file names and `ProfileScope` intact).
- **Dependencies**: `okhttp` (`5.5.1`), `okhttp-dnsoverhttps`, `okhttp-brotli`, `okhttp-zstd`, `newpipe-extractor` (`v0.26.5`), `smbj` (`0.15.0`).
- **Risks**: `ExtensionPrefs` and `ProfileScope` on Android must remain 100% backward-compatible with existing user data on phones.
- **Tests**: Unit tests with `MockWebServer` for `NetworkClient` + `SmartDns`, plus round-trip persistence tests for `Profiles`, `PlayCounts`, `OnlineHistory`, and `StreamRepository` on JVM temp directories.
- **Build Commands**:
  - `./gradlew :shared-core:test`
  - `./gradlew :app:assembleMobileDebug :app:testMobileDebugUnitTest`
- **Acceptance Criteria**: All shared stores and YouTube/IPTV/Tracker HTTP clients execute cleanly on plain JDK 21 without Robolectric or Android runtime.

---

## Stage 3 — `:desktopApp` Skeleton & Compose Multiplatform Window
- **Objective**: Introduce `:desktopApp` with Compose Multiplatform Desktop, CINOVA dark/orange theme, navigation shell (Home, Videos, Live TV, Search, Profiles, Settings), and profile gate (`"Who's watching?"` + ContentMode).
- **Files / Modules Involved**:
  - `settings.gradle.kts` (include `:desktopApp`)
  - `gradle/libs.versions.toml` (Compose Multiplatform Desktop plugin/deps, isolated from Android BOM)
  - `desktopApp/build.gradle.kts`
  - `desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/...`
- **Dependencies**: Compose Multiplatform Desktop (`material3`, `material-icons-extended`), Coil 3 (or JVM async image loader), `:shared-core`.
- **Risks**: Compose Multiplatform version alignment with Kotlin `2.4.21` (must verify plugin compatibility without upgrading AGP `9.5.1`).
- **Tests**: Compose Desktop UI tests (`runComposeUiTest`) for navigation, `Profiles` switching/ContentMode, and Live TV Malayalam/country filters.
- **Build Commands**:
  - `./gradlew :desktopApp:run`
  - `./gradlew :desktopApp:test`
- **Acceptance Criteria**: Desktop app launches on Windows 11 x64, displays Home/Live TV/YouTube/Stremio/Profiles screens, and persists profile state under `%LOCALAPPDATA%\CINOVA`.

---

## Stage 4 — `libmpv` Native Player Integration (Video, Audio, Subtitles, Shaders)
- **Objective**: Integrate `libmpv` (`mpv-2.dll` x64) into `:desktopApp` for hardware-accelerated playback of local files, IPTV streams, YouTube DASH/HLS, SMB streams, and Stremio links.
- **Files / Modules Involved**:
  - `desktopApp/src/main/kotlin/.../player/MpvPlayer.kt`
  - `desktopApp/resources/win32-x86-64/mpv-2.dll` (or bundled native runtime)
  - Desktop Player UI overlay (play/pause, seek bar, volume, speed, audio/subtitle track picker, fullscreen `F11`/`F`, keyboard shortcuts).
- **Dependencies**: JNA (`net.java.dev.jna:jna`) + `libmpv` Windows x64 binary.
- **Risks**: Embedding a hardware-accelerated video surface (`SwingPanel` / `HWND` / OpenGL FBO) inside Compose Desktop without flicker, z-order overlap of Compose overlays, or DLL loading failures on clean Windows 11 machines.
- **Tests**: Integration test verifying `mpv-2.dll` initialization, stream load/pause/seek state machine, and graceful fallback error UI if native DLL is missing.
- **Build Commands**:
  - `./gradlew :desktopApp:run`
  - `./gradlew :desktopApp:test`
- **Acceptance Criteria**: Smooth 1080p/4K playback on Windows 11 with working keyboard shortcuts, subtitle rendering, track switching, and `PlayCounts` / `OnlineHistory` updates.

---

## Stage 5 — Windows DLNA Casting & Cross-Platform Sources (Stremio, SMB, JS)
- **Objective**: Port `DlnaCaster` + `CastSubtitleServer` (`NanoHTTPD`) to Windows JVM, and wire Stremio HTTP addons, SMB shares (`smbj`), and optional JVM JS sources.
- **Files / Modules Involved**:
  - `:shared-core` Stremio addon client & `SrtToVtt`
  - `:desktopApp` `WindowsDlnaCaster.kt` (SSDP via `NetworkInterface` + `DatagramSocket`, XML parsing via `javax.xml.parsers`)
- **Dependencies**: `nanohttpd` (`2.3.1`), `smbj` (`0.15.0`), `okhttp`.
- **Risks**: Windows Defender Firewall prompts on SSDP multicast (UDP 1900) and local HTTP server (`NanoHTTPD` port); multiple virtual network adapters (WSL2/Hyper-V/VPN) returning wrong local IP.
- **Tests**: Unit tests for SSDP XML parsing, `NetworkInterface` IPv4 selection (filtering loopback/virtual adapters), and `CastSubtitleServer` HTTP range serving.
- **Build Commands**:
  - `./gradlew :shared-core:test :desktopApp:test`
- **Acceptance Criteria**: Windows desktop discovers DLNA TVs on the same LAN, serves local/remote streams + VTT subtitles, and browses Stremio addons + SMB shares.

---

## Stage 6 — Windows Packaging (`.msi` / `.exe`), CI Workflow & Auto-Update
- **Objective**: Package CINOVA Windows 11 x64 as a signed/unsigned `.msi` / `.exe` via `jpackage`, add a dedicated `.github/workflows/windows-desktop.yml` CI workflow, and integrate GitHub Releases update checking.
- **Files / Modules Involved**:
  - `desktopApp/build.gradle.kts` (`compose.desktop.application { nativeDistributions { targetFormats(TargetFormat.Msi, TargetFormat.Exe) } }`)
  - `.github/workflows/windows-desktop.yml` (`runs-on: windows-latest`)
- **Dependencies**: JDK 21 `jpackage`, WiX Toolset (on `windows-latest` for `.msi`).
- **Risks**: SmartScreen warnings on unsigned `.exe`/`.msi`; missing VC++ redistributable for `mpv-2.dll` if dynamically linked.
- **Tests**: Clean-VM smoke test installing `.msi` and launching `CINOVA.exe`.
- **Build Commands**:
  - `./gradlew :desktopApp:packageMsi :desktopApp:packageExe`
  - `./gradlew :app:assembleMobileDebug :app:testMobileDebugUnitTest` (Android verification)
- **Acceptance Criteria**: Reproducible Windows `.msi` / `.exe` artifact produced in CI alongside untouched Android `ci.yml` and `release.yml`.
