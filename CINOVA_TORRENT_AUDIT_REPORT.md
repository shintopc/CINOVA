# CINOVA – Built-in Torrent Engine Audit, Validation & Technical Report

**Repository:** `https://github.com/shintopc/CINOVA`  
**Branch / Commit Audited:** `main` @ `87bfcd0` (`chore: bump version to 2.0.0`)  
**Audit Date:** 2026-12-16  
**Scope:** Source-code audit, automated unit/build/lint validation, comparative architecture analysis, and production readiness assessment of CINOVA's built-in libtorrent4j streaming engine.

---

## 1. Executive Summary

CINOVA's built-in torrent engine (`com.shintopc.cinova.stream.torrent` + `LocalStreamServer`) is a well-structured, custom-engineered streaming layer built on **libtorrent4j** (`2.1.0-39` for Mobile, `2.1.0-38` for TV) with a local loopback HTTP/1.1 Range server (`127.0.0.1`). Unlike naive sequential downloaders, it implements **time-critical piece deadlines**, **sliding urgent windows**, **partial-piece 16 KiB block-level reading**, **target-first seek isolation**, and **stuck-block rescue**.

However, this audit identified **several critical bugs and architectural bottlenecks** that directly impact stability, battery/CPU usage, multi-session memory safety, and feature completeness:

1. **Critical — `PieceInfoAlert` + `askBlocks()` Spin Loop (`LtCore.kt` / `TorrentSource.kt`):** Every `PieceInfoAlert` triggers `signal.notifyAll()`, which immediately wakes `TorrentSource.read()` and causes it to call `askBlocks()` (`post_download_queue()`) again with zero rate-limiting—creating a tight CPU/JNI spin loop while buffering or seeking.
2. **Critical — Cache Eviction vs. Active `SessionManager` Desync (`TorrentStreams.kt` / `LtCore.kt`):** `pauseNow()` pauses torrents but never removes their `TorrentHandle` from `SessionManager`. When `evict()` later deletes a torrent's directory on disk, reopening that torrent finds the stale `TorrentHandle` in `SessionManager` (`handle(hash) != null`) and resumes a handle whose files were deleted from disk.
3. **Critical — Playback Midpoint Treated as Seek (`TorrentPlan.kt` / `TorrentSource.kt`):** `insideWindow()` returns `false` halfway through the read-ahead window, calling `focus(piece)`. Because `windowStart >= 0`, `focus()` sets `seek = true`, triggering `narrow` mode and `targetFirst` window-holding during normal continuous playback.
4. **High — `LocalStreamServer` Source & Permit Exhaustion (`TorrentStreams.kt` / `LocalStreamServer.kt`):** `TorrentStreams` never calls `server.unpublish(url)`, leaking closed `TorrentSource` instances in `LocalStreamServer.sources` for the app's lifetime. Additionally, `TorrentSource.read()` blocks for up to `60_000 ms` even if the player's HTTP client times out at 8–10s and closes the socket, potentially exhausting all 8 `Semaphore` permits (`503 Busy`).
5. **High — `DownloadWorker` Ignores Built-in Engine (`DownloadWorker.kt`):** Offline torrent downloads still require TorrServer and fail if `TorrentSettings.server` is blank, contradicting `TorrentStreams.kt`'s documented design.
6. **Build / Test Blockers:** `compileMobileDebugAndroidTestKotlin` fails on `FinalCoverageDeviceTest.kt:153` (`Unresolved reference 'EQUALIZER'`), and `TorrentDownloadDeviceTest.kt:119` asserts an outdated error string.

**Overall Assessment:** The engine's core piece-scheduling design is strong for basic-to-advanced streaming, **but it is not yet production-ready for broad release** until the spin loop, cache/session desync, midpoint seek-trigger bug, and source/permit leaks are resolved and verified on real devices.

---

## 2. Current Architecture

### End-to-End Streaming Flow

