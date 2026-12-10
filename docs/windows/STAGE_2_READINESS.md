# CINOVA Windows — Stage 2 Readiness & Desktop UI Design

> **Branch**: `feature/windows-desktop`  
> **Target**: Windows 11 x64 (`:desktopApp`)  
> **Scope**: Readiness report & proposed Stage 2 design (no `:desktopApp` code or production Gradle edits made yet).

---

## 1. Stage 1 Verification Summary

- `:shared-core:build`: **PASSED** (pure Kotlin/JVM, JDK 21, zero `android.*` / `androidx.*` imports).
- `:app:assembleMobileDebug`: **PASSED** (Android `mobileDebug` APK builds cleanly with `implementation(project(":shared-core"))`).
- Targeted Android unit tests (`Live*`, `MagnetTitleTest`, `AdultApiCostTest`, `PlayCountsAdultMarkTest`): **PASSED**.

---

## 2. Unresolved Failures

- **`IncomingMediaGuardTest > otherAppsCannotOpenOurPrivateFiles`** (`app/src/test/java/com/shintopc/cinova/stream/IncomingMediaGuardTest.kt:26`):
  - Pre-existing Windows-host failure in `IncomingMedia.kt:105` (`"$it/"` vs `File.separator`). Untouched in Stage 1; passes on Linux CI/Android.

---

## 3. Confirmed Gradle & Plugin Compatibility

| Component | Current Repo Version | Stage 2 Compatibility |
| :--- | :--- | :--- |
| **Gradle Wrapper** | `9.8.2` | Compatible with Kotlin `2.4.21` and Compose Multiplatform `1.13.0`. |
| **AGP** | `9.5.1` | **Unchanged** (no upgrade needed). |
| **Kotlin** | `2.4.21` | **Unchanged** (embedded Compose compiler plugin `org.jetbrains.kotlin.plugin.compose` `2.4.21` already in `libs.versions.toml`). |
| **Compose Multiplatform** | *New* (`org.jetbrains.compose`) | **`1.13.0`** (verified latest stable on `plugins.gradle.org/m2` matching Kotlin `2.4.x` line). |
| **JDK Toolchain** | `21` (`21.0.13`) | Compatible with Compose Desktop and `jpackage` Windows x64 MSI/EXE packaging. |

### Proposed `:desktopApp` Gradle Configuration (For Stage 2 — Not Applied Yet)
- `settings.gradle.kts`: `include(":desktopApp")`
- `gradle/libs.versions.toml`:
  - `composeMultiplatform = "1.13.0"`
  - `jetbrains-compose = { id = "org.jetbrains.compose", version.ref = "composeMultiplatform" }`
- `desktopApp/build.gradle.kts`:
  ```kotlin
  plugins {
      alias(libs.plugins.kotlin.jvm)
      alias(libs.plugins.kotlin.compose)
      alias(libs.plugins.jetbrains.compose)
  }

  kotlin {
      jvmToolchain(21)
  }

  dependencies {
      implementation(project(":shared-core"))
      implementation(compose.desktop.currentOs)
      implementation(compose.material3)
      implementation(compose.materialIconsExtended)
      implementation(libs.org.json)
      implementation(libs.kotlinx.coroutines.core)
      testImplementation(libs.junit)
      testImplementation(compose.desktop.uiTestJUnit4)
  }

  compose.desktop {
      application {
          mainClass = "com.shintopc.cinova.desktop.MainKt"
          nativeDistributions {
              targetFormats(org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi, org.jetbrains.compose.desktop.application.dsl.TargetFormat.Exe)
              packageName = "CINOVA"
              packageVersion = "1.0.0"
          }
      }
  }
  ```

---

## 4. Proposed Desktop Module Structure (`desktopApp`)

