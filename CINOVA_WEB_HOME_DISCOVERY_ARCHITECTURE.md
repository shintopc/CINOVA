# CINOVA Web Hybrid TMDB Discovery Home Architecture

## Core Principle

**TMDB discovers the content. CINOVA extensions find the streams. CINOVA Player plays them.**

## 15-Section Home Order

`GET /api/v1/tmdb/home` + WebSocket `tmdb_section` / `tmdb_home_done` render the Home Page in this exact order:

1. **Continue Watching** (`OnlineHistory`)
2. **Watchlist** (`OnlineBookmarks`)
3. **Trending Movies** (`trending_movies`)
4. **Popular Movies** (`popular_movies`)
5. **Latest English Movies** (`latest_en`, `with_original_language=en`)
6. **Latest Hindi Movies** (`latest_hi`, `with_original_language=hi`, `region=IN`)
7. **Latest Malayalam Movies** (`latest_ml`, `with_original_language=ml`, `region=IN`)
8. **Latest Tamil Movies** (`latest_ta`, `with_original_language=ta`, `region=IN`)
9. **Now Playing** (`now_playing`)
10. **Upcoming Movies** (`upcoming`)
11. **Top Rated Movies** (`top_rated`)
12. **Popular TV Shows** (`popular_tv`)
13. **Trending TV Shows** (`trending_tv`)
14. **Popular Anime & Animation** (`popular_anime`, `with_genres=16`)
15. **Browse by Genre** (TMDB `/genre/movie/list` chips opening the interactive Genres view)

## Progressive Loading & Caching

- Initial HTTP response (`/api/v1/tmdb/home`) returns `continueWatching`, `watchlist`, `sections` metadata, and `cachedSections` immediately (without blocking on live TMDB network calls).
- Remaining sections are fetched sequentially/progressively in a cancellable `tmdbHomeJob` coroutine on `CinovaHttpServer` and pushed over `/api/v1/ws` (`tmdb_section`), with REST fallback when WebSocket is disconnected.
- `TmdbDiscoveryService` caches responses in memory + `DataCache` (`tmdb_web` namespace) with stale-while-revalidate (`30 min` fresh, `24 h` stale) and coalesces concurrent identical requests via `inflight` `CompletableDeferred`.

## On-Demand Source Discovery Flow

1. User opens a TMDB item (`openTmdbDetail`) and clicks **Find Sources / Play** (or selects a TV episode).
2. Web UI sends `{ type: "find_sources", title, originalTitle, year, mediaType, season, episode }` over `/api/v1/ws`.
3. `WebSourceMatcher` searches enabled CINOVA extensions (`ExtensionManager` + `SourceHub`, prioritized by `YumeiroCatalog.Ranking`), scores matches by title/originalTitle/year/type, loads `OnlineDetail` + `selectPlayData`, and streams deduplicated `OnlineRepository.links` progressively (`sources_update` / `sources_done`).
4. Selecting any stream calls `POST /api/v1/playback/resolve` (two-stage `StreamResolver`) and plays via `WebMediaProxy` + `openVideoPlayer`.
5. Existing extension-provider Home browsing remains preserved under the **Sources** sidebar tab (`loadExtensionHome`).