```text
Magnet / Bare Info-Hash / .torrent URL
  │
  ▼
StreamResolver.resolve()
  ├─ LinkHosts.classify() ──► LinkHosts.Torrent
  ├─ TorrentStreams.enabled(ctx) (BUILTIN_TORRENT flag + ABI pin + privacy notice accepted)
  │
  ▼
TorrentStreams.open()
  ├─ TorrentEngine.ensure()  ──► Downloads & SHA-256 verifies libtorrent4j.so from Maven Central
  ├─ LtCore (SessionManager singleton)
  │    ├─ addResume()  (if <hash>.resume exists in cacheDir/torrents)
  │    ├─ addMagnet()  (appends 12 public trackers via TorrentPlan.withTrackers)
  │    └─ addTorrentFile() (max 8 MB)
  ├─ awaitMeta() (up to 90,000 ms)
  ├─ TorrentPlan.pickFile() (BEP 53 so= > episode SxxExx > largest non-sample video > audio > largest)
  ├─ LtCore.onlyFile() (Priority.DEFAULT for target, Priority.IGNORE for others)
  ├─ TorrentSource.prime() (focus first piece, queue head/tail 2 MB at Priority 2)
  └─ LocalStreamServer.shared.publish(source) ──► http://127.0.0.1:<port>/s/<128-bit-token>/<name>
  │
  ▼
Media3 / ExoPlayer (or External Player)
  ├─ HTTP GET / HEAD with Range: bytes=start-end
  ├─ LocalStreamServer.handle() (max 8 concurrent connections)
  └─ TorrentSource.read(pos, buf, off, count)
       ├─ Updates window / sliding deadlines (focus / slide)
       ├─ If !havePiece: waits on LtCore.signal for finished 16 KiB blocks or full piece
       └─ Reads bytes directly via RandomAccessFile from cacheDir/torrents/<hash>/<file.path>
```

### Key Design Decisions Observed in Code
- **Single `SessionManager` (`LtCore`):** Started lazily on first torrent open; auto-management disabled (`AUTO_MANAGED` cleared) so libtorrent's queue does not pause active playback.
- **No-APK-Bloat Native Loading (`TorrentEngine`):** Native `libtorrent4j.so` (~13.7–17.2 MB uncompressed; ~5.4–6.2 MB `.jar` compressed) is fetched once per ABI from Maven Central, verified against hardcoded JAR + `.so` SHA-256 hashes and byte sizes, and stored read-only in `noBackupFilesDir/torrent-engine/<version>/<abi>/`.
- **Dual-Variant Versioning:** Mobile (`minSdk 28`) uses `libtorrent4j:2.1.0-39`; Android TV (`minSdk 24`) uses `libtorrent4j:2.1.0-38` via Gradle dependency resolution strategy.
- **On-Demand Block-Level Reading:** `TorrentSource` does not wait for entire multi-megabyte pieces to pass SHA-1 verification; it reads contiguous finished 16 KiB blocks reported via `PieceInfoAlert`.

---

## 3. Files and Modules Inspected

### Production Source Files
| File | Role |
|---|---|
| `app/src/main/java/com/shintopc/cinova/stream/torrent/TorrentCore.kt` | Session abstraction interface (`LtCore` vs. test `FakeCore`). |
| `app/src/main/java/com/shintopc/cinova/stream/torrent/LtCore.kt` | `libtorrent4j` `SessionManager`, `SettingsPack`, alert handling, block maps, resume data. |
| `app/src/main/java/com/shintopc/cinova/stream/torrent/TorrentPlan.kt` | Pure logic: magnet/hash parsing, tracker injection, file selection, piece/deadline math, window priorities. |
| `app/src/main/java/com/shintopc/cinova/stream/torrent/TorrentSource.kt` | `ByteSource` implementation: `prime()`, `read()`, `focus()`, `slide()`, `rescue()`, `restore()`, `RandomAccessFile` I/O. |
| `app/src/main/java/com/shintopc/cinova/stream/torrent/TorrentStreams.kt` | Lifecycle manager: `open()`, `awaitMeta()`, `touch()`, `idle()`, `evict()`, privacy notice & feature-flag gating. |
| `app/src/main/java/com/shintopc/cinova/stream/torrent/TorrentEngine.kt` | Runtime native `.so` downloader, dual SHA-256 verifier, `System.load()` wrapper. |
| `app/src/main/java/com/shintopc/cinova/stream/torrent/TorrentTrace.kt` | Optional diagnostic sink for block-stall tracing. |
| `app/src/main/java/com/shintopc/cinova/stream/local/LocalStreamServer.kt` | Loopback HTTP/1.1 Range server (`127.0.0.1`, token auth, `Semaphore(8)`). |
| `app/src/main/java/com/shintopc/cinova/stream/StreamResolver.kt` | Routes `LinkHosts.Torrent` to `TorrentStreams.open()` or TorrServer fallback / off-notice handoff. |
| `app/src/main/java/com/shintopc/cinova/stream/LinkHosts.kt` | `isTorrent()`, `magnetFromHash()`, `TorrentSettings`, `torrServerUrl()`. |
| `app/src/main/java/com/shintopc/cinova/online/download/DownloadWorker.kt` | Offline download worker (currently TorrServer-only for torrents). |
| `app/src/main/java/com/shintopc/cinova/FeatureFlags.kt` | `BUILTIN_TORRENT`, `B31_STREAM_WINDOW`, `B31_TARGET_FIRST` flags (all default `true`). |
| `app/src/main/java/com/shintopc/cinova/ui/screens/settings/SettingsPersonalize.kt` | Settings UI toggle & privacy notice dialog (`TorrServerCard`). |
| `app/build.gradle.kts`, `gradle/libs.versions.toml` | `mobile` vs `tv` flavors, ABI filters, `libtorrent4j` version pinning. |

