# CINOVA Windows — Stage 4C.6 Report

**Date:** 2026-12-06  
**Branch:** `feature/windows-desktop`  
**Result:** **GO for Stage 4C.5 fixture readiness.** The generated synthetic fixtures exist and their container/stream metadata passed ffprobe assertions. This report does not qualify CINOVA playback compatibility.

## 1. Environment

- Windows 11 x64 (`amd64`); process and OS architecture are x64.
- Gradle 9.8.2; Kotlin 2.4.10; Oracle JDK 21.0.9 at `C:\Program Files\Java\jdk-21`.
- Android SDK exists at `C:\Users\shint\AppData\Local\Android\Sdk`; `ANDROID_HOME` and `ANDROID_SDK_ROOT` were unset in the shell. They were set per process for the Android build; no `local.properties` or system environment variable was added.
- Embedded native library remains external: `C:\Users\shint\AppData\Local\Temp\kilo\libmpv\libmpv-2.dll`, version v0.42.0. No native DLL was copied into the repository.
- Existing regression media: `CINOVA-Test/sample.mp4` (18,285,423 bytes; prior Stage 4C.5 report describes it as video-only).
- Before setup, `ffmpeg` and `ffprobe` were not on PATH. No player implementation, Android Media3 source, or shared-core source was changed for this stage.

## 2. FFmpeg source, install and capability check

