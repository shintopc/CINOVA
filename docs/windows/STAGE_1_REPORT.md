# CINOVA Windows — Stage 1 Report (`:shared-core` Bootstrap)

> **Branch**: `feature/windows-desktop`  
> **Date**: 2026-12-05  
> **Status**: `:shared-core:build` **PASSED**; `:app:assembleMobileDebug` **PASSED**; `:app:testMobileDebugUnitTest` (filtered) **221/222 PASSED** (1 pre-existing Windows Robolectric path failure in `IncomingMediaGuardTest`).

---

## 1. Files Moved and Original Locations

| New Location (`:shared-core`) | Original Location (`:app`) | Refactoring Applied |
| :--- | :--- | :--- |
| `shared-core/src/main/kotlin/com/shintopc/cinova/stream/StreamModels.kt` | `app/src/main/java/com/shintopc/cinova/stream/StreamModels.kt` | Replaced `androidx.media3.common.MimeTypes` constants with string literals and `android.net.Uri` with `java.net.URI` + path fallback; made `magnetName(url)` public for cross-module test access. |
| `shared-core/src/main/kotlin/com/shintopc/cinova/stream/M3uParser.kt` | `app/src/main/java/com/shintopc/cinova/stream/M3uParser.kt` | Moved unchanged (already pure Kotlin + `org.json.JSONObject` + `java.net.URI`). |
| `shared-core/src/main/kotlin/com/shintopc/cinova/stream/LiveCountry.kt` | `app/src/main/java/com/shintopc/cinova/stream/LiveCountry.kt` | Moved unchanged (pure Kotlin + `java.util.Locale`). |
| `shared-core/src/main/kotlin/com/shintopc/cinova/stream/LiveChannelFeed.kt` | `app/src/main/java/com/shintopc/cinova/stream/LiveChannelFeed.kt` | Removed `androidx.compose.runtime.Immutable` annotations. |
| `shared-core/src/main/kotlin/com/shintopc/cinova/stream/LiveFind.kt` | `app/src/main/java/com/shintopc/cinova/stream/LiveFind.kt` | Removed `androidx.compose.runtime.Immutable` annotation. |
| `shared-core/src/main/kotlin/com/shintopc/cinova/online/AdultContentRules.kt` | Extracted from `app/src/main/java/com/shintopc/cinova/online/AdultContent.kt` | Extracted pure keyword regex, `STURDYFISHSTICK_REPO`, `isAdultType`, `isAdultText`, `dropNsfw`, and `isNsfwRepo`. |

---

## 2. Files Not Migrated and Why

1. **`SafeJsonFile.kt`** (`app/src/main/java/com/shintopc/cinova/data/SafeJsonFile.kt`):
   - **Reason**: Calls `android.util.Log.w(TAG, line)` at line 71 (`log()`). Per Stage 1 rules, it was left in `:app` untouched so Android persistence and logging remain unaltered.
   - **Stage 2 Design**: Introduce a lightweight `CoreLogger` interface (or `((String, String) -> Unit)` / SLF4J) and `AppPaths(dataDir: File, cacheDir: File)` + `KeyValueStore` abstraction in `:shared-core` before moving `SafeJsonFile` and JSON-backed stores (`OnlineHistory`, `OnlineBookmarks`, `PlayCounts`, `Profiles`).
2. **`AdultContent.kt`** (`app/src/main/java/com/shintopc/cinova/online/AdultContent.kt`):
   - **Reason**: Depends on `com.lagradost.cloudstream3.TvType`, `Profiles`, `ExtensionManager`, `OnlineHistory`, and `OnlineSettings`. Retained in `:app` as a thin wrapper delegating pure rules to `AdultContentRules`.

---

## 3. Dependencies Introduced

- **`settings.gradle.kts`**: Added `include(":shared-core")`.
- **`gradle/libs.versions.toml`**:
  - Added plugin `kotlin-jvm = { id = "org.jetbrains.kotlin.jvm", version.ref = "kotlin" }` (reusing existing `kotlin = "2.4.21"`).
  - Added library `org-json = { group = "org.json", name = "json", version = "20240303" }`.
