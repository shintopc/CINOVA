# CINOVA Windows — Stage 2 Report (Desktop UI Foundation)

> **Branch**: `feature/windows-desktop`  
> **Date**: 2026-12-05  
> **Status**: `:desktopApp:build`, `:desktopApp:run`, `:shared-core:build`, and `:app:assembleMobileDebug` **ALL PASSED**.

---

## 1. Gradle & Plugin Compatibility Findings

- **Gradle Wrapper**: `9.8.2`
- **AGP**: `9.5.1` (unchanged)
- **Kotlin**: `2.4.21` (unchanged)
- **JDK**: `21` (`C:\Program Files\Java\jdk-21\bin\java.exe`)
- **JetBrains Compose Multiplatform Plugin**: `1.13.0` (`org.jetbrains.compose`) — resolved cleanly from `gradlePluginPortal()` / `mavenCentral()` and compiled seamlessly alongside Kotlin `2.4.21` and `org.jetbrains.kotlin.plugin.compose` (`2.4.21`).
- **Isolation**: `org.jetbrains.compose` is applied **only** in `desktopApp/build.gradle.kts` (`apply false` at root), leaving Android's Compose BOM (`2026.09.00`) and `:app` dependencies completely untouched.

---

## 2. Files Created & Modified

### Gradle Configuration
- `settings.gradle.kts`: Added `include(":desktopApp")`.
- `gradle/libs.versions.toml`: Added `composeMultiplatform = "1.13.0"` and plugin `jetbrains-compose`.
- `build.gradle.kts`: Added `alias(libs.plugins.jetbrains.compose) apply false`.
- `desktopApp/build.gradle.kts`: Configured Kotlin JVM + Kotlin Compose + JetBrains Compose (`1.13.0`), `jvmToolchain(21)`, and `jpackage` `TargetFormat.Msi` / `TargetFormat.Exe`.

### `:desktopApp` Source & Tests
- `desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/Main.kt`
- `desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/theme/CinovaDesktopTheme.kt`
- `desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/navigation/DesktopRoute.kt`
- `desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/navigation/DesktopSidebar.kt`
- `desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/state/DesktopAppState.kt`
- `desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/ui/DesktopHomeScreen.kt`
- `desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/ui/PosterCard.kt`
- `desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/ui/ResponsiveContentGrid.kt`
- `desktopApp/src/test/kotlin/com/shintopc/cinova/desktop/DesktopUiTest.kt`

---

## 3. Dependencies Added (`desktopApp/build.gradle.kts`)

- `implementation(project(":shared-core"))`
- `implementation(compose.desktop.currentOs)`
- `implementation(compose.material3)`
- `implementation(compose.materialIconsExtended)`
- `implementation(libs.org.json)`
- `implementation(libs.kotlinx.coroutines.core)`
- `testImplementation(libs.junit)`
- `testImplementation(compose.desktop.uiTestJUnit4)`

---

## 4. UI Functionality Implemented

- **CINOVA Brand Identity**: Dark charcoal `#0C0D10` background, `#13151B` / `#1A1D25` elevated surfaces, `#FF7A00` primary orange, `#FF9100` secondary orange, subtle borders, and clean typography.
- **Window Management**: Resizable Compose Desktop window (`1280x800` initial, `1100x700` minimum via `java.awt.Dimension`).
- **Sidebar Navigation & Keyboard Shortcuts**: `Home`, `Live TV`, `Movies`, `Series`, `Search`, and `Settings` with active orange bar, hover states, and `Ctrl+1..6` / `Esc` keyboard shortcuts.
- **Home Screen & Sub-Screens**:
  - Header with quick-search action (`Ctrl+5`), Welcome section, Featured Hero card (`Solaris Horizon`), `Continue Watching` (wide 16:9 cards with progress bar), `Trending Movies`, `Popular Series`, and adaptive `ResponsiveContentGrid` (`2..6` columns based on window width).
  - Meaningful sample views for `Live TV` (including `All languages` / `Malayalam` / `English` filter chips), `Movies`, `Series`, `Search` (live filtering), and `Settings`.
- **Interactive Poster Cards**: Hover scale (`1.02f`), orange border highlight, and play-button overlay; clicking selects the item into a preview banner.

---

## 5. Build, Launch & Test Results

| Check | Result | Notes |
| :--- | :--- | :--- |
| `.\gradlew.bat :desktopApp:build` | **PASSED** (`BUILD SUCCESSFUL`) | Compiled `:desktopApp` and passed `DesktopUiTest.sidebarNavigationSwitchesRoutesAndRendersContent` (`runComposeUiTest`). |
| `.\gradlew.bat :desktopApp:run` | **LAUNCHED & VERIFIED** | Verified JVM process `PID 17264` (`com.shintopc.cinova.desktop.MainKt` on JDK 21 with Compose Swing globals) running cleanly with zero exceptions. |
| `.\gradlew.bat :shared-core:build` | **PASSED** (`BUILD SUCCESSFUL`) | Pure-JVM tests (`M3uParserTest`, `StreamModelsTest`, `AdultContentRulesTest`) passed. |
| `.\gradlew.bat :app:assembleMobileDebug` | **PASSED** (`BUILD SUCCESSFUL`) | Android `mobileDebug` APK builds cleanly with zero regressions. |

---

## 6. Known Limitations

- Uses local sample/placeholder data (`DesktopAppState`) — no live IPTV, YouTube, or persistence wired yet.
- No video playback (`libmpv`), DLNA casting, or remote image loading (`Coil`) yet (explicitly deferred to later stages).
- `DesktopUiTest` uses `androidx.compose.ui.test.runComposeUiTest` (deprecated in favor of `v2.runComposeUiTest`).

---

## 7. Recommended Stage 3

Proceed to **Stage 3 (Shared Storage, Networking & Live Data)**:
- Introduce `AppPaths`, `KeyValueStore`, and `CoreLogger` in `:shared-core` so `SafeJsonFile`, `NetworkClient` (`OkHttp 5.5.1` + `SmartDns`), `Profiles`, `PlayCounts`, `OnlineHistory`, `M3uParser` + `LiveChannelFeed`, and `NewPipeExtractor` YouTube feeds run natively on Windows `%LOCALAPPDATA%\CINOVA` and power `:desktopApp` with real data.
