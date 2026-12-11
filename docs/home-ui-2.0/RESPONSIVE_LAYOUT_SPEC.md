# CINOVA Home UI 2.0 — Responsive Layout Specification (`RESPONSIVE_LAYOUT_SPEC.md`)

Implemented in [HomeLayoutSpec.kt](file:///data/user/0/ai.antigem/files/home/CINOVA/app/src/main/java/com/shintopc/cinova/ui/screens/home/v2/HomeLayoutSpec.kt).

## 1. Breakpoints & Device Classification
Window-size classes are computed from actual available `maxWidth` (supporting rotation, split-screen, resizable windows, and foldables):

| Size Class | Width Range | Device Category (non-TV) | Gutters | Section Gap | Hero Height (Normal / Compact Height) | Space Cols | Random Cols | Continue Cols |
|---|---|---|---|---|---|---|---|---|
| `COMPACT` | `< 600dp` | `MOBILE` | `16dp` | `20dp` | `224dp` / `196dp` | `4` | `3` | `1` |
| `MEDIUM` | `600dp – 839dp` | `TABLET` | `20dp` | `24dp` | `264dp` / `220dp` | `6` | `4` | `2` |
| `EXPANDED` | `840dp – 1199dp` | `TABLET` | `24dp` | `26dp` | `296dp` / `240dp` | `6` | `5` | `2` |
| `LARGE` | `>= 1200dp` | `TABLET` | `28dp` | `28dp` | `324dp` / `260dp` | `8` | `6` | `3` |

## 2. Android TV Classification
- TV mode is determined exclusively by `LocalTvMode.current` (`TvMode.kt`), never by window width alone.
- When `isTv == true`: `deviceCategory = TV`, `horizontalGutter = 32dp`, `heroHeight = 300dp` (`240dp` if compact height), `heroMaxTextWidth = 560dp`, `posterWidth = 136dp`, `spaceColumns = 6` (`8` at `LARGE`), `randomColumns = 5` (`6` at `LARGE`).
