# CINOVA Ecosystem Test Matrix

**Repository:** `https://github.com/shintopc/CINOVA`
**Branch / Commit:** `main` @ `d278a24` (+ local audit fixes & extension pop-up blocking)
**Validation Date:** 2026-12-11
**Environment:** Linux arm64 (Termux). Pure JVM unit tests and Kotlin/Android compilation executed locally; Robolectric tests requiring x86_64/glibc native SQLite (`NativeLibraries.java`) and physical-device/emulator `androidTest` suites could not execute in this environment.

## Status Legend
- **PASS**: Verified working via passing unit test or compilation + static verification.
- **PARTIAL**: Core integration works, with known gaps, unexecuted Robolectric/device tests, or documented limitations.
- **FAIL**: Confirmed test or compilation failure.
- **NOT TESTED**: Insufficient runtime evidence in this environment (e.g., requires live server/device).
- **UNSUPPORTED**: Intentionally not supported by the current integration.

---

## 1. Ecosystem Compatibility & Lifecycle Matrix

| Ecosystem | Format (Repo / Ext) | Discovery & Manifest Parse | Install / Add | Runtime Init & Registration | Enable / Disable | Search & Catalog | Details & Episodes | Streams & Subtitles | Removal & Persistence | Overall Status |
|---|---|---|---|---|---|---|---|---|---|---|
| **CloudStream** | `repo.json`, `plugins.json` / `.cs3` (DEX) | PASS (`ExtensionFormatsTest` / code verified) | PARTIAL (Robolectric blocked locally) | PASS (`PathClassLoader`, `APIHolder`) | PASS (`ExtensionManager`) | PASS (`OnlineRepository.search`, `SearchRankerTest`) | PASS (`OnlineRepository.load`) | PASS (`OnlinePlaybackTest`, `OnlineRepository.links`) | PARTIAL (unit/device tests exist, Robolectric blocked locally) | **PARTIAL** |
| **SkyStream** | `repo.json`, `mega_repo.json` / `.sky` (ZIP+JS) | PASS (`SkyStreamAdapterTest`, `EcosystemRegistryTest`) | PARTIAL (`SKYSTREAM_REPO` yes; lone `.sky` `notYet = true`) | PASS (`ScriptRuntime` QuickJS + `sky_runtime.js`) | PASS (`EcosystemRegistry`, `disabledRepos` fixed) | PASS (`SkyStreamProvider`) | PASS (`SkyStreamProvider.load`) | PASS (`MAGIC_PROXY_v1`, DRM/scheme filter) | PASS (`EcosystemRegistry` `removeRepo` & `disabledRepos` fixed) | **PARTIAL** |
| **Hikari** | `repo.json` / `.hiki` (DEX) | PASS (`HikariAdapterTest`, `SourceDirectoryTest`) | PASS (`UniversalAdd` `HIKARI_REPO` added) | PASS (`DexClassLoader`, `HikariProvider`) | PASS (`EcosystemRegistry` `disabledRepos` fixed) | PASS (`HikariAdapterTest`: catalog, search, error propagation) | PASS (`HikariAdapterTest`: movie & series) | PASS (`HikariAdapterTest`: M3U8/MAGNET/subs/scheme filter) | PASS (`EcosystemRegistry` `removeRepo` & `disabledRepos` fixed) | **PARTIAL** (DEX device load NOT TESTED) |
| **Vega** | Bare JSON array / `dist/*.js` | PASS (`EcosystemRegistryTest`) | PASS (`UniversalAdd` `VEGA_REPO` + flag check) | PASS (`ScriptRuntime` QuickJS) | PASS (`EcosystemRegistry` `disabledRepos` fixed) | PASS (`VegaProvider`) | PASS (`VegaProvider`) | PASS (`VegaAdapter.playable` DRM filter) | PASS (`EcosystemRegistry` `removeRepo` & `disabledRepos` fixed) | **PARTIAL** |
| **Nuvio** | `{scrapers}` / `scraper.js` | PASS (`NuvioAdapterTest`, `EcosystemRegistryTest`) | PASS (`UniversalAdd` `NUVIO_REPO`) | PASS (stream-only `NuvioStreams`; Node `require` check) | PASS (`NuvioStreams.ready` now checks `isRepoEnabled`) | UNSUPPORTED (stream-only) | UNSUPPORTED (stream-only) | PASS (`NuvioAdapterTest`, TMDB positional args, DRM/torrent filter) | PASS (`EcosystemRegistry` `removeRepo` & `disabledRepos` fixed) | **PARTIAL** |
| **Zangetsu** | `index.json` (`sources`) / `provider.js` | PASS (`ZangetsuAdapterTest`, `SourceDirectoryTest`) | PASS (`UniversalAdd` `ZANGETSU_REPO` added) | PASS (`ScriptRuntime` + `zangetsu_bridge`) | PASS (`EcosystemRegistry` `disabledRepos` fixed) | PASS (`ZangetsuProvider`, error propagation fixed) | PASS (`ZangetsuProvider`: movie/series type hint fixed) | PASS (DRM & safe scheme filters added) | PASS (`EcosystemRegistry` `removeRepo` & `disabledRepos` fixed) | **PARTIAL** (QuickJS fixture NOT TESTED) |
| **Stremio** | `manifest.json` (`stremio://`) | PASS (`StremioAddons`) | PASS (`UniversalAdd` `STREMIO`) | PASS (`StremioProvider` catalog + `StremioStreams` stream-only) | PASS (`StremioStreams.enabled` now checks `StremioAddons.enabled`) | PASS (`StremioProvider` searchable catalogs) | PASS (`StremioProvider.load`, `BridgeIdsTest`) | PARTIAL (`StremioStreamsTest` Robolectric blocked locally) | PASS (`StremioAddons.remove`) | **PARTIAL** |
| **Aniyomi** | `index.min.json`, `index.pb`, `repo.json` / `.apk` | PASS (`TachiyomiIndexTest`) | PARTIAL (Robolectric/APK device tests blocked locally) | PASS (`ChildFirstPathClassLoader`, `TachiyomiRuntime`) | PASS (`TachiyomiExtensions`) | PASS (`AniyomiProvider`) | PASS (`AniyomiProvider`) | PASS (`getHosterList` lib 16+ & `getVideoList`, subs) | PARTIAL (`.ext` cleanup verified in code) | **PARTIAL** |
| **Mihon / Tachiyomi** | `index.min.json`, `index.pb`, `repo.json` / `.apk` | PASS (`TachiyomiIndexTest`) | PARTIAL (Robolectric/APK device tests blocked locally) | PASS (`ChildFirstPathClassLoader`, `MemoStore`) | PASS (`TachiyomiExtensions`) | PASS (`MihonMangaProvider`) | PASS (`getMangaUpdate` lib 1.6, 60s chapter cache) | PASS (`getPageList`, `HttpSource.getImage`) | PARTIAL (`.ext` cleanup verified in code) | **PARTIAL** |
| **Mangayomi (JS)** | `index.json` (`sourceCodeLanguage == "1"`) / `.js` | PARTIAL (`JsSources` code verified) | PARTIAL (`DefaultExtension` check) | PASS (`JsEngine` QuickJS 64MB/20s/60s) | PASS (`JsSources.setAllEnabled`) | PASS (`JsVideoProvider`, `JsMangaProvider`) | PASS (`getDetail`) | PASS (`getVideoList`, `getPageList`, headers, subs) | PARTIAL (`JsSources.removeRepo`) | **PARTIAL** |
| **Jellyfin / Emby** | `/System/Info/Public` + token | PASS (`JellyfinClient`) | PASS (`HomeServers.add`, `SecretBox` token) | PASS (`JellyfinProvider`) | UNSUPPORTED (no per-server toggle; remove only) | PASS (`Items?searchTerm`) | PASS (`Shows/$id/Episodes`) | PASS (Original + Transcoded HLS, VTT subs) | PASS (`HomeServers.remove`) | **PARTIAL** (live server NOT TESTED) |
| **Plex** | `<MediaContainer>` + PIN / `X-Plex-Token` | PASS (`PlexClient`) | PASS (`HomeServers.add`, `SecretBox` token) | PASS (`PlexProvider`) | UNSUPPORTED (no per-server toggle; remove only) | PASS (`/hubs/search`) | PASS (`allLeaves`) | PASS (Original + Transcoded HLS, subs) | PASS (`HomeServers.remove`) | **PARTIAL** (live server NOT TESTED) |
| **DLNA** | SSDP `MediaServer:1` + SOAP | PASS (`DlnaTree.parse`, `controlFrom` code verified) | NOT TESTED (live SSDP) | PASS (`TreeProvider`) | UNSUPPORTED (remove only) | PASS (BFS depth 4, max 150 dirs) | PASS (folders as series, videos as eps) | PASS (DIDL-Lite `res` + sidecar subs) | PASS (`HomeServers.remove`) | **NOT TESTED** |
| **SMB** | `smb://host/share` (`smbj`) | PASS (`BridgeIdsTest`) | NOT TESTED (live SMB) | PASS (`TreeProvider` + `SmbProxy`) | UNSUPPORTED (remove only) | PASS (BFS) | PASS (folders/files) | PASS (`SmbProxy` HTTP 206 ranged `NanoHTTPD`) | PASS (`HomeServers.remove`) | **NOT TESTED** |
| **WebDAV** | HTTP(S) `PROPFIND` | PASS (`WebDavTree.parse` code verified) | NOT TESTED (live WebDAV) | PASS (`TreeProvider`) | UNSUPPORTED (remove only) | PASS (BFS) | PASS (folders/files) | PASS (Basic auth headers + sidecar subs) | PASS (`HomeServers.remove`) | **NOT TESTED** |
| **YouTube / YT Music** | NewPipeExtractor + Innertube | PASS | PASS (anonymous / `YtAccount` cookies) | PASS (`YouTube`, `YtMusicApi`) | N/A (built-in) | PASS (`YtDiscovery`) | PASS (`YouTubeStreams`) | PASS (DASH/HLS + 403 `StreamRefreshers`) | N/A | **PARTIAL** (live network NOT TESTED) |
| **IPTV / Live TV** | M3U / M3U Plus | PASS (`M3uParser`) | PASS (`PlaylistStore`, `PlaylistMarket`) | PASS (`LiveChannelFeed`, `StreamRepository`) | PASS (`PinnedPlaylists`) | PASS (`LiveFind`) | N/A | PASS (`#EXTVLCOPT`, `#KODIPROP`, pipe headers) | PASS (`PlaylistStore`) | **PARTIAL** |
| **LNReader (Novels)** | `plugins.min.json` / QuickJS `.js` | PASS (`NovelSources`) | PASS (`NovelSources`) | PASS (`NovelEngine` QuickJS) | PASS (`NovelSources`) | PASS (`NovelSources`) | PASS (chapters) | N/A (text reader) | PASS (`ProfileScope.NOVEL_*`) | **PARTIAL** |

