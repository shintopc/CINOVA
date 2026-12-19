# Stage 0 — Migration Architecture & Stage Plan

**Selected Direction:** Option C — Best of Both (Nuvio's cinematic presentation × Hikari's organized stage & TV focus × CINOVA's existing architecture and identity).

---

## 1. Core Architectural Principles

1. **Incremental Presentation-Layer Refactor:** `HomeScreen.kt` remains the entry point wired into `MTPlayerApp.kt` with its exact parameter signature and callbacks preserved.
2. **Zero Business-Logic Duplication:** `MainViewModel`, `HomeMemory`, `YumixMemory`, `ExtensionManager`, `OnlineRepository`, `OnlineHistory`, `OnlineBookmarks`, `LastPlayed`, `PlayCounts`, `Profiles`, `HomeLayout`, `NavPrefs`, and `TvMode` remain untouched as single sources of truth.
3. **New Package `ui/screens/home/v2/`:** All Home UI 2.0 design tokens, layout specs, motion helpers, and adaptive components live in `com.shintopc.cinova.ui.screens.home.v2` so each stage is cleanly isolated and reviewable.
4. **Device Classification:**
   - **TV:** Strictly gated by `LocalTvMode.current` (`TvMode.kt`). Never infer TV from window width alone.
   - **Mobile / Tablet:** Driven by actual window width (`BoxWithConstraints` / window dimensions):
     - `Compact`: `< 600.dp`
     - `Medium`: `600.dp – 839.dp`
     - `Expanded`: `840.dp – 1199.dp`
     - `Large`: `>= 1200.dp`

---

## 2. Stage-by-Stage Migration Plan

### Stage 1 — Design System & Adaptive Foundation
- Create `ui/screens/home/v2/`:
  - `HomeLayoutSpec.kt` (breakpoints, gutters, columns, hero height, poster sizes, TV mode awareness)
  - `HomeDesignTokens.kt` (wraps `Yume` + `LocalMtPalette`, adds hero scrims, card shapes, TV focus ring tokens)
  - `HomeMotion.kt` (wraps `YuMotion` + `reducedMotion()`)
  - `HomeUiModels.kt` (`@Immutable` models for Hero, Continue Watching, Spaces, Shelves)
  - `HomeSectionHeader.kt` (wraps `YuSection`)
  - `HomeLoadingStates.kt` & `HomeEmptyStates.kt` (wraps `SkeletonBlock`, `EmptyMediaView`)
- **Risk:** Very low (purely additive).

### Stage 2 — Mobile Home UI 2.0 (`Compact < 600dp`)
- Introduce compact CINOVA Home header (branding, Search, Profile access).
- Implement `HomeHeroSection` (Nuvio-inspired full-width artwork, dark gradients, title/metadata/rating, Play & Details CTAs, carousel dots, smooth transitions).
- Implement `HomeContinueWatchingSection` (video + audio resume cards with progress).
- Upgrade `NewEpisodes` carousel, `Spaces` grid (4 columns + expandable `See more`), and `HomePosterShelf` (New Arrivals, Most Played, Cinova Random).
- Preserve `DeveloperMarqueeBanner`, `ContextLine`, `SetupCard`, `HomeLayout` customization sheet, and all `testTag`s.

### Stage 3 — Tablet Home UI 2.0 (`Medium` / `Expanded` / `Large`, non-TV)
- Adaptive hero sizing with constrained readable text width.
- Wider poster shelves with larger card counts and balanced gutters.
- Multi-column Spaces grid (6–8 columns) and 2-column Continue Watching / multi-column Cinova Random grids.
- Portrait & landscape optimization without stretched mobile cards.

### Stage 4 — Android TV Home UI 2.0 (`LocalTvMode.current == true`)
- Preserve `TvNavRail` and `TvPageFocus` in `MTPlayerApp.kt`.
- Implement `TvHomeStage` & `TvCinematicHero` (Hikari-inspired):
  - Focused shelf card updates the top cinematic hero stage (title, backdrop, logo/poster, description, metadata, actions).
  - Async image/metadata loading with cancellation, caching, and previous-backdrop retention until ready.
  - Focus-aware poster cards with large focus rings, smooth scaling, partial next-shelf visibility, and `spacesRowFocus()` / D-pad predictability.
  - Auto-advancing carousels pause while focused.

### Stage 5 — Online Home Consistency (`OnlineHomeScreen.kt` & `OnlineHomeHero.kt`)
- Align `OnlineHomeHero`, `PosterShelf`, section headers, loading skeletons, and adaptive spacing with `ui/screens/home/v2/` tokens and components.
- Keep `YumixMemory`, `PriorityGate`, `FeedWorkingSet`, `TitleDedupe`, and `HuePage` data logic intact.

### Stage 6 — Integration, Performance & Regression Validation
- Run unit tests, Robolectric tests, and device/emulator tests (`HomeNavigationDeviceTest`, `HomeTraceDeviceTest`, `SheetFocusTvDeviceTest`, `TvBug5ReproDeviceTest`, plus new Stage 2–5 tests).
- Measure frame times, recomposition, and memory; update `PERFORMANCE_REPORT.md` and `REGRESSION_TEST_REPORT.md`.

---

## 3. Recommended Safest Stage 1 Approach

1. Create branch `feature/home-ui-2.0` from `main` (after Stage 0 docs are committed or reviewed).
2. Implement `ui/screens/home/v2/` foundation files without altering `HomeScreen.kt` yet.
3. Verify compilation with `./gradlew assembleDebug` (or `./gradlew testDebugUnitTest`) before moving to Stage 2.