```text
desktopApp/
├── build.gradle.kts
└── src/
    ├── jvmMain/ (or main/kotlin for kotlin("jvm"))
    │   └── kotlin/com/shintopc/cinova/desktop/
    │       ├── Main.kt                      # Desktop entry point + Compose Window
    │       ├── theme/
    │       │   └── CinovaDesktopTheme.kt    # Dark charcoal (#0C0D10) + CINOVA orange (#FF7A00) + typography
    │       ├── navigation/
    │       │   ├── DesktopRoute.kt          # Home, Live TV, Search, Profiles, Settings
    │       │   └── DesktopSidebar.kt        # Left rail / sidebar navigation with active orange indicator
    │       ├── ui/
    │       │   ├── DesktopHomeScreen.kt     # Greeting, DeveloperMarqueeBanner, responsive sections
    │       │   ├── PosterCard.kt            # Reusable 2:3 / 16:9 poster card with hover state & badge
    │       │   └── ResponsiveContentGrid.kt # Adaptive multi-column grid (BoxWithConstraints)
    │       └── state/
    │           └── DesktopAppState.kt       # Window state, active route, sample/IPTV feed bindings
    └── test/kotlin/com/shintopc/cinova/desktop/
        └── DesktopUiTest.kt                 # Compose Desktop UI smoke tests
```

*(Note: With `kotlin("jvm")`, Gradle's standard source dir is `src/main/kotlin`; if `kotlin.sourceSets["main"].kotlin.srcDir("src/jvmMain/kotlin")` is configured or `kotlin("multiplatform")` with `jvm()` is used, `desktopApp/src/jvmMain/kotlin` works cleanly.)*

---

## 5. Required Dependencies (Stage 2 Only)

- `project(":shared-core")`
- `org.jetbrains.compose` (`1.13.0`) + `org.jetbrains.kotlin.plugin.compose` (`2.4.21`)
- `compose.desktop.currentOs`, `compose.material3`, `compose.materialIconsExtended`
- `libs.org.json` (`org.json:json:20240303` at runtime for `StreamModels` / `M3uParser`)
- `libs.kotlinx.coroutines.core` (`1.11.0`)
- Test: `libs.junit`, `compose.desktop.uiTestJUnit4`

---

## 6. Risks and Mitigation

| Risk | Mitigation |
| :--- | :--- |
| **Compose Multiplatform `1.13.0` + Kotlin `2.4.21` Gradle classpath interaction** | Keep `jetbrains-compose` applied **only** in `:desktopApp` (not root or `:app`), so Android's Compose BOM (`2026.09.00`) and AGP `9.5.1` are completely isolated. |
| **Source-set layout (`jvmMain` vs `main`)** | Use `kotlin("multiplatform")` with `jvm()` target in `:desktopApp` (or `srcDir("src/jvmMain/kotlin")` on `kotlin("jvm")`) to match `desktopApp/src/jvmMain` cleanly. |
| **Android build regression** | Verify `:app:assembleMobileDebug` and `:app:testMobileDebugUnitTest` after adding `:desktopApp` to `settings.gradle.kts`. |

---

## 7. Exact Implementation Sequence for Stage 2

1. Add `jetbrains-compose` (`1.13.0`) to `gradle/libs.versions.toml` and `apply false` in root `build.gradle.kts`.
2. Add `include(":desktopApp")` to `settings.gradle.kts` and create `desktopApp/build.gradle.kts`.
3. Create `CinovaDesktopTheme.kt` (dark charcoal background, CINOVA orange `#FF7A00` / `#FF9100`, surface/border/text tokens).
4. Create `DesktopRoute.kt` and `DesktopSidebar.kt` (Home, Live TV, Search, Settings).
5. Create reusable `PosterCard.kt` (hover elevation/border, aspect ratio, badges) and `ResponsiveContentGrid.kt` (adaptive column count by window width).
6. Create `DesktopHomeScreen.kt` (header greeting, `DeveloperMarqueeBanner` with zero-recomposition `Layout`/`graphicsLayer`, and responsive poster grid).
7. Create `Main.kt` (`application { Window(...) }` with minimum window size, dark title/background, and `CinovaDesktopTheme`).
8. Add Compose Desktop UI smoke tests and run:
   - `.\gradlew.bat :desktopApp:build`
   - `.\gradlew.bat :shared-core:build`
   - `.\gradlew.bat :app:assembleMobileDebug`