---

## 2. Targeted Unit Test & Compilation Results (Post-Fix)

| Suite / Task | Result | Notes |
|---|---|---|
| `compileMobileDebugKotlin` | **PASS** | Compiled cleanly with all ecosystem, search, diagnostics, and pop-up fixes. |
| `compileTvDebugKotlin` | **PASS** | Compiled cleanly for TV flavor (`minSdk 24`). |
| `compileMobileDebugAndroidTestKotlin` | **FAIL (Pre-existing)** | Failed in unrelated `FinalCoverageDeviceTest.kt` (`EQUALIZER`, `MIX`) and `HomeNavigationDeviceTest.kt` (`INBOX`). |
| `HikariAdapterTest` | **PASS** | New suite: manifest parsing, catalog/search/meta/episodes/streams, unsafe scheme filtering, error propagation. |
| `ZangetsuAdapterTest` | **PASS** | New suite: `index.json` parsing, `BRIDGE_JS` contract, `FeatureFlags.Flag.SCRIPTS_ZANGETSU`. |
| `EcosystemRegistryTest` | **PASS** | Fixed stale `adapters.keys` assertion (`HIKARI` & `ZANGETSU` added). |
| `NuvioAdapterTest` | **PASS** | Fixed stale `"Yumeiro"` → `"CINOVA"` assertion. |
| `SourceHubAndDiagnosticsTest` | **PASS** | New suite: `SourceHub.ecosystemOf` rename survival & `remove()` cleanup, `SearchDiagnostics.statusOf`, `disabledRepos` round-trip, `UniversalAdd.sniff` for Hikari/Zangetsu. |
| `SkyStreamAdapterTest` | **PASS** | Existing suite verified passing. |
| `SearchRankerTest` & `SearchJoinTest` | **PASS** | Existing suites verified passing. |
| `OnlinePlaybackTest` | **PASS** | Existing suite verified passing. |
| `ExtensionPopupsTest`, `ExtHoldWhileTypingTest`, `PluginNotificationsTest` | **PASS** | Updated for `Mode.BLOCK_ALL` and non-critical toast suppression. |
| `BridgeIdsTest`, `TachiyomiIndexTest`, `SourceDirectoryTest` | **PASS** | Existing suites verified passing. |
| Full `testMobileDebugUnitTest` (baseline) | **PARTIAL (Env)** | 2257 ran, 1183 failed: 1173 due to Robolectric `UnsatisfiedLinkError at NativeLibraries.java:-2` on Linux arm64 Termux; 10 non-Robolectric failures in baseline (2 fixed by this audit: `NuvioAdapterTest:90`, `EcosystemRegistryTest:75`; remaining 8 pre-existing in `RemindersTest`, `RegexGuardTest`, `SourceMarketTest`). |