FFmpeg's official download page lists Gyan's Windows builds. The 64-bit **release essentials** ZIP was downloaded from [Gyan's FFmpeg builds](https://www.gyan.dev/ffmpeg/builds/) (the download source linked by [FFmpeg's official download page](https://ffmpeg.org/download.html)). Essentials includes the required internal HLS/MPEG-TS support and `libx264`/AAC encoders.

- Package: `ffmpeg-release-essentials.zip` (FFmpeg 9.1, `ffmpeg-9.1-essentials_build-www.gyan.dev`).
- SHA-256 from the publisher's companion `.sha256` file and independently calculated ZIP hash: `b9bbbb3acece000cbeec994f856649354e52c773807841e78908374b24d658fd` (matched).
- Local install: `%LOCALAPPDATA%\CINOVA\tools\ffmpeg-9.1\ffmpeg-9.1-essentials_build\bin`.
- No system PATH was changed; no FFmpeg binaries were added to CINOVA or committed.
- This Gyan essentials build reports `--enable-gpl` and is GPLv3. Treat it as a local development tool; review licensing before redistributing this build or any product that incorporates it.

Reproducible install/update steps (run in PowerShell; use the exact versioned archive/hash above when reproducing this report):

```powershell
$toolRoot = Join-Path $env:LOCALAPPDATA 'CINOVA\tools\ffmpeg-9.1'
$zip = Join-Path $env:TEMP 'ffmpeg-release-essentials.zip'
New-Item -ItemType Directory -Force -Path $toolRoot | Out-Null
Invoke-WebRequest 'https://www.gyan.dev/ffmpeg/builds/ffmpeg-release-essentials.zip' -OutFile $zip
Invoke-WebRequest 'https://www.gyan.dev/ffmpeg/builds/ffmpeg-release-essentials.zip.sha256' -OutFile ($zip + '.sha256')
Get-FileHash -Algorithm SHA256 $zip
Get-Content ($zip + '.sha256') # compare the hash before extracting
Expand-Archive -LiteralPath $zip -DestinationPath $toolRoot -Force
$env:CINOVA_FFMPEG_DIR = Join-Path $toolRoot 'ffmpeg-9.1-essentials_build\bin'
& (Join-Path $env:CINOVA_FFMPEG_DIR 'ffmpeg.exe') -version
& (Join-Path $env:CINOVA_FFMPEG_DIR 'ffprobe.exe') -version
```

The observed FFmpeg and ffprobe version was 9.1. Capability checks confirmed `libx264` and `aac` encoders, HLS and MPEG-TS muxers, and HLS and MPEG-TS demuxers. The FFmpeg build configuration also lists Windows hardware encoder/decoder support, but this fixture-preparation stage did not test any hardware decoder or CINOVA's decoder selection.

## 3. Fixture generator and commands

Added [Generate-MediaFixtures.ps1](../../tools/windows/media-fixtures/Generate-MediaFixtures.ps1). It creates synthetic SMPTE-like test video from FFmpeg's `testsrc2`, synthetic 440/880 Hz audio, and synthetic subtitle text. It uses no copyrighted media or third-party streams. The default output is `CINOVA-Test\media-fixtures`, outside production source directories; override with `-OutputDirectory`.

```powershell
$env:CINOVA_FFMPEG_DIR = Join-Path $env:LOCALAPPDATA 'CINOVA\tools\ffmpeg-9.1\ffmpeg-9.1-essentials_build\bin'
.\tools\windows\media-fixtures\Generate-MediaFixtures.ps1
```

Optional controls: `-FfmpegDirectory <bin-folder>`, `-OutputDirectory <path>`, and `-DurationSeconds <integer>` (minimum 6; default 8). Generation fails if required binaries are missing, ffmpeg exits unsuccessfully, ffprobe cannot open an output, or stream/container/duration/resolution/frame-rate/track-count assertions fail. It writes `fixture-manifest.json` only after all required validations pass. HLS segments are independently probed as MPEG-TS and included with sizes and metadata in the manifest.

## 4. Generated fixtures and ffprobe results

All records below are marked `ready: true` in [fixture-manifest.json](../../CINOVA-Test/media-fixtures/fixture-manifest.json). The manifest contains ffprobe container names, duration, video codec, resolution, frame rate, audio/subtitle counts and codecs, and individual HLS segment metadata.

| Fixture | Size | ffprobe validation |
| --- | ---: | --- |
| `known-duration-seekable.mp4` | 719,814 B | MOV/MP4, H.264 320×180 at 25/1, AAC ×1, subtitles ×0, 8.000 s |
| `two-audio-tracks.mp4` | 792,246 B | MOV/MP4, H.264 320×180 at 25/1, AAC ×2, subtitles ×0, 8.000 s |
| `multi-audio-subtitles.mkv` | 790,809 B | Matroska, H.264 320×180 at 25/1, AAC ×2, SubRip ×2, 8.021 s |
| `mpegts-local.ts` | 786,780 B | MPEG-TS, H.264 320×180 at 25/1, AAC ×1, subtitles ×0, 8.021 s |
| `hls/index.m3u8` | 245 B | HLS VOD, 4 segments, H.264 320×180 at 25/1, AAC ×1, 8.000 s |
| `hls/segment_000.ts` | 178,788 B | MPEG-TS; H.264/AAC; 320×180 at 25/1; 2.021 s |
| `hls/segment_001.ts` | 199,280 B | MPEG-TS; H.264/AAC; 320×180 at 25/1; 2.000 s |
| `hls/segment_002.ts` | 192,512 B | MPEG-TS; H.264/AAC; 320×180 at 25/1; 2.000 s |
| `hls/segment_003.ts` | 204,544 B | MPEG-TS; H.264/AAC; 320×180 at 25/1; 2.000 s |
| `external.srt` | 126 B | UTF-8 synthetic external subtitle file |
| `embedded-en.srt` | 120 B | Synthetic source caption muxed into the MKV |
| `embedded-alt.srt` | 124 B | Synthetic source caption muxed into the MKV |

The generated media and subtitle files total 3,865,388 bytes (about 3.69 MiB), excluding the small JSON manifest. `mpegts-local.ts` is the reproducible MPEG-TS-over-HTTP test input. The manifest records the local URL and serving command. A temporary localhost server was started during this stage; an HTTP request returned the fixture and ffprobe recognized `mpegts`, H.264, AAC, 320×180 and 25/1 over HTTP. The server was stopped afterward. An HTTP TS duration was not returned by that streaming probe, while the local file probe reported 8.021 seconds.

Start the local fixture server when needed:

```powershell
py -m http.server 8765 --bind 127.0.0.1 --directory (Resolve-Path .\CINOVA-Test\media-fixtures).Path
```

Use `http://127.0.0.1:8765/mpegts-local.ts` as the HTTP TS playback input. The HLS playlist and segments can also be served from the same root at `/hls/index.m3u8`; no remote/IPTV endpoint is involved.

## 5. Gradle regression results

The initial combined Gradle invocation could not configure the Android task because the shell did not define an Android SDK location. The SDK was found at the standard per-user path and set only for the retry process:

```powershell
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
```

| Check | Result |
| --- | --- |
| `:shared-core:build` | Passed |
| `:desktopApp:build` | Passed |
| `:shared-core:test` | Passed; 43 tests |
| `:desktopApp:test` | Passed; 23 tests, including all 4 opt-in libmpv integration tests |
| `:app:assembleMobileDebug` | Passed with the per-process SDK variables above |
| `git diff --check` | Passed (existing line-ending conversion warnings only) |

The shared and desktop test tasks were forced with `--rerun-tasks`; they completed successfully with 66 tests total, 0 failures, 0 errors and 0 skipped. Native integration was enabled with `CINOVA_MPV_INTEGRATION=1` and the existing external `MPV_LIBRARY_PATH`. No Android Media3 playback files were changed.

## 6. Exact Stage 4C.5 rerun instructions

1. Generate/refresh the local fixtures using the command in section 3.
2. In one PowerShell window, start the localhost fixture server using the command in section 4. Keep it running while testing HTTP TS/HLS.
3. In a second PowerShell window, from the repository root:

```powershell
$env:MPV_LIBRARY_PATH = 'C:\Users\shint\AppData\Local\Temp\kilo\libmpv\libmpv-2.dll'
$env:CINOVA_MPV_INTEGRATION = '1'
.\gradlew.bat :shared-core:build :desktopApp:build :shared-core:test :desktopApp:test
```

4. For interactive native playback, launch `.\gradlew.bat :desktopApp:runPlayerTest -Pmpv.library.path="$env:MPV_LIBRARY_PATH" -Pplayer.test.file="$(Resolve-Path .\CINOVA-Test\media-fixtures\known-duration-seekable.mp4)"`. Use the player harness to inspect the generated media. The Stage 4C.5 automated native tests currently exercise the existing MP4 and controlled HTTP behavior; they do not automatically qualify HLS, MPEG-TS or multi-track compatibility. Record those as compatibility results only after actually playing the corresponding local fixtures.
5. Stop the server with Ctrl+C.

## 7. Scope and recommendation

**GO for fixture-environment readiness.** The manifest verifies all required generated test assets, including four independently probed HLS MPEG-TS segments and the two audio/two subtitle MKV.

No playback compatibility claim is made here. HLS, MPEG-TS and multi-track behavior in CINOVA must be tested in the next qualification stage. No authorized IPTV endpoint was supplied or used. Existing uncommitted changes were preserved; no commit or push was made.
