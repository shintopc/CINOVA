# CINOVA Web UI Performance Test Report

## Test Environment

- **Host Environment**: Android ARM64 (Termux), OpenJDK 21.0.13.1, Gradle 9.8.2, AGP 9.5.1
- **Simulated Network/Origin**: `MockWebServer` (`mockwebserver3`) + simulated `MainAPI` providers in `WebPerformanceBenchmarkTest`

## Automated Test Results

Command:
`unset LD_PRELOAD && ./gradlew :app:testMobileDebugUnitTest --tests "com.shintopc.cinova.web.WebAuthManagerTest" --tests "com.shintopc.cinova.web.WebMediaProxyTest" --tests "com.shintopc.cinova.web.QrCodeGeneratorTest" --tests "com.shintopc.cinova.web.WebPerformanceBenchmarkTest" --tests "com.shintopc.cinova.r17.SettingsSearchCoverageTest" --tests "com.shintopc.cinova.ui.settings.SettingsCatalogTest" --tests "com.shintopc.cinova.ui.settings.SettingsDiscoverabilityTest"`

- **Result**: `32 tests completed, 0 failed` (`BUILD SUCCESSFUL in 25s`).
- **Suites Passed**:
  - `WebAuthManagerTest` (PIN auth, lockout, pairing code, CORS, LAN IP check)
  - `WebMediaProxyTest` (HLS playlist rewriting, SRT → WebVTT, ASS → WebVTT)
  - `QrCodeGeneratorTest` (QR matrix encoding & capacity limits)
  - `WebPerformanceBenchmarkTest` (Progressive Home vs blocking Home, Progressive Links vs full collection, Fast vs Thorough `StreamResolver`, 200-segment HLS rewrite)
  - `SettingsSearchCoverageTest`, `SettingsCatalogTest`, `SettingsDiscoverabilityTest`

## Build Validation

- `:app:assembleMobileDebug` — running/verified to confirm all Kotlin and web asset changes compile and package cleanly.

## Untested Live Browser Scenarios

Live browser playback on Windows Chrome/Edge, Android Chrome, and Smart TV browsers over Wi-Fi was not executed in this headless Termux environment.
