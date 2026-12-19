# Stage 0 — Repository Analysis

**Date:** 2026-12-11
**Repository:** `shintopc/CINOVA` (`/data/user/0/ai.antigem/files/home/CINOVA`)
**Current Branch:** `main` (HEAD at `efd46cf`, behind `origin/main` by 1 commit; working tree clean)

---

## 1. Git Status & Recent History

- **Working tree:** Clean (`nothing to commit, working tree clean`).
- **Local branches:** `main` (tracking `origin/main`).
- **Remote branches:** `origin/main`, `origin/extensions`, `origin/feed`, `origin/market`, `origin/streams`.
- **Recent commits on `main`:**
  - `efd46cf` — `ci(release): wire CINOVA_DEV_PIN secret into release build`
  - `0d30aa3` (tag `v1.0.0`) — `fix(developer): fix RepoListing.updated, NetworkClient.get(), and CategoryRow params`
  - `f5e23b5` — `fix(build): import crypto and base64 classes in app/build.gradle.kts`
  - `7fdeff5` — `feat(developer): add hidden Developer Options, One-Time Setup, and set v1.0.0`
  - `f3e842c` — `chore(release): v2.5.0 [skip ci]`
  - `68e9e5a` — `feat(profiles,market): restrict 18+ repos to NSFW only profile, add sturdyfishstick repo, and add profile sign-out`
  - `566b3a2` — `feat(profiles,ui,tv): add profile content filter, Malayalam Live TV filter, bulk market install, marquee/scroll smoothness, and QuickJS JNI guard`
  - `2c7fd26` — `feat(ui,cast): add Android 17 Cast fixes, My videos tab, DeveloperMarqueeBanner, and Cinova branding`
  - `b821cb0` — `feat(cinova): complete CINOVA rebrand, organized Sources hub, and prebuilt repo discovery`

> **Note:** Target branch for Home UI 2.0 implementation is `feature/home-ui-2.0` (not yet created; Stage 0 analysis is conducted on `main` without modifying source code).

---

## 2. Build & Toolchain Baseline

From `app/build.gradle.kts` and `gradle/libs.versions.toml`:

- **AGP:** `9.5.1` | **Kotlin:** `2.4.21` (`kotlin.compose`, `kotlin.serialization`)
- **SDK:** `compileSdk = 37`, `targetSdk = 37` (Android 17), `minSdk = 28` (phone/tablet; `tv` flavor uses `minSdk = 24`)
- **Compose BOM:** `2026.09.00` (Material 3, UI, Foundation, Material Icons Core + Extended)
- **Navigation:** `androidx.navigation:navigation-compose:2.10.2`
- **Lifecycle:** `2.11.0` (`lifecycle-runtime-compose`, `lifecycle-viewmodel-compose`, `lifecycle-process`)
- **Media:** `media3:1.11.1`, `nextlib-media3ext:1.11.1-0.18.0`
- **Image Loading:** `coil-compose:2.7.0`, `coil-svg:2.7.0`
- **Networking & Extensions:** `okhttp:5.5.1`, `cloudstreamLibrary:4.8.0`, `nicehttp:0.4.18`, `newpipeExtractor:v0.26.5`, `rhino:1.8.1`, `libtorrent4j:2.1.0-39` (`2.1.0-38` on TV)
- **Testing:** JUnit `4.13.2`, Robolectric `4.18`, AndroidX Test Core/Runner `1.7.0`, Espresso `3.7.0`, UIAutomator `2.3.0`, Macrobenchmark `1.5.0`

---

## 3. High-Level Presentation Architecture

### 3.1 App Shell (`MTPlayerApp.kt`)
- Hosts a top-level `HorizontalPager` (tab pager) for main tabs (`bottomNavItems` in `Screen.kt`: `Home`, `Videos`, `Library`), dynamically augmented by `NavPrefs` (up to 3 pinned shortcuts, 3–7 total bar items).
- Top bar (`MTTopBar`) and bottom bar (`MTBottomBar`) on phone/tablet; `TvNavRail` on the left (`TvRailWidth = 84.dp` collapsed, `248.dp` expanded on focus) when `LocalTvMode.current == true`.
- Sub-routes (e.g., `OnlineSearch`, `OnlineTitle`, `OnlineRow`, `OnlineHistory`, `OnlineUpcoming`, `Extensions`, `ExtensionMarket`, `SourcesHub`, `Downloads`, `Settings`, `DeveloperAccess`, `DeveloperOptions`, etc.) are hosted in a `NavHost` layered over/alongside the tab pager.

### 3.2 Home Tab (`ui/screens/home/`)
- **`HomeScreen.kt` (1,363 lines):** Single `LazyColumn` (`testTag("home_list")`) inside `BoxWithConstraints` (`wide = maxWidth >= 600.dp`). Renders:
  1. `DeveloperMarqueeBanner`
  2. `ContextLine` (new episode count or offline notice)
  3. `SetupCard` (until setup complete or hidden)
  4. Spaces grid (`features` + expandable `moreGo` / `moreSettings` behind `SpacesMoreButton`)
  5. Continue (`ContinueCard` for `resumeVideo`)
  6. New episodes (`EpisodeCarousel` / `HeroCarousel` fallback / `EpisodesEmpty`)
  7. New arrivals (`PosterCard` horizontal `LazyRow` or local video `SquareCard` fallback)
  8. Most played (`SquareCard` horizontal `LazyRow` mixing `PlayCounts` + `recentVideos` filtered by `contentMode`)
  9. Cinova random (`YumixRandom` multi-column grid grouped by extension, endless scroll + `MoreButton` + Shuffle pill)
  10. `EmptyMediaView` when `channels.isEmpty()`
  11. Footer (`Customize home` `GlassPill` opening `ModalBottomSheet` + `"CINOVA · You're all caught up."`)
