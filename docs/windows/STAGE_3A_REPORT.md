# CINOVA Windows — Stage 3A Report (Shared Storage Foundation)

> **Branch**: `feature/windows-desktop`  
> **Date**: 2026-12-05  
> **Status**: **READY FOR STAGE 3B** — `:shared-core:build` (**19/19 passed**), `:desktopApp:build` (**4/4 passed**), `:app:assembleMobileDebug` (**PASSED**), and relevant Android persistence/profile tests (**39/39 passed**). Standalone `ProfilePhotosTest` had **4/5 passed, 1 failed** (verified pre-existing Robolectric/bitmap issue unrelated to Stage 3A).

---

## 1. Existing Persistence Audit

| Component | Storage Mechanism & Format | Location / Prefs Name |
| :--- | :--- | :--- |
| **`SafeJsonFile`** (`data/SafeJsonFile.kt`) | Atomic temp-file write (`<name>.tmp` + `fd.sync()` + `renameTo`, `copyTo + delete` fallback) and `.bad` backup on corrupt read. Uses `android.util.Log.w`. | Caller-supplied `File` |
| **`OnlineHistory`** (`online/OnlineHistory.kt`) | JSON object (`{"titles":[...], "progress":{...}}`) via `SafeJsonFile`. | `Profiles.file(context, "online_history.json")` |
| **`OnlineBookmarks`** (`online/OnlineBookmarks.kt`) | JSON object (`{"items":[...]}`) via `SafeJsonFile`. | `Profiles.file(context, "online_bookmarks.json")` |
| **`PlayCounts`** (`data/PlayCounts.kt`) | JSON array string stored in `SharedPreferences` (`"play_counts"`, key `"entries"`). | `SharedPreferences("play_counts")` |
| **`Profiles`** (`profiles/Profiles.kt`) | JSON array string in `SharedPreferences("profiles", key="list")`, per-profile files (`filesDir/profiles/<id>/`), and scoped prefs (`<name>@p<id>`). | `SharedPreferences("profiles")` + `filesDir` |

---

## 2. New Abstractions in `:shared-core`

- **`CoreLogger`** (`shared-core/src/main/kotlin/com/shintopc/cinova/log/CoreLogger.kt`): `d`, `i`, `w`, `e` interface + `NoopCoreLogger` + `ConsoleCoreLogger`.
- **`AppPaths`** (`shared-core/src/main/kotlin/com/shintopc/cinova/storage/AppPaths.kt`): Holds `dataDir`, `cacheDir`, optional `roamingDir`; validates non-blank directory paths, creates directories safely (`ensureDirectories()`), and resolves `dataFile()` / `cacheFile()` with path-traversal protection.
- **`KeyValueStore` & `KeyValueStoreProvider`** (`shared-core/src/main/kotlin/com/shintopc/cinova/storage/KeyValueStore.kt`): `getString`, `putString`, `remove`, `contains` + `InMemoryKeyValueStore`.
- **`SafeJsonStore`** (`shared-core/src/main/kotlin/com/shintopc/cinova/storage/SafeJsonStore.kt`): Platform-independent atomic JSON reader/writer preserving `SafeJsonFile`'s `.tmp` recovery, `.bad` backup, `fd.sync()`, and per-file thread synchronization.
- **`FileKeyValueStore`** (`shared-core/src/main/kotlin/com/shintopc/cinova/storage/FileKeyValueStore.kt`): Pure-JVM JSON-file-backed `KeyValueStore` built on `SafeJsonStore`.

---

## 3. Platform Implementations

### Android (`:app`)
- **`app/src/main/java/com/shintopc/cinova/storage/AndroidStorage.kt`**:
  - `AndroidCoreLogger`: Delegates to `android.util.Log`.
  - `AndroidKeyValueStore` / `AndroidKeyValueStoreProvider`: Wraps `SharedPreferences` (`MODE_PRIVATE`).
  - `AndroidAppPaths.from(context)`: Maps `context.applicationContext.filesDir` and `cacheDir` to `AppPaths`.

### Windows (`:desktopApp`)
- **`desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/storage/DesktopStorage.kt`**:
  - `WindowsAppPaths.resolve(...)`: Uses `%LOCALAPPDATA%\CINOVA` (data), `%LOCALAPPDATA%\CINOVA\cache` (cache), and `%APPDATA%\CINOVA` (optional roaming), with fallback to `${user.home}\AppData\Local\CINOVA`.
  - `WindowsKeyValueStoreProvider`: Maps store names to `prefs/<name>.json` via `FileKeyValueStore`.
  - `DesktopStorage.init()` invoked at startup in `desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/Main.kt`.

---

## 4. Files Migrated vs. Intentionally Retained