### Test Files Inspected
- Unit tests: `TorrentPlanTest.kt`, `TorrentSourceTest.kt`, `TorrentBlocksTest.kt`, `TorrentCacheTest.kt`, `TorrentEngineTest.kt`, `TorrentIdleTest.kt`, `TorrentNoticeTest.kt`, `TorrentPeersGuardTest.kt`, `TorrentSwitchTest.kt`, `TorrentEngineOffTest.kt`, `TorrentLinksInTest.kt`, `LocalStreamServerTest.kt`.
- Instrumentation tests: `BuiltinTorrentDeviceTest.kt`, `TorrentDownloadDeviceTest.kt`, `FinalCoverageDeviceTest.kt` (compile failure check).

---

## 4. Automated Test Results

### Mobile Debug Unit Tests (`:app:testMobileDebugUnitTest`)

| Test Suite | Tests | Passed | Failed | Status | Notes |
|---|---:|---:|---:|---|---|
| `LocalStreamServerTest` | 9 | 9 | 0 | **PASS** | Range parsing, 200/206/400/404/405/416, HEAD, token auth. |
| `TorrentSourceTest` | 14 | 14 | 0 | **PASS** | `FakeCore`-backed: `prime`, seek, `dropDeadlines`, `narrow`, `rescue`, `close`, timeout. |
| `TorrentPlanTest` | 6 | 6 | 0 | **PASS** | Info-hash (hex/b32), `so=`, trackers, `pickFile`, deadlines, `windowPriorities`. |
| `TorrentBlocksTest` | 3 | 3 | 0 | **PASS** | Partial-piece block reading, `readableInPiece`, `prime` order. |
| `TorrentEngineTest` | 3 | 3 | 0 | **PASS** | JAR/SO dual SHA-256 verification, read-only install, ABI pins (`2.1.0-39`). |
| `TorrentNoticeTest` | 2 | 2 | 0 | **PASS** | Privacy notice gating & required disclosure text. |
| `TorrentEngineOffTest` | 2 | 2 | 0 | **PASS** | Settings path message & off-state handoff. |
| `TorrentCacheTest` | 1 | 1 | 0 | **PASS** | Cache eviction preserves currently playing torrent. |
| `TorrentIdleTest` | 1 | 1 | 0 | **PASS** | Idle pause keeps source open and resumes on next read. |
| `TorrentPeersGuardTest` | 1 | 1 | 0 | **PASS** | Source-text guard for `close_redundant_connections = false`. |
| `TorrentLinksInTest` | 4 | 0 | 4 | **FAIL** | Host env (`UnsatisfiedLinkError`: `libconscrypt_openjdk_jni-linux-aarch_64` on Termux Bionic). |
| `TorrentSwitchTest` | 1 | 0 | 1 | **FAIL** | Host env (`UnsatisfiedLinkError`: Robolectric `libandroid_runtime.so` needs `libdl.so.2`). |

**Mobile Pure-JVM Summary:** **42 / 42 PASSED** (0.001s–4.916s per suite).  
**Mobile Robolectric Summary:** **0 / 5 PASSED** (blocked by Termux/Bionic host missing glibc `libdl.so.2`).

### Android TV Debug Unit Tests (`:app:testTvDebugUnitTest`)

Executed pure-JVM torrent & local server suites against the TV classpath (`libtorrent4j:2.1.0-38`):

| Test Suite | Tests | Passed | Failed | Status | Notes |
|---|---:|---:|---:|---|---|
| `LocalStreamServerTest` | 9 | 9 | 0 | **PASS** | Verified on TV classpath. |
| `TorrentSourceTest` | 14 | 14 | 0 | **PASS** | Verified on TV classpath. |
| `TorrentPlanTest` | 6 | 6 | 0 | **PASS** | Verified on TV classpath. |
| `TorrentBlocksTest` | 3 | 3 | 0 | **PASS** | Verified on TV classpath. |
| `TorrentNoticeTest` | 2 | 2 | 0 | **PASS** | Verified on TV classpath. |
| `TorrentEngineOffTest` | 2 | 2 | 0 | **PASS** | Verified on TV classpath. |
| `TorrentCacheTest` | 1 | 1 | 0 | **PASS** | Verified on TV classpath. |
| `TorrentIdleTest` | 1 | 1 | 0 | **PASS** | Verified on TV classpath. |
| `TorrentPeersGuardTest` | 1 | 1 | 0 | **PASS** | Verified on TV classpath. |
| `TorrentEngineTest` | 3 | — | — | **NOT TESTED** | Excluded on TV run because line 59 hardcodes `assertEquals("2.1.0-39", v)`. |

