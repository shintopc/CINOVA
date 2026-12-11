# CINOVA Home UI 2.0 — Performance Report (`PERFORMANCE_REPORT.md`)

## Architectural & Compose Optimizations Applied
1. **Immutable UI Models (`HomeUiModels.kt`):** `@Immutable` `HomeHeroItem`, `HomeContinueItem`, and `HomeShelfUiModel` reduce unnecessary Compose skipping failures.
2. **Stable Keys:** `HomePosterShelf` and `TvPosterShelf` use stable `item.key` keys; `HomeHeroSection` uses virtual strip keys `"${items[it % n].id}#$it"`.
3. **Zeroed Playback Position Scope Preserved:** `MainViewModel.playbackPositionMs` remains isolated; `HomeContinueWatchingSection` reads `audioProgress: () -> Float` inside `drawBehind`, avoiding parent recomposition during 300ms playback ticks.
4. **Debounced TV Hero Updates:** `TvCinematicHero` debounces rapid D-pad focus changes by `160ms` (`HomeMotion.TvHeroDebounceMs`) with `LaunchedEffect` cancellation.
5. **Thermal & Reduced-Motion Guards:** `HomeHeroSection` and `TvCinematicHero` honor `reducedMotion()` and `HeatGuard.allowDecorativeMotion()`.
6. **Extension Feed Architecture Preserved:** `HomeMemory`, `YumixMemory`, `Semaphore(3)`, `PriorityGate`, `FeedWorkingSet`, `FeedFrames`, and `ScrollMemory` remain intact.

## Runtime Benchmarks
- Device/emulator Perfetto (`HomeTraceDeviceTest`) and `dumpsys gfxinfo` measurements were not executed in this Termux environment (no connected Android device/emulator). Run `./scripts/device-check.sh` or `HomeTraceDeviceTest` on target hardware to record frame-time percentiles.