- **`build.gradle.kts`** (root): Added `alias(libs.plugins.kotlin.jvm) apply false`.
- **`shared-core/build.gradle.kts`**:
  - `jvmToolchain(21)`
  - `compileOnly(libs.org.json)` (avoids duplicate `org.json` classes with Android's `android.jar` in `:app`)
  - `testImplementation(libs.junit)` and `testImplementation(libs.org.json)`

---

## 4. Android Changes

- **`app/build.gradle.kts`**: Added `implementation(project(":shared-core"))`.
- **`app/src/main/java/com/shintopc/cinova/online/AdultContent.kt`**: Delegated `STURDYFISHSTICK_REPO`, `hasAdultKeyword`, `isAdultType`, `isAdultText`, `dropNsfw`, and `isNsfwRepo` to `AdultContentRules` while preserving the full `AdultContent` public API.
- **`app/src/main/java/com/shintopc/cinova/stream/StreamMediaFactory.kt`**: Extracted `val keys = request?.clearKeys?.takeIf { it.isNotBlank() }` into a local `val` to satisfy Kotlin's cross-module smart-cast rule on `StreamRequest.clearKeys` (no Media3 behavior change).

---

## 5. Tests Executed and Results

### `:shared-core:test` (New Pure-JVM Unit Tests)
- `shared-core/src/test/kotlin/com/shintopc/cinova/stream/M3uParserTest.kt` (empty/whitespace playlists, full metadata + DRM + `tvg-language` + headers, malformed/unsupported schemes, HLS detection & `M3uWriter` round-trip)
- `shared-core/src/test/kotlin/com/shintopc/cinova/stream/StreamModelsTest.kt` (JSON round-trip, invalid JSON safety, format detection, `looksLikeM3uPlaylist`, `guessTitle`, `magnetName`)
- `shared-core/src/test/kotlin/com/shintopc/cinova/online/AdultContentRulesTest.kt` (keyword matching without false positives, `isAdultType`, `dropNsfw`, `isNsfwRepo`)
- **Result**: **All passed** (`:shared-core:test` + `:shared-core:build` exited `0`).

### `:app:testMobileDebugUnitTest` (Filtered Existing Android Suite)
Command:
```powershell
.\gradlew.bat :app:testMobileDebugUnitTest --tests "com.shintopc.cinova.stream.*" --tests "com.shintopc.cinova.online.AdultApiCostTest" --tests "com.shintopc.cinova.ui.home.PlayCountsAdultMarkTest"
```
- **Result**: `222 tests completed, 1 failed`
  - **Passed (221)**: All `M3uParser`, `LiveChannelFeed`, `LiveCountry`, `LiveCountryChips`, `LiveFind`, `LiveSlow`, `MagnetTitleTest`, `AdultApiCostTest`, `PlayCountsAdultMarkTest`, etc.
  - **Failed (1)**: `IncomingMediaGuardTest > otherAppsCannotOpenOurPrivateFiles` (`IncomingMediaGuardTest.kt:26`) — pre-existing Windows-host Robolectric path mismatch on `File(ctx.filesDir, "../shared_prefs/secrets.xml")`, unrelated to `:shared-core`.

---

## 6. Build Results

| Command | Result |
| :--- | :--- |
| `gradlew.bat :shared-core:build` | **PASSED** (`BUILD SUCCESSFUL`) |
| `gradlew.bat :app:assembleMobileDebug` | **PASSED** (`BUILD SUCCESSFUL`) |
| `gradlew.bat :app:testMobileDebugUnitTest --tests "com.shintopc.cinova.stream.*" --tests "com.shintopc.cinova.online.AdultApiCostTest" --tests "com.shintopc.cinova.ui.home.PlayCountsAdultMarkTest"` | **221/222 passed** (1 pre-existing Windows Robolectric path failure in `IncomingMediaGuardTest`) |

---

## 7. Regressions or Unresolved Issues

- **Zero regressions** from `:shared-core` migration.
- `IncomingMediaGuardTest.otherAppsCannotOpenOurPrivateFiles` fails under Robolectric on Windows hosts (unrelated to Stage 1 changes).

---

## 8. Recommended Next Stage

Proceed to **Stage 2**: Introduce `AppPaths`, `KeyValueStore`, and `CoreLogger` abstractions in `:shared-core` so `SafeJsonFile`, `NetworkClient` / `SmartDns`, `Profiles`, `PlayCounts`, `OnlineHistory`, `OnlineBookmarks`, `StreamRepository`, and `NewPipeDownloader` can be shared cleanly without `android.content.Context`.
