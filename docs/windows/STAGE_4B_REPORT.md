# CINOVA Windows — Stage 4B Report: Real M3U / IPTV Integration

**Branch:** `feature/windows-desktop`  
**Status:** Implemented & Verified

---

## 1. Existing M3U Audit & Reuse

Inspected `:shared-core` (`M3uParser`, `StreamModels`, `LiveChannelFeed`, `LiveCountry`, `LiveFind`) and `:app` (`PlaylistStore.kt`). Reused `M3uParser`, `StreamRequest`, `LiveCountry`, `LiveChannelFeed`, and `LiveFind` directly without creating duplicate M3U parsers.

---

## 2. New Shared Playlist Models (`:shared-core`)

Created `shared-core/src/main/kotlin/com/shintopc/cinova/stream/IptvModels.kt`:

- **`PlaylistSource`**: `RemoteUrl(url, headers)` and `LocalFile(path)`
- **`IPTVGroup`**: `name`, `channelCount`
- **`IPTVChannel`**: `id` (deterministic SHA-256 of `tvgId|streamUrl`), `name`, `streamUrl`, `logoUrl`, `group`, `groups`, `country`, `language`, `tvgId`, `tvgName`, `userAgent`, `headers`, `format`, `drmScheme`, `drmLicenseUrl`, `clearKeys`, plus `toStreamRequest()` and `StreamRequest.toIptvChannel(...)`
- **`IPTVPlaylist`**: `id`, `name`, `source`, `channels`, `groups`, `epgUrl`, `lastUpdatedMillis`, `lastError`, `enabled`, `autoUpdate`
- **`PlaylistLoadResult` & `PlaylistLoadError`**: `Success(playlist, skippedEntries, duplicateCount, warnings)` and `Failure` (`InvalidUrl`, `InvalidFile`, `NetworkFailure`, `HttpError`, `TooLarge`, `EmptyPlaylist`, `InvalidFormat`)

---

## 3. Parser & Networking Integration

- **`M3uParser.kt`**: Added `M3uParsedEntry`, `M3uParseReport`, and `parseLinesDetailed(...)` while keeping `parse(...)` and `parseLines(...)` 100% backward-compatible for Android:
  - Extracts `#EXTM3U` `x-playlist-name`, `url-tvg`, and `x-tvg-url`
  - Preserves `tvg-name` separately from display title and accepts `user-agent` in addition to `http-user-agent`
  - Tracks `skippedEntries` for malformed/unplayable entries and `isHlsPlaylist` when an HLS media stream is passed instead of an IPTV channel list
- **`IptvPlaylistLoader.kt`**:
  - Uses `HttpClientProvider` for `http://`/`https://` playlists and `java.io.File` for local `.m3u`/`.m3u8` files, running on `Dispatchers.IO`
  - Enforces a configurable `maxPlaylistBytes` limit (default `DEFAULT_MAX_PLAYLIST_BYTES = 40 MB`)
  - Detects UTF-8, UTF-16LE, UTF-16BE BOMs, `Content-Type` charset headers, and falls back from strict UTF-8 to `windows-1252`
  - Deduplicates channel URLs and maps HTTP errors, invalid URLs, HLS/HTML responses, empty playlists, and oversized payloads to `PlaylistLoadError`

---

## 4. Persistence Implementation (`IptvPlaylistStore.kt`)

Created `shared-core/src/main/kotlin/com/shintopc/cinova/stream/IptvPlaylistStore.kt` using `AppPaths`, `SafeJsonStore`, and `KeyValueStore`:

- **Playlist Index**: `iptv_playlists.json` via `SafeJsonStore` (atomic write, `.tmp` recovery, `.bad` backup)
- **Channel Cache**: `iptv_cache/<id>.json` via `SafeJsonStore` with deduplicated channel records
- **User Preferences & Favourites**: Stored separately in `KeyValueStore("iptv_user_prefs")` (`favourite_channel_ids`, `selected_playlist_id`), ensuring remote refreshes never overwrite user favourites, custom playlist names, or selection state
- **Operations**: `loadAll`, `addRemotePlaylist`, `addLocalPlaylist`, `refreshPlaylist` (preserves cached channels and `lastUpdatedMillis` on failure while recording `lastError`), `removePlaylist` (deletes cache file), `renamePlaylist`, `setPlaylistEnabled`, `toggleFavourite`

---

## 5. Desktop Live TV Integration (`:desktopApp`)

- **`DesktopNetwork.kt`**: Exposes `playlistLoader`, `playlistStore`, and `imageCache` (`DesktopImageCache` using `HttpClientProvider` + Skia `Image.makeFromEncoded` with bounded LRU memory cache, loaded off the UI thread via `LaunchedEffect`)
- **`LiveTvController.kt` & `DesktopAppState.kt`**: Removed `sampleLiveChannels` and `selectedLiveLanguage`; wired `LiveTvController` for real playlist loading, adding remote/local playlists, refreshing, removing, group/language/favourites filtering, `LiveFind`-based search, and channel selection
- **`DesktopLiveTvScreen.kt`**: Implemented dark-themed Live TV UI with playlist selector toolbar, Add Playlist dialog (Remote URL / Local File), Refresh button, Search bar, Favourites/Group/Language filter chips, loading indicator, error/status banners, empty states, channel logo grid, and selected-channel banner (noting playback arrives in Stage 4C; no video playback added)

---

## 6. Verification & Test Results

Executed:
```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
d:\CINOVA\gradlew.bat -p d:\CINOVA :shared-core:build :desktopApp:build :app:assembleMobileDebug :app:testMobileDebugUnitTest --tests "com.shintopc.cinova.stream.*"
```

| Check / Suite | Result | Details |
| --- | --- | --- |
| `:shared-core:build` | Passed | 13 test XML files: 45 tests, 45 passed, 0 failed, 0 skipped (includes new `IptvPlaylistLoaderTest` and `IptvPlaylistStoreTest`) |
| `:desktopApp:build` | Passed | 4 test XML files: 8 tests, 8 passed, 0 failed, 0 skipped (includes `DesktopLiveTvTest` and updated `DesktopUiTest`) |
| `:app:assembleMobileDebug` | Passed | Android APK assembled cleanly |
| `:app:testMobileDebugUnitTest` (`com.shintopc.cinova.stream.*`) | 214 / 215 passed | All 214 stream/M3U/Live tests passed; 1 pre-existing Windows FileProvider failure in `IncomingMediaGuardTest > otherAppsCannotOpenOurPrivateFiles` |
| `shared-core` Android import scan | Passed | 0 `android.*` / `androidx.*` / `com.google.android.*` imports |

---

## 7. Known Limitations & Stage 4C Readiness

- **No Video Playback Yet**: Clicking a channel displays its stream URL, group, language, `tvg-id`, and custom header indicator; actual playback awaits Stage 4C (`libmpv` integration).
- **Buffered Playlist Size Limit**: Playlists are bounded by `maxPlaylistBytes` (default 40 MB) before parsing.
- **EPG Guide Parsing**: `#EXTM3U` `url-tvg` / `x-tvg-url` and channel `tvg-id` are captured and persisted; XMLTV schedule fetching/rendering is deferred.
- **Stage 4C Ready**: `IPTVChannel` preserves `streamUrl`, `userAgent`, `headers`, `format`, and `drmScheme`/`drmLicenseUrl`/`clearKeys` needed to drive `libmpv` playback on Windows Desktop.
