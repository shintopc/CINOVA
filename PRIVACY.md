# Privacy Policy

CINOVA is a free, open-source media player for Android and Android TV, published at
[github.com/shintopc/CINOVA](https://github.com/shintopc/CINOVA). Short version: **we collect nothing.**

## What we collect

Nothing personal. CINOVA has no accounts, no analytics, no advertising, and no hosted CINOVA telemetry backend.
We cannot see what you play, search, cast, or install.

## What stays on your device

Your library, playlists, watch and listening history, favourites, settings and installed extensions are stored only
on your device. You can delete them at any time by clearing app data or uninstalling. Optional tracker tokens are
encrypted with Android Keystore and never written in plain text.

## Services the app talks to

CINOVA connects directly from your device to these third-party services only when you use the matching feature:

| Service | When | What is sent |
|---|---|---|
| GitHub (`github.com`, `raw.githubusercontent.com`) | Update checks against `shintopc/CINOVA` and catalog sync | Standard web requests; no personal data |
| AniList / MyAnimeList / Kitsu / Trakt / Simkl | Only if you choose to sign in | An access token you approve and progress sync updates |
| OpenSubtitles / SubDL / SubSource | Only when you search subtitles online | The title you search for |
| AniSkip / IntroDB | When intro and outro skip is enabled | Title and episode identifier |
| Playlist and stream hosts | When you play or cast a stream / IPTV playlist | Standard media requests directly to that host |
| Third-party extensions | Only extensions/repositories you choose to add | Requests initiated by that extension |

Optional Cloud Worker support (`CLOUD_HOST`) is disabled by default in CINOVA builds unless an operator configures
their own self-hosted deployment from `server/`.

## AniList and MyAnimeList

Signing in is optional (`cinova://anilist-login`, `cinova://mal-login`). Tokens stay on your device and can be revoked
at any time from Settings or from your AniList / MyAnimeList account settings.

## Contact

Open an issue at [github.com/shintopc/CINOVA/issues](https://github.com/shintopc/CINOVA/issues).
