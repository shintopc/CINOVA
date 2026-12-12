# CINOVA Web UI Performance Optimizations

## Changes Implemented

1. **Progressive Home Loading & Stale-While-Revalidate (`CinovaHttpServer.kt`, `app.js`)**:
   - `GET /api/v1/home?progressive=true` now skips `ExtensionManager.ensureLoaded(context)` when `ExtensionManager.state.value.ready` is already true.
   - Uses `OnlineRepository.feedHome(targetApi)` to return fresh or stale disk-cached rows immediately alongside `providers`, `continueWatching`, and `watchlist`.
   - When live refresh is needed (`force`, cache miss, or `OnlineRepository.takeStaleHome()`), `CinovaHttpServer` returns immediately with `loading: true` and runs `OnlineRepository.home(..., onRows = ...)` in a cancellable `homeJob`, streaming `home_rows` and `home_done` over `/api/v1/ws`.
   - `app.js` tracks `homeFetchSeq` and `homeRequestId` + `activeProvider` to discard stale responses during rapid provider switching.

2. **Progressive Link Discovery (`CinovaHttpServer.kt`, `app.js`)**:
   - Added WebSocket `links` / `cancel_links` commands in `CinovaWebSocket` that collect `OnlineRepository.links(api, data)` and push deduplicated, sorted `links_update` snapshots as each `LinkEvent.Link` arrives, while updating `linkCache` immediately so users can start playback without waiting for slow extractors.
   - Kept `GET /api/v1/links` intact as a REST fallback.

3. **Two-Stage Stream Resolution (`CinovaHttpServer.kt`)**:
   - Stage A (Fast): When `StreamResolver.isConfident(req)` is true, calls `StreamResolver.resolve(context, req, thorough = false)`, skipping unnecessary `StreamProbe.probe()` roundtrips (`6 ms` vs `427 ms`).
   - Stage B (Thorough Fallback): Automatically falls back to `thorough = true` if `isConfident(req)` is false or if Stage A returns `Resolution.Failed` or `Resolution.NeedsBrowser`.

4. **Player & Proxy Instrumentation (`WebPerfMonitor.kt`, `WebMediaProxy.kt`, `app.js`)**:
   - Added `WebPerfMonitor` and `GET /api/v1/perf` for server-side stage timing (`home_cache_lookup`, `home_first_row`, `home_live_full`, `links_first`, `links_full`, `stream_resolve_fast`, `stream_resolve_thorough`, `proxy_upstream_headers`).
   - Tuned `hls.js` in `app.js` (`maxBufferLength: 15`, `maxMaxBufferLength: 30`, `startFragPrefetch: true`) and added browser-side playback stage timing (`window.__cinovaPerf`).

## Remaining Limitations

- Live end-to-end browser playback timings (Windows Chrome/Edge, Android Chrome, Smart TV) were not executed in this Termux environment and remain to be measured on a physical LAN setup.
- HLS `.m3u8` rewriting (`19.44 ms` for 200 segments) is already fast and was left untouched to preserve full compatibility with AES-128 `#EXT-X-KEY` and relative URI resolution.
