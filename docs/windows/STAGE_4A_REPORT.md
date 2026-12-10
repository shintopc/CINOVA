# CINOVA Windows — Stage 4A Report: Shared Networking Foundation

**Branch:** `feature/windows-desktop`  
**Status:** Implemented & Verified

---

## 1. Existing Android Networking Audit

Inspected the existing `:app` networking layer in `app/src/main/java/com/shintopc/cinova/network/` before introducing shared abstractions:

- **`NetworkClient.kt`**: Uses OkHttp `5.5.1` (`Dispatcher(maxRequests = 32/16, maxRequestsPerHost = 6/4)`, `ConnectionPool(10/6, 2m)`, `15s` connect timeout, `20s` read timeout). Configures `SmartDns`, `AppProxy`, `AutoBypassInterceptor`, and `SessionCookies`. Exposes `get(context)`, `noRedirects(context)`, and `SessionCookies`.
- **`SmartDns.kt`**: Custom `okhttp3.Dns` supporting DoH, fallback DNS, and auto mode. Coupled to Android via `Connectivity` and `NetworkSettings` (`Context` / `SharedPreferences`).
- **`AppProxy.kt`**: Configures HTTP/SOCKS proxy `ProxySelector` and `Authenticator` plus Android `WebView` `androidx.webkit.ProxyController` (coupled to `Looper`, `SecretBox`, `Context`).
- **`AutoBypassInterceptor.kt`**: Retries blocked `GET`/`HEAD` requests over `SmartDns`. Coupled to `android.util.Log`, `SmartDns`, `NetworkSettings`, and `Connectivity`.
- **`SessionCookies.kt`**: Pure OkHttp `Interceptor` inside `NetworkClient.kt` that captures `Set-Cookie` headers and merges stored cookies across redirects.

None of the existing `:app` networking classes were modified or migrated prematurely in Stage 4A; Android continues to use `NetworkClient`, `SmartDns`, `AppProxy`, `AutoBypassInterceptor`, and `SessionCookies` unchanged.

---

## 2. Shared Networking Foundation (`:shared-core`)

All new shared networking files reside under `shared-core/src/main/kotlin/com/shintopc/cinova/network/` with **0** `android.*`, `androidx.*`, or `com.google.android.*` imports:

| File | Purpose |
| --- | --- |
| `NetworkModels.kt` | `ProxyType`, `ProxyConfiguration`, `NetworkConfiguration`, `HttpMethod`, `HttpRequest`, `HttpResponse`, `NetworkError` (`HttpError`, `Timeout`, `ConnectionFailure`, `InvalidRequest`, `Cancelled`, `Unknown`), `NetworkResult`, and `NetworkResult.fold` extension |
| `CookieStore.kt` | `CookieStore` interface and pure-JVM `InMemoryCookieStore` (OkHttp `Interceptor`, merges cookies across redirects by host/path/secure/expires) |
| `HttpClientProvider.kt` | Platform-independent `HttpClientProvider` interface (`execute`, `getText`, `clearCookies`) |
| `OkHttpClientProvider.kt` | Pure-JVM OkHttp `5.5.1` implementation with `suspendCancellableCoroutine` cancellation, per-request timeout/redirect overrides, HTTP/SOCKS proxy + Basic auth support, `CoreLogger` logging, and `createDefaultHttpClientProvider(...)` factory |

---

## 3. Platform Integrations

### Android (`:app`)
- **`app/src/main/java/com/shintopc/cinova/network/AndroidHttpClientProvider.kt`**: Wraps `NetworkClient.get(context)` inside `OkHttpClientProvider` (with `SessionCookies` / existing `SmartDns` / `AppProxy` / `AutoBypassInterceptor` preserved intact).

### Windows Desktop (`:desktopApp`)
- **`desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/network/DesktopNetwork.kt`**: Initializes `HttpClientProvider` via `createDefaultHttpClientProvider(...)` (OkHttp `5.5.1` + `Dns.SYSTEM` + `DesktopStorage.logger`), keeping `:desktopApp` decoupled from direct `okhttp3` APIs.
- **`desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/Main.kt`**: Calls `DesktopNetwork.init()` after `DesktopStorage.init()`.

---

## 4. Build & Dependency Changes

- **`shared-core/build.gradle.kts`**: Added `implementation(libs.okhttp)`, `testImplementation(libs.kotlinx.coroutines.test)`, and `testImplementation(libs.okhttp.mockwebserver)`.
- **`desktopApp/build.gradle.kts`**: Added `testImplementation(libs.okhttp.mockwebserver)`.

---

## 5. Verification Results

Executed:
```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
d:\CINOVA\gradlew.bat -p d:\CINOVA :shared-core:build :desktopApp:build :app:assembleMobileDebug :app:testMobileDebugUnitTest --tests "com.shintopc.cinova.network.*" --tests "com.shintopc.cinova.g10.NetworkBlockedErrorTest"
```

| Check / Suite | Result | Details |
| --- | --- | --- |
| `:shared-core:build` | Passed | 11 test XML files: 38 tests, 38 passed, 0 failed, 0 skipped (includes 10 new `OkHttpClientProviderTest` MockWebServer tests) |
| `:desktopApp:build` | Passed | 3 test XML files: 6 tests, 6 passed, 0 failed, 0 skipped (includes `DesktopNetworkTest` MockWebServer test) |
| `:app:assembleMobileDebug` | Passed | APK assembled cleanly with `AndroidHttpClientProvider` |
| `:app:testMobileDebugUnitTest` (network + `NetworkBlockedErrorTest`) | 67 / 68 passed | `com.shintopc.cinova.network.*`: 66/66 passed; `NetworkBlockedErrorTest`: 1/2 passed (`aBlockedNetworkIsNotCalledAStorageProblem` failed on pre-existing stale brand string `"blocking yumeiro's internet"` vs `"blocking CINOVA's internet"`) |
| `shared-core` Android import scan | Passed | 0 `android.*` / `androidx.*` / `com.google.android.*` imports |

---

## 6. Known Limitations & Stage 4B Readiness

- **Desktop DNS & Proxy**: Windows Desktop currently uses `Dns.SYSTEM` and explicit `ProxyConfiguration`; `SmartDns` (DoH/fallback) and system proxy auto-detection are deferred until needed.
- **Persistent Cookies**: `InMemoryCookieStore` is session-scoped in memory; persistent cookie storage (using `KeyValueStore` / `SafeJsonStore`) can be layered on `CookieStore` in Stage 4B if needed.
- **Streaming / Large Downloads**: `HttpClientProvider` buffers response bodies as `ByteArray`/`String` for API, HTML, and playlist fetches; streaming download support can be added when media/catalog downloaders are migrated.
- **Stage 4B Ready**: `StreamRepository`, catalog scrapers, and remote playlist/M3U fetchers can now depend on `HttpClientProvider` in `:shared-core` and run identically on Android and Windows Desktop.
