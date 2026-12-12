# CINOVA Web Compatibility Matrix

## Browser & Device Support

| Target | Layout | Video Playback | Navigation |
| --- | --- | --- | --- |
| Windows Chrome / Edge (Desktop & Laptop) | Full sidebar + multi-column grid | HTML5 `<video>` (MP4/H.264/WebM) + bundled `hls.js` (HLS) | Mouse + Keyboard (`/`, `Esc`, `Tab`) |
| Tablet Browsers (Chrome / Safari) | Compact top rail + touch cards | HTML5 `<video>` + `hls.js` / native HLS | Touch |
| Android TV / Smart TV Browsers | TV Mode (large typography, 10ft cards, Gold focus rings) | HTML5 `<video>` + `hls.js` / native HLS | D-Pad / Remote (`Arrow*`, `Enter`, `Back`) |

## Feature Parity vs. Android-Only Scope

| Feature | Web Client Status | Notes |
| --- | --- | --- |
| Home, Provider Switching & Pagination | Supported | Backed by `OnlineRepository.home` / `page`. |
| Multi-Provider Search | Supported | Real-time WebSocket streaming + `SearchRanker`. |
| Movie & Series Details + Facts | Supported | Backed by `OnlineRepository.load` + `TitleFacts`. |
| Watchlist, Favorites & Watch History | Supported | Synced directly with `OnlineBookmarks` & `OnlineHistory`. |
| Profiles & PIN Switching | Supported | Backed by `Profiles` (with PIN verification). |
| Local Device Video Library | Supported | Streams `MediaStore` videos via `/api/v1/proxy/local/{id}` with HTTP `Range`. |
| Subtitles | Supported | SRT, ASS/SSA, and WebVTT converted server-side to WebVTT `<track>`. |
| Extension Enable/Disable & Repo Sync | Supported | Backed by `ExtensionManager`. |
| Extension APK/CS3 File Install & Native Settings | **Android-Only** | Requires Android `PathClassLoader` / Activity UI; clearly flagged in Web UI. |
| TorrServer / `libtorrent4j` P2P Streaming | **Android-Only** | Native JNI torrent engine is not exposed to browsers. |
| Widevine / ClearKey DRM & RTSP Streams | **Android-Only** | Requires native Media3 `ExoPlayer`; Web Client shows an explicit unsupported-stream message. |
| `NeedsBrowser` / `Handoff` Providers | **Android-Only** | Interactive WebView anti-bot challenges and external app handoffs require the Android device. |
| Anime4K GPU Shaders, Equalizer, External Players | **Android-Only** | Native Media3/OpenGL ES/Android Intent features. |
| HEVC / MKV / AC-3 / DTS Streams | Browser-dependent | No server-side transcoding is performed; if the client browser lacks codec support, an explicit error message is shown. |
