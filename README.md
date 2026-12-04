<div align="center">

<img src=".github/readme/logo.png" width="132" alt="CINOVA logo" />

# CINOVA

**YOUR ENTERTAINMENT UNIVERSE**

### Online streaming hub for Android phones & Android TV — focused on Indian cinema & regional content.

**Tamil · Malayalam · Hindi · English**

No account required · No ads · No donations · Built in India by [shintopc](https://github.com/shintopc)

<p>
  <img alt="Android 9+ (TV 7+)" src="https://img.shields.io/badge/Android-9%2B%20%C2%B7%20TV%207%2B-E50914?style=flat-square&logo=android&logoColor=white&labelColor=0F0F12" />
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-Compose-F5C46B?style=flat-square&logo=kotlin&logoColor=white&labelColor=0F0F12" />
  <a href="LICENSE"><img alt="License GPL-3.0" src="https://img.shields.io/badge/License-GPL--3.0-E50914?style=flat-square&labelColor=0F0F12" /></a>
  <a href="https://github.com/shintopc/CINOVA/stargazers"><img alt="Stars" src="https://img.shields.io/github/stars/shintopc/CINOVA?style=flat-square&color=F5C46B&labelColor=0F0F12" /></a>
</p>

**[Repository](https://github.com/shintopc/CINOVA)** · **[Releases](https://github.com/shintopc/CINOVA/releases)** · **[Issues](https://github.com/shintopc/CINOVA/issues)**

</div>

---

## Overview

**CINOVA** is a dark-themed online streaming application for **Android phones, tablets, and Android TV / Google TV**, tailored for **Tamil, Malayalam, Hindi, and English** movies, series, and live channels.

It combines a built-in **Universal Source Repository Directory** with a Media3 / ExoPlayer streaming player, DNS-over-HTTPS unblocking, subtitle fetching/customization, and multi-protocol TV casting.

## Key Features

<table>
<tr>
<td width="50%" valign="top">

### Universal Source Repository Directory
- **Settings → Add Source**: Browse a built-in searchable directory of public repositories (`Featured`, `Popular`, `Recently Updated`, `Official`, `Community`, filter by ecosystem & compatibility).
- **One-Click Add Source**: Validates HTTPS URLs, parses manifests, verifies compatibility, previews add-ons, and saves sources without manual URL copy-pasting.
- **Settings → My Sources**: Enable/disable repositories, sync updates individually or all at once, inspect installed add-ons, check last sync status, and retry failed syncs.
- **Multi-Ecosystem Support**: CloudStream, Stremio add-ons, Aniyomi, SkyStream / Mangayomi JavaScript sources, and personal media servers (Jellyfin, Plex, Emby, DLNA, WebDAV, SMB).
- **Regional Language Focus**: Filters repository catalogs and extensions to **Tamil, Malayalam, Hindi, and English** content.

</td>
<td width="50%" valign="top">

### Streaming Player & Cast to TV
- **ExoPlayer / Media3** with HLS, DASH, RTSP, MP4/MKV, Anime4K enhancement, playback speed, audio track switching, Picture-in-Picture, and 90° rotation.
- **Cast to TV (Chromecast + DLNA + External Cast)**:
  - Google Cast / Chromecast with `MediaRouter2` & `CastContext` integration, WebVTT/TTML/SRT-converted subtitles (`CastSubtitleServer`), and an automatic local stream proxy fallback (`CastMediaProxy`) for sources requiring custom headers (`Referer`, `User-Agent`, `Cookie`).
  - Built-in **DLNA / UPnP Smart TV** discovery and `AVTransport` playback for non-Chromecast TVs on Wi-Fi.
  - Fallback launcher for external cast apps.
- **Live TV / IPTV**: M3U playlist support, channel search, groups, auto-failover, and built-in playlist management.
- **Subtitles & Tracking**: Multi-provider subtitle search (OpenSubtitles, SubDL, SubSource), live style preview, and optional AniList / MyAnimeList / Kitsu / Trakt / Simkl sync.

</td>
</tr>
</table>

## Android Phones & Android TV

- **Mobile UI**: Dark cinematic theme with crimson and amber accents, smooth navigation, quick shortcuts, and global multi-source search.
- **Android TV UI**: Dedicated TV layout (`tv` flavor) with a side navigation rail, full D-pad remote-control navigation, clear focus indicators, and TV-friendly player controls.

## Build from Source

Requirements: JDK 17+ and Android SDK (compileSdk 37). Application ID: `com.shintopc.cinova` (`cinova://anilist-login`, `cinova://mal-login`).

```bash
git clone https://github.com/shintopc/CINOVA.git
cd CINOVA

# Build debug APKs
./gradlew assembleMobileDebug
./gradlew assembleTvDebug

# Run unit tests
./gradlew testMobileDebugUnitTest
./gradlew testTvDebugUnitTest
```

## Disclaimer & Hosting

CINOVA is a media player and source directory client. **It does not host, store, or distribute any media files or streams.** All repositories, add-ons, and streams come from third-party public sources chosen by the user. See [DISCLAIMER.md](DISCLAIMER.md).

## Developer

- **Shinto PC** ([@shintopc](https://github.com/shintopc))
- Contact: `+919419927293`

## Acknowledgments & License

CINOVA is licensed under the **[GNU GPL v3](LICENSE)** and incorporates open-source compatibility layers and libraries including CloudStream, Aniyomi, Stremio adapters, Media3 / ExoPlayer, OkHttp, Jetpack Compose, and Anime4K. See [NOTICE](NOTICE) for third-party license attributions.
