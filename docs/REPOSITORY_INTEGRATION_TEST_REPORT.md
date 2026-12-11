# Repository Integration Test Report

## 1. Gradle Test & Build Execution
Command executed:
```bash
./gradlew -Pandroid.aapt2FromMavenOverride=/data/user/0/ai.antigem/files/usr/bin/aapt2 \
  :app:testMobileDebugUnitTest \
    --tests "com.shintopc.cinova.sources.directory.SourceDirectoryTest" \
    --tests "com.shintopc.cinova.sources.BridgeIdsTest" \
    --tests "com.shintopc.cinova.ui.settings.SettingsDiscoverabilityTest" \
    --tests "com.shintopc.cinova.ui.settings.SettingsCatalogTest" \
  :app:testTvDebugUnitTest \
    --tests "com.shintopc.cinova.sources.directory.SourceDirectoryTest" \
  :app:assembleMobileDebug :app:assembleTvDebug
```

## 2. Results

| Target / Suite | Result | Notes |
|---|---|---|
| `:app:testMobileDebugUnitTest` (`SourceDirectoryTest`) | **PASSED** (7/7 tests, 0 failures, 0 skipped) | Covers URL security, directory JSON parsing/filtering/sorting, manifest classification (including rejecting Hikari/Zangetsu as `UNSUPPORTED`), `MySourcesStore` round-trip, `seedRepos` deduplication/security/language validation, and `refs/heads/` deduplication. |
| `:app:testMobileDebugUnitTest` (`BridgeIdsTest`, `SettingsDiscoverabilityTest`, `SettingsCatalogTest`) | **PASSED** | All tests passed after final edit. |
| `:app:testTvDebugUnitTest` (`SourceDirectoryTest`) | **PASSED** (7/7 tests, 0 failures, 0 skipped) | Verified TV flavor parity. |
| `:app:assembleMobileDebug` | **PASSED** (`BUILD SUCCESSFUL`) | Mobile debug APK built cleanly. |
| `:app:assembleTvDebug` | **PASSED** (`BUILD SUCCESSFUL`) | Android TV debug APK built cleanly. |

## 3. Outstanding Issues / Environment Notes
- Full unfiltered `./gradlew testMobileDebugUnitTest` was not run as a single pass because Robolectric tests using `@GraphicsMode(Mode.NATIVE)` (e.g. `SourcesHubPartsTest`, `DeveloperModeTest`) fail on this Termux/Android host with `UnsatisfiedLinkError` in `NativeLibraries`; CI (`ubuntu-latest`) runs the full suite.
- Pre-existing `SourceMarketTest` and `UniversalAddFormatsTest` had failures when tested earlier in this environment.