**TV Pure-JVM Summary:** **39 / 39 executed PASSED**.

### Coverage Gaps in Existing Unit Tests
- **`LtCore` is never executed in unit tests** (only mocked via `FakeCore` or string-checked in `TorrentPeersGuardTest`).
- No unit test covers:
  - Concurrent `TorrentSource.read()` from two HTTP Range connections (e.g., head + tail `Cues` probe).
  - `TorrentStreams.open()` concurrent calls, `.torrent` HTTP fetch error paths, or `evict()` interacting with `SessionManager` handles.
  - `TorrentPlan.pickFile()` with anime episode naming (`01`, `E02`, `1x02`), multi-part files, or embedded subtitles.
  - `LocalStreamServer` behavior when a client disconnects mid-wait while `ByteSource.read()` is blocked.

---

## 5. Build Results for Mobile and TV

| Task | Result | Status | Details |
|---|---|---|---|
| `:app:assembleMobileDebug` | Succeeded | **PASS** | Output: `app/build/outputs/apk/mobile/debug/app-mobile-debug.apk` (219 MB). Required `env -u LD_PRELOAD` for `aapt2` on Termux. |
| `:app:assembleTvDebug` | Succeeded | **PASS** | Output: `app/build/outputs/apk/tv/debug/app-tv-debug.apk` (130 MB). Required `env -u LD_PRELOAD` for `aapt2`. |
| `:app:compileMobileDebugAndroidTestKotlin` | Failed | **FAIL** | **Repo compilation error:** `FinalCoverageDeviceTest.kt:153` — `Unresolved reference 'EQUALIZER'` (`NavPrefs.Shortcut.EQUALIZER`). |
| `:app:assembleTvDebugAndroidTest` | Blocked | **FAIL** | Blocked by shared `androidTest` compilation failure in `FinalCoverageDeviceTest.kt:153`. |
| `:app:lintMobileDebug` | Succeeded | **PASS** | 580 total findings; **1 torrent finding** (`UnsafeDynamicallyLoadedCode` in `TorrentEngine.kt`). |
| `:app:lintTvDebug` | Succeeded | **PASS** | 545 total findings; **1 torrent finding** (`UnsafeDynamicallyLoadedCode` in `TorrentEngine.kt`). |

**Note on Dependencies & ABIs:**
- `cinovaAbis` includes `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`.
- `libtorrent4j` Java dependency resolves cleanly to `2.1.0-39` (Mobile) and `2.1.0-38` (TV) with no version conflicts.
- `UnsafeDynamicallyLoadedCode` lint warning in `TorrentEngine.kt` is intentional and mitigated by dual SHA-256 verification before `System.load()`.

---

## 6. Actual Device / Emulator Test Results

No Android device or emulator was connected/available in this Termux environment, and `androidTest` compilation currently fails on `FinalCoverageDeviceTest.kt:153`. Additionally, `gh run list` showed 0 recorded runs for `Device check`, `FTL gate`, and `Gate on own device` workflows.

Accordingly, all live device scenarios are honestly recorded as **NOT TESTED**:

| Scenario | Test Cases | Status | Notes |
|---|---|---|---|
| **A. Torrent startup** | Metadata retrieval time, first playable data, playback before full download, timeout behavior | **NOT TESTED** | `BuiltinTorrentDeviceTest` exists but could not be compiled/executed without fixing `FinalCoverageDeviceTest.kt` and connecting a device. |
| **B. Streaming performance** | Small/large video, resolution scaling, buffering frequency, CPU/RAM/network/cache growth | **NOT TESTED** | Code analysis indicates CPU/battery impact from the `PieceInfoAlert` spin loop (see §8 & §13). |
| **C. Seeking** | Forward, backward, middle, near-end, seek-to-resume time | **NOT TESTED** | Code analysis identified midpoint `focus()` regression (see §8). |
| **D. File selection** | Multi-video, episodes, subtitles, audio, varying sizes, non-video | **PARTIAL** | Pure logic verified in `TorrentPlanTest` (**PASS**); real-swarm multi-file torrents **NOT TESTED**. |
| **E. Network conditions** | Fast/slow Wi-Fi, disconnect/reconnect, low/0 peers, metadata timeout | **NOT TESTED** | No connectivity-change reannounce hook exists in `LtCore`. |
| **F. Cache and resume** | Stop/reopen reuse, resume-data integrity, eviction, cache limits, idle pause/resume | **PARTIAL** | `evict()` and `idle()` verified in unit tests (**PASS**); real `saveResumeData` / `addResume` and `SessionManager` handle desync **NOT TESTED** on device. |
| **G. Stability** | Rotation, background/foreground, stop mid-download, switch videos, repeated sessions, leaks | **NOT TESTED** | Code audit identified `LocalStreamServer.sources` leak and lack of player-close stop hook (see §13). |

