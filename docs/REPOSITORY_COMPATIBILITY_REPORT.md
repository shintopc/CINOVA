# Repository Compatibility & Security Report

## 1. Compatibility Matrix

| Ecosystem | Runtime / Adapter | Compatibility | Notes |
|---|---|---|---|
| **CloudStream** | `ExtensionManager` (`.cs3` DEX loader) | `SUPPORTED` | Full catalog, search, details, streams, and subtitles. |
| **Vega** | `VegaAdapter` (`QuickJS` + `ScriptRuntime`) | `SUPPORTED` | Executes `dist/<value>/*.js`; DRM streams dropped. |
| **Mangayomi JS** | `JsSources` (`QuickJS` `JsEngine`) | `SUPPORTED` | Supports `sourceCodeLanguage == 1` and `itemType in 0..1` (`anime_index.json`, `index.json`). `novel_index.json` not supported. |
| **Stremio** | `StremioAddons` / `StremioProvider` | `SUPPORTED` | Requires standard `/manifest.json` with `id`, `resources`, `types`. |
| **SkyStream** | `SkyStreamAdapter` | `LIMITED` | `.sky` packages run with limited compatibility warnings preserved. |
| **Nuvio** | `NuvioAdapter` (`QuickJS`) | `LIMITED` | **Stream-only**: provides playback links, not independent home catalogs. |
| **Hikari** | None | `INCOMPATIBLE` | Requires native `.hiki` DEX/API bridge (see §2). |
| **Zangetsu** | None | `INCOMPATIBLE` | Requires `ZangetsuManifestParser` + JS host bridge (see §3). |

## 2. Hikari Compatibility Assessment (`codegeasse1/hikari-extensions`)
- **Inspected format**: Each provider folder (e.g. `anikoto/`) contains `manifest.json` (`{"name": "AniKoto", "version": 2, "mainClass": "com.hikari.ext.providers.AniKotoProvider", "tvTypes": ["series", "movie"]}`) and Kotlin/Java `src/` compiled into `.hiki` packages.
- **Runtime architecture**: Native Android DEX/JVM bytecode targeting `com.hikari.ext.*` base classes, NOT `com.lagradost.cloudstream3.MainAPI` and NOT JavaScript.
- **Security & complexity**: Loading third-party DEX bytecode requires a dedicated `PathClassLoader` shim implementing `com.hikari.ext.*` APIs, signature/hash verification, and reflection isolation.
- **Decision**: Kept as **Incompatible** (not marked installable). `SourceAdapterRegistry.classifyManifest` explicitly returns `UNSUPPORTED`.

## 3. Zangetsu Compatibility Assessment (`Spyhell/zangetsu-experiment-repo`, `Noct-cc/my-zangetsu-extensions`)
- **Inspected format**: Root `index.json` (`{"name": ..., "sources": [{"id": ..., "name": ..., "version": ..., "type": ..., "lang": ..., "file": "providers/<id>.js", "nsfw": false}]}`) pointing to standalone JS provider files.
- **Runtime architecture**: JavaScript providers expecting Zangetsu's own host globals/contracts, distinct from Vega (`manifest.json` array + `dist/<value>/<file>.js`), Nuvio (`scrapers`), and Mangayomi (`sourceCodeUrl`).
- **Proposal**: Could be supported via a modular `ZangetsuManifestParser` + `ZangetsuAdapter` on top of `ScriptRuntime` after mapping Zangetsu's JS host API (`search`, `getDetails`, `getStreams`, `httpGet/Post`) and enforcing SSRF/timeout guards.
- **Decision**: Kept as **Incompatible** until the dedicated adapter is implemented and tested.
