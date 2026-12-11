# CINOVA Dependency Audit

**Date:** 2026-12-11
**Files Audited:** `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/proguard-rules.pro`

---

## 1. Debug-Only vs Release Dependencies
- `androidx.compose.ui:ui-test-manifest`, `ui-tooling`, and `androidx.compose.runtime:runtime-tracing` are properly scoped to `debugImplementation` (`app/build.gradle.kts:459-462`).
- `junit`, `robolectric`, `mockwebserver3`, `kotlinx-coroutines-test`, `uiautomator`, `espresso-core` are properly scoped to `testImplementation` / `androidTestImplementation`.
- **No debug/test-only dependencies were found leaking into release builds.**

## 2. Transitive & Duplicate Dependency Controls
- **NewPipeExtractor deduplication:** `app/build.gradle.kts:467-472` substitutes `com.github.teamnewpipe:NewPipeExtractor` (pulled by CloudStream) with `com.github.TeamNewPipe:NewPipeExtractor:v0.26.5` so only one copy ships.
- **Protobuf deduplication:** `unifiedpush-connector` excludes `com.google.protobuf:protobuf-java` (`app/build.gradle.kts:365`) to avoid clashing with `protobuf-lite`.
- **Jackson / libtorrent4j flavor pins:** `mobile` (`minSdk 28`) uses `jackson:2.18.11` & `libtorrent4j:2.1.0-39`; `tv` (`minSdk 24`) uses `jacksonTv:2.13.5` & `libtorrent4jTv:2.1.0-38`.

## 3. Large Dependency Contributors & Audit Findings

| Dependency / Group | Purpose in CINOVA | Size Impact | Action / Status |
|---|---|---|---|
| `androidx.compose.material:material-icons-extended` | Extended Material icons | **-11.35 MB DEX** after fix | **Optimized in `proguard-rules.pro`**: excluded `androidx.compose.material.icons.**` from blanket keep rule so R8 tree-shakes ~11,000 unused icon classes. |
| `com.hierynomus:smbj` → `org.bouncycastle:bcprov` | SMBv2/v3 shares | **-1.21 MB** after fix | **Optimized in `packaging.resources.excludes`**: excluded unused `org/bouncycastle/pqc/**` Picnic cipher tables and `CertPathReviewerMessages_*.properties`. |
| `com.google.mlkit:text-recognition-*` & `translate` | `F-11` manga OCR & on-device translation | ~47 MB native `.so` across 4 ABIs (~11.2 MB `arm64-v8a`) + 2.8 MB models | **Kept** (feature required). **Modularization candidate** (Play Feature Delivery / on-demand module). |
| `io.github.anilbeesetti:nextlib-media3ext` | FFmpeg audio/subtitle decoders (`libavcodec`, `libass`, `libswscale`, `libavutil`, `libswresample`) | ~17.5 MB across 4 ABIs (~4.7 MB `arm64-v8a`) | **Kept** (required for AC-3/DTS/TrueHD/ASS playback). Optimized via ABI splits (`-Pcinova.abiSplits=true`). |
| `androidx.media3:*` (`exoplayer`, `hls`, `dash`, `smoothstreaming`, `rtsp`, `effect`, `muxer`, `inspector`, `datasource-okhttp`) | Video/audio playback, Anime4K GPU shader, MP4 join on TV | Part of `classes*.dex` | **Verified all used** (`Anime4kEffect`, `MediaExtractorCompat`, `SmoothStreaming`, `RTSP`). |
| `com.github.recloudstream.cloudstream:library-android` + `rhino` + `jackson` + `ktor` + `jsoup` | CloudStream `.cs3` extension host API | Major part of `classes*.dex` | **Kept** with explicit R8 rules for `.cs3` DEX compatibility. |
| `com.dokar.quickjs` (`libquickjs.so`) | Vega, Nuvio, SkyStream, Zangetsu, Mangayomi, LNReader | ~414 KB (`arm64-v8a`) | **Kept** (single shared JS engine for 6 ecosystems). |
| `com.google.protobuf` / MLKit `.proto` schemas | Bundled `.proto` descriptor files | ~38 KB | **Excluded** via `/**/*.proto` in `packaging.resources.excludes`. |
