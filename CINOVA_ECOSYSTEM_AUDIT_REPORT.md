# CINOVA Comprehensive Ecosystem Audit Report

## 1. Repository & Commit Information
- **Repository:** `https://github.com/shintopc/CINOVA`
- **Branch:** `main`
- **HEAD Commit:** `d278a24` (`feat: expand repository directory, Hikari/Zangetsu runtimes, Explore genres, and category-wise install (v1.2.0)`)
- **Uncommitted Working Tree Changes Preserved:** Extension pop-up `BLOCK_ALL` mode and Settings → Privacy & security UI (`ExtensionPopups.kt`, `ExtensionWindowWatch.kt`, `PluginNotifications.kt`, `ExtensionPopupsCard.kt`, `PrivacyTrackingBackup.kt`, `SettingsCatalog.kt`, `SettingsScreen.kt`) plus the fixes implemented during this audit.

---

## 2. Complete Ecosystem Inventory
CINOVA integrates **18+ content ecosystems** across video, anime, manga, novels, audio, live TV, and personal media servers:
1. **CloudStream** (`.cs3` DEX plugins via `ExtensionManager` & `PluginManager`)
2. **SkyStream** (`.sky` ZIP+JS plugins via `SkyStreamAdapter` + `ScriptRuntime` QuickJS + `sky_runtime.js`)
3. **Hikari** (`.hiki` DEX packages via `HikariAdapter` + `DexClassLoader` + `HikariProvider`)
4. **Vega** (multi-file JS providers via `VegaAdapter` + `ScriptRuntime`)
5. **Nuvio** (`scraper.js` stream-only scrapers via `NuvioAdapter` / `NuvioStreams`)
6. **Zangetsu** (`provider.js` via `ZangetsuAdapter` + `zangetsu_bridge` + `ScriptRuntime`)
7. **Stremio** (`manifest.json` catalog add-ons via `StremioProvider` and stream-only add-ons via `StremioStreams`)
8. **Aniyomi** (`.apk` DEX loaded read-only via `TachiyomiExtensions` + `AniyomiProvider`)
9. **Mihon / Tachiyomi** (`.apk` DEX loaded read-only via `TachiyomiExtensions` + `MihonMangaProvider` + `MemoStore`)
10. **Mangayomi (JS)** (`DefaultExtension` JS via `JsSources` + `JsEngine` QuickJS + `JsVideoProvider` / `JsMangaProvider`)
11. **Jellyfin & Emby** (`HomeServers` + `JellyfinProvider`, `SecretBox` token storage)
12. **Plex** (`HomeServers` + `PlexProvider`, PIN OAuth / `X-Plex-Token`)
13. **DLNA** (`DlnaTree` SSDP + SOAP ContentDirectory + `TreeProvider`)
14. **SMB** (`SmbTree` via `smbj` + loopback `NanoHTTPD` `SmbProxy` + `TreeProvider`)
15. **WebDAV** (`WebDavTree` `PROPFIND` + Basic Auth + `TreeProvider`)
16. **YouTube & YouTube Music** (NewPipeExtractor + Innertube + `YouTubeAudioDataSource` + `StreamRefreshers`)
17. **IPTV / Live TV** (`M3uParser`, `PlaylistStore`, `PlaylistMarket`, `LiveChannelFeed`)
18. **LNReader (Novels)** (`NovelSources`, `NovelEngine` QuickJS) & **Yumix** (`YumixFeed` unified feed)

> **Documentation Drift Found:** `docs/REPOSITORY_AUDIT_BEFORE.md`, `docs/REPOSITORY_AUDIT_AFTER.md`, and `docs/REPOSITORY_COMPATIBILITY_REPORT.md` still claim Hikari and Zangetsu are `INCOMPATIBLE` / `UNSUPPORTED`, whereas `HikariAdapter` and `ZangetsuAdapter` are implemented, registered in `EcosystemRegistry.adapters`, and enabled by default in `FeatureFlags`.

---

## 3. Architecture Overview
- **CloudStream Core:** `ExtensionManager` manages `.cs3` plugins (`filesDir/extensions/state.json`), progressive startup (`StartupSpeed`), `ExtensionSpeed` telemetry, and `APIHolder.allProviders`.
- **Unified Bridge (`SourceHub`):** All non-CloudStream video providers publish `MainAPI` instances to `SourceHub.publishVideo(bridge, ecosystem, apis)`; manga providers publish `MangaProvider` instances via `publishManga`. `ExtensionManager.providers()` merges enabled CloudStream providers with `SourceHub.providers()`.
- **Script Ecosystem Registry (`EcosystemRegistry`):** Manages `VEGA`, `NUVIO`, `SKYSTREAM`, `HIKARI`, and `ZANGETSU` repositories and plugins in `filesDir/scripts/registry.json` with `ProfileScope` isolation and SHA-256 integrity checks (`intact()`).
- **QuickJS Sandbox (`ScriptRuntime`):** Runs Vega, Nuvio, SkyStream, and Zangetsu JS with 48 MB memory cap (32 MB on TV/low-end), 25 s call budget, 30-request cap, private-network blocking (`JsBridge`), and `KvStore`.

