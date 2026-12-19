# CINOVA Web Application Test Report

## Summary

- **Branch**: `feat/local-web-app`
- **Build Validation**: `:app:assembleMobileRelease` succeeded (`BUILD SUCCESSFUL in 22m 36s`), producing `app/build/outputs/apk/mobile/release/app-mobile-release-unsigned.apk` (119M) with R8 minification and `lintVitalMobileRelease` passing.
- **Unit Tests**: All targeted unit test suites passed (`BUILD SUCCESSFUL in 23s`).

## Test Coverage Breakdown

### 1. Tested (Automated Unit Tests & Release Build)

| Area | Test / Command | Result |
| --- | --- | --- |
| PIN auth, session expiry, 5-attempt lockout, QR pair code, session invalidation, restricted CORS, LAN IP filtering | `com.shintopc.cinova.web.WebAuthManagerTest` | **Passed** |
| HLS `.m3u8` playlist/key URL rewriting, SRT → WebVTT conversion, ASS/SSA → WebVTT conversion | `com.shintopc.cinova.web.WebMediaProxyTest` | **Passed** |
| Pure-Kotlin QR matrix encoding (Versions 1–6) & capacity bounds | `com.shintopc.cinova.web.QrCodeGeneratorTest` | **Passed** |
| Settings search coverage for new `Category.WEB_SERVER` toggles | `com.shintopc.cinova.r17.SettingsSearchCoverageTest` | **Passed** |
| Settings catalog ordering, route validity, and search | `com.shintopc.cinova.ui.settings.SettingsCatalogTest` & `SettingsDiscoverabilityTest` | **Passed** |
| Release APK build, R8 shrinking, and `lintVitalMobileRelease` | `unset LD_PRELOAD && ./gradlew :app:assembleMobileRelease` | **Passed** |

### 2. Partially Tested

- **`RegexGuardTest`**: `WebMediaProxyKt` was added to `RegexWarmup.CLASSES` to prevent main-thread regex compilation; note that `RegexGuardTest` also had 3 pre-existing failures on `main` (`CastMediaProxy`, `AdultContent`, `RegionalReleases`) unrelated to this feature, and `noRegexIsCompiledPerCall` was not re-run in isolation after the `RegexWarmup` edit.
- **Robolectric tests (`BrowserFeaturesTest`, `PasteCookieAndPushScreenshotTest`)**: Failed in this Termux ARM64 environment due to `UnsatisfiedLinkError` loading Robolectric's native SQLite library (`NativeLibraries.java:-2`), unrelated to `com.shintopc.cinova.web`.

### 3. Untested (Requires Physical Android Device & LAN Browsers)

The following end-to-end scenarios require installing the APK on a physical Android phone connected to a local Wi-Fi network with Windows Chrome, Windows Edge, and/or a Smart TV browser:
- Live Foreground Service (`WebServerService`) persistence with phone screen off and Wi-Fi disconnect/reconnect IP changes.
- Simultaneous multi-client browser connections (2+ clients) in Windows Chrome, Windows Edge, and Smart TV browsers.
- Live movie/series search, provider stream resolution, `hls.js` / HTML5 `<video>` playback, and WebVTT subtitle rendering in real browsers.
- QR code scanning from a secondary device camera to auto-pair via `?pair=<code>`.
- Server stop/restart behavior and `"CINOVA Server Unavailable"` reconnection overlay in live browser sessions.
