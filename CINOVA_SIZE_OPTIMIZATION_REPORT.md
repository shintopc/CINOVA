# CINOVA Size Optimization Report

**Branch:** `feat/app-size-optimization` (branched from `main` @ `d278a24`)
**Date:** 2026-12-11

---

## 1. Executive Summary
- **Universal Release APK:** `138,199,817 B` (131.80 MiB) → **`123,819,541 B` (118.08 MiB)** (**-10.41%**, `-14,380,276 B`)
- **ARM64-v8a Release APK** (`-Pcinova.abiSplits=true`): **`73,586,546 B` (70.18 MiB)** (**-46.75%** vs baseline Universal APK)
- **Release AAB:** `125,302,458 B` (119.50 MiB) → **`111,645,116 B` (106.47 MiB)** (**-10.90%**, `-13,657,342 B`)
- **All existing CINOVA features, extension ecosystems, R8/reflection safeguards, and playback capabilities were preserved.**

---

## 2. Largest Size Contributors Identified
1. **Native Libraries (`lib/`, 63.74 MiB across 4 ABIs):**
   - ML Kit Translate (`libtranslate_jni.so`: 27.12 MB compressed across 4 ABIs; 6.78 MB `arm64-v8a`)
   - ML Kit OCR (`libmlkit_google_ocr_pipeline.so`: 16.99 MB compressed across 4 ABIs; 4.41 MB `arm64-v8a`)
   - NextLib FFmpeg (`libavcodec.so`, `libass.so`, `libswscale.so`, `libavutil.so`, `libswresample.so`, `libmedia3ext.so`: ~17.5 MB across 4 ABIs)
2. **DEX Bytecode (`classes*.dex`, 55.21 MiB baseline):**
   - Blanket `-keep class androidx.compose.material.**` in `app/proguard-rules.pro` was retaining ~11,000 unused `material-icons-extended` classes (~794,797 lines in `mapping.txt`).
3. **Media & Assets:**
   - `res/raw/splash_intro.mp4` (`4,407,076 B` / 4.20 MiB)
   - `assets/mlkit-google-ocr-models/` (~2.8 MB compressed)
   - `res/drawable-nodpi/*.png` (`552 KB`)
4. **Unfiltered Third-Party Locales (`resources.arsc`, 2.47 MB baseline):**
   - ~75 third-party language tables from Material/AppCompat/Media3/Play Services despite CINOVA shipping English-only strings.
5. **BouncyCastle Legacy Post-Quantum Data (`org/bouncycastle/pqc/**`, 1.21 MB):**
   - Unused Picnic cipher tables pulled transitively by `smbj`.

---

## 3. Optimizations Implemented

### A. R8 & ProGuard (`app/proguard-rules.pro`)
- Excluded `androidx.compose.material.icons.**` from the blanket `androidx.compose.material.**` keep rule (`!androidx.compose.material.icons.**,androidx.compose.material.**`), while keeping `androidx.compose.material.icons.Icons` and `Icons$*`.
- **Measured Impact:** Reduced `classes*.dex` from `57.89 MB` to **`46.54 MB`** (**-11.35 MB**).

### B. Locale Resource Filtering (`app/build.gradle.kts`)
- Added `androidResources { localeFilters += "en" }`.
- **Measured Impact:** Reduced `resources.arsc` from `2,466,488 B` to **`711,292 B`** (**-1.76 MB**, -71.2%).

### C. Packaging Exclusions (`app/build.gradle.kts`)
- Excluded `/org/bouncycastle/pqc/**`, `/org/bouncycastle/x509/CertPathReviewerMessages_*.properties`, `/**/*.proto`, `/META-INF/LICENSE*`, `/META-INF/NOTICE*`.
- **Measured Impact:** Reduced `org/` + `google/` + `META-INF/` from `1.36 MB` to **`0.09 MB`** (**-1.27 MB**).

### D. ABI-Split Packaging (`-Pcinova.abiSplits=true`)
- Verified per-ABI split builds (`arm64-v8a`: **70.18 MiB**, `armeabi-v7a`: **68.36 MiB**, `x86`: **71.09 MiB**, `x86_64`: **71.47 MiB**) alongside the Universal APK.

---

## 4. Verification Results (Post-Optimization)
- `assembleMobileRelease` (Universal): **PASS** (`123,819,541 B`)
- `bundleMobileRelease` (AAB): **PASS** (`111,645,116 B`)
- `-Pcinova.abiSplits=true assembleMobileRelease` (ABI splits): **PASS** (`arm64-v8a`: `73,586,546 B`)
- `assembleMobileDebug`: **PASS**
- Targeted `testMobileDebugUnitTest` (15 ecosystem, search, diagnostics, and pop-up suites): **PASS**
- **Not Tested Locally:** Physical-device / emulator `androidTest` instrumentation suites and Robolectric SQLite tests (`UnsatisfiedLinkError` on Linux arm64 Termux).

---

## 5. Recommended Future Optimizations
1. **Re-encode `res/raw/splash_intro.mp4` (`4.41 MB`):** Re-encoding with H.265/HEVC or lower-bitrate H.264/WebM (or using a lightweight Lottie/Compose vector animation) can save **~3.5–4.2 MB**.
2. **Convert `res/drawable-nodpi/*.png` (`552 KB`) to WebP:** Using `cwebp` / Android Studio WebP conversion saves **~300–400 KB**.
3. **Modularize ML Kit Manga Translation (`F-11`):** Moving `mlkit-text-*` and `mlkit-translate` (`libtranslate_jni.so`, `libmlkit_google_ocr_pipeline.so`, and OCR models = **~14 MB per ABI / ~47 MB universal**) into an on-demand Play Feature Module or downloadable native pack would reduce the `arm64-v8a` APK to **~56 MiB** and the Universal APK to **~77 MiB**.
4. **Enable `-Pcinova.abiSplits=true` in Release CI (`.github/workflows/release.yml`):** Already supported by `GitHubReleaseClient.parseRelease`; shipping per-ABI APKs cuts user download size by **~40–47%**.
