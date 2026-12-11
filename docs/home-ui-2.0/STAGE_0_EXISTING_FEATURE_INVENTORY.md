# Stage 0 — Existing Feature Inventory & Preservation Matrix

Every feature below was verified in `HomeScreen.kt`, `HomeSections.kt`, `HomeOnline.kt`, `HomeMoods.kt`, `OnlineHomeScreen.kt`, `OnlineHomeHero.kt`, and `MTPlayerApp.kt`. All must remain 100% operational in CINOVA Home UI 2.0.

---

## 1. HomeScreen Features (`ui/screens/home/`)

| Feature | Source Location | State / Data Source | Callbacks / Navigation | Preservation Requirement |
|---|---|---|---|---|
| **Developer Banner** | `HomeScreen.kt:467-469, 883-1006` (`DeveloperMarqueeBanner`) | `reducedMotion()`, infinite marquee animation | None (display only) | Preserve exact branding (`DEVELOPED BY SHINTO PC`), orange `#FF7A00`/`#FF9100` styling, and reduced-motion static fallback. |
| **Context Line** | `HomeScreen.kt:445-450, 471`, `HomeSections.kt:357-363` | `episodeCards`, `Connectivity.online` | None | Preserve new-episode summary & offline message (`home_context_line` tag). |
| **Setup Progress Card** | `HomeScreen.kt:323-325, 474-479, 762-805` (`SetupCard`) | `rememberSetupStatus()`, `SetupGuide.cardHidden`, `SetupGuide.onboarding` | `SetupGuide.show(checklist = true)`, `SetupGuide.hideCard(context)`, `ExploreTour.start()` | Preserve progress ring, Tour pill, Hide button, and `home_setup_card` / `home_setup_explore` / `home_setup_hide` tags. |
| **Spaces Grid (Core)** | `HomeScreen.kt:401-411, 482-493, 1009-1064` (`FeatureTile`) | `huesCount`, `yumixSources`, `activeDownloads`, `contentMode` | `onOpenHues`, `onOpenHueStore`, `onOpenShortcut(MARKET)`, `onOpenLive`, `onOpenSources`, `onOpenDownloads` | Preserve all 6 core tiles (`Cinova`, `Extensions`, `Market`, `Live TV` [hidden in `NSFW_ONLY`], `Sources`, `Downloads` with active badge), Japanese kanji seals, `tourTarget("home_spaces_grid")`, and `spacesRowFocus()`. |
| **Spaces "See more" (Go to & Quick Settings)** | `HomeScreen.kt:414-444, 496-538, 1067-1145` (`SpacesMoreButton`) | `FeatureFlags` (`HOME_SPACES_MORE`, `PROFILE_STATS`), `LocalTvMode.current`, `spacesExpanded` | `onOpenShortcut(HomeShortcut.*)` (19 enum values) | Preserve all shortcuts (`PROFILES`, `STATS`, `UPCOMING`, `SEARCH`, `MY_LIST`, `HISTORY`, `WEBSITES`, `SOURCE_HEALTH`, `TOGETHER`, `THEME`, `NETWORK`, `TRACKING`, `PLAYER`, `NAV_BAR`, `PRIVACY`, `BACKUP`), `ExploreTour.advanceIfAt("spaces_more")`, and `home_spaces_more` tag. |
| **Continue Watching (Video)** | `HomeScreen.kt:291, 542-565, 810-855` (`ContinueCard`), `MTPlayerApp.kt:711-720` | `resumeVideo: ResumeVideo?` (from `OnlineHistory.forFeed`) | `resumeVideo?.onClick ?: onNavigateToVideos` (`openOnline`) | Preserve `home_continue_video`, `home_continue_video_play`, progress bar, thumbnail headers (`PosterImage` / `AsyncImage`), and empty fallback ("Open videos"). |
| **Audio Resume Helper** | `HomeScreen.kt:303-314` | `LastPlayed.audio`, `LastPlayed.queue`, `selectedTrack`, `recentlyPlayed` | `onResumeTrack(t, queue, at)` / `onTrackClick(t, queue)` | Preserve `LastPlayed.continueQueue` resolution and resume position logic for Home UI 2.0 audio resume surfaces. |
| **New Episodes Carousel** | `HomeScreen.kt:338-345, 568-601`, `HomeSections.kt:124-307` (`EpisodeCarousel`, `HeroCarousel`, `EpisodesEmpty`) | `OnlineBookmarks.items`, `Inbox.items`, `NewEpisodesWorker.checkSoon`, `feed.ready` | `onOpenOnlineTitle(it.bookmark.toItem())`, `onOpenHues`, `onOpenHueStore` | Preserve auto-advancing 6s `HeroCarousel` (pauses on touch, focus, reduced motion, `HeatGuard`), `EpisodeCard` / `HeroSlide`, `Hanko` badge, `home_next_episodes`, and `EpisodesEmpty`. |
| **New Arrivals** | `HomeScreen.kt:350, 604-627`, `HomeOnline.kt:134-156` (`newArrivals`) | `feed.ready`, fallback to `recentVideos` sorted by `dateAdded` | `onOpenOnlineTitle(item)`, `onVideoClick(a, local)`, `onOpenHues` | Preserve `home_new_arrivals` tag, extension interleaving, and local video fallback when `channels.isEmpty()`. |
| **Most Played** | `HomeScreen.kt:354-387, 630-664` | `PlayCounts.entries`, `mostPlayed`, `recentVideos`, `adultOn`, `adultPrivate`, `adultLoaded`, `contentMode` | `onVideoClick`, `onOpenOnlineTitle`, `onPlayYouTube`, `PlayCounts.remove` | Preserve 18+ / `ContentMode` (`STANDARD`, `STRICT_BLOCK`, `NSFW_ONLY`) filtering, `home_most_played` tag, and per-card remove button. |
| **Cinova Random (Endless)** | `HomeScreen.kt:390-397, 667-699`, `HomeOnline.kt:163-224` (`YumixRandom`) | `HomeMemory.seed`, `HomeMemory.random(seed)`, `channels`, `feed.providers` | `onOpenOnlineTitle`, `onOpenRow`, `Shuffle` (`HomeMemory.seed`), `random.more(...)` | Preserve `home_feed`, `home_feed_shuffle`, `home_random_group`, `home_random_more`, near-end auto-paging, and `HomeMemory` process persistence. |
| **Empty Sources State** | `HomeScreen.kt:701-719` | `channels.isEmpty()`, `contentMode` | `onOpenShortcut(MARKET)` (for `NSFW_ONLY`) or `onOpenHueStore` | Preserve profile-aware empty state copy and CTAs. |
| **Customize Home Sheet** | `HomeScreen.kt:326-327, 720-750`, `HomeSections.kt:86-118` (`HomeLayout`) | `HomeLayout.hidden` (`home_layout` prefs, `hidden_v5`) | `HomeLayout.toggle(context, key)` | Preserve all 7 section keys (`episodes`, `spaces`, `moods`, `new`, `most`, `yt`, `random`), `home_customize` pill, `home_customize_sheet`, and `home_customize_$key` tags. |
| **Mood of the Hour** | `HomeScreen.kt:1150-1234` (`MoodSection`), `HomeMoods.kt` | `HomeMoods`, `YouTube.feed`, `YtTopics`, `channels` | `onPlayYouTube`, `onOpenOnlineTitle`, `onNavigateToMusic` | Preserve `HomeMoods` & `MoodSection` implementation and `"moods"` visibility key. |

