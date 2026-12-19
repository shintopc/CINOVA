# CINOVA Home UI 2.0 — Master Architecture (`MASTER_ARCHITECTURE.md`)

## 1. Design Direction
**Option C — Best of Both:**
- **Nuvio:** Cinematic hero presentation (`HomeHeroSection`), dark scrim blending, metadata/rating tags, Play + Details CTAs, and clean horizontal poster shelves (`HomePosterShelf`).
- **Hikari:** Organized navigation, focus-driven TV stage (`TvCinematicHero` + `TvPosterShelf`), debounced async hero updates, and D-pad-first ergonomics.
- **CINOVA:** Complete preservation of `HomeScreen` callbacks, `MainViewModel`, `HomeMemory`, `YumixMemory`, `ExtensionManager`, `Profiles.ContentMode`, `HomeLayout` customization, `NavPrefs`, `TvMode`, and Japanese editorial tokens (`Yume`, `YuSection`, `KanjiMark`, `Hanko`).

## 2. Package Structure
```
app/src/main/java/com/shintopc/cinova/ui/screens/home/
├── HomeScreen.kt          # Orchestrates state & renders adaptive v2 layout
├── HomeSections.kt        # HomeLayout prefs, EpisodeCard, HeroSlide, EpisodesEmpty
├── HomeOnline.kt          # ExtensionFeed, HomeMemory, newArrivals, YumixRandom
├── HomeMoods.kt           # Mood of the hour & YouTube topic moods
└── v2/
    ├── HomeLayoutSpec.kt           # Window-size breakpoints + TV mode
    ├── HomeDesignTokens.kt         # Shapes, aspect ratios, scrims, TV focus tokens
    ├── HomeMotion.kt               # Restrained motion specs + reducedMotion()
    ├── HomeUiModels.kt             # @Immutable UI models
    ├── HomeSectionHeader.kt        # Wraps YuSection
    ├── HomeLoadingStates.kt        # Hero, shelf, and grid shimmer skeletons
    ├── HomeEmptyStates.kt          # Profile-aware empty & error states
    ├── HomeHeader.kt               # Compact branding + search + customize + profile
    ├── HomeHeroSection.kt          # Nuvio-inspired cinematic hero carousel
    ├── HomeContinueWatchingSection.kt # Video + Audio resume cards
    ├── HomePosterShelf.kt          # Reusable horizontal poster shelf
    ├── TvCinematicHero.kt          # Hikari-inspired focus-driven TV hero
    └── TvHomeStage.kt              # Focus-aware TV poster shelf
```

## 3. Data & Business Logic Invariants
- No duplicate databases, playback managers, or extension managers were introduced.
- `HomeScreen` retains its exact public signature and `MTPlayerApp.kt` wiring.
- `OnlineHomeScreen` and `OnlineHomeHero` keep their own `YumixMemory` / `PriorityGate` / `TitleDedupe` data layer while sharing `HomeLayoutSpec`, `HomeDesignTokens`, and `HomeMotion` visually.
