# CINOVA Web API Specification (`/api/v1`)

All API routes are served by `CinovaHttpServer` over HTTP/1.1 and WebSocket on the Android phone's LAN IP (`http://<lan-ip>:<port>`).

## Security & Error Model

- **Authentication**: All endpoints except `/api/v1/health`, `/api/v1/auth/login`, and `/api/v1/auth/pair` require a valid session token via `Authorization: Bearer <token>` (or `?token=<token>` for `<video>`, `<track>`, `<img>`, and WebSocket upgrades).
- **CORS**: Restricted to the active server's own LAN origin (`http://<lan-ip>:<port>`). Non-local client IPs are rejected with `403 NON_LOCAL_CLIENT`.
- **Error Envelope**:
```json
{
  "error": {
    "code": "ERROR_CODE",
    "message": "Human-readable description",
    "details": {}
  }
}
```

## Authentication Endpoints

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/api/v1/health` | Returns `{ ok, app, version, apiVersion, requirePin, authenticated, host, port }`. |
| `POST` | `/api/v1/auth/login` | Body `{ "pin": "123456" }`. Returns `{ token, expiresAt, expiresInSec, profile }` or `401`/`429`. |
| `POST` | `/api/v1/auth/pair` | Body `{ "code": "<pairingCode>" }` from QR URL. Exchanges for a session token. |
| `POST` | `/api/v1/auth/logout` | Revokes the current session token. |
| `GET` | `/api/v1/auth/session` | Validates current session and returns `{ valid, expiresAt, activeClients, serverUrl }`. |

## Catalog, Search & Playback Endpoints

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/api/v1/home` | Optional `?provider=<name>&refresh=true`. Returns `providers`, `continueWatching`, `watchlist`, and `rows`. |
| `GET` | `/api/v1/home/page` | Pagination via `?api=...&pageName=...&pageData=...&page=2`. |
| `GET` | `/api/v1/search` | Multi-provider search `?q=<query>&api=<optional>`. Uses `OnlineRepository.search` + `SearchRanker.rank`. |
| `GET` | `/api/v1/detail` | Full metadata via `?api=...&url=...` (`OnlineRepository.load` + `TitleFacts.load` + bookmark + history). |
| `GET` | `/api/v1/links` | Collects & sorts provider stream links and WebVTT-proxied subtitles (`?api=...&data=...`). |
| `POST` | `/api/v1/playback/resolve` | Body `{ api, data, title, linkIndex, poster }`. Resolves via `StreamResolver` and returns `{ playable, proxyUrl, format, mimeType, drmProtected, unsupportedReason, subtitles }`. |

## Media Proxy Endpoints

| Method | Path | Description |
| --- | --- | --- |
| `GET`/`HEAD` | `/api/v1/proxy/stream/{token}` | Proxies progressive video (with `Range` / `206 Partial Content`) and rewrites HLS `.m3u8` playlists/keys. |
| `GET` | `/api/v1/proxy/subtitle/{token}` | Serves subtitles converted to `text/vtt; charset=utf-8` (supports VTT, SRT, ASS/SSA). |
| `GET` | `/api/v1/proxy/image/{token}` | Proxies poster/backdrop images requiring upstream headers. |
| `GET`/`HEAD` | `/api/v1/proxy/local/{id}` | Streams local `MediaStore` video by ID with `Range` support (when enabled). |

## User Data, Profiles, Extensions & Settings

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/api/v1/watchlist` | Lists `OnlineBookmarks` items. |
| `POST` | `/api/v1/watchlist/toggle` | Body `{ api, url, name, posterUrl, type, action: "watchLater"|"favorite"|"status", status? }`. |
| `DELETE` | `/api/v1/watchlist` | Removes item (`?api=...&url=...`). |
| `GET` | `/api/v1/history` | Lists `OnlineHistory` entries for the active profile. |
| `POST` | `/api/v1/history/progress` | Records playback position (`positionMs`, `durationMs`, `episodeData`, `episodeLabel`). |
| `DELETE` | `/api/v1/history` | Removes an entry (`?api=...&url=...`) or clears all (`?all=true`). |
| `GET` | `/api/v1/profiles` | Lists profiles and `currentId`. |
| `POST` | `/api/v1/profiles/select` | Body `{ id, pin? }`. Switches active profile (enforcing `Profiles.checkPin`). |
| `GET` | `/api/v1/library` | Lists local `MediaStore` videos from `OfflineMediaRepository`. |
| `GET` | `/api/v1/extensions` | Lists installed CloudStream extensions, repos, `EcosystemRegistry` entries, and capability flags. |
| `POST` | `/api/v1/extensions/toggle` | Body `{ key, enabled }`. Enables/disables an extension. |
| `POST` | `/api/v1/extensions/sync` | Syncs CloudStream extension repositories. |
| `POST` | `/api/v1/extensions/repos` | Body `{ url }`. Adds a CloudStream repository. |
| `DELETE` | `/api/v1/extensions/repos` | Removes a repository (`?url=...`). |
| `GET` / `PATCH` | `/api/v1/settings` | Reads/updates safe web-compatible playback settings (`subtitleLang`, `skipIntro`, `autoSkip`, `adult`). |

## WebSocket (`/api/v1/ws?token=<token>`)

- **Server → Client events**:
  - `connected`: `{ serverUrl, activeClients }`
  - `server_stopping`: `{ reason }` (sent before server shutdown)
  - `session_revoked`: `{}` (sent when sessions are cleared from Android Settings)
  - `search_update`: `{ query, api, error, items }` (live ranked results per provider)
  - `search_done`: `{ query }`
- **Client → Server messages**:
  - `{ "type": "ping" }` → `{ "type": "pong" }`
  - `{ "type": "search", "query": "...", "api": "...", "token": "..." }`
  - `{ "type": "cancel_search" }`