---

## 2. Online Home Features (`ui/screens/online/OnlineHomeScreen.kt` & `OnlineHomeHero.kt`)

| Feature | Source Location | Preservation Requirement |
|---|---|---|
| **Extension Top Strip & Filter Sheet** | `OnlineHomeScreen.kt:359-411` | Preserve `online_extension_bar`, `online_market`, `online_extensions` (error badge), `online_filter` (`SourceFilterSheet` with `PinnedExtensions`, `ExtensionLabels`, `SourceHub.ecosystemOf`). |
| **Spotlight & Resume Hero Carousel** | `OnlineHomeHero.kt:94-271` (`HeroCarousel`, `ResumeSlide`) | Preserve `online_hero`, `online_hero_card`, `online_hero_resume`, Play/My List/Favorite/Details actions, and focus/touch/reduced-motion pause rules. |
| **Online Continue Row** | `OnlineHomeHero.kt:324-354` (`ContinueRow`) | Preserve `online_continue`, `online_continue_card`, `PosterActionsSheet` long-press, progress bar. |
| **My List & Favorites Shelves** | `OnlineHomeScreen.kt:602-611` | Preserve `OnlineBookmarks` filtering (`listed`, `favorite`) and `PosterShelf`. |
| **Upcoming Banner** | `OnlineHomeScreen.kt:613-616` | Preserve `UpcomingBanner` gated by `FeatureFlags.UPCOMING`. |
| **Fresh, Latest & Per-Extension Shelves** | `OnlineHomeScreen.kt:617-634` | Preserve `TitleDedupe.acrossExtensions`, `buildMixFeed`, `YumixFeed.latest`, `mixGroups`. |
| **More to Explore (Endless Grid)** | `OnlineHomeScreen.kt:512-583, 635-650` | Preserve `YumixMemory.explore` / `exploreShown`, `TitleDedupe.exploreCandidates`, `pageExplore()`. |
| **Single-Extension `HuePage`** | `OnlineHomeScreen.kt:667-718` | Preserve `BackHandler`, `TabSwap`, `ActiveFilterBar`, `OtherCopy` recovery, `onOpenRow`. |
| **Pull-to-Refresh & Offline Handling** | `OnlineHomeScreen.kt:428-454` | Preserve `PullToRefreshBox`, `YumixFeed.afterRefresh`, and `YumixMemory.resetExplore()`. |

---

## 3. Ecosystem, Security & Playback Invariants

- **Profiles & Content Filtering:** `Profiles.ContentMode` (`STANDARD`, `STRICT_BLOCK`, `NSFW_ONLY`) + `OnlineSettings.adult` / `adultPrivate` must continue to gate `ExtensionManager.feedProviders(...)`, `PlayCounts`, `OnlineHistory.forFeed`, and Spaces tiles.
- **Hidden Developer & Security Routes:** `Screen.DeveloperAccess` and `Screen.DeveloperOptions` remain hidden from normal Home UI; licensing, integrity (`INTEGRITY_BYTES`), and PIN protection are untouched.
- **Playback & Resume:** `MainViewModel` (`playTrack`, `playVideo`, `togglePlayPause`, `openNowPlaying`), `LastPlayed`, `OnlineHistory`, and `YouTubePlayback` callbacks remain the single source of truth.
