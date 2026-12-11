# Repository Audit (Before Phase 2)

## 1. Existing Inventory Summary

| Source Store / File | CloudStream | SkyStream | Nuvio | Stremio | Vega | Mangayomi JS | Aniyomi | Mihon | Total |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| `SourceDirectoryCatalog.seedRepos()` | 11 | 2 | 5 | 7 | 0 | 0 | 0 | 0 | **25** |
| `repos.txt` (HTTP/HTTPS URLs) | 34 | 4 | 13 | 6 | 0 | 0 | 0 | 0 | **57** |
| `.github/extensions/sources.json` (curated/seeds) | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | **1** |

### Dynamic Discovery Sources
- **CloudStream**: `ExtensionMarket` (`recloudstream/cs-repos/master/repos-db.json` — 40 community entries + GitHub topic/code search via `build_extension_market.py`).
- **Aniyomi / Mihon / Mangayomi / Stremio**: `SourceMarket` (`build_source_market.py` using GitHub repository search + `stremio-addons.net/api/addon_catalog/all/stremio-addons.net.json`, 645 entries).

## 2. Duplicate, Broken & Non-Manifest Entries Found
1. **`repos.txt` vs `seedRepos()`**: 22 CloudStream repositories and 2 Nuvio manifests in `repos.txt` were missing from `SourceDirectoryCatalog.seedRepos()`.
2. **`repos.txt` non-manifest links**:
   - `https://github.com/D3adlyRocket/Anime-Nuvio`, `Hindi-Nuvio`, `Nuvio-TV`, `ShowboxTV`, `NuvioCommunity/plugins` were GitHub repo landing pages rather than `manifest.json` URLs.
   - `https://torrentio.strem.fun/configure` was a web configurator link rather than `/manifest.json`.
   - `https://github.com/akashdh11/sky-universe` and `https://github.com/arranoust/MiraiExt-SkyStream` were listed alongside their raw JSON URLs.
3. **Incompatible / Misclassified Entry in `seedRepos()`**:
   - `https://aiostreams.elfhosted.com/manifest.json` returned a PWA web app manifest (`short_name`, `start_url`, `display`), not a Stremio addon manifest (`id`, `resources`, `types`).
4. **URL Normalization Gap**:
   - `SourceDirectoryCatalog.mergeAll()` previously normalized only `trimEnd('/').lowercase()`, which did not deduplicate `/refs/heads/<branch>/` vs `/<branch>/` raw GitHub URLs.

## 3. Supported Ecosystems in Runtime
- **Supported**: `CLOUDSTREAM`, `STREMIO`, `VEGA`, `MANGAYOMI` (JavaScript), `ANIYOMI`, `MIHON`.
- **Limited**: `SKYSTREAM` (`.sky` package compatibility), `NUVIO` (stream-only scrapers, no home catalogs).
- **Unsupported**: `HIKARI` (no native `.hiki` / `com.hikari.ext.*` runtime), `ZANGETSU` (no `ZangetsuManifestParser` or Zangetsu JS host API).
