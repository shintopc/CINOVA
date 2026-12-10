# Stage 4C.1.7 Report — Embedded Windows MP4 Playback

**Date:** 2026-12-06  
**Branch:** `feature/windows-desktop`  
**Recommendation:** **GO for Stage 4C.1.7 local playback.** IPTV integration remains a later stage.

## Repository state

- The checkout is on `feature/windows-desktop` at `68e9e5a` (`main` also points at this commit).
- The working tree already contained substantial uncommitted work in Android, `:shared-core`, `:desktopApp`, build files, and `docs/`. None of that prior work was reset, discarded, or overwritten. No commit or push was made.
- The existing Stage 1–4B modules and code are present. Historical reports were treated as context; the checked-out source and builds were used to verify current state.
- The normal desktop entry point is `com.shintopc.cinova.desktop.MainKt` in `desktopApp/src/main/kotlin/com/shintopc/cinova/desktop/Main.kt`.

## Prior launch failure and reproduced findings

The Stage 4C.1.6 report says Gradle launch failed after about seven seconds, but the original detailed log was not present in the checkout. Re-running the then-configured `:desktopApp:run --stacktrace --info` did **not** reproduce a Gradle launch failure: Gradle started a `CINOVA Player Test` window. That launch alone did not prove that libmpv loaded or that media rendered.

The reproduced player test exposed several concrete initialization and playback defects:

1. The development directory contains `libmpv-2.dll`; the expected filename `mpv-2.dll` is absent. `MpvEmbeddedPlayer` also ignored the `mpv.library.path` property used by the other adapter and fell back to the library name `mpv`.
2. HWND extraction looked for `peer` on `Canvas`, although AWT declares it on `Component`. It also used `getDeclaredMethod`, which missed the inherited `getHWnd()` method on `WComponentPeer`.
3. The Kotlin boolean string `false` was rejected for mpv's `ytdl` option; mpv expects `no`/`yes`.
4. Converting Windows paths to a `file:/D:/...` URI caused libmpv to interpret the URI as a malformed relative path. Passing a normalized absolute Windows path works.
5. The former event poll was a delay-only stub. It could not report file-loaded, playback restart, or end-file errors.

## Changes made

- Restored `MainKt` as the normal Compose Desktop launch entry point and registered a persistent `:desktopApp:runPlayerTest` development task. The harness coexists with the application and keeps the MPV DLL and media paths configurable through Gradle properties/system properties, `MPV_LIBRARY_PATH`, and an in-window file chooser.
- Added JDK module opens only to the player test task for AWT peer access. Corrected HWND extraction, including displayability/null-handle checks and HWND diagnostics.
- Updated embedded player initialization to log the configured DLL path, load failures (including dependent-library errors), `mpv_create`, each option result, `mpv_initialize`, the HWND, commands, mpv events/log messages, end-file payloads, playback errors, state changes, and disposal.
- Added serialized access to the native context, safe listener fanout, an event polling coroutine, and explicit `mpv_destroy` cleanup. Local paths are passed to mpv as normalized absolute Windows paths.
- Fixed mpv boolean option encoding to `yes`/`no` and added a regression assertion.
- Left Android Media3, `:shared-core`, shared schemas, and IPTV application wiring unchanged for this stage.

## Native and visible playback verification

The test used the development-machine DLL found at `C:\Users\shint\AppData\Local\Temp\kilo\libmpv\libmpv-2.dll` and `D:\CINOVA\CINOVA-Test\sample.mp4`. The test harness accepts other paths and does not embed either machine path in production configuration.

Observed successful diagnostics:

- DLL exists and loaded; Windows dependent DLL search directory configured.
- AWT Canvas was displayable. `WCanvasPeer` HWND was obtained and logged (non-zero).
- `mpv_create` succeeded; all configured options, including `wid`, returned `0`; `mpv_initialize` returned `0`.
- The sample emitted `file-loaded` and `playback-restart`; libmpv reported H.264 720×1280 at 25 fps, D3D11VA hardware decoding, D3D11 video output, and WASAPI audio.
- The video frames were visibly rendered inside the SwingPanel Canvas in the CINOVA test window. No separate mpv window appeared.
- The decoded event log also correctly reported the earlier malformed-path failure as `end-file reason=4, error=-13`, which led to the path fix.

The running window was inspected with direct desktop screenshots during verification. A screenshot showed the sample frame inside the embedded video surface beside the harness controls. Those screenshots were not saved as repository image files, so there is no persistent image attachment in this report.

## Playback controls and lifecycle

| Check | Result |
| --- | --- |
| Open local MP4 and play | Passed; `file-loaded` / `playback-restart` observed and video frame visible in app window |
| Pause and resume | Passed; both commands returned `0` |
| Stop | Passed; command returned `0`, state moved to `STOPPED` |
| Volume | Passed; slider change issued `set volume 64`, command returned `0` |
| Resize / maximize / restore | Passed; video rendered again in the restored window after resize |
| Minimize / restore | Passed as a window lifecycle operation; the short clip had reached EOF before the later reopen check |
| Close player / release | Passed; state returned to `IDLE`, `mpv_destroy` completed and release was logged |
| Reopen player | Passed; a new context acquired the Canvas HWND and played the MP4 visibly again |

The test clip reached end-of-file naturally during the lifecycle checks; the decoded event was logged as normal EOF, rather than silently presented as a playback error.

## Build and test results

| Command | Result |
| --- | --- |
| `:shared-core:build` | Passed |
| `:desktopApp:build` | Passed |
| `:shared-core:test :desktopApp:test` | Passed; 54 tests across 18 XML suites, zero failures/errors/skips |
| `:app:assembleMobileDebug` | Passed with `ANDROID_HOME` / `ANDROID_SDK_ROOT` set to the installed SDK; first attempt without an SDK path could not configure Android tasks. The successful retry took about 7 minutes on this checkout. |
| `:desktopApp:run` | Passed; normal `CINOVA` window opened on the existing Home screen and initialized desktop storage/networking. |
| `:desktopApp:runPlayerTest` | Passed as an interactive Gradle run; native operations and visible playback were verified manually as above. |

## Remaining limitations

- This verifies local MP4 playback on the current Windows/JDK/libmpv setup only. It does not verify IPTV URLs, request headers, User-Agent, stream recovery, other codecs, or packaged installations.
- The DLL is an external development-machine binary. It remains configurable and was not copied or bundled. Packaging and LGPL compliance remain future work.
- The reflective AWT peer access is JDK-internal and requires the supplied module opens. Those flags currently belong to the dedicated development harness; production player integration must configure the equivalent runtime flags before it is shipped.
- Resize and lifecycle checks were interactive manual checks; there is no automated native video-rendering test or persistent screenshot artifact.

## Next stage

Proceed to Stage 4C.2 only after reviewing the player API integration point. Reuse the same embedded engine for channel URLs, headers, User-Agent, channel metadata, and playback errors. Do not infer IPTV support from this local-file verification.
