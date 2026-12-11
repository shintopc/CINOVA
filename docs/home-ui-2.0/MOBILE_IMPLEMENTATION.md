# CINOVA Home UI 2.0 — Mobile Implementation (`MOBILE_IMPLEMENTATION.md`)

- **Breakpoint:** `HomeWindowSizeClass.COMPACT` (`maxWidth < 600.dp`, `isTv = false`).
- **Header (`HomeHeader.kt`):** Compact top bar with CINOVA logo/wordmark, Search icon pill, Customize icon pill, and Profile pill.
- **Hero (`HomeHeroSection.kt`):** Full-width cinematic hero (`224.dp` height, `196.dp` in compact height) with peek of next slide (`24.dp` end padding), dark horizontal + vertical scrims, accent bottom glow, `Hanko` new badge, rating, Play & Details buttons, and animated dots.
- **Continue Watching (`HomeContinueWatchingSection.kt`):** Full-width video resume card (`home_continue_video`) plus audio resume card (`home_continue_audio`) when `continueTrack != null`.
- **Spaces & Shelves:** 4-column Spaces grid, `HomePosterShelf` (`112.dp` cards), and 3-column Cinova Random grid.