- **`HomeSections.kt` (370 lines):** `HomeLayout` persistence (`home_layout` prefs, `hidden_v5` key), `EpisodeCard`, `HeroSlide`, `HeroCarousel` (infinite virtual `HorizontalPager`), `HeroSlideCard`, `EpisodesEmpty`, `ContextLine`, `tileFill()`.
- **`HomeOnline.kt` (226 lines):** `ExtensionFeed`, `HomeMemory` (process-scoped feed + `YumixRandom` state), `rememberExtensionFeed()`, `newArrivals()`, `YumixRandom`.
- **`HomeMoods.kt` (77 lines):** `HomeMood`, `HomeMoods` (time-of-day moods, YouTube Music topic moods, `extensionPicks()`). *(Note: `MoodSection` is defined in `HomeScreen.kt` lines 1150–1234, though currently not invoked in the `LazyColumn` body of `HomeScreen.kt` — preserved as an existing helper/section.)*

### 3.3 Online Home / Videos Tab (`ui/screens/online/`)
- **`OnlineHomeScreen.kt` (834 lines):** `YumixMemory` process-scoped cache, `PriorityGate` / `Semaphore(3)` staged loading, `FeedWorkingSet`, `TitleDedupe`, `CategoryBar`, `HeroCarousel` (from `OnlineHomeHero.kt`), `ContinueRow`, `PosterShelf` (My List, Favorites, Fresh from your sources, Latest episodes, per-extension shelves), `UpcomingBanner`, endless `"More to explore"` grid, `HuePage` single-extension view, `ProviderProblem`, `SearchOnlyCard`.
- **`OnlineHomeHero.kt` (380 lines):** `HeroCarousel` (`HERO_HEIGHT = 212.dp`, `ResumeSlide`, `HeroSlideCard` with parallax `PosterImage`, `Play`, `My List`, `Favorite`, `Details`), `TopTenRow`, `ContinueRow`, `PosterShelf`, `heroPicks()`.
- **`OnlineHomePicks.kt` (95 lines):** `OnlineHomePicks` composable (reusable summary picks with `ExtensionBanner` + `PosterGrid`).

### 3.4 TV Infrastructure (`ui/tv/`)
- **`TvMode.kt` (82 lines):** Conservative TV detection (`UI_MODE_TYPE_TELEVISION`, `FEATURE_LEANBACK`, Fire TV / Google TV vendor features, or `!touchscreen && smallestScreenWidthDp >= 360` excluding `type.pc`), plus user override (`AUTO`, `TV`, `PHONE`) persisted in `yumeiro_tv_mode` prefs, exposed via `LocalTvMode`.
- **`TvNavRail.kt` (206 lines):** Left ink rail (`TvRailWidth = 84.dp` collapsed, `TvRailOpenWidth = 248.dp` expanded on focus). Focus enters on the currently selected tab (`selectedFocus`). Includes `CINOVA` logo, `railItems(items)`, and `Settings` pinned at bottom.
- **`TvPageFocus.kt` (22 lines):** `TvPageFocus.isStranded(settledPage, focusedPage, scrolling)` prevents stranded focus on off-screen pager pages by redirecting focus to `railFocus`.

### 3.5 Theme & Design System (`ui/theme/`)
- **`Tokens.kt` (`Yume`):** Spacing (`space2`..`space32`, `gutter = 16.dp`, `sectionGap = 24.dp`), touch target (`touch = 48.dp`), radii (`radiusXs`..`radiusXl`), shapes, depths, `YuMotion` equivalents (`settle`, `quick`).
- **`DesignSystem.kt`:** `pageBackground()` ambient backdrop modifier, `rememberPageBrush()`, `rememberSignatureBrush()`, `rememberGlassBorder()`, `glass()`, `artGradientFor()`.
- **`Theme.kt`:** `MTPlayerTheme`, `rememberMtPalette()` supporting `LIGHT`, `DARK`, `SYSTEM`, `TIME`, `AFTERGLOW`, `DYNAMIC` + `amoled` + `accent` + `solidSurfaces()` (R19 THEME-1: no glassmorphism).

---

## 4. Reference Projects (Architectural Inspiration Only)

- **Nuvio (`NuvioMedia/NuvioMobile`, branch `cmp-rewrite`):**
  - `HomeScreen.kt`, `HomeHeroSection.kt`, `HomeContinueWatchingSection.kt`, `HomePosterCard.kt`, `HomeSectionLayout.kt`.
  - Key ideas: Full-bleed cinematic hero with backdrop art, dynamic gradient blending, localized metadata tags, modular `HomePosterCard` with progress overlays, and responsive section spacing.
- **Hikari (`codegeasse1/hikari`, branch `main`):**
  - `HomeScreen.kt`, `TvHomeStage.kt`, `TvCinematicHero.kt`, `TvNavRail.kt`, `ExtensionsScreen.kt`, `ProviderManager.kt`, `SearchScreen.kt`.
  - Key ideas: Organized provider-based catalog presentation, focus-driven `TvHomeStage` / `TvCinematicHero` where the focused poster updates the hero backdrop/metadata asynchronously with cancellation and caching, and D-pad-first rail navigation.

> **Architectural Rule:** Nuvio and Hikari are visual/UX references only. CINOVA's `HomeMemory`, `YumixMemory`, `ExtensionManager`, `OnlineRepository`, `MainViewModel`, `Profiles`, `NavPrefs`, and `TvMode` remain the sole source of truth.