---

## 7. Performance Measurements

Because live device execution was **NOT TESTED**, no runtime benchmark numbers (ms, MB/s, % CPU, MB RAM) were measured in this session. Observed automated test execution times on the host JVM were:
- `TorrentSourceTest` (14 simulated tests including `waitMs` timeout checks): `4.916s` (Mobile), `5.327s` (TV).
- All other pure-JVM torrent unit suites combined: `< 0.5s`.

---

## 8. Seeking and Buffering Analysis (Source-Code Level)

CINOVA's seeking and buffering design in `TorrentSource.kt` and `TorrentPlan.kt` shows significant iteration (comments reference `B31-SEEK2` through `B31-SEEK7` and `B31-RESCUE-1`), but three concrete bottlenecks remain in the current code:

1. **`PieceInfoAlert` + `askBlocks()` Spin Loop (`LtCore.kt:58-72`, `TorrentSource.kt:111-112`):**
   - While waiting for a piece that is not yet complete, `TorrentSource.read()` calls `core.askBlocks(meta.hash)` (`post_download_queue()`) and waits on `core.signal.wait(minOf(left, 150))`.
   - `LtCore`'s `AlertListener` handles `PieceInfoAlert` and unconditionally calls `signal.notifyAll()`.
   - Because `PieceInfoAlert` is posted immediately in response to `post_download_queue()`, `signal.notifyAll()` wakes `TorrentSource.read()` in microseconds/milliseconds rather than waiting 150 ms, and the loop immediately calls `askBlocks()` again.
   - **Impact:** High CPU wakeups, alert queue churn, and JNI overhead during every initial buffer and seek stall.

2. **Normal Playback Midpoint Triggers Seek Mode (`TorrentPlan.kt:178-182`, `TorrentSource.kt:133-167`):**
   - `insideWindow()` returns `false` once playback passes `windowStart + (windowEnd - windowStart) / 2` (e.g., 32 MB into a 64 MB window).
   - `TorrentSource.read()` then calls `focus(piece)`. Because `windowStart >= 0`, `focus()` sets `val seek = windowStart >= 0` (`true`), which sets `narrow = true`, shrinks the active window from 64 MB to `urgent` (8 MB), and if the next piece isn't finished yet, activates `held` (halting all read-ahead until a block arrives) with a 500 ms `SEEK_GAP_MS`.
   - **Impact:** Periodic mid-playback stalls / read-ahead starvation every half-window (~32 MB).

3. **Concurrent Range Connections Ping-Pong `focus()` (`TorrentSource.kt:78-80`):**
   - Players like ExoPlayer/Media3 often open a second HTTP Range connection to probe `moov` / MKV `Cues` at the end of the file while reading near the start.
   - `TorrentSource` maintains a single `windowStart` / `windowEnd` state. A concurrent read at the tail calls `focus(lastPiece)`, dropping the head's deadlines and window priorities; the head connection then re-calls `focus(0)`, dropping the tail.

---

## 9. Network Resilience Analysis

- **Strengths:**
  - Appends 12 public UDP/HTTP/HTTPS trackers to magnets (`TorrentPlan.TRACKERS`) while leaving private torrents untouched by libtorrent.
  - DHT and LSD enabled (`setEnableDht(true)`, `setEnableLsd(true)`), `announce_to_all_trackers = true`, `announce_to_all_tiers = true`.
  - Aggressive peer timeouts (`peer_connect_timeout = 7s`, `request_timeout = 10s`, `piece_timeout = 10s`, `request_queue_time = 1s`).
  - `close_redundant_connections = false` prevents libtorrent from disconnecting seeds when a small stream window completes.
