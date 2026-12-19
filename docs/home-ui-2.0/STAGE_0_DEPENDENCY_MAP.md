# Stage 0 — Dependency Map

Mapping of state holders, repositories, singletons, and navigation callbacks consumed by Home and Online Home.

---

## 1. Host & ViewModel (`MTPlayerApp.kt` & `MainViewModel.kt`)

`MTPlayerApp.kt` (`lines 723–815`) wires `HomeScreen` to:

- **`MainViewModel` (`ui/viewmodel/MainViewModel.kt`):**
  - `storageStats: StateFlow<StorageStats>`
  - `rawAudioTracks`, `recentlyPlayedTracks`, `mostPlayedTracks`, `rawVideoItems` (filtered by `MainViewModel` / `MTPlayerApp` into `filteredTracks`, `filteredVideos`)
  - `playbackState: StateFlow<PlaybackState>` (`isPlaying`, `currentTrack`, `durationMs` — position ticks isolated in `playbackPositionMs` to avoid 300ms full-tree recomposition)
  - Callbacks: `playTrack(track, queue, at)`, `playVideo(video, list)`, `togglePlayPause()`, `openNowPlaying()`, `openTrackOptions()`, `showVideoDetails()`, `toggleVideoFavorite()`, `onToggleFavorite()`, `scanMedia()`
- **Tab & Sub-Route Navigation (`MTPlayerApp.kt` + `Screen.kt`):**
  - Top-level tabs via `navigateTop(route)`: `Screen.Home`, `Screen.Videos`, `Screen.Library` (+ `openMusic(...)`, `openVideos(...)`).
  - Sub-routes via `navigateSub(route)`: `Screen.OnlineSearch`, `Screen.OnlineTitle`, `Screen.OnlineRow`, `Screen.OnlineHistory`, `Screen.OnlineUpcoming`, `Screen.OnlineLibrary`, `Screen.Extensions`, `Screen.ExtensionMarket`, `Screen.SourcesHub`, `Screen.Downloads`, `Screen.Stats`, `Screen.WebSites`, `Screen.SourceHealth`, `Screen.WatchTogether`, `Screen.Tracking`, `Screen.Backup`, `Screen.Settings` (with `SettingsLaunch.request(category)`).

---

## 2. Online, Extension & Feed Dependencies

| Dependency | Package / File | Role on Home |
|---|---|---|
| `ExtensionManager` | `online/ExtensionManager.kt` | `state` (`ready`, `generation`, `usable`, `installed`), `feedProviders(adultOn, adultPrivate, contentMode)` |
| `OnlineRepository` | `online/OnlineRepository.kt` | `feedHome(api)` (cached), `home(api, force)`, `takeStaleHome(name)`, `page(api, pageName, pageData, page)`, `previews` |
| `HomeMemory` & `ExtensionFeed` | `ui/screens/home/HomeOnline.kt` | Process-scoped `ExtensionFeed` + `YumixRandom` + `seed` |
| `YumixMemory` | `ui/screens/online/OnlineHomeScreen.kt` | Process-scoped `homes`, `inflight`, `explore`, `exploreShown`, `generation` |
| `ExtensionSpeed` | `online/ExtensionSpeed.kt` | Orders fastest extensions first (`FeatureFlags.Flag.E4_SPEED_ORDER`) |
| `PriorityGate` | `online/PriorityGate.kt` | Lanes (`VISIBLE`, `PICKED`, `BACKGROUND`) limiting concurrent extension calls |
| `FeedWorkingSet` | `online/FeedWorkingSet.kt` | Limits initial live extensions on low-RAM devices (`FE4_WORKING_SET`) |
| `TitleDedupe` | `online/TitleDedupe.kt` | Deduplicates titles across extensions on `"All"` feed (`acrossExtensions`, `exploreCandidates`) |
| `OnlineBookmarks` | `online/OnlineBookmarks.kt` | `items`, `marks`, `ensureLoaded()`, `toggle()`, `toggleFavorite()` |
| `OnlineHistory` | `online/OnlineHistory.kt` | `entries`, `forFeed(...)` (powers `resumeVideo` on Home and `ContinueRow` / `ResumeSlide` on Online Home) |
| `NewEpisodesWorker` | `online/NewEpisodesWorker.kt` | `checkSoon(context)` triggered when any bookmark has `notify == true` |
| `Inbox` | `notify/Inbox.kt` | `items` (`EPISODE` alerts used by `episodeCards()` for `foundAt`) |
| `SourceHub` | `sources/SourceHub.kt` | `state.generation`, `mangaProviders().size`, `ecosystemOf(api)` |

---

## 3. Playback, Local Media, YouTube & Downloads

| Dependency | Package / File | Role on Home |
|---|---|---|
| `LastPlayed` | `player/LastPlayed.kt` | `audio`, `queue`, `continueQueue(...)` for audio resume |
| `PlayCounts` | `data/PlayCounts.kt` | `entries`, `ensureLoaded()`, `learnAdult()`, `remove()` for "Most played" |
| `PrivateDownloads` / `OnlineDownloads` | `online/download/` | `visibleState()`, `DownloadGroups.split()` for active download badge on Spaces tile |
| `YouTube` / `YtTopics` / `YtHistory` / `YouTubePlayback` | `youtube/` | Powers `MoodSection` feeds, topic moods, and YouTube item playback |

---

## 4. Profiles, Security, Settings & Diagnostics

| Dependency | Package / File | Role on Home |
|---|---|---|
| `Profiles` | `profiles/Profiles.kt` | `profiles`, `currentFlow`, `ContentMode` (`STANDARD`, `STRICT_BLOCK`, `NSFW_ONLY`) |
| `OnlineSettings` | `online/OnlineSettings.kt` | `adult`, `adultPrivate` |
| `AdultContent` | `online/AdultContent.kt` | `loadedAdultApis()`, `knownAdult()`, `hidePlay()`, `isAdultApi()`, `hasAdultKeyword()` |
| `HomeLayout` | `ui/screens/home/HomeSections.kt` | `hidden` StateFlow (`home_layout` prefs) for section visibility |
| `SetupGuide` / `ExploreTour` | `ui/screens/extras/` | `cardHidden`, `onboarding`, `rememberSetupStatus()`, `tourTarget(...)` |
| `Connectivity` | `network/Connectivity.kt` | `online` StateFlow for offline context line & mood fallback |
| `HeatGuard` | `player/HeatGuard.kt` | `allowDecorativeMotion()` gates `HeroCarousel` auto-advance |
| `FeatureFlags` | `FeatureFlags.kt` | `HOME_SPACES_MORE`, `PROFILE_STATS`, `E4_SPEED_ORDER`, `FE_PRIORITY_GATE`, `FE4_WORKING_SET`, `FE3_FIRST_ROW`, `FE4_FEED_FRAMES`, `TAB_NEXT_FRAME`, `FEED_STAGED_REVEAL`, `UPCOMING`, `YUMIX_TAG_SECTIONS` |
| `DrawCounter` | `diagnostics/DrawCounter.kt` | `DrawCounter.hit("home")` / `DrawCounter.hit("yumix")` (FREEZE-4 instrumentation) |
