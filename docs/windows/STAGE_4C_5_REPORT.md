# CINOVA Windows — Stage 4C.5 Report

**Date:** 2026-12-06  
**Branch:** `feature/windows-desktop`  
**Recommendation:** **NO-GO for media compatibility qualification.** Local MP4 and controlled HTTP buffering/recovery passed, but HLS, MPEG-TS and multi-track playback could not be qualified in this environment.

## 1. Repository state

The checkout is on `feature/windows-desktop`. The working tree already contained uncommitted Android, desktop, shared-core, build and documentation changes; these were preserved. This stage changed only the opt-in native desktop integration test and added this report. No Android Media3 or shared-core source was changed. No reset, clean, commit or push was performed.

## 2. Environment and tool versions

- Windows 11 x64 environment; Gradle reported Oracle JDK `21.0.9`.
- Gradle `9.8.2`; Kotlin `2.4.10`.
- External `libmpv-2.dll`, file version `v0.42.0`, at `C:\Users\shint\AppData\Local\Temp\kilo\libmpv\libmpv-2.dll` (not bundled).
- Existing local media fixture: `CINOVA-Test/sample.mp4` (18,285,423 bytes; prior stage identified it as video-only).
- `ffmpeg`, `ffprobe`, VLC, mpv CLI, mkvmerge, MP4Box, GStreamer and Subtitle Edit were not found on PATH.
- No authorized IPTV provider URL or credentials were supplied; user requested local fixtures only.

## 3. Fixture preparation

FFmpeg/ffprobe were unavailable, so no generated HLS playlist, MPEG-TS, multi-audio/subtitle MP4/MKV, or external-subtitle media fixture was created. The exact prerequisite for those cases is a trusted Windows x64 FFmpeg/ffprobe build on PATH with HLS and MPEG-TS mux/demux support, H.264/AAC encoding, and subtitle muxing support such as SubRip or mov_text. Verify availability with `ffmpeg -version` and `ffprobe -version` before generating short fixtures outside production source directories.

The local HTTP test server instead reused the existing MP4 bytes for redirect, auth/header, error and throttled-transfer cases. These tests do not establish HLS or MPEG-TS compatibility.

## 4. HLS / M3U8 test results

**Not run.** No HLS playlist/segment fixture or authorized HLS endpoint was available. Playlist/segment loading, multi-segment continuation, end-of-stream, HLS redirects with headers, invalid playlist handling, missing segments and playlist recovery remain unverified.

## 5. MPEG-TS test results

**Not run.** No MPEG-TS fixture or authorized stream was available. Local TS, TS over HTTP, interruption/reconnect, and channel switching after a failed TS stream remain unverified.

## 6. Audio and subtitle test results

**Not run against multi-track media.** The existing MP4 has no audio or subtitle tracks. Track enumeration/switching, subtitle disable, external subtitle rendering and both delay adjustments therefore remain unverified with real tracks. The player continues to use only tracks returned by libmpv; it does not synthesize track entries.

## 7. Buffering and recovery results

A new opt-in native integration test throttled HTTP delivery of the existing MP4 to 32 KiB per 250 ms (about 128 KiB/s), observed libmpv's buffering state/snapshot, and switched to a healthy local channel. The test passed in 28.337 seconds in the full suite; the focused rerun also passed.

The Stage 4C.4 local HTTP tests also cover delayed response, interrupted connection, HTTP 403/404 and invalid media. The same player accepted a healthy channel after failures. Unit coverage verifies that repeated reconnect calls do not enqueue overlapping loads. No infinite retry loop was added.

This exercises progressive MP4 network buffering, not HLS segment buffering or an actual IPTV stream. Buffering state was asserted from the native state/snapshot; no screenshot of the UI indicator was saved.

## 8. Real IPTV provider test

**BLOCKED BY TEST DATA.** No authorized IPTV URL/headers were supplied, and the user selected local fixtures only. No public or unauthorized source was substituted. Provider authentication, codec/transport behavior, live channel switching, buffering and recovery are unverified.

## 9. Stability and performance observations

The native integration suite completed four cases in 144.441 seconds total. One repeated-switch test exercised A → B → C → A → B on one `MpvEmbeddedPlayer`, then stop/restart and release/reinitialize; that sequence issued seven loads across one player instance. Other cases exercised failure recovery and local MP4 seek/pause/stop.

No memory profiler, native-handle counter or CPU sampling was run. Memory/CPU usage and leak rates were not measured; no claim of leak freedom is made. Long-duration playback was not tested.

## 10. Build and regression results

| Check | Result |
| --- | --- |
| `:shared-core:build` | Passed |
| `:desktopApp:build` | Passed |
| `:shared-core:test :desktopApp:test` | Passed; 68 tests, 0 failures, 0 errors, 0 skipped. Native tests were enabled with `CINOVA_MPV_INTEGRATION=1` and external `MPV_LIBRARY_PATH`. |
| Native local MP4 regression | Passed; direct file open, duration/seekability reporting, seek, pause/resume and stop. |
| Local throttled HTTP buffering/recovery | Passed; native buffering observed and healthy-channel switch recovered. |
| `:app:assembleMobileDebug` | Passed; Android Media3 was untouched. |
| `git diff --check` | Passed. |

## 11. Remaining limitations

- HLS/M3U8 and MPEG-TS formats were not exercised.
- Multi-track audio/subtitles and external subtitle rendering were not exercised.
- Actual provider playback is blocked by missing authorized test data.
- The buffering fixture used a slow progressive MP4 response; it did not simulate delayed HLS playlists or slow HLS segments.
- CPU, memory, native handle counts and long-duration stability were not measured.
- No screenshots were saved. The libmpv DLL remains external.

## 12. GO / NO-GO recommendation

**NO-GO for claiming CINOVA Windows media compatibility qualification.** The local MP4 and controlled slow-network tests provide useful evidence for the existing embedded player, but they do not prove HLS, MPEG-TS or multi-track compatibility. Re-run qualification after FFmpeg/ffprobe fixtures are available; provider qualification additionally requires an authorized test endpoint and its required headers.
