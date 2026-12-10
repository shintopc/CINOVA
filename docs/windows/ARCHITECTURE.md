# CINOVA Windows Desktop Architecture

> **Status**: Architecture Audit & Target Design (Branch: `feature/windows-desktop`)  
> **Target Platform**: Windows 11 x64 (JDK 21, Compose Multiplatform Desktop)  
> **Constraint**: Preserve the existing Android (`:app` mobile + tv flavors, `:benchmark`) codebase, `applicationId = "com.shintopc.cinova"`, Media3 playback, and CI/Release pipelines untouched during initial phases.

---

## 1. Current Repository Findings

### 1.1 Gradle & Build Topology
- **Modules** (`settings.gradle.kts`): `:app`, `:benchmark`
- **Tooling** (`gradle/libs.versions.toml`):
  - AGP `9.5.1` (built-in Kotlin support), Kotlin `2.4.21`, JDK `21.0.13`
  - Compose BOM `2026.09.00`, Kotlin Serialization `1.11.0`, Coroutines `1.11.0`
- **Flavors & Build Types** (`app/build.gradle.kts`):
  - `mobile` (`minSdk = 28`, `targetSdk = 37`) and `tv` (`minSdk = 24`, `targetSdk = 37`)
  - `debug` (`.debug`), `preview` (`.preview`, R8), `release` (R8 + `release.jks`)
- **Test & CI Footprint**:
  - `app/src/test`: 477 Kotlin unit test files (JUnit 4 + Robolectric `4.18` + `MockWebServer`)
  - `app/src/androidTest`: 191 Kotlin instrumented test files (Compose UI + UIAutomator)
  - `.github/workflows`: 16 workflows (`ci.yml`, `release.yml`, `codeql.yml`, `extension-market.yml`, `playlist-market.yml`, `app-feed.yml`, `device-check.yml`, `ftl-gate.yml`, `gate-usb.yml`, `macrobenchmark.yml`, `review-apk.yml`, `server.yml`, `stream-sync.yml`, `tdlib-build.yml`, `upgrade-check.yml`, `field-probe.yml`)

### 1.2 Dependency Injection & State Management
- **No DI framework** (no Hilt, Dagger, or Koin).
- Startup wiring lives in `MTApplication.onCreate()` (`app/src/main/java/com/shintopc/cinova/MTApplication.kt`), backed by Kotlin `object` singletons (`NetworkClient`, `ExtensionManager`, `OnlineHistory`, `OnlineBookmarks`, `PlayCounts`, `Profiles`, `StreamRepository`, `LiveChannelFeed`, etc.) and `MainViewModel` (`MainActivity.kt`).
- Most stores accept an Android `Context` directly (`ensureLoaded(context)`, `getSharedPreferences(...)`, `context.filesDir`), which is the primary coupling boundary to abstract for shared JVM code.

### 1.3 Persistence & Storage
- **No Room or SQLite database** is used in `com.shintopc.cinova.*`.
- Persistence is split between:
  - Atomic JSON file storage via `SafeJsonFile` (`data/SafeJsonFile.kt`) for personal lists (`OnlineHistory`, `OnlineBookmarks`, `Profiles`, `PlayCounts`, etc.).
  - Android `SharedPreferences` (including profile-scoped names via `Profiles.prefsName(...)` and extension sandboxing via `ExtensionPrefs.wrapIfExtension(...)`).

---

## 2. Target Multi-Module Architecture

```mermaid
flowchart TB
    subgraph Android["Existing Android Targets (Untouched)"]
        APP[":app (mobile & tv APKs)\nMedia3, Cast SDK, Compose Android,\nCloudStream .cs3 / Aniyomi .apk"]
        BENCH[":benchmark\nMacrobenchmark & Baseline Profiles"]
    end

    subgraph Windows["New Windows 11 x64 Target"]
        WIN[":desktopApp (Compose Multiplatform Desktop)\nWindows UI, libmpv JNI/JNA, Windows DLNA,\nTray/Shortcuts, MSI/EXE Packaging"]
    end

    subgraph Shared["New Pure-JVM / KMP Shared Core"]
        CORE[":shared-core (Kotlin JVM)\nModels, SafeJsonFile, StoragePort,\nPlayCounts, Profiles, LiveChannelFeed, M3uParser,\nAdultContent, NetworkClient, SmartDns, Tracking"]
    end

    APP -->|"Optional incremental adoption"| CORE
    WIN --> CORE
    BENCH --> APP
```

