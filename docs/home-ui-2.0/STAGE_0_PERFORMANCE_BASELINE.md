# Stage 0 — Performance Baseline & Bottleneck Analysis

Findings from static inspection of `HomeScreen.kt`, `HomeOnline.kt`, `HomeSections.kt`, `OnlineHomeScreen.kt`, `OnlineHomeHero.kt`, `DesignSystem.kt`, and `MainViewModel.kt`. (Runtime device metrics via `HomeTraceDeviceTest` / Perfetto will be recorded during Stage 6 validation.)

---

## 1. Existing Performance Optimizations in CINOVA (Must Preserve)

1. **Isolated Playback Position (`MainViewModel.kt:56-76`):** `playbackState` zeroes `currentPositionMs` and `bufferedPositionMs` so 300ms music progress ticks only recompose progress bars, not `HomeScreen`.
2. **Process-Scoped Feed & Scroll Caches:**
   - `HomeMemory` (`HomeOnline.kt:63`) and `YumixMemory` (`OnlineHomeScreen.kt:118`) survive pager disposal.
   - `ScrollMemory.list("home")` (`HomeScreen.kt:456`) preserves scroll position across tab switches.
3. **Throttled Extension Loading:**
   - `Semaphore(3)` in `HomeOnline.kt:102` and `PriorityGate(3)` in `OnlineHomeScreen.kt:217`.
   - `ExtensionSpeed.order(...)` (`E4_SPEED_ORDER`), `FeedWorkingSet` (`FE4_WORKING_SET`), `FeedFrames` (`FE4_FEED_FRAMES`), and `NextFramePage` / `StagedReveal` (`TAB_NEXT_FRAME`, `FEED_STAGED_REVEAL`).
4. **Off-Main-Thread I/O:** `OnlineDownloads.ensureLoaded`, `OnlineBookmarks.ensureLoaded`, `PlayCounts.ensureLoaded`, and `AdultContent.loadedAdultApis` are explicitly dispatched to `Dispatchers.IO` (`HomeScreen.kt:316, 319, 354, 362`).
5. **Motion & Thermal Guards:** `HeatGuard.allowDecorativeMotion()` (`HomeSections.kt:216`, `OnlineHomeHero.kt:123`) and `reducedMotion()` pause auto-advancing carousels and decorative animations.
6. **Cached Draw Phase (`DesignSystem.kt:50-97`):** `pageBackground()` uses `drawWithCache` and reads scroll/root offset in the draw phase without reallocating brushes per frame.

---

## 2. Identified Bottlenecks & Risks to Address in Home UI 2.0

| Area | Observation | Impact / Risk | Mitigation in Home UI 2.0 |
|---|---|---|---|
| **Monolithic `HomeScreen` Composable** | `HomeScreen.kt` (1,363 lines) collects 12+ `StateFlow`s at the top level (`lastAudio`, `downloadItems`, `bookmarks`, `hub`, `setupCardHidden`, `onboarding`, `hidden`, `isOnline`, `adultOn`, `adultPrivate`, `allProfiles`, `currentProfileId`, `inbox`, `videoPlays`, `engine`). | Any emission from any of these flows invalidates the entire `HomeScreen` scope, recomposing `BoxWithConstraints` and the `LazyColumn` lambda. | Split into smaller, focused section composables with `@Immutable` UI models (`HomeUiModels`) and scoped state reads. |
| **Infinite Animations in `DeveloperMarqueeBanner`** | `HomeScreen.kt:889-907` runs two `rememberInfiniteTransition` animations (`7000ms` marquee + `1200ms` chevron alpha) unconditionally whenever `!reduced`. | Continuous frame invalidation even when scrolled off-screen or in background; custom `Layout` re-places children every frame. | Gate marquee animation on visibility/lifecycle (`rememberIsStarted()`) and `HeatGuard.allowDecorativeMotion()`, and keep `DeveloperMarqueeBanner` isolated in its own `item` scope. |
| **`DeveloperMarqueeBanner` + `HeroCarousel` Simultaneous Animation** | Both run on the initial viewport if `HeroCarousel` is moved to the top in Home UI 2.0. | Higher GPU/frame-time budget on low-RAM / TV devices (`api33-lowram`, `api24` TV). | Pause `HeroCarousel` auto-advance when scrolled off-screen, touched, focused, or when `HeatGuard` throttles. |
| **Unstable / Non-Uniform Keys in Some `LazyRow`s** | `HomeScreen.kt` uses `"na_" + it.key` and `"most_" + it.key`, whereas `OnlineHomeHero.kt:296, 329, 364` uses `"${i}_${it.key}"` (index-prefixed). | Index-prefixed keys prevent Compose from reusing item state/animations when items are prepended or deduplicated. | Use stable item keys (`it.key`) wherever items are deduplicated, or `it.key + "#" + index` only if duplicates are possible. |
| **TV Focus-Driven Hero Updates (Stage 4 Risk)** | Switching focus rapidly across TV shelf items can trigger bursty image decodes and metadata fetches. | Frame drops or stale artwork flashing over newer focused items. | Debounce/cancel focus-driven metadata loads (`collectLatest` / `LaunchedEffect(focusedItem)` with cancellation), retain previous backdrop until the next image is ready, and use Coil memory/disk cache keys. |
| **`PosterImage` State Tracking** | `OnlineComponents.kt:102` tracks `phase` per `AsyncImage` with `shimmer` overlay. | Many simultaneous `PosterCard`s on wide Tablet/TV grids increase shimmer draw cost. | Keep `HomeLoadingStates` lightweight; limit simultaneous visible cards via `LazyRow` / `LazyColumn` and avoid nested `LazyRow`s inside non-lazy containers. |
