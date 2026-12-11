# Stage 0 — Testing & Regression Strategy

---

## 1. Existing Test Infrastructure to Preserve

### Unit / Robolectric Tests (`app/src/test/java/com/shintopc/cinova/`)
- `FeatureFlagsLoadTest.kt`
- `EditionTest.kt`
- `DiskFullGuardTest.kt`
- `ExampleUnitTest.kt`, `ExampleRobolectricTest.kt`

### Key Home & TV Device Tests (`app/src/androidTest/java/com/shintopc/cinova/`)
- **`HomeNavigationDeviceTest.kt` (288 lines):**
  - `h1_h4_everyTabOpensAndBackReturnsHome`: verifies `home_screen_root`, `nav_tab_*`, pager navigation, and Back-to-Home.
  - `h2_continueVideoCardOpensVideosWhenEmpty`: scrolls `home_list` to `"continue_row"`, taps `home_continue_video_play`, verifies player / `online_detail_screen` / Videos tab.
  - `h3_navBarShortcutOpensItsPage`: tests `NavPrefs` shortcuts.
  - `h5_tvLayoutShowsTheRailAndDpadMovesTabs`: tests `TvMode.Pref.TV`, `tv_nav_rail`, and D-pad tab switching.
- **`HomeTraceDeviceTest.kt` (34 lines):**
  - `a_prepare`: waits for `home_list` for Perfetto cold-start & `dumpsys gfxinfo` tracing.
- **`SheetFocusTvDeviceTest.kt` (86 lines):**
  - `a_firstRemoteKeyLandsOnAToolNotTheDragHandle`: verifies TV sheets have no focusable drag handle (`ER-28`).
- **`TvBug5ReproDeviceTest.kt` (290 lines):**
  - Verifies TV-5 (full-screen landscape player), TV-2 (D-pad player controls), TV-3 (D-pad Right on Home Spaces row stays on Home), TV-4 (top-bar search reachable via D-pad).

> **Mandatory Rule:** Every `testTag` asserted by these tests (`home_screen_root`, `home_list`, `continue_row`, `home_continue_video`, `home_continue_video_play`, `tv_nav_rail`, `home_customize_sheet`, etc.) must remain intact.

---

## 2. New Test Coverage Plan (Stage 6)

### Mobile (`Compact`)
- Hero carousel rendering, metadata display, Play/Details callbacks, and indicator state.
- Continue Watching (both video & audio resume) + empty fallback.
- Section visibility toggles via `HomeLayout` (`home_customize_sheet`).
- `ScrollMemory` scroll restoration across tab switches.
- Loading skeletons and empty-sources state (including `NSFW_ONLY` vs `STANDARD`).

### Tablet (`Medium` / `Expanded` / `Large`)
- Window-size class breakpoint transitions (portrait ↔ landscape, split-screen resize).
- Responsive Spaces column count (4 → 6/8) and Cinova Random grid columns (3 → 5).
- Hero text width constraint and card sizing.

### Android TV (`LocalTvMode = true`)
- `TvMode.decide(...)` unit tests + TV layout activation.
- D-pad Left/Right/Up/Down across `TvNavRail`, `TvHomeStage`, and shelves.
- Focus-driven `TvCinematicHero` updates and cancellation on rapid D-pad movement.
- Carousel auto-advance pause when focused.
- Focus restoration after returning from `OnlineDetailScreen` or video playback.

### Integration & Profiles
- `Profiles.ContentMode` (`STANDARD`, `STRICT_BLOCK`, `NSFW_ONLY`) filtering on Home shelves & Most Played.
- `OnlineBookmarks`, `NewEpisodesWorker` / `EpisodeCarousel`, `YumixRandom` paging, and `YouTubePlayback`.

---

## 3. Verification Gates per Stage

- **After Stage 1:** Compile check + unit tests (`HomeLayoutSpec`, `HomeMotion`, `HomeUiModels`).
- **After Stage 2–5:** Compile check + unit tests + targeted `androidTest` verification where device/emulator is available.
- **After Stage 6:** Full regression suite + performance measurement report (`PERFORMANCE_REPORT.md`, `REGRESSION_TEST_REPORT.md`).