### 2.1 Module Responsibilities

| Module | Plugin / Target | Responsibilities |
| :--- | :--- | :--- |
| `:app` | `com.android.application` | Existing Android Mobile & TV apps (`com.shintopc.cinova`). Keeps Media3 (`1.11.1`), NextLib FFmpeg, Cast Framework (`23.0.0`), ML Kit, CloudStream `.cs3` DEX loader, Aniyomi/Mihon `.apk` loader, and Robolectric tests completely intact. |
| `:benchmark` | `com.android.test` | Existing macrobenchmark & baseline profile generator. Untouched. |
| `:shared-core` | `org.jetbrains.kotlin.jvm` (Kotlin `2.4.21`) | Platform-agnostic domain models, `SafeJsonFile`, `KeyValueStore` / `AppPaths` interfaces (replacing `Context` / `SharedPreferences`), `M3uParser`, `LiveChannelFeed`, `LiveCountry`, `LiveFind`, `OnlineHistory`/`OnlineBookmarks`/`PlayCounts`/`Profiles` logic, `NetworkClient` (OkHttp `5.5.1` + `SmartDns` + `AutoBypassInterceptor`), `NewPipeExtractor` (`v0.26.5`) YouTube extraction, `OnlineSubtitles`, `Trakt`/`Simkl`/`Kitsu` tracking, `smbj` SMB client, and `JS` source scripts via JVM QuickJS/GraalJS/Rhino. |
| `:desktopApp` | `org.jetbrains.compose` + `kotlin("jvm")` | Windows 11 x64 Compose Multiplatform Desktop UI, `libmpv` native video/audio player via JNA/JNI, Windows `Preferences`/JSON `KeyValueStore` backed by `%LOCALAPPDATA%\CINOVA`, Windows DLNA SSDP/SOAP caster (no `WifiManager`), Windows native file dialogs, keyboard/mouse shortcuts, and `jpackage` MSI/EXE installer. |

---

## 3. Dependency & Platform Boundary Rules

```mermaid
flowchart LR
    UI["Compose Desktop UI (:desktopApp)"] --> VM["Desktop Controllers / State"]
    VM --> CORE[":shared-core (Pure Kotlin/JVM)"]
    CORE -->|"StoragePort / AppPaths"| WINSTORE["Windows AppData JSON + Prefs"]
    CORE -->|"OkHttp 5.5.1 / SmartDns"| NET["HTTP / DoH / IPTV / Trackers"]
    VM -->|"PlayerPort"| MPV["libmpv (mpv-2.dll via JNA/JNI)"]
    VM -->|"CastPort"| DLNA["Windows SSDP + NanoHTTPD + SOAP"]
```

### Key Architectural Boundaries
1. **Zero `android.*` Imports in `:shared-core`**:
   - Replace `Context.filesDir` with `AppPaths(dataDir: File, cacheDir: File)`.
   - Replace `SharedPreferences` with a small `KeyValueStore` interface (Android: `SharedPreferences`; Windows: thread-safe JSON/Properties file under `%LOCALAPPDATA%\CINOVA\prefs\`).
   - Replace `android.util.Log` and `org.xmlpull.v1.XmlPullParser` (Android framework) with standard SLF4J/stdout logging and `javax.xml.parsers` (standard JDK).
   - Replace `android.net.Uri` / `androidx.media3.common.MimeTypes` in shared models/parsers with `java.net.URI` and plain string MIME constants.
2. **Android-First Preservation Strategy**:
   - Do **not** perform a "big-bang" move of packages out of `:app` in Stage 1.
   - Instead, extract/mirror pure-JVM components into `:shared-core` incrementally, keeping `:app` building and passing `testMobileDebugUnitTest` and `testTvDebugUnitTest` at every step.
3. **Extension Ecosystem Isolation**:
   - Android CloudStream `.cs3` and Aniyomi/Mihon `.apk` plugins contain **Android DEX bytecode** (`classes.dex`) and often invoke `android.app.Activity`, `WebView`, `SharedPreferences`, and `AppCompat` UI.
   - `:desktopApp` will **not** attempt to load `.cs3`/`.apk` DEX plugins. Windows will support **cross-platform sources**: IPTV (`M3U`/`XMLTV`), YouTube (`NewPipeExtractor`), SMB/home shares (`smbj`), Stremio HTTP addons (`sources/stremio`), Mangayomi-format JS sources (via JVM JS engine), and Direct/Web/Torrent streams.
