# CINOVA Web Hybrid TMDB Discovery Test Report

## Automated Unit & Integration Tests

Command:
`unset LD_PRELOAD && ./gradlew :app:testMobileDebugUnitTest --tests "com.shintopc.cinova.web.TmdbDiscoveryServiceTest" --tests "com.shintopc.cinova.web.WebSourceMatcherTest" --tests "com.shintopc.cinova.web.WebAuthManagerTest" --tests "com.shintopc.cinova.web.WebMediaProxyTest" --tests "com.shintopc.cinova.web.QrCodeGeneratorTest" --tests "com.shintopc.cinova.web.WebPerformanceBenchmarkTest" --tests "com.shintopc.cinova.r17.SettingsSearchCoverageTest" --tests "com.shintopc.cinova.ui.settings.SettingsCatalogTest" --tests "com.shintopc.cinova.ui.settings.SettingsDiscoverabilityTest"`

- **Result**: `40 tests completed, 0 failed` (`BUILD SUCCESSFUL in 34s`).

### Coverage Breakdown

- **`TmdbDiscoveryServiceTest`**:
  - Verified `with_original_language` filtering (`en`, `hi`, `ml`, `ta`).
  - Verified graceful handling of missing posters (`poster_path: null`) and empty release dates.
  - Verified genre discovery filters (`with_genres`, `with_original_language`, `first_air_date_year`, `vote_average.gte`, `sort_by`, `page`, `hasNext`).
  - Verified memory cache hit & concurrent request coalescing (`server.requestCount == 1`).
  - Verified HTTP `401` (`TMDB_UNAUTHORIZED`) and `429` (`TMDB_RATE_LIMITED`) error mapping.
- **`WebSourceMatcherTest`**:
  - Verified movie title + year + type scoring (`scoreCandidate`).
  - Verified exact TV season & episode selection (`selectPlayData`).
  - Verified progressive source discovery (`discoverSources`) and URL deduplication.
- **Regression Suites**:
  - `WebAuthManagerTest`, `WebMediaProxyTest`, `QrCodeGeneratorTest`, `WebPerformanceBenchmarkTest`, `SettingsSearchCoverageTest`, `SettingsCatalogTest`, `SettingsDiscoverabilityTest` all passed.

## Real-Device Testing Still Required

- Live TMDB Home rendering, View All pagination, Browse by Genre filters, and TV episode → extension source matching → `hls.js` playback in Windows Chrome/Edge, Android Chrome, and Smart TV browsers with a configured TMDB key on the Android phone.
