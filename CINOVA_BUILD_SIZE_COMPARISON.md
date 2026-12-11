# CINOVA Build Size Comparison

**Branch:** `feat/app-size-optimization`
**Date:** 2026-12-11

---

## 1. Before vs After Comparison

| Metric | Before (Baseline) | After (Optimized) | Reduction (Bytes / MiB) | Reduction % |
|---|---|---|---|---|
| **Universal Release APK** | `138,199,817 B` (131.80 MiB) | `123,819,541 B` (118.08 MiB) | `-14,380,276 B` (-13.71 MiB) | **-10.41%** |
| **ARM64-v8a Release APK** (`-Pcinova.abiSplits=true`) | `138,199,817 B` (131.80 MiB, Universal) | `73,586,546 B` (70.18 MiB) | `-64,613,271 B` (-61.62 MiB) | **-46.75%** |
| **armeabi-v7a Release APK** (`-Pcinova.abiSplits=true`) | — | `71,675,846 B` (68.36 MiB) | — | — |
| **x86 Release APK** (`-Pcinova.abiSplits=true`) | — | `74,539,746 B` (71.09 MiB) | — | — |
| **x86_64 Release APK** (`-Pcinova.abiSplits=true`) | — | `74,939,998 B` (71.47 MiB) | — | — |
| **Release AAB** | `125,302,458 B` (119.50 MiB) | `111,645,116 B` (106.47 MiB) | `-13,657,342 B` (-13.02 MiB) | **-10.90%** |
| **Estimated ARM64 AAB Download Size** | ~48.8 MiB (estimated) | ~39–40 MiB (estimated) | ~-9 to -10 MiB | **~-19%** |
| **Installed App Size** | Not measured (no device attached) | Not measured (no device attached) | — | — |

> Formula: `Reduction % = ((Before Size - After Size) / Before Size) × 100`

---

## 2. Breakdown of Measured Savings (Universal APK)

| Component | Before (Compressed) | After (Compressed) | Delta | Cause |
|---|---|---|---|---|
| `classes*.dex` | `57,894,560 B` (55.21 MiB) | `46,539,836 B` (44.38 MiB) | **-11,354,724 B (-10.83 MiB)** | Tree-shaking unused `androidx.compose.material.icons.**` classes in `proguard-rules.pro`. |
| `resources.arsc` | `2,466,488 B` (2.35 MiB) | `711,292 B` (0.68 MiB) | **-1,755,196 B (-1.67 MiB)** | `androidResources { localeFilters += "en" }`. |
| `org/` & `google/` | `1,289,319 B` (1.23 MiB) | `29,356 B` (0.03 MiB) | **-1,259,963 B (-1.20 MiB)** | Excluded `org/bouncycastle/pqc/**`, `CertPathReviewerMessages_*.properties`, and `/**/*.proto`. |
| `lib/` (Universal → `arm64-v8a` split) | `66,838,817 B` (63.74 MiB) | `16,610,673 B` (15.84 MiB) | **-50,228,144 B (-47.90 MiB)** | `-Pcinova.abiSplits=true` per-ABI delivery. |
