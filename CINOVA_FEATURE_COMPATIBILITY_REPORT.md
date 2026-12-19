# CINOVA Feature Compatibility Report (Post-Size Optimization)

**Date:** 2026-12-11
**Branch:** `feat/app-size-optimization`

---

## 1. R8 & Resource Shrinking Safeguards Verified

| Component / Ecosystem | R8 / Packaging Safeguard | Status | Notes |
|---|---|---|---|
| **CloudStream (`.cs3`)** | `-keep` on `com.lagradost.**`, `kotlin.**`, `kotlinx.**`, `jackson`, `okhttp3`, `jsoup`, `androidx.appcompat/fragment/preference/navigation/recyclerview/core`, `compose.runtime/ui/foundation/material3` | **Preserved** | Material Icons Extended tree-shaken (`!androidx.compose.material.icons.**`), while `Icons` / `Icons$*` and all icons used by CINOVA remain intact. |
| **Hikari (`.hiki`)** | `-keep class com.hikari.ext.** { *; }` | **Preserved** | Verified via `HikariAdapterTest` & release R8 build. |
| **Aniyomi / Mihon (`.apk`)** | `-keep` on `eu.kanade.tachiyomi.**`, `tachiyomi.**`, `mihon.**`, `uy.kohesive.injekt.**`, `FullTypeReference` subclasses, `rx.**`, `app.cash.quickjs.**` | **Preserved** | Generic `Signature` attribute preserved for Injekt. |
| **SkyStream / Vega / Nuvio / Zangetsu / Mangayomi / LNReader** | `-keep class com.dokar.quickjs.** { *; }`, `assets/js/**` untouched | **Preserved** | `libquickjs.so` and all JS runtime shims preserved. |
| **Media3 / NextLib FFmpeg / Anime4K** | `-keep` on `io.github.anilbeesetti.nextlib.**`, `SimpleDecoderOutputBuffer`, `DecoderInputBuffer` | **Preserved** | `Anime4kEffect`, `MediaExtractorCompat`, HLS/DASH/SS/RTSP kept. |
| **Home Servers (Jellyfin, Plex, DLNA, SMB, WebDAV)** | `-keep` on `com.hierynomus.**`, `net.engio.**` (`smbj`), `fi.iki.elonen.**` (`NanoHTTPD`) | **Preserved** | Only unused `org/bouncycastle/pqc/**` Picnic tables excluded. |
| **App Locales & Resources** | `localeFilters += "en"`, `res/raw/keep.xml` (`@raw/cinova_chime`) | **Preserved** | App only ships English (`values/`), `values-night/`, `values-v31/`. |
| **Telegram (TDLib) & LibTorrent** | `-keep` on `org.drinkless.tdlib.JsonClient*`, `org.libtorrent4j.**` | **Preserved** | Native `.so` files are downloaded at runtime per ABI. |
| **All Core CINOVA Features** | Home, Search, Details, Downloads, Profiles, Adult filter, YouTube, Live TV, Yumix, Developer PIN, Activation, Updater | **Preserved** | No features, modules, or permissions removed. |
