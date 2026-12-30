# Changelog

All notable changes to CINOVA.

Older entries name files under `docs/`. Those notes moved to a private repository on 2026-11-25; licence texts
are now in [`licenses/`](licenses/).

## v3.2.0: Hybrid Unified Search and CINOVA NEXUS engine (opt-in)

Adds Hybrid Unified Search and the CINOVA NEXUS multi-source search engine to CINOVA Android behind
Developer Options feature flags (both **OFF by default**). Classic search, Details navigation, and
existing three-provider progressive playback resolution remain unchanged.

### New
- **Hybrid Unified Search (Developer Options, OFF by default):** Groups identical movies and series
  across providers into a single card with a compact source-count badge, a quick source picker sheet,
  in-Details alternative source switching, manual provider selection lock, and automatic fallback for
  auto-selected sources. Optional release-year metadata (`OnlineItem.year`, JSON key `"y"`) is
  backward-compatible with older cached entries.
- **CINOVA NEXUS Multi-Source Search Engine (Developer Options, OFF by default):** Adds a
  priority-scheduled multi-provider search coordinator (`ProviderScheduler`), incremental aggregator
  with cached parsed metadata and deterministic unique `groupId` keys (`IncrementalSearchAggregator`),
  local-first Stage A results (`SmartSearchCache` + bookmarks + history + previews), wave loading
  (60 providers per wave with `"Search next"`), adaptive debouncing, debounced non-blocking persistence
  (`ProviderPerformanceTracker`, `ExtensionSpeed`), and live developer diagnostics (`SearchAnalytics`).

### Fixed
- **Wave completion race (P1-1):** Waves stay active through analytics, flush, and terminal publish
  under a monotonic `waveGen` guard so an earlier wave cannot overwrite a newer wave's state or mark
  a query complete prematurely.
- **Session lifecycle and reuse (P1-2, P1-6):** Explicit `SessionStatus` prevents reusing cancelled
  sessions after rotation or `OnlineSearchPending` re-entry, hides dead `"Search next"` actions when
  no valid wave context exists, and replaces the pre-click detail flag with back-stack-aware and
  `isChangingConfigurations`-aware disposal in `OnlineSearchScreen`.
- **Stale query isolation (P1-3, B4):** Query-generation-guarded aggregator operations and atomic
  `CoroutineStart.LAZY` job registration prevent older queries from resetting or polluting newer
  results, and empty Stage A results explicitly clear `localCount` and `groups`.
- **Stale cache refresh consistency (P1-4):** Successful live refreshes replace stale items even
  when returning zero results; failed refreshes preserve stale entries under `ProviderStatus.STALE`.
- **Duplicate provider invalidation (P1-5):** `ExtensionManager` resolves post-disambiguation runtime
  `MainAPI.name` values before unloading so disabling or uninstalling a duplicate extension only
  invalidates that provider.
- **Retry isolation, Search Next after failure, and bounded LRU cache (B1–B3):** Retries stay scoped
  to the retried query without re-ingesting prefix groups, `"Search next"` remains visible when Wave 1
  providers fail with remaining providers available, and `OnlineRepository.searchCache` uses a
  thread-safe `BoundedLruCache(256)` instead of clearing the entire cache.

### Verification
- Verified on the pure-JVM test suite (`NexusSearchEngineTest`, `UnifiedSearchGrouperTest`,
  `UniversalTitleMatcherTest`, `TitleDedupeTest`, `SearchRankerTest`, `SearchJoinTest`,
  `SourceHubAndDiagnosticsTest`, `UniversalBatchStatusTest`, `SearchTimeoutTest`) and Android mobile
  debug build (`assembleMobileDebug`). Robolectric and device UI verification run in CI / on device.

## v2.3.0: novels, rotation, profile pictures, a new splash and calmer loading

Follows 2.2.0. Update straight from 2.2.0, 2.1.0 or 2.0.0; profiles, history, downloads and settings carry over.
Every item says how it was checked: (CI) = unit / build tests in GitHub Actions, (emulator) = run on an Android
emulator with the real app (API 36, and API 33 low-RAM where it says so). Nothing below was checked on a real
phone yet. Where a check could not be run, the item says so.

### New
- Novels. Add LNReader's plugin list under Home › See more › Novels, install a source (for example AllNovel or
  Royal Road), browse, open a novel, read with A− / A+ text size, keep your place, Continue and Saved
  (NOVEL-1, CI + emulator device test on API 36 and API 33 low-RAM + emulator run with AllNovel: list, a novel
  with 3,956 chapters, chapter 1 text, "Continue · Chapter 1" and the Continue tab; the text-size buttons were not
  pressed in that run).
