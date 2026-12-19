# CINOVA Home UI 2.0 — Android TV Implementation (`ANDROID_TV_IMPLEMENTATION.md`)

- **TV Detection:** Strictly controlled by `LocalTvMode.current` (`TvMode.kt`), never inferred from window size alone.
- **Navigation Rail:** Preserves `TvNavRail` (`TvRailWidth = 84.dp` collapsed, `248.dp` expanded) and `TvPageFocus` stranded-focus recovery in `MTPlayerApp.kt`.
- **Cinematic TV Hero (`TvCinematicHero.kt`):**
  - Displays the currently focused item's backdrop, poster preview, badge, rating, source, title, metadata, description, and Play/Details actions (`tv_hero_play`, `tv_hero_details`).
  - Debounces rapid D-pad focus changes by `160ms` (`HomeMotion.TvHeroDebounceMs`) inside `LaunchedEffect(focusedItem?.id)` so obsolete updates are cancelled.
  - Retains the previous `settledItem` and crossfades via `Crossfade` (`HomeMotion.heroCrossfade`) so there is no blank flash during navigation.
- **Focus-Aware Shelves (`TvHomeStage.kt` -> `TvPosterShelf`):**
  - Uses `focusGroup()`, `onFocusChanged`, `TvFocusBorderWidth` (`2.5.dp`), `TvFocusScale` (`1.05f`), and `HomeMotion.focusScale(reduced)`.
  - Preserves `spacesRowFocus()` (cancels `FocusDirection.Right` exit on partial rows) and `dragHandle = null` on TV `ModalBottomSheet`.
