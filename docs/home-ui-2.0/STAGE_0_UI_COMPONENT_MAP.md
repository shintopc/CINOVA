# Stage 0 — UI Component Map

Classification of existing UI components across `ui/screens/home/`, `ui/screens/online/`, `ui/components/`, `ui/tv/`, and `ui/theme/`.

---

## 1. Existing Reusable Components (Reuse Directly or Wrap)

| Component | File | Current Signature / Role | Reuse Plan for Home UI 2.0 |
|---|---|---|---|
| `YuSection` | `ui/components/YuEditorial.kt:72` | Editorial section header (optional kana overline, `SectionTitleStyle`, trailing slot, optional action pill) | **Reuse / wrap** in `HomeSectionHeader` for Mobile, Tablet, and Online Home. |
| `PosterImage` | `ui/screens/online/OnlineComponents.kt:82` | Coil `AsyncImage` with custom HTTP headers, shimmer loading state, and `PosterFallback` | **Reuse** across all hero backdrops, poster cards, and continue-watching thumbnails. |
| `PosterCard` | `ui/screens/online/OnlineComponents.kt:213` | Portrait/landscape poster card with source badge, progress bar, and long-press `PosterActionsSheet` | **Reuse** on Mobile/Tablet shelves; wrap with TV focus scaling/border for TV shelves. |
| `KanjiMark` & `Hanko` | `ui/components/YuEditorial.kt:105, 116` | Decorative kanji watermark & vermilion `"N"` badge | **Reuse** to preserve CINOVA's editorial identity. |
| `GlassPill` | `ui/components/Pills.kt` | Pill action button (used for `"Shuffle"` and `"Customize home"`) | **Reuse** directly. |
| `SkeletonBlock` | `ui/components/StateViews.kt` | Shimmer placeholder block | **Reuse** inside `HomeLoadingStates`. |
| `EmptyMediaView` / `StateMessage` | `ui/components/StateViews.kt` | Empty & error state cards with primary/secondary actions | **Reuse** inside `HomeEmptyStates`. |
| `TrackArtwork` | `ui/components/Artwork.kt` | Deterministic gradient/icon fallback artwork for audio/video tiles | **Reuse** under `AsyncImage` to avoid blank frames. |
| `TvNavRail` | `ui/tv/TvNavRail.kt:80` | Collapsible left navigation rail with focus-to-expand and selected-item focus entry | **Preserve & reuse** as the TV navigation shell. |
| `TvMode` / `LocalTvMode` | `ui/tv/TvMode.kt:28, 82` | Hardware/configuration TV detection + user override | **Reuse** as the sole TV-mode gate (do not infer TV from window width alone). |
| `ScrollMemory` | `ui/components/ScrollMemory.kt` | Process-scoped `LazyListState` persistence (`ScrollMemory.list("home")`) | **Reuse** to preserve scroll restoration across tab switches. |
| `YuMotion` / `reducedMotion()` | `ui/components/Motion.kt:28, 55` | M3 easing/duration tokens + `LocalReducedMotion` | **Reuse / extend** in `HomeMotion`. |
| `Yume` / `LocalMtPalette` | `ui/theme/Tokens.kt:23`, `Theme.kt` | Spacing, radii, elevation, and dynamic/AMOLED/time-of-day palettes | **Reuse** as the base of `HomeDesignTokens`. |

---

## 2. Components Requiring Refactoring / Extraction

