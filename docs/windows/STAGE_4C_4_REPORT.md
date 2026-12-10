# CINOVA Windows — Stage 4C.4 Report

**Date:** 2026-12-06  
**Branch:** `feature/windows-desktop`  
**Recommendation:** **CONDITIONAL GO** to proceed to authorized IPTV qualification. Production IPTV compatibility is not yet qualified.

## 1. Repository state and branch

The checkout remained on `feature/windows-desktop`. The working tree contained pre-existing uncommitted Android, shared-core, desktop and documentation work before this stage; that work was preserved. No reset, clean, commit or push was performed. The new Stage 4C.4 code is Windows-specific under `desktopApp`; Android Media3 and shared-core source were not changed.

## 2. Existing implementation audit

- Reused `DesktopMediaPlayer`, `MpvEmbeddedPlayer`, JNA bindings and the embedded Canvas/HWND surface. No second player was added.
- `DesktopPlayerPane` and `DesktopPlaybackController` are shared by Live TV and the local player harness. Channel selection sends a fresh `PlaybackRequest` (URL, headers and User-Agent) through `loadfile` per-file options.
- Playback events and state are owned by one libmpv context. Playback state includes loading, playing, paused, buffering, stopped, ended and error. Buffer state is observed through `paused-for-cache`; IPTV has a manual reconnect control and no automatic retry loop.
- The audit found a one-shot coroutine scope canceled permanently by `release()`, stale listener callbacks after detach, missing overlapping-reconnect gating, a potential native event pointer/destruction race, and invalid nested escaping of custom HTTP header per-file options. Those paths were fixed and exercised with native tests.

## 3. Files changed for this stage

- `desktopApp/build.gradle.kts` — test JVM module opens for native AWT tests.
- `desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/player/MpvEmbeddedPlayer.kt` — per-initialization polling scope, serialized event processing/destruction, delayed error finalization to collect libmpv HTTP log details, and load-command failure handling.
- `desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/player/PlaybackRequest.kt` — correct nested fixed-length option quoting, safe header/User-Agent validation, and URL, token, custom-key and subtitle-path log redaction.
- `desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/state/DesktopPlaybackController.kt` — stale callback rejection, immediate loading state, reconnect de-duplication and detach-state cleanup.
- `desktopApp/src/test/kotlin/com/shintopc/cinova/desktop/player/MpvLocalHttpIntegrationTest.kt` — opt-in real-libmpv tests against a local HTTP fixture, channel switching, recovery, lifecycle and MP4 regression.
- `desktopApp/src/test/kotlin/com/shintopc/cinova/desktop/player/PlaybackRequestTest.kt` and `desktopApp/src/test/kotlin/com/shintopc/cinova/desktop/state/DesktopPlaybackControllerTest.kt` — option security, redaction, reconnect, channel metadata and stale-event tests.
- `docs/windows/STAGE_4C_4_REPORT.md` — this report.

## 4. IPTV protocol test results

The native integration tests used the externally configured `libmpv-2.dll` and a local MockWebServer fixture. They do not use public IPTV sources or real credentials.

| Protocol case | Result |
| --- | --- |
| HTTP redirect | Passed; libmpv followed the local redirect and opened the redirected media. |
| HTTP Authorization | Passed with a fixture-only Bearer value; received by the server after redirect. |
| Custom HTTP header | Passed; fixture header was received by the local server. |
| User-Agent propagation | Passed; configured value was received by the local server. |
| Per-channel request isolation | Passed; the next channel did not inherit Authorization, custom headers or the prior custom User-Agent. |
| HTTP 403 / 404 | Passed; libmpv errors reached the player and user-facing messages retained the status code. |
| Delayed response / timeout | Passed as a bounded local failure; libmpv ended playback and surfaced safe generic network/stream guidance. It did not expose a distinct timeout phrase in this build. |
| Interrupted connection | Passed; the local server closed the socket and the player entered an error state. |
| Invalid stream URL | Passed; the player reached an error state without exposing the URL. |
| Unsupported codec | Not verified with an actual unsupported codec sample. An invalid media body was tested for clean failure, and the codec-message mapping has unit coverage. |
| HLS / M3U8 | Not verified. FFmpeg/ffprobe were not installed on PATH, and no suitable local HLS fixture was available. |
| MPEG-TS | Not verified; no suitable local TS fixture was available. |

## 5. Channel-switching test results