- **Weaknesses:**
  - **No network-change listener:** When Android switches from Wi-Fi to cellular or reconnects after a drop, `LtCore` does not call `forceReannounce()` / `forceDhtAnnounce()`.
  - **Unbounded upload rate:** `upload_rate_limit` is `0` (unlimited). On asymmetric connections, unthrottled seeding during playback can starve download ACKs.
  - **No IPv6/proxy/VPN binding controls** exposed specifically for libtorrent's `SettingsPack` (app-wide `NetworkSettings` HTTP/SOCKS5 proxy is NOT forwarded to libtorrent's `SettingsPack`). **Privacy/Resilience Gap:** If a user configures an in-app proxy in CINOVA Settings, libtorrent traffic bypasses it and connects directly!

---

## 10. Cache and Resume Analysis

- **Cache Budget:** `2 GiB` on low-end devices (`DeviceClass.lowEnd`), `4 GiB` otherwise (`TorrentStreams.cacheBudget()`).
- **Critical Desync Bug (`evict()` vs. `LtCore.sm`):**
  - `pauseNow()` pauses the torrent in `SessionManager` (`c.pause(hash)`) but never calls `sm.remove(handle)`.
  - `evict()` deletes `cacheDir/torrents/<oldHash>` and `<oldHash>.resume` from disk.
  - If `<oldHash>` is reopened in the same app session, `LtCore.addMagnet()` sees `handle(hash) != null` and skips `asyncAddTorrent()`, then `c.resume(hash)` resumes a handle whose files no longer exist on disk.
- **LRU Accuracy Bug:** `evict()` sorts by `d.lastModified()` on the torrent root directory. On Android/Linux, directory `mtime` does not update when files inside subdirectories are written or when an already-cached torrent is replayed, causing inaccurate eviction order.
- **No Free-Space Guard:** `evict()` does not check `StatFs` available space; on devices with < 2–4 GB free storage, torrent cache can exhaust internal storage.

---

## 11. Security and Privacy Findings

1. **Loopback HTTP Server (`LocalStreamServer.kt`):**
   - **PASS (Strong):** Strictly binds to `127.0.0.1` on an ephemeral port, uses 128-bit `SecureRandom` URL tokens (`/s/<32-hex>`), restricts methods to `GET`/`HEAD`, caps headers at 16 KB, and caps concurrent connections via `Semaphore(8)`. No path traversal possible via token lookup.
2. **Native Library Integrity (`TorrentEngine.kt`):**
   - **PASS (Strong):** Downloads `.jar` over HTTPS from Maven Central and verifies **both** JAR SHA-256 + byte length and extracted `.so` SHA-256 + byte length against hardcoded pins before writing read-only and calling `System.load()`.
3. **Privacy Notice & Opt-In Gate (`TorrentStreams.kt` / `SettingsPersonalize.kt`):**
   - **PASS:** Engine is disabled until the user explicitly accepts `PRIVACY_NOTICE`, which accurately discloses peer IP visibility, piece uploading/seeding while playing, legal considerations, VPN recommendation, and cache retention.
4. **In-App Proxy Bypass (HIGH Privacy Finding):**
   - `Settings` offers an in-app HTTP/SOCKS5 proxy (`FeatureFlags.Flag.APP_PROXY`), but `LtCore`'s `SettingsPack` does not configure libtorrent's proxy settings. Users relying on CINOVA's in-app proxy for privacy will have their real IP exposed to the BitTorrent swarm.
5. **Background Seeding Window:**
   - Because there is no explicit player-close stop hook, stopping playback leaves the torrent active and seeding for up to `IDLE_MS` (120 seconds).
6. **Malformed Metadata Handling:**
   - `addTorrentFile()` is wrapped in `runCatching` and caps `.torrent` downloads at 8 MB. However, `addMagnet()` in `TorrentStreams.open()` is **not** wrapped in `runCatching`—a malformed magnet URI that passes `TorrentPlan.infoHash()` can throw an unhandled `IllegalArgumentException` from `AddTorrentParams.parseMagnetUri()`.

---

## 12. Comparison with Established Projects

