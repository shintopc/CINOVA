# CINOVA Size Baseline Report

**Branch:** `feat/app-size-optimization` (branched from `main` @ `d278a24`)
**Date:** 2026-12-11
**Build Command:** `env -u LD_PRELOAD ./gradlew assembleMobileRelease bundleMobileRelease`
**Result:** `BUILD SUCCESSFUL`

---

## 1. Baseline Package Sizes

| Artifact | Path | Exact Size (Bytes) | Size (MiB) |
|---|---|---|---|
| **Universal Release APK** | `app/build/outputs/apk/mobile/release/app-mobile-release-unsigned.apk` | `138,199,817` | **131.80 MiB** |
| **Release AAB** | `app/build/outputs/bundle/mobileRelease/app-mobile-release.aab` | `125,302,458` | **119.50 MiB** |
| **ARM64-v8a Split APK** | Not built by default (`cinova.abiSplits` off) | — | — |

> **Estimated Device Download Size (AAB via Play / bundletool):**
> The AAB `base/` payload without `BUNDLE-METADATA/proguard.map` (26.25 MB) is ~99.05 MB across 4 ABIs; for a single `arm64-v8a` device, stripping the other 3 ABIs (~50.23 MB compressed) leaves an estimated **~48.8 MiB** base download before density/locale splits.

---

## 2. Universal APK Breakdown (Compressed Sizes)

| Directory / Entry | Compressed Size (Bytes) | Size (MiB) | Share of APK |
|---|---|---|---|
| `lib/` (4 ABIs) | `66,838,817` | **63.74 MiB** | 48.4% |
| `classes.dex` – `classes6.dex` | `57,894,560` | **55.21 MiB** | 41.9% |
| `res/` | `6,079,720` | **5.80 MiB** | 4.4% |
| `assets/` | `3,303,558` | **3.15 MiB** | 2.4% |
| `resources.arsc` | `2,466,488` | **2.35 MiB** | 1.8% |
| `org/` (BouncyCastle PQC + Rhino msgs) | `1,250,903` | **1.19 MiB** | 0.9% |
| `META-INF/`, `google/`, `kotlin/`, manifest | `130,857` | **0.12 MiB** | 0.1% |

---

## 3. Native Libraries (`lib/`) by ABI & Library

| ABI | Compressed Size (Bytes) | Size (MiB) |
|---|---|---|
| `x86_64` | `17,964,198` | **17.13 MiB** |
| `x86` | `17,564,018` | **16.75 MiB** |
| `arm64-v8a` | `16,610,673` | **15.84 MiB** |
| `armeabi-v7a` | `14,699,928` | **14.02 MiB** |

### `arm64-v8a` Native Library Breakdown

| `.so` File | Compressed (Bytes) | Uncompressed (Bytes) | Owner / Purpose |
|---|---|---|---|
| `libtranslate_jni.so` | `6,779,503` | `16,361,048` | ML Kit Translate (`F-11` manga translation) |
| `libmlkit_google_ocr_pipeline.so` | `4,405,669` | `11,064,544` | ML Kit OCR (`F-11` manga text recognition) |
| `libavcodec.so` | `2,629,427` | `5,703,968` | NextLib FFmpeg audio/video codecs |
| `libass.so` | `1,175,993` | `2,663,904` | NextLib ASS/SSA subtitle renderer |
| `libswscale.so` | `451,741` | `1,125,360` | NextLib video scaling |
| `libquickjs.so` | `414,540` | `927,776` | QuickJS JS runtime (Vega/Nuvio/SkyStream/Zangetsu/Mangayomi/LNReader) |
| `libavutil.so` | `320,322` | `730,024` | NextLib FFmpeg utilities |
| `libzstd-kmp.so` | `276,362` | `731,872` | Zstd decompression (Keiyoushi lib 1.6 / OkHttp) |
| `libmedia3ext.so` | `108,687` | `331,344` | NextLib Media3 extension JNI |
| `libswresample.so` | `41,413` | `90,752` | NextLib FFmpeg audio resampler |
| `libandroidx.graphics.path.so` | `4,386` | `10,096` | AndroidX Graphics Path |
| `libdatastore_shared_counter.so` | `2,630` | `7,112` | AndroidX DataStore |

---

## 4. Largest Non-Native Contributors

1. **DEX bytecode (`classes*.dex`, 55.21 MiB):** Uncompressed in APK; inflated by broad `-keep class ... { *; }` rules in `app/proguard-rules.pro` required for CloudStream/Aniyomi/Mihon extension compatibility, plus large transitive libraries (BouncyCastle via `smbj`, Rhino, Jackson, Ktor, Media3, ML Kit).
2. **`res/raw/splash_intro.mp4` (4.41 MB / 4.20 MiB):** Bundled intro video.
3. **ML Kit OCR models in `assets/mlkit-google-ocr-models/` (~2.8 MB compressed):** Bundled Latin, Japanese, Chinese, Korean OCR models.
4. **`resources.arsc` (2.47 MB / 2.35 MiB):** Unfiltered 70+ third-party locale string tables even though CINOVA's own `app/src/main/res/` only provides English (`values/`).
5. **`org/bouncycastle/pqc/legacy/picnic/lowmcL*.bin.properties` (1.21 MB):** Post-quantum Picnic cipher tables unused by `smbj`.
6. **`assets/js/lnreader_cheerio.js` (490 KB uncompressed / 128 KB compressed).**
7. **`res/drawable-nodpi/*.png` (552 KB):** `ic_app_logo.png` (289 KB), `ic_launch_cinova.png` (147 KB), `ic_launcher_foreground.png` (110 KB).