With one `MpvEmbeddedPlayer` instance and native context, the integration test exercised A → B → C → A → B (the first A reached through an HTTP redirect), verified actual request headers/User-Agent at the local server, stopped, restarted another channel, and then exercised repeated failures followed by a switch to a healthy channel. The healthy channel recovered in the same player. The controller unit test separately verified channel title/logo updates, request ordering, one player initialization and ignoring callbacks after detach.

No new player instance is created for each channel in this flow. A native-context counter and memory profiler were not available, so heap/native allocation leak rates were not measured.

## 6. Buffering and reconnect results

The player derives buffering from libmpv's `paused-for-cache` property and exposes loading/error feedback. Local HTTP 403, 404, a delayed response, invalid media, and an interrupted socket all left the player able to accept a later healthy load. Reconnect is manually initiated, and the controller gates repeated reconnect calls until playback reaches a terminal or active state. No automatic retry loop was added.

The local fixture validated error recovery but did not create a sustained live stream, so real IPTV buffering transitions and a visible buffering cycle remain unverified.

## 7. Audio and subtitle results

The local MP4 regression had no audio or subtitle tracks, and libmpv reported none. The UI continues to use only libmpv's reported track list. Track selection, subtitle disable, external subtitle rendering, and audio/subtitle delay were not validated with a multi-track fixture. External subtitle paths must resolve to a local file and are redacted from command logs.

## 8. Native lifecycle and stability results

- Event polling is recreated for each successful initialize and canceled on release, allowing release/reinitialize of the same player instance.
- Native event structures and their context-backed data are read while holding the same lock used for commands and destruction.
- Controller callbacks from detached/replaced players are ignored; detach clears state and releases the player.
- Native integration passed channel replacement, stop/restart, release/reinitialize, and direct local MP4 playback/seek/pause/stop.
- These runs verify lifecycle behavior under the exercised sequence. They do not replace long-duration memory or native-handle leak profiling.

## 9. Security and privacy results

- Native tests confirmed the local server receives per-file headers while a following channel receives none of the previous channel's custom values.
- Header names reject non-token characters; header values and User-Agent reject control characters that could inject headers.
- `loadfile` options use mpv's fixed-length suboption quoting and separately escape the inner HTTP header list. This fixed the native parser error found by the integration test. See mpv's [suboption quoting](https://mpv.io/manual/stable/#escaping-spaces-and-other-special-characters) and [`loadfile` option syntax](https://mpv.io/manual/stable/#command-interface-loadfile).
- Command/log redaction covers URL user-info, query/fragment values, authorization/cookie/token/key/secret-like header values, per-file options and external subtitle paths. Error text does not echo the request URL.
- Tests use fixture-only credentials. No IPTV credentials were stored in code, tests or this report.

## 10. Build and regression results

| Check | Result |
| --- | --- |
| `:shared-core:build` | Passed |
| `:desktopApp:build` | Passed |
| `:shared-core:test :desktopApp:test` | Passed; 67 tests, 0 failures, 0 errors, 0 skipped. Native local HTTP integration was enabled with `CINOVA_MPV_INTEGRATION=1` and external `MPV_LIBRARY_PATH`. |
| Focused post-suite network failure/recovery integration test | Passed after adding the healthy-channel-after-error assertion. |
| `:app:assembleMobileDebug` | Passed; Android playback code was not changed. |
| Local MP4 regression | Passed in native integration: embedded sample opened, reported duration/seekability, accepted seek, pause/resume and stop. |
| `git diff --check` | Passed. |

## 11. Verified limitations

- No authorized IPTV URL was available. Actual provider playback, authentication behavior against a provider, live stream buffering, and channel switching against a real IPTV endpoint remain unverified.
- No HLS/M3U8 or MPEG-TS fixture could be generated because FFmpeg/ffprobe are absent; no matching local fixture was found.
- Unsupported codec handling was not tested with a genuine unsupported codec bitstream.
- Audio/subtitle operations were not tested with a multi-track file.
- Memory/native-resource leak rates were not profiled, and buffering was not forced into a sustained visible state.
- The libmpv DLL remains external and is not bundled. No screenshot artifact was saved.

## 12. GO / NO-GO recommendation

**CONDITIONAL GO** to proceed with an authorized IPTV test stream and HLS/MPEG-TS fixture qualification. The embedded player passed its local MP4 regression, native local HTTP redirect/auth/header/error tests, recovery after a failure, and repeated switching/reinitialization. **Do not treat this as production IPTV approval** until authorized provider playback, HLS/MPEG-TS, multi-track media and sustained buffering/recovery are verified on the target Windows environment.

