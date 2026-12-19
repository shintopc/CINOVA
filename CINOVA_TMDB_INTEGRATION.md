# CINOVA TMDB Integration

## Credential & Security Policy

- **Host-Only Credentials**: TMDB credentials (`tmdbApiKey` / `TMDB_API_KEY` in `BuildConfig`, or user-provided key/token in `OnlineSettings.tmdbKey` stored encrypted via Android Keystore) never leave the Android device and are never sent to browser JavaScript.
- **v3 & v4 Support**: `TmdbDiscoveryService` automatically detects v4 Read Access Tokens (JWTs containing `.` → `Authorization: Bearer ...`) and v3 API keys (`?api_key=...`).
- **Attribution**: The Web UI footer displays `"This product uses the TMDB API but is not endorsed or certified by TMDB."`

## Endpoints Bridged (`/api/v1/tmdb/*`)

| Endpoint | TMDB Upstream | Purpose |
| --- | --- | --- |
| `GET /api/v1/tmdb/home` | Multiple (progressive via WS) | Initial Continue Watching, Watchlist, cached sections, and progressive section stream |
| `GET /api/v1/tmdb/section` | `/trending/*`, `/movie/*`, `/tv/*`, `/discover/*` | View All / pagination for any of the 12 TMDB sections |
| `GET /api/v1/tmdb/genres` | `/genre/movie/list`, `/genre/tv/list` | Dynamic TMDB genre list |
| `GET /api/v1/tmdb/discover` | `/discover/movie`, `/discover/tv` | Genre, language (`all`, `en`, `hi`, `ml`, `ta`), year, rating, and sort filtering |
| `GET /api/v1/tmdb/search` | `/search/multi`, `/search/movie`, `/search/tv` | Metadata search with language & genre filters |
| `GET /api/v1/tmdb/detail` | `/movie/{id}`, `/tv/{id}` | Full metadata, cast, genres, seasons, recommendations |
| `GET /api/v1/tmdb/season` | `/tv/{id}/season/{n}` | Season episode list for TV episode selection |

## Language-Specific Filtering

Latest English (`en`), Hindi (`hi`), Malayalam (`ml`), and Tamil (`ta`) sections filter strictly by `with_original_language` and `primary_release_date.desc` (with `region=IN` for `hi`/`ml`/`ta`), ensuring translated titles are never misclassified as original-language releases.
