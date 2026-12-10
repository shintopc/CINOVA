# CINOVA Windows — Stage 4C.3 Report

**Date:** 2026-12-06  
**Branch:** `feature/windows-desktop`

## Implementation

- Extended the existing `DesktopMediaPlayer` contract with playback snapshots and actual track metadata. The existing `MpvEmbeddedPlayer` remains the native libmpv engine; no second player or DLL packaging was introduced.
- Added a shared `DesktopPlayerPane` used by Live TV and the native player test harness. The desktop playback controller also exposes the same player contract for VOD/local callers, with live/VOD metadata gating timeline controls.
- Added VOD seek position/duration display, guarded seeking, ±10 second skip, play/pause, stop, volume/mute, aspect selection, audio/subtitle menus, subtitle off/external file selection, audio/subtitle delay, decode mode selection, and decoder reporting. Menus use tracks returned by libmpv; absent tracks are explicitly shown as unavailable.
- Live streams hide the VOD seek bar and skip controls. Unknown durations do not produce a timeline. Seek requests require both non-live content and libmpv's seekable state.
- Added hardware decode modes: automatic (default), hardware auto, and software. `hwdec-current` is surfaced when libmpv reports it; the local run reported `d3d11va`. Automatic mode retains mpv fallback behavior.
- Implemented Windows window fullscreen with Escape exit and shortcuts for play/pause, seek, volume, mute, and fullscreen. Existing Ctrl+1…Ctrl+6 route shortcuts remain available.
- Added playback buffering/error feedback, sanitized common network/codec errors, manual IPTV reconnect, and safe player attach/detach cleanup. Automatic retry loops are not used.
- The compact desktop player switches to a stacked controls layout at narrower widths. No Android Media3 code or shared-core implementation was modified for these features.

## Verification

| Check | Result |
| --- | --- |
| `:shared-core:build` | Passed |
| `:desktopApp:build` | Passed |
| `:shared-core:test :desktopApp:test` | Passed; 61 tests, 0 failures, 0 errors, 0 skipped |
| `:app:assembleMobileDebug` | Passed |
| `:desktopApp:runPlayerTest` local MP4 regression | Passed; embedded video rendered and playback reached position 26s of 48s before completion |
| `git diff --check` | Passed |

The local MP4 regression used `D:\CINOVA\CINOVA-Test\sample.mp4` and an externally configured `libmpv-2.dll`. The player surfaced the actual `d3d11va` decoder. The sample reported no audio tracks; this was reflected in the UI rather than synthesizing track entries. The test window closed cleanly and released the native player. A live screenshot was inspected during the run, but no screenshot file was saved as a report artifact.

## Known limitations

- No authorized IPTV stream was available. Network playback, HLS/MPEG-TS stream behavior, reconnect behavior against a real endpoint, and live buffering/error transitions remain unverified end-to-end.
- Audio/subtitle selection, external subtitle rendering, and delay controls are wired to libmpv and its reported track list, but the sample MP4 supplied no tracks, so these paths could not be validated with a multi-track media fixture.
- Decoder availability and active decoder reporting depend on the installed libmpv build and hardware. The application does not force a specific decoder in automatic mode.
- The native DLL remains external and is not bundled.
- The pre-existing uncommitted working tree contains unrelated project work; it was preserved. No commit or push was made.

## Recommendation

**CONDITIONAL GO** for the shared desktop player controls and local/VOD playback, based on successful build, tests, and MP4 regression. **NO-GO for IPTV production qualification** until an authorized live stream is used to verify network playback, buffering, channel switching, and recovery on the target Windows environment.