---

## 4. Provider Lifecycle
`Repository Discovery / UniversalAdd` → `RepoFormats.parse` → `EcosystemRegistry.addRepo` / `ExtensionManager` / `TachiyomiExtensions` / `StremioAddons` → `Download & SHA-256 / Signature Verification` → `ProfileScope.claim` → `Runtime Init (DEX / QuickJS)` → `SourceHub.publishVideo` → `ExtensionManager.providers()`.

---

## 5. Movie Search Execution Flow
`OnlineSearchScreen` (450 ms debounce, `SearchJoin.plan` incremental provider joining) → `OnlineRepository.search` (`channelFlow` on `Dispatchers.IO`, `ExtensionSpeed.order`, `HeatGuard.limited` concurrency permits, `SEARCH_TIMEOUT = 25s` or `ExtensionSpeed.searchTimeoutMs` adaptive timeout, 10 min memory + 1 h disk `DataCache`, 2 min `searchFails` cache) → `SearchDiagnostics.record` → `SearchRanker.rank` (normalized exact/prefix/substring/token scoring, per-provider key dedup, cross-source `groupKey` counting) → progressive `LazyVerticalGrid` rendering.

---

## 6. Stream Aggregation Execution Flow
`OnlineSession.resolve` → `StreamAddons.withAddons(detail, episode, OnlineRepository.links(provider, data))` → concurrent `StreamAddons.merge` combining main provider `loadLinks`, `NuvioStreams` (TMDB ID + `mediaType` + `season` + `episode`), and `StremioStreams` (IMDb `tt...` ID, `tt...:season:episode` for series) → `OnlineRepository.sortLinks` (dedup by URL, preferred audio language, max quality, rank, HLS/DASH) → `GatherCap.enough` → `OnlinePlayback.request` → `IncomingMedia.open` → `VideoPlayerModal` (`StreamMediaFactory` / Media3 ExoPlayer) with `OnlineSession.failover` on fatal error.

---

## 7. Confirmed Bugs Found & Fixes Implemented

### High Severity
1. **`EcosystemRegistry` lost `disabledRepos` on restart & leaked plugins on `removeRepo` (`EcosystemRegistry.kt`):**
   - *Bug:* `ensureLoaded()` and `merged()` omitted `saved.disabledRepos` / `s.disabledRepos`, silently re-enabling all disabled script repos on restart. `removeRepo()` left installed plugins and files orphaned.
   - *Fix:* Preserved `disabledRepos` in `ensureLoaded()` and `merged()`, updated `removeRepo()` to release/clean up plugins belonging to the removed repo and republish, and logged `adapter.prepare()` failures.
2. **`SourceHub.ecosystemOf()` misattributed renamed providers (`SourceHub.kt`):**
   - *Bug:* `ExtensionManager.uniqueNames()` mutates `api.name` on collisions, causing `ecosystems[api.name]` to miss and fall back to `Ecosystem.CLOUDSTREAM`. `remove(bridge)` also never cleaned up `ecosystems`.
   - *Fix:* Added `IdentityHashMap<MainAPI, Ecosystem>` (`ecosystemsByInstance`) alongside name lookup and cleaned up entries on `publishVideo` / `remove`.
3. **`NuvioStreams.ready()` ignored `disabledRepos` (`NuvioAdapter.kt`):**
   - *Bug:* Disabling a Nuvio repository did not stop `NuvioStreams` from executing its scrapers.
   - *Fix:* Filtered `NuvioStreams.ready()` by `EcosystemRegistry.isRepoEnabled(it.repoUrl)`.
4. **`StremioStreams.enabled()` ignored `StremioAddons.enabled` (`StremioStreams.kt`):**
   - *Bug:* Turning off Stremio add-ons via `StremioAddons.setAllEnabled(false)` did not stop stream-only Stremio add-ons.
   - *Fix:* Added `StremioAddons.enabled.value` check to `StremioStreams.enabled()`.
5. **Hikari & Zangetsu silent error swallowing & missing safety checks (`HikariAdapter.kt`, `ZangetsuAdapter.kt`):**
   - *Bug:* `HikariMainApiBridge` and `ZangetsuProvider` swallowed all exceptions (including `CancellationException`) into empty lists or dummy `MovieLoadResponse` objects. `ZangetsuProvider` also lacked DRM/scheme filtering and misclassified 1-episode series as `TvType.Movie`.
   - *Fix:* Removed silent `runCatching` fallbacks so errors propagate to `OnlineRepository` / `OnlineErrors`, added HTTP/HTTPS/magnet scheme validation and subtitle scheme filtering, added DRM key filtering in `ZangetsuProvider.loadLinks`, and honored `type` hints for 1-episode series.
6. **`UniversalAdd` missing Hikari/Zangetsu & ecosystem flag checks (`UniversalAdd.kt`):**
   - *Bug:* `UniversalAdd` did not sniff or route Hikari (`repo.json` with `plugins`) or Zangetsu (`index.json` with `sources`) repositories, and `notYet` omitted `SCRIPTS_VEGA`, `SCRIPTS_HIKARI`, and `SCRIPTS_ZANGETSU`.
   - *Fix:* Added `HIKARI_REPO` and `ZANGETSU_REPO` detection/routing and unified feature-flag checks in `Kind.notYet`.