- A site that asks for a person check (Royal Road on some networks) now says so in CINOVA's words and offers
  "Open <site>" and "Try again": you finish the check yourself on the site's page and the novel loads again. Nothing
  is solved for you (NOVEL-2, CI + emulator: Royal Road on GitHub's network showed this card).
- Rotate the video in 90° steps (90 / 180 / 270) from the player, and "Reset rotation" in More options, without
  reloading the video (ROT-1, emulator device test).
- A picture per profile: pick one from the gallery, change or remove it; profiles without one keep the default
  avatar, and it stays after a restart (PROFILE-PIC-1, emulator).
- A signature splash: the moon logo, "CINOVA" and "Music · Video · Streams" in light and dark, then a crossfade to
  Home with no black or white flash. It is shorter (0.7 s, 0.3 s with reduced motion) and a tap skips it
  (SPLASH-2, emulator frame-by-frame).
- Skeleton loading on every feed (Home, CINOVA, details, Live TV, novels): shaped placeholders instead of spinners,
  nothing flashes when the page is already cached, and "Remove animations" gives a still skeleton (SKELETON-2,
  emulator).
- Anime4K Enhancement V2 beside the classic one, with presets and an in-player control; Classic stays (A4K-2, CI).
- Source Finding V2 beside V1 for CINOVA Catalog titles (FIND-2, CI).
- Tracking V2: tracker updates wait on disk until they are sent, titles are matched safely, and manga and novel
  chapters are tracked too. It is a switch in Settings (findable in Settings search); V1 stays (TRACK-2, CI +
  emulator for the switch).
- Live TV: search channels by name, a Country sheet with search and counts, and one genre row instead of two
  (LIVE-1, LIVE-1b, LIVE-1c, emulator).
- CINOVA "Show videos from": 30 pins, a filter by source and the search behind an icon (YF-2, emulator: "Pinned 2 of
  30" stays after a relaunch).
- A picked extension opens on its own sections, each with "See all" (EXT-SEC-1, emulator: Watch32 → Trending Movies).
- Upcoming: a rotating "Coming up" card on CINOVA and three filter buttons with countries and categories from the
  data (UP-BANNER-1, UP-FILTER-1, emulator).
- Extension Market Discover filters by source and repository from the loaded index (MKT-FILTER-1, emulator).
- Sources page split into Installed, Browse and Repositories (SRC-HUB-1, emulator).
- Websites: "+" reads the site's name, a search icon, recently visited sites, a browser bar with Back / Forward /
  Reload / Open in Chrome, and an element blocker (WEB-5, WEB-RECENT-2, emulator).
- Settings › Video player: switch any player button off and change the order (PC-1, emulator).
- Video details: release date, IMDb votes, director, writers, companies, cast and trailers, showing only what
  exists for that title, on the details page and on the watch page. "Reading video details…" no longer stays forever
  when nothing plays (META-1, META-1b, emulator: Interstellar showed release date, certificate, director, writers,
  companies, three cast members and two trailers).
- Skip intro on any cut and a new Skip outro, from AniSkip and IntroDB (SKIP-1, SKIP-2, SKIP-3, emulator).
- Manga translation reads the right language, says what it is doing, manages language packs and reads lines cut by
  a webtoon strip seam (TL-2, TL-3, emulator with on-device ML Kit).
- One place for every site security check: Extensions › Security checks lists each site with its state, "Check
  now" and "Forget". A passed check is reused instead of asking again; CINOVA never solves a CAPTCHA for you
  (VERIFY-1, VERIFY-2, emulator: AnimePahe's popup no longer comes back).
- Link-chain helper in CINOVA's browser for shorteners and ad chains: it follows the real redirects, sends media to
  the player, offers files as files and stops at a human check for you to pass. A short link that needs the page browser now says "This is a short
  link", and a site check says "The site asks for a check", instead of "a web page, not a media file"
  (ADCHAIN-1, ADCHAIN-2, ADCHAIN-3, emulator on test pages and on shrinkme.click / srnky.com; see Known limits).
- The built-in CINOVA source has a legal free anime part; its episodes play in CINOVA's own player (ANIME-1,
  ANIME-2, ANIME-3, emulator; see Known limits).
- DiskWala links open through a Telegram downloader bot's mini app inside CINOVA (DW-BOT-1, CI).

### Fixed
- Settings pages no longer show the Settings home through them while they open (NAV-2, NAV-3, NAV-4, emulator
  device test and frame timing).
- Telegram: public videos play in CINOVA instead of sending you to the Telegram app, and the page no longer shows
  the last website's shortcut (TG-PLAY-1, TG-TAB-1, emulator).
- "Up next" only lists the list the video came from, never unrelated Live TV channels (UP-NEXT-1, emulator).
- Seeking: an error right after a seek reopens the link at the place you sought to (SEEK-1, emulator device test).
- Torrents: shared info-hashes and magnet links are resolved and reach the torrent player, titled by their name;
  the built-in engine recovers from stuck pieces and long pauses (TOR-1, TOR-2, TOR-3, MAG-TITLE-1, B31-*, emulator).
- Downloaded manga chapters are in chapter order, and Previous / Next work offline (MANGA-ORDER-1, emulator device
  test).
- The stream finder finds playlists in every frame and no longer plays a site's logo (SD-1, SD-2, emulator).
- TeraBox plays the full video once you sign in, never the 30-second preview, under its file name (TB-PREVIEW-1,
  TB-PREVIEW-2, TB-LOGIN, emulator with a test account).
- CINOVA "All" shows one card per title across extensions, and Home and CINOVA show the same source count (DEDUP-1,
  COUNT-1, emulator).
- Multiline searches are kept and shown whole in search history (SEARCH-ML-1, emulator).
- The update popup names the real step and says "Update completed!" after installing; it never names the hosting
  service (UPD-MSG-1, emulator device test).
- The player error card fits the portrait player (ERR-CARD-1, emulator).
- An extension's invisible 1 × 1 web page can no longer take the focus or be read by screen readers (A11Y-EXT-1, emulator device test on API 36 and API 33 low-RAM).
- A YouTube refusal now says what happened in plain words (ANIME-3b, CI).

### Changed
- Bottom bar: labels, an active pill and a bar that stands off the page. Same tabs, same order, same destinations
  (NAV-BAR-2, emulator).
- Shorter README; internal notes moved out of the public repository (DOC-README-1, README-2, DOCS-MOVE-1).
- An unused library removed (DEP-1, CI).

### Known limits
- Signed-in Telegram (own avatar and name, chat counts, video gallery) needs a real account on the test phone:
  TG-8ABC-1 is CI-tested; the signed-in emulator check is listed in the manual test list.
- Some sites block GitHub's test network (animepahe.pw, MovieBox, Royal Road's Cloudflare check, YouTube for the
  anime part, shrinkme.click). CINOVA reports this honestly on those networks; playback there was not shown on CI.

## v2.2.0: online at once, one Back, solid themes

Follows 2.1.0. Update straight from 2.1.0, 2.0.0 or 1.9.0; profiles, history, downloads and settings carry over.
Every item says how it was checked: (CI) = unit / build tests in GitHub Actions, (emulator) = run on an Android
emulator with the real app, (not yet on a real phone) where that is still open. Nothing below was checked on a real
phone yet; docs/UNVERIFIED-QUEUE.md lists the open real-device checks.

### Fixed
- Online pages work right after a fresh install or an update. Extension Market, YouTube, CINOVA, online music and Live TV
  could stay unusable for 3 to 5 minutes: a push-notification sync re-queued itself without end and flooded Android's
  job queue (153,438 queue errors in 2.1.0, 4 now). Firebase notifications and Cloudflare DNS are kept
  (ONLINE-INIT-1, emulator).
- Start-up no longer waits on one slow DNS resolver: the built-in Cloudflare DNS gets 3.5 s, then the phone's own DNS
  (ONLINE-INIT-1, CI).
- Live TV lists loaded only after about 3 minutes on networks without IPv6. An IPv6-only DNS answer now asks again for
  IPv4 (IPv4 used at 17.5 s instead of 174.5 s) (LIVE-DNS-1, CI + emulator).
- Live TV on a slow or broken connection shows the saved list at once instead of "0 channels". The saved list is
  replaced only by a complete download, the smallest list loads first, and failed automatic updates wait 1, 2, 4 ...
  30 minutes; pulling to refresh always tries again. After a relaunch all 7,555 channels were back within 5 s
  (LIVE-SLOW-1, CI + emulator; real slow mobile networks not yet checked).
- Back works the same everywhere. The Back key, the 3-button bar, the swipe gesture and the edge swipe now close a page
  with the same slide as the on-screen arrow. No blank page or page bleeding through during the slide, and a page
  keeps its scroll and state after a quick Back (NAV-1, NAV-1b, CI + emulator recordings).
- One broken extension no longer holds the others: ten popular extensions installed together all loaded in
  parallel (ENGINE-1, emulator).
- HindiSubAnime and other extensions whose newest copy can't read the site any more: CINOVA offers "Try vNN from
  <repository>", an older copy that still works. HindiSubAnime home, details, episodes and playback passed
  (LEGACY-EXT-2 / B-32b, emulator).
- Library: the "on device" size no longer shows as "Unkn..."; it shrinks to fit, and an empty library says "0 MB"
  (UX-LIB-1, CI + emulator).
- Live TV no longer shows the same country filter twice for CINOVA Live (UX-LIVE-1, CI + emulator).

### Changed
- Glassmorphism removed. Every theme now uses solid surfaces for the dock, mini player, sheets and cards; text stays
  readable on any wallpaper or poster. The Kasumi (glass) theme is gone: if you used it, CINOVA opens in Tsuki
  Night (THEME-1, CI + emulator on all five themes).
- Unsupported extensions now say why: the missing part, the library it needs (CloudStream API, NiceHttp, Rhino,
  Jackson ...), the version CINOVA supports and what to do next (LEGACY-EXT-1, CI).
- Extension Market: tap a card to see the full details: description, authors, types, repository, other copies,
  compatibility and an install button (UX-MARKET-1, CI).
- Telegram page: a clear account card (Signed in / Sign in to Telegram), a note when Telegram sign-in isn't available
  for your processor, and wording about channels instead of websites in search, import, share and help. Telegram's
  own sign-in and security are unchanged (TG-PAGE-1, TG-PAGE-2, CI; signed-in search not yet checked).

### Faster and lighter
- No drawing while the app sits still: 0 idle frames on Home, Videos, Music and Library (PERF-IDLE-1, emulator).

### Security
- All 22 open code-scanning alerts reviewed. Fixed in code: the "Analyse link" temp file now lives in the app's own
  cache, and a kept website page can never read app files or content:// links. The rest are documented as by design
  in docs/security/AUDIT.md (crypto-js support for scrapers, third-party hosts, native libraries checked against a
  pinned SHA-256) (CQ-1, CI + CodeQL).

## v2.1.0: faster feeds, more sources, no freezes

Follows 2.0.0. Update straight from 2.0.0, 1.9.0 or 1.8.x; profiles, history, downloads and settings carry over.
Every item below was checked with an automatic test (unit tests in CI and/or emulator runs on a low-RAM phone, a
recent phone and Android TV). Things that still need a real phone are listed under "Still being checked" and in
docs/release-2.1/MANUAL-TESTS-2.1.md. The full list with every test run is docs/release-2.1/CHANGELOG-FULL.md.

### Fixed
- Android TV 7: opening Live TV from Home no longer ends on Music (TV-FP-1).
- Back on a portrait (vertical) video always works; it could do nothing once full screen was off (ST-17-BACK).
- 2.0.0 could freeze when you touched the screen while Home sat under the player ("not responding"). Home no longer
  re-checks every extension for 18+ on each draw, and other screens no longer rebuild the provider list (FREEZE-1, 2).
- A new automatic check walks Home, Videos, Live TV and YouTube on a low-RAM phone and fails on any frame over
  700 ms or any "not responding"; the slow frames it found are fixed: the CINOVA opening, the Videos tab, the hero
  poster, first music start, and feed sections that arrive late now appear one per frame (GATE-1).
- TeraBox videos stopped at 0:30 (TeraBox's no-login preview). CINOVA now plays the original file or the full stream
  when you are signed in to TeraBox in the web view, and asks you to sign in instead of playing a preview. DiskWala
  links no longer wait on a web page for ever: CINOVA checks the share and hands it to the DiskWala app
  (B-29, B-30).
- Raw torrent info-hashes are accepted in Play Link and from Stremio add-ons (T-1).
- Continue reading and saved manga were shared by all profiles; extensions, repositories, pins and Live TV pins are
  now per profile too (PROF-1, F-19).
- "Forgot PIN" no longer accepts the phone's screen lock; profiles use security questions instead (B-19).
- The pinned-extension row that repeated on CINOVA is gone; the same extension can no longer be installed many times
  from different repositories (PIN-1).
- Same-name extensions from two repositories now both show, each with its repository and ecosystem (PIN-2, F-21).
- When an extension "didn't load: nothing came back", CINOVA now opens its site and says why: browser check, block,
  moved address (with "Use new address"), site error, no connection, or "the extension is probably out of date"
  (B-32).
- Movies and date-only episodes in Upcoming showed one day early west of New York (F-22).
- The proxy check called some unreachable proxies "wants a login" (NBUG-13).
- The filter sheet keyboard closed or showed late (NBUG-10).
- The player's top-right buttons now sit at the edge (OL-7).
- Online sources no longer fail after skipping the tour, on a fresh install or after an update: Cloudflare DNS is the
  default network when you never picked one; your own choice is kept (OWN-2, OWN-7).
- A fast double tap no longer opens a page twice or closes two pages; CINOVA -> details no longer flashes the feed
  between the loading card and the page. Back on a page opened right after a Back now always closes it (OWN-1).
- Live TV: a channel list you removed is no longer added back after an update or a repair; CINOVA Live is added
  once, only when you update from a version without it (E2-ALL).
- Opening a title from CINOVA is faster: for sources that have a title page, the page opens at once and fills in
  (OWN-6).
- YouTube downloads always offer "Video" or "Audio only" again (OWN-11).
- Profiles: setting a first PIN asks for the security questions used by "Forgot PIN"; changing or removing a PIN asks
  for the current one first (OWN-12).
- TeraBox: CINOVA asks the share's own site, retries once with a fresh session, and when TeraBox wants a human
  check it opens the share page so you can do it yourself (OWN-10).
- Vega, SkyStream and other single-source links work in the market's add box; Vega / Nuvio / SkyStream sources show
  in Extensions with their installed count and a Manage shortcut (OWN-4, OWN-5).
- A locked profile no longer force-closes or stays on the logo when you unlock it hours after the app was swiped
  away (OWN-15).
- Closing a page now uses the same motion as opening it, on every page (OWN-14).
- Upcoming: the "Offline, showing the last saved calendar" note stays above the list, so it is seen after a scroll.

### New: smaller downloads and an ARM check
- Each release now has per-processor APKs (arm64-v8a, armeabi-v7a) next to the universal one, for phones and TV.
- Settings → Updates shows the phone's processor, the installed build (one processor or universal) and the exact
  file and size the next update downloads. The updater always picks the file for your processor; a universal install
  moves to the smaller file on the next update.

### Faster
- CINOVA and Home show the saved feed at once, even after a night away or an update, and refresh behind it (FE-1).
- With many extensions, only the ones you pick, pin and the fastest ones load live; the rest show their saved page
  (FE-4). Pages are refreshed in the background on Wi-Fi every 6 hours (FE-5).
- Fastest extensions first, slow or dead sites set aside, fewer background loads on low-RAM or hot phones (E4).
- Repeated searches answer from memory; a site with a known speed gets a timeout that fits it, so one slow site
  holds a search less (FE-S).
- YouTube and online music shelves load sooner (FE-7).

### New
- Nuvio scraper repositories run: their streams join the sources list of any opened title (F-05).
- SkyStream repositories can be added and their plugins run: rows, search and playback (F-05-S).
- Stremio add-ons that only give streams now add their links to any title from other sources; torrent results are
  marked "Torrent" (F-05-STREMIO).
- Downloader popup, redesigned: Offline / Permanent switch, real quality, audio language and subtitle choices for
  any stream, download one episode or a range, and a whole online-music playlist (OL-5, OL-6, OL-11, OL-12, NF-2b).
- One download popup everywhere: from the player, an episode list, a website, Telegram, and now YouTube videos,
  songs and YT Music playlists too ("Audio only" saves just the sound) (DL-ONE).
- Watch later and Favourite by long press (or the Menu key on TV) on every poster, also on CINOVA feed cards, Top 10
  and Continue watching (F-09-FEED).
- A file link tapped inside a website opens the same download popup, with the file's real name (DL-WEB).
- Websites: one website tab stays open while a stream plays; the stream bar can be rescanned, collapsed or closed; it
  lists only the video playing now; downloads ask Offline / Permanent first; the helper note hides after 3 s
  (OL-1 to OL-4, OL-8).
- Vertical swipe player for Shorts and for any portrait video (F-12).
- Live TV: country filter in big playlists (Country).
- Separate Telegram page (F-02).
- Upcoming grouped by date, and Series by country (US, GB, JP, KR, IN and more, or Streaming) with a genre filter
  and country / genre badges, from TVmaze (F-22, F-22-C). Episode status on episode rows: Watched, minutes left, Fresh (NF-1).
- More Home shortcuts and more pages you can put on the navigation bar (OL-9, OL-10).
- About: CINOVA on Discord, Facebook, Instagram, X, TikTok and Reddit, plus the developer's links (OL-13).
- CINOVA Classics, an official built-in source: free public-domain films, film noir, sci-fi, silent films, cartoons
  and classic TV from the Internet Archive, on from the first start. Extensions now lists the official built-in
  sources (Classics and CINOVA Drama) (OWN-9).
- Telegram sign-in: sign in to your own account to watch private channels and chats; you can use your own API ID and
  API hash from my.telegram.org (OWN-3, F-02 login).
- Episode batch downloads can pick a subtitle language (your Online subtitle language or English) (OWN-8).
- One built-in "CINOVA" source, all in one, no install: drama, films, documentaries, cartoons, classic TV and films
  by country, with one switch, one home and one search (OWN-13).
- CINOVA Hub: the CINOVA source now also shows big catalog shelves (trending, anime, Korean, Chinese and Japanese
  drama, Hindi, Telugu, Tamil, Bangla and more) from CINOVA Cloud. Press play and CINOVA asks your installed
  sources for that title and plays the best match; sources that worked before are asked first (E1).
- CINOVA Live: a second default Live TV list with every public channel that passed a check today (about 7,000).
  It is checked again every day; a channel that fails 3 days in a row is removed (E2-ALL).
- Upcoming: search box, filter icon, and filter lists built from the real data (genres, countries, days) (OWN-16).
- Every download popup shows size, quality, audio (sub / dub) and subtitles when the source gives them (OWN-18).
- Full-screen player shows only the main buttons; the rest are in the 3-dot menu (OWN-19).

### Still being checked (off or not proven yet)
- Telegram sign-in with a real account: CI can test it only up to Telegram's code check (Telegram has no public test
  accounts); the full sign-in is in the manual test list (OMT-63).
- The built-in torrent engine is built but off until its device checks pass.
- Separate curated Live TV lists per country are not published; CINOVA Live (every country, with the Country
  filter) covers them.
- CINOVA Hub plays through the sources you installed. With none installed, only public-domain titles from the
  Internet Archive play (exact title and year).
- Real-phone checks the emulators cannot do (GPU frame times, real YouTube quality, download speed on a real
  network) are in the manual test list.

## v2.0.0: the 1.9.0 features, without the crash

Replaces 1.9.0. Update from 1.9.0 or 1.8.x directly; nothing is lost (profiles, history, downloads and settings carry
over). Everything listed under v1.9.0 below is in this release.

### Fixed
- Opening any video crashed 1.9.0 on release builds ("VerifyError: Verifier rejected class ok6"). The video player
  had grown into one very large compiled method and the code shrinker (R8) produced code Android refuses to load. The
  player screen is now split so each part stays small, and every release build is checked automatically: it fails if
  any of our screens gets close to that size again (FINAL-49).
- 1.9.0 wrote a crash report "Closed to free memory" when Android closed CINOVA while it sat unused in the
  background. That is normal Android behaviour, not a crash, and is no longer reported as one. Reports are still
  written when memory runs out while you are using the app, playing or downloading (FINAL-50).
- When Android asked the app to free memory, it logged the same request many times a second; now once per kind of
  request every few seconds (FINAL-50).
- The "where to find things" note in the Inbox is also shown to people updating straight from 1.8.x to 2.0.0.

## v1.9.0: yours, and fast

Released 2026-11-20 (planned as v1.8.2; it adds features, so it ships as 1.9.0). The final test ran every feature
once on a fresh install (the warm-start second pass was dropped on the owner's decision of 2026-11-20) on a low-RAM
phone, Android TV 14, Android TV 7 and a phone on Android 16 emulators; results per feature are in
docs/MASTER-CHECKLIST-FINAL.md. What still needs real phones is listed at the end (full list: docs/UNVERIFIED-QUEUE.md
and docs/OWNER-MANUAL-TESTS.md, which starts with the six mandatory tests for every tester).

Where things are now: Settings → You → Profiles · Settings → You → Your statistics · Settings → Sources & accounts →
Telegram & web sites · Settings → Downloads & library → Downloads (Private downloads) · Settings → Video → Video
quality & playback · Settings → Music → Music & sound.

### Profiles and privacy
- Settings reorganised by subject (FINAL-47): You (Profiles, Your statistics, Look & feel, Navigation bar), Video
  (Video player, Video quality & playback, Subtitles & intros), Music (Music & sound), Downloads & library, Sources &
  accounts (incl. Telegram & web sites), System, Help & about. Profiles, the 18+ switch (per profile) and Private
  downloads are no longer hidden inside Privacy; video quality is no longer inside the audio page. Settings search
  finds profiles, statistics, Telegram, Vega and script repos. After updating, one Inbox note says where everything is.
- Profiles (up to 8) with "Who's watching?". Each profile has its own watch history, lists, YouTube history and 18+
  setting. A profile can be locked with a 4–8 digit PIN and/or the phone's fingerprint / screen lock. Upgrading
  changes nothing: your data becomes the first profile.
- Nothing of the app can be reached with the remote behind "Who's watching?". Wrong PINs lock out for longer each
  time, also after the app is closed. A child's profile needs the main profile's lock to add profiles or turn 18+ on.
  "Forgot?" uses the phone's screen lock; without one, the PIN goes together with that profile's data.
- Private downloads: hide a finished video (eye button). It leaves every list and never appears in the gallery. Open
  Private (the lock at the top of Downloads) with the PIN or phone lock; it closes when you leave the app and can't be screenshotted. Stealth mode
  hides the entry (long-press the storage card).
- Honest limits: files are kept in CINOVA's private storage, not encrypted; a rooted phone can read them.

### Look and player
- Accent colours: Gold, Ao (blue), Sakura, Matcha, Fuji.
- Hold the video for 2x; long-press the speed button to switch 1x / 2x.
- Shorts player, volume boost to 200 %, external players, Kasumi glass theme, statistics (on the device only).

### Faster
- Setup, feed, extensions and catalog show at once; extensions load behind, pinned ones first. An extension update
  no longer throws away the saved catalog. Starter extensions install side by side.

### Also new
- Watch Later and Favourite on posters; Upcoming movies and series; CINOVA sections and Sub / Dub / dual-audio tags;
  your own website list; TV search online; episode watch status.
- Offline manga chapters; Live TV switches to the channel's other links when one fails; Now / Next from the
  playlist's guide.
- Website videos can be downloaded on TV and in landscape.

### Fixes
- Notices reach phones whose notification subscription failed (server side: live since the CINOVA Cloud update of
  2026-11-20).
- Android TV: sheets with a search box (CINOVA "Show videos from", extension and market filters) no longer open the
  full-screen keyboard by themselves; press OK on the box to type, one Back closes the sheet.
- Android TV boxes without an AC-3 / E-AC-3 decoder play those audio tracks through FFmpeg.
- "Show videos from" search shows every match; YouTube on TV shows a grid; M3U logos in single quotes and relative
  channel links; "1 track"; last-backup time kept.

### Security
- Last.fm: the app no longer carries CINOVA's Last.fm shared secret. CINOVA Cloud signs the built-in key's calls
  (SEC-LFM, ADR-048). Until the cloud update is live, built-in Last.fm sign-in waits and keeps your plays; your own
  Last.fm API key and secret (Settings → Last.fm) work without it.

### Sources and network (tenth cycle)
- Telegram: public channels play without a login (F-02). Private channels say they can't be opened.
- TeraBox and DiskWala share links that the site lets anyone open play or download (F-03); nothing behind a login
  is bypassed.
- Manga auto-translation in the reader, on the device (F-11).
- Script repos: add a Vega provider repository you trust and install its providers; they show in Home, Search and
  Source status, run in a time- and memory-limited sandbox with no access to your home network, and streams that need
  DRM keys are not played. Nuvio and SkyStream repositories are recognised but can't run yet.
- Your own HTTP or SOCKS5 proxy for the app and its web pages (NBUG-13).
- Automatic DNS fallback (Settings → Network, off by default): when your network's DNS fails, CINOVA tries
  1.1.1.1, then 9.9.9.9, one at a time (NBUG-6).
- Airing alerts can reach phones that use Firebase push, not only UnifiedPush (F-AIR). The app side is in this build;
  the CINOVA Cloud update with it went live on 2026-11-20. UnifiedPush alerts work as before.

### Not in this release
- Nuvio and SkyStream runtimes, per-feature DNS (rejected for its cost), Telegram login and private channels.

### Still to be proven on real phones (community tests)
- Profiles and Private with your remote and phone (OMT-44, OMT-45), hold for 2x (OMT-46), external players,
  volume boost, Shorts on a 2–3 GB phone, glass theme battery, statistics, Upcoming time zone, SVG logos,
  your extensions after the library update (OMT-35…OMT-43), and the earlier network / GPU cases (OMT-14…34).
- Tenth-cycle items are emulator verified, owner verification pending: DNS fallback on a dead-DNS network (OMT-47),
  a real Vega repository on phone and TV (OMT-48), Telegram (OMT-49), TeraBox / DiskWala (OMT-50), manga
  translation (OMT-51), airing alerts on a Firebase phone after the server update (OMT-52), your own proxy (OMT-53).
- Final-test items the emulators can't do: skip-intro times after the TV was offline (OMT-54), app lock with a PIN
  on a TV (OMT-55), last-backup time after a restore restarts the app (OMT-56), memory on an Android 7 TV after long
  drama browsing (OMT-57), the TV notification question after two "Don't allow" (OMT-58), smoothness on an
  Android 7–8 TV (OMT-59), CINOVA "See all" loading a second page (OMT-60), a video right after installing over
  1.8.x and the TV keeping its data (OMT-61).

### Known imperfect in this release
- YouTube can answer "Sign in to confirm you're not a bot" and refuse to play; the emulators in CI always get this,
  so YouTube playback, quality list and endless Music Home were not checked there (OMT-29).
- On Android TV the system keeps asking for the notification permission after every "Don't allow"; the "Open
  settings" step after a block was checked on phones only (OMT-58).
- On the Android 7 TV emulator the feed-position test taps the phone bar, which a TV does not have (a test fault,
  TV-FP-1), and the TV emulators can't turn their network off, so offline checks on TV ran on phones only (OMT-54).
- A phone set to Layout = TV in portrait was not verified (FINAL-31).
- NOTICE does not yet name the Google SDKs the app uses (LIC-1).
- Built-in Last.fm sign-in stays off until the Last.fm shared secret is rotated and set on CINOVA Cloud (SEC-LFM);
  your own Last.fm key works.
- Once, on the Android 7 TV emulator, memory rose from 61 to 479 MB during drama paging; two later runs peaked at
  94 and 95 MB with no freeze, and no heap dump was taken (FINAL-35, OMT-57).

## v1.8.1: every title plays

A correction release. Every item was re-tested instead of trusting earlier notes, and four
things that 1.8.0 described as working were not. They are named below.

### Corrections to earlier notes
- CINOVA Drama did not open any title in 1.8.0 ("Unknown drama catalog"). CloudStream rewrote the internal drama id into a web address, so the studio could not be found.
- "Streams without quality options get CINOVA's own ladder" (1.8.0) was not true: the YouTube and CINOVA players still showed one quality for single-quality streams.
- Custom theme pictures were refused with "picture couldn't be opened" since 1.6: the size check always failed.
- Library showed demo playlists and an estimated play time, not your own data.

### CINOVA Drama
- Every title opens and plays, tap to finish, for both new and saved (1.8.0) ids.
- Studio health check: a studio whose video server refuses or hangs is hidden (and re-checked later) instead of showing titles that cannot play. If one studio fails, the same title plays from another studio.
- 10 studios in the catalog; the ones that answer today are shown.

### Quality
- One source of truth: the player and the download sheet use the same quality list.
- Streams with a single quality get CINOVA's own levels: lower levels scaled on the GPU, one upscaled level with Anime4K. Works for local videos too.

### Loading
- A neutral loader ("Getting it ready") is used unless the next screen is certain. Shaped skeletons appear only for direct video links, or when the same source opened the same kind of screen twice in a row.

### CINOVA
- No extension header between feed sections; the extension name is on each shelf.
- The "Show videos from" list always has a search field.

### Home and Library
- Jump back in is filled when the app opens (it used to wait for CINOVA to load).
- Library shows only your likes, your own playlists and play time measured from real listening.

### Heat and battery
- New heat guard: follows the phone's thermal status and battery saver. Position tickers slow down in the background and when the phone is warm, the video ticker runs fast only while the seek bar is visible, extension calls at once drop from 6 to 4 (warm) or 2 (hot), Anime4K pauses while the phone is hot, and backup sources stop being collected once enough are ready.

### Crash reports
- Crashes, freezes (ANR) and native crashes are saved on the phone. Settings, Crash reports: read, share or delete them. Nothing is sent anywhere.

### Custom theme picture
- Pictures open again (JPEG, PNG, WebP, GIF first frame, BMP, HEIC/HEIF, AVIF on Android 12+), with the accepted types and sizes shown, and a clear reason when a file is refused.

### Notifications
- "Keep notifications on time" guide (Settings, Background): checks notifications, background checks, battery optimisation, restricted background use and Android's standby restriction, each with a one-tap fix, then step-by-step settings for Xiaomi, Samsung, Huawei/Honor, OPPO/realme/OnePlus, vivo/iQOO, Tecno/Infinix/itel, ASUS, Nokia and Meizu with a button that opens the right page.
- The "notifications are held back" prompt now also appears on phones whose maker stops apps even with battery optimisation off.

### Tests
- 755 unit tests pass. New: drama health and live tap-to-play, quality engine, loader, library, heat guard, crash log, picture import (both decoders), notification guide.

## v1.8.0: player first

1.5.0 never showed "CINOVA is not responding". 1.8.0 audits the player against it, moves heavy work off the main thread and rebuilds source handling, then fixes performance, CINOVA, Music, Manga, backup and notifications.

### Player
- No more freezes or "not responding": source gathering runs on one background thread, the list publishes at most every 0.7 s, audio language detection is computed once per link (it ran thousands of regexes per re-sort on the main thread) and sorting uses precomputed keys.
- Video with no audio fixed: on phones the audio path is always decoded to PCM (some devices accepted a passthrough format and played silence) and FFmpeg is tried first for surround formats (AC-3, E-AC-3, DTS, TrueHD).
- The captcha page is blocked: a site check is solved silently in the background and never opens the blank interactive page.
- Automatic source rotation: one quick retry, then the next source. A source that shows no first frame (12 s, 10 s on fast links) or stalls for 25 s moves on by itself.
- Picking a language only changes the audio track of the video that is playing; it never switches to another source.
- Every video has a quality selector, YouTube included. Streams without quality options get CINOVA's own ladder (snapped to 144p to 4320p) from the real track heights.
- Missing episode thumbnails are filled in from ani.zip and TVmaze.

### Sources
- Never all at once: 10 are shown, Load more fetches 10 more each time.
- Gathered silently in the background, staggered, never simultaneous. Playback starts the moment the first good source is ready; discovery never blocks it.

### Loading skeletons
- The skeleton matches what is opening: direct videos (only the player is coming), movies, series, and titles that open their own page first. CINOVA remembers which sources open a page.

### Settings
- Settings → Player → Player info: a "Stats for nerds" overlay shown with the controls. Pick the fields: resolution, source, provider, quality, video codec, audio codec, frame rate, video bitrate, buffer, dropped frames, decoder, speed, audio track, subtitle track and audio boost.
- Settings → Audio → Quality and audio: default quality (Auto), default audio (Sub/Dub, Sub by default), default speed, video decoder (Hardware+ recommended), video renderer (Auto recommended), Anime4K enhancement (sharpen for clean 1080p sources), Anime4K GPU tier (mid-range by default), default player, player controls (reorder or hide buttons) and resume playback.

### Performance
- Smoother scrolling, especially on low-end phones: stable list keys, low-end devices (3 GB or less, 4 cores or less) skip crossfades and decode posters in 16-bit.
- The extension market no longer hangs: filtering and the source list are worked out off the main thread.
- Jump back in shows the real last-played item again, video or audio, at the correct position, as in 1.5.0.

### CINOVA, Music and Manga
- CINOVA: the extension bar hides when you scroll down and comes back on a small scroll up. Search inside "Show videos from" a section (it loads more pages as you search, up to 2000 titles). CINOVA Drama is on by default.
- Music: Online by default when online, On-device when offline, switching automatically (a mode you pick yourself is kept while it works). The online feed is endless: after the home shelves end, "Similar to ..." shelves keep coming from your history and the songs on the page, spread over artists (concept from ArchiveTune).
- Manga: redesigned like CINOVA, with a source strip, a source sheet with search and language filters, live search, Popular/Latest/Saved, and a bar that hides on scroll.

### Data and system
- Restore is at the top of the backup center: restore the latest backup, pick a file, or find the backup folder (Download/CINOVA/Backups).
- Notifications work when the app is closed and arrive one at a time at their proper times (a background clock every 3 hours, at least 12 minutes between notifications, re-armed after reboot and update).
- A gallery photo theme now applies across the whole app (correct rotation, lighter scrim, shared decoded image).

### Build
- One universal APK per edition, with native libraries for arm64-v8a, armeabi-v7a, x86 and x86_64. `release-CINOVA-v<version>.apk` for phones and tablets (Android 9 and newer) and `CINOVA-TV-v<version>.tv.apk` for TVs (Android 7.0 and newer). No more per-processor files.
- Note: phones on Android 7 and 8 stay on 1.7.0 (the phone baseline is now Android 9).

## v1.7.0: bring back the legacy

1.5.0 was the release people loved; 1.6.0 felt slow, reloaded everything, lost data on restore and mixed the phone and TV experience. 1.7.0 goes back to what made CINOVA good (fast, reliable, yours) and fixes those problems at the root.

### 1.6.0 vs 1.7.0

| Area | v1.6.0 | v1.7.0 |
|---|---|---|
| Loading | Home, search and details loaded from the network every time | Saved pages: opened pages show instantly from storage and refresh in the background; posters keep a large disk cache (2 % of free space, 64 to 512 MB) |
| Cache and cookies | Grew without limits, only manual clearing | Time limits like a browser: pages refresh after N hours, are deleted after N days, a size cap, and website cookies clear every N days (all adjustable) |
| Backup | One file, partial restore, often broke the running app | Backup v2: pick sections, saved on the phone (Download/CINOVA/Backups), automatic backups, staged restore that applies on a clean restart, a safety backup before every restore |
| Reset | Clear data from Android settings | Reset center: clear cache, cookies, history, extensions or settings, each with a backup first; erase everything |
| Extensions after restore | Had to be found and added again | Restored with the backup, missing files downloaded again automatically |
| TV | One app for phone and TV | Two apps: **CINOVA** for phones and tablets, **CINOVA TV** for Android TV, Google TV and Fire TV, each tuned separately |
| Sources | Name only | Quality, release type, format, size and audio on every source; only the playing group opens; Show more paging so long lists never freeze |
| Audio and subtitle tracks | One long list | Grouped by language, only the playing language open, Show more paging |
| Video details | Missing size, duration and audio for streams | Real size, duration and audio |
| CINOVA | Extension filter without search | Search box in the extension filter |

### Two apps: CINOVA and CINOVA TV
- Built separately (`mobile` and `tv` product flavors). CINOVA TV always uses the ten-foot layout and is tuned for TV sticks: smaller memory image cache, 16-bit posters, no crossfades, a leaner video buffer, landscape only and no picture in picture.
- The phone app has no TV launcher entry any more. Installed on a TV, it offers CINOVA TV through the updater; it installs over the phone app and keeps everything.
- Release files: `CINOVA-v<version>-<abi>.apk` and `release-CINOVA-v<version>.apk` for phones, `CINOVA-TV-v<version>-<abi>.tv.apk` and `CINOVA-TV-v<version>-universal.tv.apk` for TVs. Each app's updater takes only its own files (1.6.0 updaters never pick TV files).
- The TV home has a single Settings entry (at the bottom of the rail), with the CINOVA logo at the top.

### Backup, storage and reset
- Settings, Backup, storage & reset: back up library, history, progress, extensions and repositories, settings, trackers and downloads list; choose a folder; restore any backup with counts per section.
- Restore is staged: it is written first and applied on a clean restart, so nothing is half restored. A safety backup is taken before every restore and reset.
- Automatic backups every few days (daily by default), skipped when nothing changed, keeping only the newest few.

### Speed
- Saved pages for home rows, searches (up to 1 hour) and details. A refresh still happens in the background.
- Larger poster disk cache sized from free space.

### Music player
- Codec details under the artist in Now Playing, live from the decoder: codec (Opus, AAC-LC, HE-AAC, MP3, FLAC, ALAC, Dolby...), bitrate, sample rate, bit depth and channels, with a Lossless badge for FLAC, ALAC and PCM. Song info adds the codec string and whether the decoder is hardware or software. Works for songs on the device and online songs.
- Online music search and song lists no longer show a download icon on every row. Long-press a song (or use the song options) to download it.

### Sources and tracks
- Each source shows quality, release (WEB-DL, BluRay, CAM...), format (HLS, DASH, MP4, MKV), size and audio when known; low quality copies are marked.
- Only the group that is playing is expanded; 10 at a time with Show more.
- Audio and subtitle choices grouped by language with Show more.
- The small "i" info icons were replaced with clearer icons everywhere.

### Video and CINOVA
- Video details show the real size, duration and audio for streams (1.6.0 left them empty for most online videos).
- CINOVA: a search box in the extension filter sheet, so long extension lists are quick to filter.

### Cache and cookies
- Saved pages work like a browser cache: each kind has a refresh age and a delete age, the whole cache has a size cap, and old entries clear themselves. Settings, Backup, storage & reset shows the size and lets you change the limits.
- Website cookies (used by sign-ins and site checks) clear every N days, or never.

### Security and privacy
- Extension install: the extension's manifest is read in memory, no temporary file in the shared temp folder.
- Private DNS (DNS-over-TLS): the resolver's certificate name is checked again after the handshake.
- Android cloud backup is off in both apps (`allowBackup="false"`). CINOVA's own backup replaces it, keeps sign-in tokens out of Google Drive and still lets Android 12+ phone-to-phone transfer follow the rules in `data_extraction_rules.xml`.
- Saved page file names use SHA-256.
- CodeQL: the full scan of this release reports 0 open alerts (1.6.0 had 32). Accepted results are listed rule by rule, with reasons, in `docs/security/AUDIT.md`.
- No open Dependabot or secret-scanning alerts.

### Fixed
- Restore no longer breaks the running app: it is applied on a clean restart, and a backup that fails twice is dropped instead of looping.
- Extensions missing after a restore are downloaded again.
- Long source, audio and subtitle lists no longer freeze the watch page.
- CINOVA TV no longer shows the phone/TV layout chooser or the extra Settings card on its home.

### Tests
- 640+ JVM / Robolectric tests, 0 failures. New: Backup v2 round trip, staged restore, resets, prune and saved pages (run on Android 7, 10, 14 and 16), both app editions, updater edition picking, source facts, language track groups, codec details and the music rows.
- CI builds, tests and lints the phone app and the TV app separately.

### For developers
- Gradle tasks: `assembleMobileRelease`, `assembleTvRelease` (and `Preview` / `Debug`). Edition switches live in `Edition.kt`.
- Handover: `docs/HANDOVER.md` §29 and `docs/TV-AND-PHONE.md`.

## v1.6.0: redesign (R1 to R11)

The redesign was built in a separate working repository on top of v1.5.0 (`af8349e`) and lands here in one pull request.

### Current (v1.5.0) vs new

| Area | Current: v1.5.0 | New: this release |
|---|---|---|
| Adding extensions | A separate add flow per format (CloudStream repo, Aniyomi/Mihon repo, Stremio, JavaScript, servers) | **Add anything**: one field, file picker or "Open with" link for every format; the app detects the kind and installs it in the right place |
| CloudStream compatibility | Plugins that need Jetpack Compose (their own settings UI) or extractors removed in CloudStream 4.8 failed to load | 2,247 of the 2,248 market plugins link against the app (audit in `docs/EXTENSION-COMPAT.md`); the one left drives CloudStream's own screens |
| Incoming links | Only media files and playlists | Also `cloudstreamrepo://`, `stremio://`, `aniyomi://`, `tachiyomi://`, `mihon://`, `mangayomi://`, `.cs3` and extension `.apk` files |
| Android versions | Android 9+ | Android 7.0+ |
| APKs | One universal APK | `arm64-v8a`, `armeabi-v7a` and universal |
| TV | Phone layout on a TV; some options unreachable with a remote (#25) | TV mode: left rail, visible focus, remote-first player |
| Home | Previous Home | Continue watching, colour shortcuts, Quick picks, endless For you feed |
| CINOVA (online video) | Feed with extension rows | Hybrid feed, YouTube-style category bar (All, Anime, Movies, Series), filter sheet, resume banner, latest episodes, Sub/Dub per language |
| Player | Fixed picture size; captions could sit under the seek bar | Pinch to zoom 100 to 400 %, subtitle style editor, captions move above the seek bar while the controls show, playback facts |
| Watch page | Previous layout | Watch page under a docked player, source and subtitle pickers, download popup with keep options |
| First run | Extensions loaded at once | Welcome choice, explore tour, setup checklist; extensions wait until the guide is done |
| Background | Original gradient | Same original gradient and glow (painted scene experiments removed), or your own photo |
| Library | Tabs | No tabs: colour shortcuts, Videos and Reading pages |
| Notices | Pull only | Optional instant notices through Firebase Cloud Messaging |
| Antivirus | Flagged 2 / 67 on VirusTotal | 0 / 66 (preview) and 0 / 68 (release) |
| Security | See the fixes below | Login CSRF, private-file access, backup restore, stream finder and server abuse guards fixed |

### New
- **Add anything (auto-detect)**: Extensions menu and the Sources hub header take any link, short code (as in CloudStream) or file, and "Open with" from other apps lands there too. Detected: CloudStream plugin, repository or plugin list; Aniyomi or Mihon repository or extension APK; Stremio add-on; Mangayomi JavaScript repository; Jellyfin, Emby or Plex server (sign-in follows). A confirm dialog shows what was found before anything installs.
- **Extension compatibility**: restored the extractors CloudStream 4.8 removed (`GMPlayer`, `Okrulink`, `VidSrcExtractor`, `VidSrcTo`, `Vidguardto` 1 to 3, `Vidplay` and subclasses) and a JVM locale shim, and R8 now keeps the public Compose API that plugins with their own settings use. `scripts/extension_link_audit.py` re-checks every plugin against a built APK.
- **CINOVA category bar**: All, Anime, Movies and Series as small chips under the header, like YouTube.
- **Video pinch to zoom**: two fingers zoom the picture 100–400 % and pan it without opening black edges; it snaps back near 100 %, shows the zoom level, and a *Reset zoom* pill appears with the controls. Only the picture scales, so subtitles and controls stay sharp. A second finger cancels a seek drag instead of jumping.
- **Subtitle style**: size (75–200 %), colour, outline / shadow / box / none, bold, height above the bottom, and *keep the file's own colours*. Live preview. In the player's subtitle menu and in Settings → Video player. The default still follows Android's caption settings.
- **Android TV, Google TV and Fire TV**: TV mode with a left navigation rail, visible focus on every control, and a remote-first player (seek, play/pause, controls, media keys, Back). Addresses "can't click all the options with the Firestick remote" (#25).
- **Android 7.0+** (was 9) and **one APK per processor**: `arm64-v8a`, `armeabi-v7a` and the universal APK.
- **First-run guide**: a welcome choice (music, video, anime, live TV), a tutor-style explore tour and a setup checklist.
- **Extensions wait for the guide**: on a first run nothing extension-related loads, installs, syncs or shows messages until the guide is finished or skipped. Returning users are not affected.
- **New Home**: *Continue watching*, colour shortcuts, Quick picks and an endless *For you* feed. **Library** without tabs.
- **CINOVA** (the online video hub): hybrid feed, filter sheet, resume banner, categories, latest episodes, per-language Sub / Dub groups with an audio filter, and a built-in short-drama source.
- **New watch page** under a docked player; **Live TV hub**; smooth page transitions; *See more* rows.
- **YouTube / YouTube Music**: dynamic discovery, quick picks without a download button in the way, song downloads.
- **Link player auto-capture**: pages that hide their stream are opened in the background and the real stream is played.
- **Playback facts**: size, duration and audio format of what's playing.
- **Instant notices (optional)**: Firebase Cloud Messaging for announcements, updates and maintenance through the existing CINOVA Cloud Worker. Preview and debug builds use separate topics.
- **Themed dialogs** with severity tones (info, warning, error), theme-legible warning / star / category tints, kana accents (optional).

### Fixed
- **Captions no longer hide under the seek bar**: they move up while the player controls show and go back down when they hide.
- **Backdrop**: the original CINOVA gradient and glow again; the painted scenes (moon, sun, shapes) are gone. Older "Calm" settings map to it.
- **TV**: a single Settings entry (on the rail), the CINOVA logo at the top of the rail, no stray glyphs.
- Seek bar jumps and scrubbing glitches; endless CINOVA feed loading; smooth navigation between tabs.
- Manga extension install crash.
- A clean clone failed to build (bundled ISRG root certificate was ignored by git).
- Many edge cases from the R10 edge-case audit (`docs/EDGE-CASE-AUDIT.md`), including dock sizing and navigation crash paths (`AppNavigationCrashTest`).

### Security and privacy
- **Antivirus false positives** (v1.5.0 was flagged 2 / 67) fixed at the cause, without removing features: the preview build scans 0 / 66 and the release build 0 / 68 on VirusTotal. See `docs/security/VT-REPORT-r11.md`.
- **Tracker sign-in (login CSRF)**: any web page or app could open `cinova://anilist-login#access_token=…` and swap in another AniList account or sign the user out. Redirects are now accepted only within 10 minutes of tapping *Sign in* in the app, only once, and only if AniList accepts the token. MyAnimeList's PKCE verifier is single-use.
- **"Open with" private-file access**: other apps can no longer make CINOVA open its own private files (`file:///data/data/…`).
- **Backup restore**: only writes to the known data folders; extension code is restored only when the user ticks it (a shared backup could carry code); 768 MB / 50 000-file limits stop zip bombs.
- **Stream finder**: a hostile page can no longer grow the capture list without limit through the JS bridge.
- **CINOVA Cloud (server)**: a single phone can no longer move the shared airing timetable for everyone (changes to a confirmed time need two devices, each at least 3 days old); follow lists are written as diffs and at most once per 10 minutes per device, so nobody can burn the free plan's daily database write budget and stop push for all users. Needs migration `server/migrations/0003_abuse_guards.sql`.

### Tests
- `UniversalAddTest` (detection without a network), the extension link audit over 2,248 market plugins, a live load probe of the plugins that needed the restored extractors, and `RealAppShotsTest` tours with real SoraAnime and CineStream feeds.
- 590+ JVM / Robolectric tests (TV layout and mode, navigation crash paths, playback recovery, zoom maths, subtitle style, onboarding gate, intent and backup guards) and 20 server tests, all passing.
