# CINOVA Home UI 2.0 — Regression & Validation Report (`REGRESSION_TEST_REPORT.md`)

## Compilation & Unit/Robolectric Validation (Executed After Final Edit)
- **Mobile Debug Kotlin Compilation:** `./gradlew :app:compileMobileDebugKotlin` — **PASSED**
- **TV Debug Kotlin Compilation:** `./gradlew :app:compileTvDebugKotlin` — **PASSED**
- **Unit & Robolectric Test Compilation:** `:app:compileMobileDebugUnitTestKotlin` — **PASSED**
- **Test Execution:** `./gradlew :app:testMobileDebugUnitTest --tests "com.shintopc.cinova.ui.screens.home.v2.*"` (8 tests run, 4 passed, 4 failed):
  - **`HomeLayoutSpecTest` (4/4 PASSED):**
    - `windowSizeClass_matchesExpectedBreakpoints`
    - `largeWindowWithoutTvMode_staysTabletNotTv`
    - `tvMode_usesTvDeviceCategoryRegardlessOfWidth`
    - `compactPhone_usesMobileCategoryAndCompactHeightAdaptation`
  - **`HomeUiV2Test` (4/4 compiled; failed at runtime on Termux `aarch64` host with `java.lang.UnsatisfiedLinkError at NativeLibraries.java:-2`):**
    - Robolectric's native runtime (`NativeLibraries`) cannot load on an Android/Termux `aarch64` host. These tests should be run on a standard Linux/macOS/Windows CI runner (e.g. GitHub Actions).

## Instrumented Device Tests (Not Executed Here — Requires Connected Emulator/Device)
- `HomeNavigationDeviceTest`
- `HomeTraceDeviceTest`
- `SheetFocusTvDeviceTest`
- `TvBug5ReproDeviceTest`
