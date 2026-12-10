# CINOVA Windows — Stage 4C.2 Report

**Date:** 2026-12-06  
**Branch:** `feature/windows-desktop`

## Changes

- Integrated the existing `MpvEmbeddedPlayer` into the Live TV channel selection view. Selecting a channel loads its stream URL, User-Agent, and custom headers into the same libmpv player used by the local playback harness.
- Added an embedded video surface with channel name/logo, loading and error feedback, play/pause, stop, volume/mute, expanded player mode, and a clear return-to-channel-list control. Existing playlist selection, filters, search, favourites, refresh, and metadata remain in place.
- Scoped `user-agent` and `http-header-fields` using mpv's `loadfile` per-file options argument. mpv restores these options when that file ends, so a subsequent channel with no custom values cannot inherit the previous channel's values. See the [mpv loadfile command documentation](https://mpv.io/manual/stable/#command-interface-loadfile) and [per-file options documentation](https://mpv.io/manual/stable/#per-file-options).
- Redacted header values, request option values, and URL query strings from player command and libmpv diagnostic logs. Common HTTP status, timeout, unsupported-codec, and open failures map to user-facing messages.
- The player is released when its Live TV pane leaves composition. The existing player test harness remains unchanged and continues to use the same native player implementation.
- No Android Media3 code or native DLL packaging was changed.

## Verification

| Check | Result |
| --- | --- |
| `:shared-core:build` | Passed |
| `:desktopApp:build` | Passed |
| `:shared-core:test :desktopApp:test` | Passed; 59 tests total, zero failures/errors |
| `:app:assembleMobileDebug` | Passed with `ANDROID_HOME` and `ANDROID_SDK_ROOT` pointed at the installed SDK |
| Targeted playback request and Live TV tests | Passed |
| Local MP4 harness regression | Passed with `D:\CINOVA\CINOVA-Test\sample.mp4` and the externally configured `libmpv-2.dll` |

The local regression visibly rendered the video in the embedded canvas; libmpv reported `file-loaded` and `playback-restart`. Pause, resume, stop, release, and reopening the player were exercised. Closing the harness returned the player to `IDLE` and released its native context.

Unit coverage includes IPTV request construction, custom header/User-Agent propagation, request isolation across channel switches, header injection rejection, sensitive-log redaction, playback end-state mapping, playback error messages, and channel selection. `git diff --check` passed.

## Limits

- No authorized IPTV test stream was available in this stage, so network playback of HLS/M3U8, MPEG-TS, redirects, authentication headers, and server error responses was not exercised end-to-end. The per-file option behavior and error mapping were covered by unit tests.
- The DLL remains external to the project and was supplied through `MPV_LIBRARY_PATH`; it was not copied or bundled.
- The existing working tree already contained unrelated uncommitted Android, shared-core, desktop, and documentation work before Stage 4C.2. Those changes were preserved. No commit, push, or reset was made.
