# CINOVA Web Application Architecture

## Overview

CINOVA Web is a local-network web application hosted **exclusively by the CINOVA Android application**. Windows PCs, laptops, tablets, and Smart TV browsers on the same Wi-Fi/LAN connect directly to the Android phone's embedded HTTP/WebSocket server (`CinovaHttpServer`). No Windows server, TV server, cloud relay, or internet tunneling is used.

## Embedded Server Choice: NanoHTTPD + NanoWSD

After inspecting `gradle/libs.versions.toml` and `app/build.gradle.kts`, `org.nanohttpd:nanohttpd:2.3.1` was already present in CINOVA's dependency graph (used by `WatchTogether`, `SmbTree`, and `HttpServer`). Adding `org.nanohttpd:nanohttpd-websocket:2.3.1` (~30 KB) rather than Ktor CIO avoids adding several megabytes of transitive dependencies and preserves compatibility with both `mobile` (`minSdk = 28`) and `tv` (`minSdk = 24`) flavors.

## Component Map (`com.shintopc.cinova.web`)

| Component | Responsibility |
| --- | --- |
| `WebServerSettings` | Persists port (`8080` default), auto-fallback port, PIN requirement, 6-digit PIN, session TTL (`480` min default), and local library sharing toggle in `cinova_web_server` SharedPreferences. |
| `WebNetworkMonitor` | Detects the phone's site-local IPv4 LAN address (`wlan*`, `eth*`, `ap*`) via `ConnectivityManager` + `NetworkInterface` and emits changes via `StateFlow<InetAddress?>` so the server rebinds on Wi-Fi reconnect or IP change. |
| `WebAuthManager` | Handles 6-digit PIN authentication, QR one-time pairing codes, IP-based lockout (5 failures → 60s), 256-bit `SecureRandom` session tokens, expiration, revocation, restricted CORS, and LAN-only client IP checks. |
| `CinovaHttpServer` | `NanoWSD` server bound exclusively to the detected LAN IPv4 interface. Serves static SPA assets from `assets/web/`, versioned `/api/v1/*` REST endpoints, and `/api/v1/ws` WebSocket events. |
| `WebMediaProxy` | Proxies remote streams, rewrites HLS `.m3u8` playlists/keys to keep custom `Referer`/`Origin`/`User-Agent`/`Cookie` headers on the Android host, converts SRT/ASS subtitles to WebVTT, proxies header-protected images, and serves local `MediaStore` videos with HTTP `Range` support. |
| `WebServerService` | Android `ForegroundService` (`foregroundServiceType="dataSync"`) with a persistent notification, Stop action, `WifiLock`, and `WakeLock` for reliable operation when backgrounded or screen-off. |
| `WebServerManager` | Coordinates `WebServerService`, `WebNetworkMonitor`, `WebAuthManager`, and `CinovaHttpServer` lifecycle and exposes `StateFlow<WebServerManager.State>` to `WebServerSettingsCard`. |
| `QrCodeGenerator` | Pure-Kotlin ISO/IEC 18004 QR encoder (Versions 1–6) generating a scannable pairing QR bitmap without external QR libraries. |

## Reused Existing CINOVA Services

All business logic is reused directly without duplication in JavaScript:
- **Catalog, Search & Metadata**: `OnlineRepository`, `SearchRanker`, `TitleFacts`
- **Extensions & Ecosystems**: `ExtensionManager`, `EcosystemRegistry`, `SourceHub`
- **User Data & Profiles**: `OnlineBookmarks`, `OnlineHistory`, `Profiles`, `OnlineSettings`
- **Stream Resolution & Local Media**: `OnlinePlayback`, `StreamResolver`, `OfflineMediaRepository`, `NetworkClient`

## Lifecycle & Network Resilience

1. **Start**: User enables **Local Web Server** in **Settings → System → Web server**. `WebServerManager` starts `WebServerService` as a foreground service, acquires `WifiLock` and `WakeLock`, binds `CinovaHttpServer` to `<lan-ip>:<port>`, and displays the URL + QR code + PIN.
2. **Wi-Fi / IP Change**: `WebNetworkMonitor` notifies `WebServerManager`. On disconnect, the socket closes cleanly while `WebServerService` waits; on reconnect or IP change, `CinovaHttpServer` automatically rebinds to the new LAN IPv4 address.
3. **Stop / App Exit**: `CinovaHttpServer.shutdownCleanly()` broadcasts `server_stopping` over WebSocket, `WebAuthManager.invalidateAll()` revokes all session tokens, `WebMediaProxy.clear()` clears stream tokens, and locks are released. Connected browsers display a `"CINOVA Server Unavailable"` banner and poll `/api/v1/health` for reconnection.
