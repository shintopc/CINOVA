# CINOVA Windows — Stage 1 Verification Report

> **Branch**: `feature/windows-desktop`  
> **Baseline Compared**: `main` (`68e9e5a`)  
> **Date**: 2026-12-05  

---

## 1. Git Diff & Module Boundary Audit

- **`git diff --stat main`**:
  - Modified: `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/src/main/java/com/shintopc/cinova/online/AdultContent.kt`, `app/src/main/java/com/shintopc/cinova/stream/StreamMediaFactory.kt`
  - Moved out of `:app` (into `:shared-core`): `StreamModels.kt`, `M3uParser.kt`, `LiveCountry.kt`, `LiveChannelFeed.kt`, `LiveFind.kt`
  - Added in `:shared-core`: `shared-core/build.gradle.kts`, `AdultContentRules.kt`, `M3uParserTest.kt`, `StreamModelsTest.kt`, `AdultContentRulesTest.kt`
- **Android Import Check (`shared-core/`)**:
  - `Select-String -Pattern "^import\s+(android\.|androidx\.|com\.google\.android)"` returned **0 matches**.
  - `:shared-core` compiles purely with Kotlin `2.4.21`, JDK `21`, and `compileOnly("org.json:json:20240303")` (no Android SDK, no Compose runtime, no Media3).

---

## 2. Migrated File & Behavior Review

1. **`StreamModels.kt`**:
   - **MIME types**: Replaced `androidx.media3.common.MimeTypes` constants with exact matching string literals (`"application/x-mpegURL"`, `"application/dash+xml"`, `"application/vnd.ms-sstr+xml"`, `"application/x-rtsp"`). Identical runtime values for Media3.
   - **URI parsing**: Replaced `android.net.Uri.parse(...)` in `detectFormat`, `looksLikeM3uPlaylist`, and `guessTitle` with `java.net.URI` + string path/host fallback (`urlPath(...)`) so malformed/unescaped characters never crash and produce identical path/host extraction.
   - **Magnet URLs**: `magnetName(url)` uses `java.net.URLDecoder.decode(raw, "UTF-8")` (pure JDK) and was made `public` so `MagnetTitleTest` in `:app/src/test` continues compiling across module boundaries without modifying the test.
2. **`M3uParser.kt`, `LiveCountry.kt`, `LiveChannelFeed.kt`, `LiveFind.kt`**:
   - `M3uParser` and `LiveCountry` required zero code changes.
   - `LiveChannelFeed` and `LiveFind` had only `@Immutable` (`androidx.compose.runtime.Immutable`) removed; Compose compiler `2.4.21` infers stability for immutable `val` data classes automatically.
3. **`AdultContentRules.kt` & `AdultContent.kt`**:
   - `AdultContent` preserves 100% of its public API (`STURDYFISHSTICK_REPO`, `hasAdultKeyword`, `isAdultType`, `isAdultText`, `dropNsfw`, `isNsfwRepo`, `allowProvider`, `allowItem`, `effectiveAdultForMarket`, `isAdult`, `loadedAdultApis`, `knownAdult`, `hidePlay`, `hideInFeeds`), delegating the pure rules to `AdultContentRules`.
4. **`StreamMediaFactory.kt` (lines 100–105)**:
   - Replaced `if (... && !request.clearKeys.isNullOrBlank()) { ... clearKeyJson(request.clearKeys) ... }` with a local `val keys = request?.clearKeys?.takeIf { it.isNotBlank() }`.
   - Semantics are 100% identical; playback, ClearKey DRM, and Media3 behavior are unchanged.

---

## 3. Root Cause Investigation: `IncomingMediaGuardTest > otherAppsCannotOpenOurPrivateFiles`

- **Status**: **Confirmed pre-existing Windows-host bug** (not caused by Stage 1).
- **Evidence**:
  1. `git diff main -- app/src/main/java/com/shintopc/cinova/stream/IncomingMedia.kt app/src/test/java/com/shintopc/cinova/stream/IncomingMediaGuardTest.kt` returned **empty** — neither file was touched in Stage 1.
  2. In `IncomingMedia.kt:105`:
     ```kotlin
     return roots.any { path == it || path.startsWith("$it/") }
     ```
     On Windows, `File.canonicalPath` uses `\` (`C:\Users\...\robolectric-...`), so `"$it/"` appends a forward slash `/` (`C:\Users\...\robolectric-.../`) and never matches `C:\Users\...\robolectric-...\shared_prefs\secrets.xml`. On Linux CI (`ubuntu-latest`) and Android, `canonicalPath` uses `/`, so it passes.

---

## 4. Verification Commands & Actual Results

| Command | Outcome | Scope / Notes |
| :--- | :--- | :--- |
| `.\gradlew.bat :shared-core:build` | **PASSED** | Compiles `:shared-core` (JDK 21) and runs `M3uParserTest`, `StreamModelsTest`, `AdultContentRulesTest`. |
| `.\gradlew.bat :app:assembleMobileDebug` | **PASSED** | Full Android `mobileDebug` APK build including `:shared-core` dependency. |
| `.\gradlew.bat :app:testMobileDebugUnitTest --tests "com.shintopc.cinova.stream.Live*" --tests "com.shintopc.cinova.stream.MagnetTitleTest" --tests "com.shintopc.cinova.online.AdultApiCostTest" --tests "com.shintopc.cinova.ui.home.PlayCountsAdultMarkTest"` | **PASSED** | All targeted migrated-component & adult-rule Android tests passed (`BUILD SUCCESSFUL`). |
| `.\gradlew.bat :app:testMobileDebugUnitTest --tests "com.shintopc.cinova.stream.*" --tests "com.shintopc.cinova.online.AdultApiCostTest" --tests "com.shintopc.cinova.ui.home.PlayCountsAdultMarkTest"` (prior run) | **221 / 222 PASSED** | Only failure: `IncomingMediaGuardTest.otherAppsCannotOpenOurPrivateFiles` (Windows `File.separator` issue in `IncomingMedia.kt:105`). |