| Component | Current Location | Issue / Limitation | Home UI 2.0 Refactoring Plan |
|---|---|---|---|
| `HomeScreen` | `HomeScreen.kt:244-751` | 1,363-line monolith mixing data orchestration, Spaces, Continue, Episodes, Arrivals, Most Played, Random, and Customize sheet | Extract state/feed orchestration and split into adaptive Mobile, Tablet, and TV Home layouts under `ui/screens/home/v2/`. |
| `ContinueCard` | `HomeScreen.kt:810-855` | Single-card vertical layout (`aspectRatio(1.25f)`) even on wide/tablet/TV screens; no multi-item Continue row on Home | Refactor into `HomeContinueWatchingSection` supporting compact, medium/expanded two-column or horizontal shelf layouts. |
| `HeroCarousel` (Home) | `HomeSections.kt:198-307` | Fixed `184.dp` height, 2:3 poster inside a small box; lacks Nuvio-style full-bleed cinematic backdrop + metadata + Play/Details CTAs | Upgrade/unify with `OnlineHomeHero.kt` into a shared adaptive `HomeHeroSection` (Nuvio-inspired on Mobile/Tablet, Hikari-inspired focus-driven stage on TV). |
| `FeatureTile` / Spaces Grid | `HomeScreen.kt:482-538, 1009-1064` | Binary `wide = maxWidth >= 600.dp` (4 vs 6 columns); no TV focus highlight ring | Parameterize columns via `HomeLayoutSpec` (Compact/Medium/Expanded/Large) and add TV focus indicator. |
| `OnlineHomeHero` vs `HomeSections.HeroCarousel` | `OnlineHomeHero.kt:94` vs `HomeSections.kt:198` | Two separate `HeroCarousel` implementations with diverging heights (`212.dp` vs `184.dp`), gradients, and dot indicators | Align visual tokens, gradients, indicators, and card shapes in Stage 5 without merging data models. |
| `PosterShelf` | `OnlineHomeHero.kt:358` | Hardcoded `width = 112.dp` and `16.dp` horizontal padding | Parameterize card width, spacing, and edge padding via `HomeLayoutSpec`. |

---

## 3. Proposed New Components (`ui/screens/home/v2/`)

| Proposed Component | Responsibility | Target Stage |
|---|---|---|
| `HomeLayoutSpec.kt` | Window-size-class breakpoints (`Compact < 600dp`, `Medium 600–839dp`, `Expanded 840–1199dp`, `Large >= 1200dp`), TV override (`LocalTvMode`), adaptive gutters, column counts, hero height, and poster widths | Stage 1 |
| `HomeDesignTokens.kt` | Unified Home tokens bridging `Yume` + `LocalMtPalette` (hero gradients, card radii, focus ring width/color, poster aspect ratios) | Stage 1 |
| `HomeMotion.kt` | Home-specific restrained motion specs wrapping `YuMotion` and `reducedMotion()` | Stage 1 |
| `HomeUiModels.kt` | Immutable UI models for Hero items, Continue Watching, Shelves, and Spaces | Stage 1 |
| `HomeSectionHeader.kt` | Unified section header wrapping `YuSection` with responsive typography/padding and optional TV focusability | Stage 1 |
| `HomeLoadingStates.kt` / `HomeEmptyStates.kt` | Standardized shimmer skeletons and empty/error states for Home & Online Home | Stage 1 |
| `HomeHeroSection.kt` | Cinematic Nuvio-style hero carousel for Mobile & Tablet | Stage 2 / 3 |
| `HomeContinueWatchingSection.kt` | Adaptive Continue Watching card/shelf preserving video & audio resume | Stage 2 / 3 |
| `HomePosterShelf.kt` | Reusable horizontal poster shelf with stable keys, adaptive card sizing, and TV focus support | Stage 2 / 3 |
| `TvHomeStage.kt` & `TvCinematicHero.kt` | Hikari-inspired focus-driven TV Home stage: top/left cinematic hero panel updated asynchronously (cached + debounced/cancelled) by the currently focused shelf card | Stage 4 |

---

## 4. Potential Breaking Changes & Risks

1. **TestTag contracts:** Existing `androidTest` suites (`HomeNavigationDeviceTest`, `HomeTraceDeviceTest`, `TvBug5ReproDeviceTest`) rely on specific tags: `home_screen_root`, `home_list`, `home_spaces`, `home_spaces_more`, `home_continue_video`, `home_continue_video_play`, `home_next_episodes`, `home_new_arrivals`, `home_most_played`, `home_feed`, `home_feed_shuffle`, `home_customize`, `home_customize_sheet`, `tv_nav_rail`. **All tags must be preserved.**
2. **TV `spacesRowFocus()`:** Partial rows on TV must keep `cancelFocusChange()` on `FocusDirection.Right` (`TvBug5ReproDeviceTest` TV-3).
3. **Material 3 `ModalBottomSheet` drag handle on TV:** Must remain `null` or non-focusable on TV (`SheetFocusTvDeviceTest` ER-28).
