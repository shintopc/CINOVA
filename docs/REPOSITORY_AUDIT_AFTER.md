# Repository Audit (After Phase 2)

## 1. Before vs After Comparison (`SourceDirectoryCatalog.seedRepos()`)

| Ecosystem | Before | Added | After | Compatibility |
|---|---:|---:|---:|---|
| **CloudStream** | 33 | 0 (already present in `Triple` list) | **33** | Supported |
| **Vega** | 0 | +4 | **4** | Supported |
| **Mangayomi JS** | 0 | +7 | **7** | Supported |
| **SkyStream** | 2 | +2 | **4** | Limited |
| **Nuvio** | 6 | +7 | **13** | Limited (Stream-only) |
| **Stremio** | 7 | +6 | **13** | Supported |
| **Total Built-in Seed Repos** | **48** | **+26** | **74** | — |

*(Note: `SourceDirectoryCatalog.kt` also includes dynamic merge mappings in `mergeAll()` for `ExtensionMarket`, `SourceMarket`, and `Stremio`.)*

## 2. Key Architectural & Catalog Improvements
1. **Trust Classification**: Added `TrustClassification` (`OFFICIAL`, `COMMUNITY`, `UNVERIFIED`, `INCOMPATIBLE`, `UNAVAILABLE`) to [SourceDirectoryModels.kt](file:///data/user/0/ai.antigem/files/home/CINOVA/app/src/main/java/com/shintopc/cinova/sources/directory/SourceDirectoryModels.kt) and `DirectoryRepo.trust`.
2. **Canonical URL Deduplication**: Added `SourceDirectoryCatalog.normalizeKey()` to normalize trailing slashes, case, and `/refs/heads/` GitHub raw paths during `mergeAll()`.
3. **Automated Market Seeds**: Updated [.github/extensions/sources.json](file:///data/user/0/ai.antigem/files/home/CINOVA/.github/extensions/sources.json) with verified CloudStream `seeds` and Mangayomi JS `sourceSeeds`.
4. **Repository Directory Documentation**: Updated [repos.txt](file:///data/user/0/ai.antigem/files/home/CINOVA/repos.txt) with verified Vega, Mangayomi, SkyStream, Nuvio, and Stremio manifest URLs.

## 3. Remaining Limitations
- **Hikari** and **Zangetsu** remain unsupported in the runtime and are not added as installable repositories.
- `aiostreams.elfhosted.com/manifest.json` in `seedRepos()` is a PWA manifest; users needing AIOStreams should paste their configured Stremio manifest URL manually.
- Dynamic market indexes (`ExtensionMarket`, `SourceMarket`) depend on periodic GitHub Actions rebuilds.
