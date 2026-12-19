# CINOVA Web UI Performance Audit

## 1. Existing Architecture & Request Flow

1. **Browser Web UI (`app/src/main/assets/web/app.js`)**: Single-page application communicating with `CinovaHttpServer` via REST (`/api/v1/*`) and WebSocket (`/api/v1/ws`).
2. **Android Embedded HTTP/WS Server (`CinovaHttpServer.kt`)**: `NanoWSD` server running on the phone's LAN IPv4 address, dispatching requests on `Dispatchers.IO`.
3. **Catalog & Extensions (`ExtensionManager`, `OnlineRepository`)**: `OnlineRepository.home(api)` fetches provider `mainPage` rows concurrently on `ExtensionGuard.dispatcher`, caching in memory (`CACHE_MS`) and disk (`DataCache`). `OnlineRepository.links(api, data)` emits `LinkEvent`s via `callbackFlow`.
4. **Playback Resolution & Proxy (`OnlinePlayback`, `StreamResolver`, `WebMediaProxy`, `NetworkClient`)**: `NetworkClient.get()` provides a shared `OkHttpClient` with `Dispatcher` caps (`maxRequests = 32` / `16` low-end, `maxRequestsPerHost = 6` / `4` low-end) and `ConnectionPool(10, 2 min)`. `WebMediaProxy` shares this pool via `.newBuilder()`.

## 2. Verified Bottlenecks & Root Causes

| Bottleneck | Root Cause in Source Code | Measured Impact |
| --- | --- | --- |
| **Blocking Home Loading** | `CinovaHttpServer.handleHome()` called `OnlineRepository.cachedHome(targetApi) ?: OnlineRepository.home(targetApi, force = false)` without using `onRows` or `feedHome()`, blocking the HTTP response until every row from the provider completed. | `660 ms` blocking vs `25 ms` to first row in `WebPerformanceBenchmarkTest` (and up to `25 s` timeout with slow real-world providers). |
| **Repeated `ensureLoaded` & Missing Stale-While-Revalidate** | `handleHome()` unconditionally called `ExtensionManager.ensureLoaded(context)` on every request and did not serve `OnlineRepository.feedHome()` stale disk cache while refreshing in the background. | Extra overhead on every Home load; blank page on cache miss. |
| **Rapid Provider Switch Race** | `app.js` `loadHome()` did not track a request sequence ID or cancel in-flight provider home jobs, allowing slow earlier responses to overwrite newer selections. | Stale rows could overwrite newly selected provider UI. |
| **Blocking Link Extraction** | `CinovaHttpServer.handleLinks()` collected the entire `OnlineRepository.links(api, data)` `Flow` (up to `25,000 ms`) before returning any stream link to the browser. | `760 ms` full collection vs `162 ms` to first link in benchmark (up to `25 s` with slow extractors). |
| **Unconditional Thorough Probing** | `CinovaHttpServer.handlePlaybackResolve()` always called `StreamResolver.resolve(context, req, thorough = true)`, triggering `StreamProbe.probe()` network requests even when `StreamResolver.isConfident(req)` was true. | `427 ms` thorough vs `6 ms` fast path against a 350 ms `MockWebServer` origin. |
| **Default `hls.js` Startup Buffer** | `app.js` initialized `new window.Hls({ enableWorker: true })` with default 30 s buffer targets and no `startFragPrefetch`. | Larger initial buffering on Android LAN host. |

## 3. Baseline Measurements (`WebPerformanceBenchmarkTest`)

- `HOME_BLOCKING_FULL`: `660 ms`
- `HOME_PROGRESSIVE_FIRST_ROW`: `25 ms`
- `LINKS_FIRST`: `162 ms`
- `LINKS_FULL`: `760 ms`
- `RESOLVER_FAST` (`thorough = false`, `isConfident = true`): `6 ms`
- `RESOLVER_THOROUGH` (`thorough = true`): `427 ms`
- `HLS_REWRITE_200_SEGMENTS`: `19.44 ms`
