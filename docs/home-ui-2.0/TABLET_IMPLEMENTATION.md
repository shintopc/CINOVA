# CINOVA Home UI 2.0 — Tablet Implementation (`TABLET_IMPLEMENTATION.md`)

- **Breakpoints (`HomeLayoutSpec.kt`):**
  - `MEDIUM` (`600dp–839dp`): `20dp` gutters, `264dp` hero (`220dp` compact height), `460dp` max hero text width, `124dp` posters, `6` Space columns, `4` Random columns.
  - `EXPANDED` (`840dp–1199dp`): `24dp` gutters, `296dp` hero (`240dp` compact height), `520dp` max hero text width, `132dp` posters, `6` Space columns, `5` Random columns.
  - `LARGE` (`>= 1200dp`, non-TV): `28dp` gutters, `324dp` hero (`260dp` compact height), `580dp` max hero text width, `140dp` posters, `8` Space columns, `6` Random columns.
- **Layout Adaptations:**
  - `HomeHeroSection` constrains text width (`heroMaxTextWidth`) and displays a crisp 2:3 poster preview on the right (`spec.isWide`).
  - `HomeContinueWatchingSection` places Video and Audio resume cards side-by-side in a 2-column `Row` when both are available.
  - Supports rotation, split-screen, and foldable resizing via `BoxWithConstraints(maxWidth, maxHeight)`.
