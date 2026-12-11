# CINOVA Home UI 2.0 — Design System (`DESIGN_SYSTEM.md`)

## 1. Architecture
Home UI 2.0 (`com.shintopc.cinova.ui.screens.home.v2`) builds directly on CINOVA's existing theme & motion infrastructure:
- **Palettes & Themes:** `LocalMtPalette` (`ui/theme/Theme.kt`) — supports Light, Dark, System, Time-of-day, Afterglow, Dynamic (Material You), AMOLED, and custom accent colors.
- **Core Spacing & Radii:** `Yume` (`ui/theme/Tokens.kt`).
- **Motion:** `YuMotion` & `reducedMotion()` (`ui/components/Motion.kt`).
- **Editorial Identity:** `YuSection`, `KanjiMark`, `Hanko` (`ui/components/YuEditorial.kt`).

## 2. Home UI 2.0 Tokens (`HomeDesignTokens.kt`)
- **Aspect Ratios:** `PosterAspectRatio = 2f / 3f`, `BackdropAspectRatio = 16f / 9f`, `ContinueAspectRatio = 16f / 9f`, `SquareAspectRatio = 1f`.
- **Shapes:** `HeroShape` (`Yume.shapeLg`), `CardShape` (`Yume.shapeMd`), `PosterShape` (`14.dp`), `TileShape` (`20.dp`), `PillShape` (`50%`).
- **TV Focus Tokens:** `TvFocusBorderWidth = 2.5.dp`, `TvFocusScale = 1.05f`, `TvRestScale = 1f`.
- **Cinematic Scrims:** `heroHorizontalScrim`, `heroVerticalScrim`, `rememberHeroAccentGlow()`.

## 3. Motion (`HomeMotion.kt`)
- `CarouselAutoAdvanceDelayMs = 6_000L`
- `TvHeroDebounceMs = 160L`
- `heroCrossfade(reduced)`, `focusScale(reduced)`, `sectionReveal(reduced)`, `indicatorMove(reduced)` — all fall back to `snap()` when `reducedMotion()` is enabled.

## 4. Shared Components
- `HomeSectionHeader` — wraps `YuSection`.
- `HomeHeroSkeleton`, `HomeShelfSkeleton`, `HomeGridRowSkeleton` — wrap `SkeletonBlock`.
- `HomeSourcesEmptyState`, `HomeSectionErrorCard` — wrap `EmptyMediaView` and `LocalMtPalette`.