| Dimension | CINOVA (`LtCore` + `TorrentSource`) | LibreTorrent (`libtorrent4j`) | Stremio (`stremio-core` / `server.js`) | TorrServer (`anacrolix/torrent`) |
|---|---|---|---|---|
| **Core Library** | `libtorrent4j` 2.1.0-38 / 2.1.0-39 | `libtorrent4j` | Custom JS / Rust engine | Go `anacrolix/torrent` |
| **Streaming Strategy** | Time-critical deadlines (`setPieceDeadline`) + piece priority window | `setSequentialDownload` / `setPieceDeadline` | Strict sequential + read-ahead + piece-stealing | Tiered priorities (Actual / Next / Readahead) |
| **Partial-Piece Reads** | **Yes** (16 KiB blocks via `PieceInfoAlert`) | No (waits for full piece hash) | Yes (sub-piece streaming) | Piece-level / small piece focus |
| **Storage / Cache** | Disk (`cacheDir/torrents`, 2–4 GB) + resume data | Full disk download | Disk / rolling cache | **In-RAM** rolling ring buffer (`torrstor`) |
| **Seeking** | `dropDeadlines` + `targetFirst` isolation + `rescue` | `setSequentialDownload` | Instant `CANCEL` + re-target | Instant priority shift |
| **APK Size Strategy** | Runtime `.so` download + SHA-256 pin | Bundled `.so` in APK/AAB | Bundled native/Node | Separate APK / Go binary |

**Assessment:** CINOVA's **16 KiB block-level reading** and **time-critical deadline + rescue** approach is actually *more sophisticated* for streaming startup/seeking than LibreTorrent's basic sequential mode, and avoids TorrServer's Android LMK (Low Memory Killer) RAM-cache risks. However, TorrServer and Stremio handle **connection lifecycle, socket cancellation, and continuous sliding read-ahead** more cleanly without CINOVA's midpoint-seek bug or `PieceInfoAlert` spin loop.

---

## 13. Identified Bugs and Bottlenecks

| ID | Severity | Location | Description |
|---|---|---|---|
| **BUG-1** | **Critical** | `LtCore.kt:58-72`, `TorrentSource.kt:111-112` | `PieceInfoAlert` triggers `signal.notifyAll()`, immediately waking `TorrentSource.read()` to call `askBlocks()` again in a **CPU/JNI spin loop**. |
| **BUG-2** | **Critical** | `TorrentStreams.kt:153-169`, `LtCore.kt:120` | `evict()` deletes torrent directories on disk while `TorrentHandle` remains paused in `SessionManager`; reopening that hash resumes a handle with missing files. |
| **BUG-3** | **Critical** | `TorrentPlan.kt:178-182`, `TorrentSource.kt:133-167` | `insideWindow()` expires at the window midpoint, calling `focus()` with `windowStart >= 0` (`seek = true`), triggering `narrow` mode and `targetFirst` stall during normal playback. |
| **BUG-4** | **High** | `TorrentStreams.kt:106,110,153` | `LocalStreamServer.unpublish()` is never called, leaking closed `TorrentSource` instances in `LocalStreamServer.sources` indefinitely. |
| **BUG-5** | **High** | `LocalStreamServer.kt:125`, `TorrentSource.kt:25` | `TorrentSource.read()` blocks for 60s even after the player closes its socket (e.g., 8–10s ExoPlayer timeout), holding `LocalStreamServer` `Semaphore(8)` permits until exhaustion (`503 Busy`). |
| **BUG-6** | **High** | `DownloadWorker.kt:253-258` | Offline torrent downloads ignore `TorrentStreams` and fail without TorrServer; `TorrentDownloadDeviceTest.kt:119` also asserts an outdated Settings path string. |
| **BUG-7** | **Medium** | `TorrentSource.kt:78-80` | Concurrent HTTP Range connections (e.g., head + tail `moov`/`Cues` probe) overwrite each other's single `windowStart..windowEnd` state. |
| **BUG-8** | **Medium** | `TorrentStreams.kt:165` | `evict()` sorts by directory `lastModified()`, which does not reflect subdir writes or replay access times, and ignores device free space (`StatFs`). |
| **BUG-9** | **Medium** | `TorrentStreams.kt:84`, `LtCore.kt:118-122` | `addMagnet()` is not wrapped in `runCatching`; malformed magnets can throw unhandled exceptions. No player-close hook to pause immediately instead of waiting `IDLE_MS` (120s). |
| **BUG-10** | **Medium** | `LtCore.kt:75-106` | `NetworkSettings` in-app proxy is not applied to libtorrent `SettingsPack`; upload rate is unthrottled (`0`); no `forceReannounce()` on network change. |
| **BUG-11** | **Low** | `TorrentPlan.kt:75-88` | `EPISODE` regex only matches `SxxExx` (misses `1x02`, `E02`, anime numbering); embedded `.srt`/`.ass` files in torrent packs are ignored by `onlyFile()`. |
| **BUILD-1** | **High** | `FinalCoverageDeviceTest.kt:153` | `compileMobileDebugAndroidTestKotlin` fails (`Unresolved reference 'EQUALIZER'`), blocking all instrumentation test runs. |

---

## 14. Recommended Improvements