7. **`OnlineSearchScreen` progressive UI gate, missing global retry & orphaned jobs (`OnlineSearchScreen.kt`):**
   - *Bug:* `!engine.ready -> PosterGridSkeleton` blocked the entire search UI until every extension finished loading; no Retry button appeared when `filter == null` and all providers failed; `SearchJoin.plan` drops did not cancel in-flight search jobs.
   - *Fix:* Gated skeleton on `!engine.ready && providers.isEmpty()`, added a global Retry `StateMessage` when all providers fail, and tracked/cancelled per-provider `Job`s on `step.drop`.
8. **`OnlineSession.addSubtitle` `videoId` collision (`OnlineSession.kt`):**
   - *Bug:* `addSubtitle()` reused the exact same `videoId`, preventing `VideoPlayerModal` (`remember(video.id)`) from re-binding media with the new subtitle.
   - *Fix:* Appended `:sub${updated.size}` via `idSuffix` in `playCurrent()`.

### Medium Severity
9. **Search & Provider Diagnostics (`SearchDiagnostics.kt`, `OnlineRepository.kt`, `DeveloperOptionsScreen.kt`):**
   - Implemented privacy-safe `SearchDiagnostics` (tracks provider, ecosystem, duration, result count, timeout, error, cache hit, cancellation; never stores queries or credentials), wired into `OnlineRepository.search`, and surfaced script ecosystem problems + recent search telemetry in `DeveloperOptionsScreen` (`DeveloperTools`).
10. **Stale Unit Tests Fixed (`NuvioAdapterTest.kt`, `EcosystemRegistryTest.kt`):**
    - Fixed `"Yumeiro"` → `"CINOVA"` in `NuvioAdapterTest.kt:90` and updated `EcosystemRegistryTest.kt:75` to include `HIKARI` and `ZANGETSU`.
11. **GitHub Actions Workflows Fixed (`.github/workflows/review-apk.yml`, `ftl-gate.yml`):**
    - Fixed `review-apk.yml` secret mismatch (`CINOVA_KEYSTORE_BASE64 || MT_KEYSTORE_BASE64`) and duplicate `MT_KEYSTORE_PASSWORD` key in `env:`.
    - Fixed `ftl-gate.yml` doc comment (`CINOVA_GCP_PROJECT` → `CINOVA_FIREBASE_PROJECT`).

---

## 8. Tests Added & Executed
- **Added:**
  - `app/src/test/java/com/shintopc/cinova/sources/ecosystem/HikariAdapterTest.kt`
  - `app/src/test/java/com/shintopc/cinova/sources/ecosystem/ZangetsuAdapterTest.kt`
  - `app/src/test/java/com/shintopc/cinova/online/SourceHubAndDiagnosticsTest.kt`
- **Executed:**
  - `compileTvDebugKotlin`: **PASS**
  - `compileMobileDebugKotlin`: **PASS**
  - Targeted `testMobileDebugUnitTest` (15 test classes including all new & fixed suites): **PASS**
  - `compileMobileDebugAndroidTestKotlin`: **FAIL (pre-existing)** in `FinalCoverageDeviceTest.kt` (`EQUALIZER`/`MIX`) and `HomeNavigationDeviceTest.kt` (`INBOX`).
  - Baseline full `testMobileDebugUnitTest`: 2257 ran, 1183 failed (1173 Robolectric `UnsatisfiedLinkError` on arm64 Termux; 8 pre-existing non-Robolectric failures in `RemindersTest`, `RegexGuardTest`, `SourceMarketTest`).

---

## 9. Remaining Limitations & Recommendations
1. **Robolectric & Device Tests:** Run `./gradlew testMobileDebugUnitTest` and instrumentation tests on an x86_64 Linux CI runner / Android emulator to verify Robolectric suites (`StreamAddonsMergeTest`, `StremioStreamsTest`, `PromoCardWaitsTest`) and DEX/QuickJS device tests.
2. **Pre-existing `androidTest` Compilation:** Update `FinalCoverageDeviceTest.kt` and `HomeNavigationDeviceTest.kt` for the current `Home` navigation/tab enums.
3. **`DeveloperMode.kt` Fallback PIN:** `FALLBACK_PIN_SALT` / `FALLBACK_PIN_HASH` remain in `DeveloperMode.kt` (preserved per Phase 12 instruction not to alter PIN/activation logic); review if strict `NOT_CONFIGURED` behavior is desired when `CINOVA_DEV_PIN` is unset.
4. **`UniversalAdd` `.sky` Single File:** `Kind.SKY_PLUGIN` remains `notYet = true` because lone `.sky` files have no repository URL for updates.
5. **`release.yml` Non-Blocking Unit Tests:** Consider removing the non-failing `|| true` / warning-only behavior on unit test failures in `.github/workflows/release.yml` once CI runners are green.
