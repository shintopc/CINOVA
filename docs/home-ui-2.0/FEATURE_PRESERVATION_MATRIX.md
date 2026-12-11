# CINOVA Home UI 2.0 — Feature Preservation Matrix

| Feature | Status | Implementation Location | Notes |
|---|---|---|---|
| Developer Marquee Banner | Preserved | `HomeScreen.kt` | Exact branding & reduced-motion fallback intact |
| Context Line | Preserved | `HomeScreen.kt`, `HomeSections.kt` | New episode & offline status |
| Setup Progress Card & Explore Tour | Preserved | `HomeScreen.kt` | `home_setup_card`, `home_setup_explore`, `home_setup_hide` |
| Spaces Grid & See More (19 shortcuts) | Preserved | `HomeScreen.kt` | Adaptive columns via `HomeLayoutSpec.spaceColumns`, `spacesRowFocus()` preserved |
| Continue Watching (Video) | Preserved & Upgraded | `HomeContinueWatchingSection.kt` | `home_continue_video`, `home_continue_video_play`, progress & headers |
| Continue Watching (Audio) | Preserved & Surfaced | `HomeContinueWatchingSection.kt` | `LastPlayed` resume, play/pause, Now Playing navigation |
| New Episodes Carousel | Preserved & Upgraded | `HomeHeroSection.kt`, `HomeScreen.kt` | `home_next_episodes`, pauses on touch/focus/reduced-motion/`HeatGuard` |
| New Arrivals & Local Fallback | Preserved & Upgraded | `HomePosterShelf.kt`, `HomeScreen.kt` | `home_new_arrivals`, `TvPosterShelf` on TV |
| Most Played (Songs & Videos) | Preserved | `HomeScreen.kt` | `Profiles.ContentMode` & `AdultContent` filtering intact |
| Cinova Random (Endless) | Preserved | `HomeScreen.kt`, `HomeOnline.kt` | `HomeMemory`, Shuffle, `randomColumns` adaptive |
| Empty Sources State | Preserved | `HomeEmptyStates.kt` | `NSFW_ONLY` vs `STANDARD` copy |
| Customize Home Sheet | Preserved | `HomeScreen.kt`, `HomeLayout` | `home_customize_sheet`, TV `dragHandle = null` |
| Online Home & `HuePage` | Preserved & Aligned | `OnlineHomeScreen.kt`, `OnlineHomeHero.kt` | Uses `HomeLayoutSpec`, `HomeDesignTokens`, `HomeMotion` |
| TV Nav Rail & Focus Restoration | Preserved | `TvNavRail.kt`, `TvPageFocus.kt` | Untouched and compatible |
| Profiles, Security, Licensing, Dev Options | Preserved | `MTPlayerApp.kt`, `Profiles.kt` | Untouched |