### Must-Fix Before Release
1. **Fix `PieceInfoAlert` spin loop:** Only call `askBlocks()` when `System.currentTimeMillis() - lastAskMs >= BLOCK_POLL_MS` (150 ms), and/or don't `notifyAll()` on `PieceInfoAlert` unless `blockMaps` actually changed for a waited piece.
2. **Fix `evict()` / `SessionManager` desync:** Add `remove(hash: String)` to `TorrentCore`/`LtCore` (`sm.remove(handle)`) and call it before `evict()` deletes a directory (or remove from `SessionManager` in `pauseNow()` after saving resume data).
3. **Separate `slideWindow()` from `seek` in `TorrentSource`:** Only set `seek = true` when `piece < windowStart || piece > windowEnd` (an actual jump), not when advancing sequentially past the midpoint of the current window.
4. **Fix `LocalStreamServer` leak & permit exhaustion:** Store the published URL in `TorrentStreams` and call `server.unpublish(url)` in `pauseNow()` and when replacing an active source. Add a shorter read wait or check socket/client liveness so abandoned connections release `Semaphore` permits promptly.
5. **Fix `FinalCoverageDeviceTest.kt:153` & `TorrentDownloadDeviceTest.kt:119`** so instrumentation tests compile and match current UI strings.

### Short-Term / High-Value Improvements
6. **Wire `DownloadWorker.kt` to `TorrentStreams`** when the built-in engine is enabled (with TorrServer as fallback).
7. **Add explicit `TorrentStreams.stop(hash)`** called when the video player exits, instead of seeding/downloading for 120s (`IDLE_MS`).
8. **Forward `NetworkSettings` proxy** to `LtCore`'s `SettingsPack` (or warn the user if the built-in torrent engine bypasses the in-app proxy), and cap upload rate during active playback.
9. **Wrap `addMagnet()` in `runCatching`** in `TorrentStreams.open()` and convert errors to `TorrentFailure`.

### Optional / Premium-Grade Roadmap
10. **Adaptive read-ahead** based on measured stream bitrate (`size / duration`) and current `downloadPayloadRate()` instead of fixed 24 MB / 64 MB.
11. **Multi-connection window awareness** (keep head/tail container probes from thrashing the playback window).
12. **Subtitle extraction** from multi-file torrent packs (allow `.srt`/`.ass`/`.vtt` alongside the selected video).
13. **BitTorrent v2 (`urn:btmh:`)** support and broader episode matching (`1x02`, anime `- 02`).

---

## 15. Production Readiness Assessment & Final Recommendation

### Is the existing engine good enough?
**Not as-is, but the foundation is strong.** The core architecture (`LtCore` + `TorrentPlan` + 16 KiB block-level `TorrentSource` + `LocalStreamServer`) is sound and worth keeping—do **not** rewrite or replace it. However, **BUG-1** (spin loop), **BUG-2** (cache/session desync), **BUG-3** (midpoint seek stall), and **BUG-4/BUG-5** (source & socket permit leaks) are real stability and performance blockers that must be fixed before broad release.

### Target Tier Recommendation
CINOVA should target **Advanced Streaming Performance**:
- Reliable < 5–10s startup on healthy swarms, < 3–5s seek-to-resume, zero spin-loop CPU drain, clean session/cache lifecycle, and graceful degradation on poor networks.
- Full "Premium-grade" features (adaptive bitrate-aware read-ahead, multi-file subtitle extraction, BitTorrent v2) can follow in a second phase.

### Recommended Implementation Roadmap
1. **Phase 1 — Stability & Correctness Fixes (Pre-Release Blockers):**
   - Fix **BUG-1** (`askBlocks` rate limit), **BUG-2** (`sm.remove` on eviction), **BUG-3** (separate sequential window advance from seek), **BUG-4** (`unpublish` on close), **BUG-5** (permit/timeout alignment), **BUG-9** (`addMagnet` error handling), and **BUILD-1** (`FinalCoverageDeviceTest.kt`).
2. **Phase 2 — Device Validation Gate:**
   - Run `BuiltinTorrentDeviceTest` and manual scenarios **A–G** on both a real phone (ARM64, including low-RAM) and an Android TV device, recording actual startup/seek latencies, CPU/RAM, and cache eviction behavior.
3. **Phase 3 — Integration & Polish:**
   - Wire `DownloadWorker` to `TorrentStreams`, add player-close `stop()`, forward proxy settings / cap upload rate, and add network-change `forceReannounce()`.
4. **Phase 4 — Advanced Streaming Enhancements:**
   - Adaptive read-ahead, multi-connection windowing, subtitle file support in packs, and BitTorrent v2 (`btmh`).
