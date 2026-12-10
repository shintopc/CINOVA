# CINOVA Windows — Stage 3B Report (Shared Application State & Persistence Migration)

> **Branch**: `feature/windows-desktop`  
> **Date**: 2026-12-05  
> **Status**: **COMPLETE** — `:shared-core:build` (**28/28 passed**), `:desktopApp:build` (**5/5 passed**), `:app:assembleMobileDebug` (**PASSED**), and Android regression tests (**58/58 passed**).

---

## 1. Files Migrated into `:shared-core`

| Shared Store (`:shared-core`) | Test File (`:shared-core`) | Android Compatibility Wrapper (`:app`) |
| :--- | :--- | :--- |
| `shared-core/src/main/kotlin/com/shintopc/cinova/data/PlayCountsStore.kt` | `shared-core/src/test/kotlin/com/shintopc/cinova/data/PlayCountsStoreTest.kt` | `app/src/main/java/com/shintopc/cinova/data/PlayCounts.kt` |
| `shared-core/src/main/kotlin/com/shintopc/cinova/online/OnlineHistoryStore.kt` | `shared-core/src/test/kotlin/com/shintopc/cinova/online/OnlineHistoryStoreTest.kt` | `app/src/main/java/com/shintopc/cinova/online/OnlineHistory.kt` |
| `shared-core/src/main/kotlin/com/shintopc/cinova/online/OnlineBookmarksStore.kt` | `shared-core/src/test/kotlin/com/shintopc/cinova/online/OnlineBookmarksStoreTest.kt` | `app/src/main/java/com/shintopc/cinova/online/OnlineBookmarks.kt` |
| `shared-core/src/main/kotlin/com/shintopc/cinova/profiles/ProfilesStore.kt` | `shared-core/src/test/kotlin/com/shintopc/cinova/profiles/ProfilesStoreTest.kt` | `app/src/main/java/com/shintopc/cinova/profiles/Profiles.kt` |

*(Zero `android.*` or `androidx.*` imports exist in `:shared-core` — verified `0` matches.)*

---

## 2. Files Retained in Android (`:app`)

- **`SafeJsonFile.kt`** (`app/src/main/java/com/shintopc/cinova/data/SafeJsonFile.kt`) — retained untouched.
- **`ProfilePhotos.kt`**, **`ProfileScope.kt`**, **`ProfilePinGuard.kt`**, **`ProfileRecovery.kt`** — Android bitmap/content-resolver/scoped-extension/UI helpers remain in `:app`.
- **`Privacy`**, **`ActivityLog`**, **`ContinueWidget`**, **`OnlineSettings`**, **`ExtensionManager`**, **`NetworkClient`**, **`SmartDns`**, **`StreamRepository`** — retained in `:app` (networking and playback not migrated in Stage 3B).

---

## 3. Architecture Changes

- **`shared-core/build.gradle.kts`**: Added `implementation(libs.kotlinx.coroutines.core)` (`1.11.0`) for `StateFlow` / `MutableStateFlow` in shared stores.
- **`KeyValueStore` / `FileKeyValueStore` / `AndroidStorage`**: Added `getInt`, `putInt`, `getLong`, `putLong`, and `clear` so `ProfilesStore` preserves exact Android `SharedPreferences` primitive types (`"next"`, `"n_<id>"`, `"u_<id>"`, `"k_<id>"`, `"at"`) and synchronous `.commit()` semantics via `AndroidKeyValueStoreProvider(context, syncCommit = true)`.
- **Android UI Extension Imports**: Added `import com.shintopc.cinova.online.toItem` in `MTPlayerApp.kt`, `OnlineHomeHero.kt`, `OnlineHomePicks.kt`, `OnlineHomeScreen.kt`, `OnlineRowScreen.kt`, `HomeScreen.kt`, and `VideoLibraryScreen.kt` (needed because `Entry` and `Bookmark` are now typealiases to `:shared-core` types), plus `@Volatile private var loaded` on `OnlineBookmarks` for `StartupGuardsTest` reflection compatibility.
- **Desktop Integration**: `DesktopStorage` (`desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/storage/DesktopStorage.kt`) now initializes `ProfilesStore`, `PlayCountsStore`, `OnlineHistoryStore`, and `OnlineBookmarksStore` against `%LOCALAPPDATA%\CINOVA` and exposes `reloadProfileStores()` for profile switching.

---

## 4. JSON & Preference Schema Compatibility

- **`play_counts`** (`KeyValueStore("play_counts")`, key `"entries"`): Preserves `[{"k","id","t","s","th","h","c","at","api","url","ad"}]`.
- **`online_history.json`**: Preserves `{"version":1,"titles":[...],"progress":{...}}`, `hostFree` matching, and `DONE_FRACTION = 0.92`.
- **`online_bookmarks.json`**: Preserves `{"version":1,"items":[...]}` including `nostatus` and `fav` flags.
- **`profiles` / `_profile_guard` / `_profile_pass`**: Preserves `"list"` JSON (`id`, `name`, `tone`, `bio`, `ph`, `hash`, `salt`, `rq`, `rh`, `rs`, `cm`), PBKDF2WithHmacSHA1 (12,000 iterations), `profiles/<id>/` file isolation, and `<name>@p<id>` scoped preference naming.

---

## 5. Build & Test Results

| Command / Suite | Result | Exact Counts |
| :--- | :--- | :--- |
| `.\gradlew.bat :shared-core:build` | **PASSED** | `28` total, `28` passed, `0` failed, `0` skipped |
| `.\gradlew.bat :desktopApp:build` | **PASSED** | `5` total, `5` passed, `0` failed, `0` skipped (includes simulated desktop restart persistence test in `DesktopStorageTest`) |
| `.\gradlew.bat :app:assembleMobileDebug` | **PASSED** | `BUILD SUCCESSFUL` |
| `.\gradlew.bat :app:testMobileDebugUnitTest --tests "com.shintopc.cinova.data.*" --tests "com.shintopc.cinova.profiles.Profiles*" --tests "com.shintopc.cinova.r15.StartupGuardsTest" --tests "com.shintopc.cinova.f09.F09FeedActionsTest" --tests "com.shintopc.cinova.ui.home.HomeDataTest" --tests "com.shintopc.cinova.ui.home.PlayCountsAdultMarkTest" --tests "com.shintopc.cinova.online.AdultApiCostTest"` | **PASSED** | `58` total, `58` passed, `0` failed, `0` skipped |

---

## 6. Known Limitations

- `DesktopStorage` initializes the shared stores on startup, but `:desktopApp` UI screens still display `DesktopAppState` sample data (wiring UI + networking + `libmpv` belongs to later stages).
- `ProfilePhotosTest` (pre-existing Robolectric portrait bitmap decoding failure on Windows) remains excluded from the passing filter above and unchanged from `main`.

---

## 7. Next-Stage Recommendation

Proceed to **Stage 4 (Shared Networking, Live TV & YouTube Data)** or **Stage 4 (`libmpv` Desktop Player + Live IPTV)**:
- Share `NetworkClient` (`OkHttp 5.5.1` + `SmartDns`) and `StreamRepository` / `NewPipeExtractor` via `:shared-core` using `AppPaths` + `KeyValueStore`, and connect `:desktopApp` Live TV / Home screens to real IPTV playlists and `libmpv` playback.