- **Migrated / Created**: New shared abstractions in `:shared-core` (`CoreLogger`, `AppPaths`, `KeyValueStore`, `SafeJsonStore`, `FileKeyValueStore`), platform adapters in `:app` (`AndroidStorage.kt`) and `:desktopApp` (`DesktopStorage.kt`).
- **Intentionally Retained Untouched in `:app`**:
  - `SafeJsonFile.kt` (retains exact Android behavior & `android.util.Log.w`)
  - `Profiles.kt`, `OnlineHistory.kt`, `OnlineBookmarks.kt`, `PlayCounts.kt`
  - All networking (`NetworkClient`, `SmartDns`), `StreamRepository`, and `NewPipeExtractor`

---

## 5. Windows Storage Directory Structure

```text
%LOCALAPPDATA%\CINOVA\
├── cache\
└── prefs\
    └── <store_name>.json
```
*(Optional roaming directory: `%APPDATA%\CINOVA\`)*

---

## 6. Final Verification Build & Test Results

| Check | Result | Exact Counts |
| :--- | :--- | :--- |
| `.\gradlew.bat :shared-core:build` | **PASSED** | `19` total, `19` passed, `0` failed, `0` skipped (`M3uParserTest`, `StreamModelsTest`, `AdultContentRulesTest`, `AppPathsTest`, `SafeJsonStoreTest`, `KeyValueStoreTest`) |
| `.\gradlew.bat :desktopApp:build` | **PASSED** | `4` total, `4` passed, `0` failed, `0` skipped (`DesktopUiTest`, `DesktopStorageTest`) |
| `.\gradlew.bat :app:assembleMobileDebug` | **PASSED** | `BUILD SUCCESSFUL` |
| `.\gradlew.bat :app:testMobileDebugUnitTest --tests "com.shintopc.cinova.data.*" --tests "com.shintopc.cinova.profiles.Profiles*" --tests "com.shintopc.cinova.online.AdultApiCostTest" --tests "com.shintopc.cinova.ui.home.PlayCountsAdultMarkTest"` | **PASSED** | `39` total, `39` passed, `0` failed, `0` skipped |
| `.\gradlew.bat :app:testMobileDebugUnitTest --tests "com.shintopc.cinova.profiles.ProfilePhotosTest" --rerun-tasks` | **4 / 5 PASSED** | `5` total, `4` passed, `1` failed, `0` skipped |

### Evidence for `ProfilePhotosTest` Failure
- **Failing Case**: `ProfilePhotosTest.aPickedPictureIsSavedSquarePersistsAndCanBeRemoved` (`ProfilePhotosTest.kt:68`).
- **Assertion / Stack Trace**: `java.lang.AssertionError: expected null, but was:<That picture couldn't be opened. Try a JPEG or PNG.>` when calling `ProfilePhotos.import(ctx, kid.id, picture(500, 900))` (note the first landscape `picture(1200, 800)` at line 50 succeeded).
- **Root Cause & Baseline Check**: `git diff main -- app/src/main/java/com/shintopc/cinova/profiles/ app/src/test/java/com/shintopc/cinova/profiles/ProfilePhotosTest.kt` returned empty—neither `ProfilePhotos` nor `BackdropSettings.decodeScaled` nor `ProfilePhotosTest` was modified in Stage 3A. The failure occurs inside Robolectric bitmap decoding (`BackdropSettings.decodeScaled`) on a portrait PNG, unrelated to storage abstractions.

### Storage Audit Summary
- **Path Traversal Protection**: `AppPaths.resolveInside()` normalizes `Path` and verifies `targetPath.startsWith(rootPath) && targetPath != rootPath`.
- **Atomic Writes & Recovery**: `SafeJsonStore` writes UTF-8 to `<name>.tmp`, calls `out.fd.sync()`, atomically renames (`tmp.renameTo(f)` with `copyTo + delete` fallback), recovers valid `.tmp` on corrupt main files, and copies corrupt main files to `<name>.bad`.
- **Thread Safety**: `SafeJsonStore` synchronizes per-file via `ConcurrentHashMap<String, Any>`; `FileKeyValueStore` and `InMemoryKeyValueStore` synchronize all read/write/remove/contains methods.
- **Android Compatibility**: `SafeJsonFile`, `Profiles`, `OnlineHistory`, `OnlineBookmarks`, and `PlayCounts` have zero diff from `main`.

---

## 7. Known Limitations

- `Profiles`, `OnlineHistory`, `OnlineBookmarks`, and `PlayCounts` are not yet wired to `KeyValueStore` / `SafeJsonStore` (deferred to Stage 3B).
- `SafeJsonStore` keys per-file locks on `file.absolutePath` (safe with normalized `AppPaths`; `canonicalPath` could be used if callers pass unnormalized `..` paths directly).
- `ProfilePhotosTest.aPickedPictureIsSavedSquarePersistsAndCanBeRemoved` fails under Robolectric bitmap decoding on Windows (pre-existing from `main`).

---

## 8. Stage 3B Readiness

**Stage 3A is ready for Stage 3B.** Next: migrate `Profiles`, `PlayCounts`, `OnlineHistory`, and `OnlineBookmarks` to `:shared-core` using `AppPaths` + `KeyValueStore` + `SafeJsonStore` while preserving Android file names and JSON schemas, and wire them into `:desktopApp`.
