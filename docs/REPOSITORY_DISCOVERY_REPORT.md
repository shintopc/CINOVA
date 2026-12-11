# Repository Discovery Report

All candidate repositories were probed live over HTTPS and validated against CINOVA's manifest parsers, security rules (`SourceUrlSecurity`), and language filters (`SourceDirectoryCatalog.isAllowedContent`).

## 1. CloudStream (Verified New Additions)
| Repository | Direct Manifest URL | Developer | Plugins | Languages | Status |
|---|---|---|---:|---|---|
| CNCVerse | `https://raw.githubusercontent.com/NivinCNC/CNCVerse-Cloud-Stream-Extension/builds/CNC.json` | NivinCNC | 47 | bn, en, hi, ta, te | Verified |
| Desi Extensions | `https://raw.githubusercontent.com/Faisal0786/Desi/main/repo.json` | Faisal0786 | 36 | bn, en, hi, ta | Verified |
| Indflix | `https://raw.githubusercontent.com/dipender98/Indflix/main/repo.json` | dipender98 | 2 | hi | Verified |
| PlavioHD | `https://raw.githubusercontent.com/kotlinsyd/plaviohd/builds/repo.json` | kotlinsyd | 46 | en | Verified |
| Cinephile | `https://raw.githubusercontent.com/rockhero1234/cinephile/builds/repo.json` | rockhero1234 | 5 | en, hi, ta | Verified |
| Redowan CloudStream | `https://raw.githubusercontent.com/redowan99/Redowan-CloudStream/master/repo.json` | redowan99 | 14 | bn, en, hi | Verified |
| Mamun015 BDIX | `https://raw.githubusercontent.com/Mamun015/mamun015-cloudstream-bdix/master/repo.json` | Mamun015 | 6 | bn, en | Verified |
| AllForU | `https://raw.githubusercontent.com/RVRBEAST76/allforu-repo/master/repo.json` | RVRBEAST76 | 48 | multi, en | Verified |
| Storm Extensions | `https://raw.githubusercontent.com/redblacker8/storm-ext/builds/repo.json` | redblacker8 | 39 | en, es, mx | Verified |
| Ayu CloudStream | `https://raw.githubusercontent.com/errorcode26/Ayu-CloudStream-Games/builds/repo.json` | errorcode26 | 21 | en | Verified |
| Aslafy CloudStream Plugins | `https://github.com/aslafy-z/cloudstream-plugins/releases/download/catalog-stable/repo.json` | aslafy-z | - | en | Verified |

*Excluded by `SourceDirectoryCatalog.isAllowedContent` (single non-allowed language)*: `CakesTwix/cloudstream-extensions-uk` (uk), `sagemoon1996/cloudstream-repo` (ar), `Abodabodd/re-3arabi` (ar), `F0Rextasy/bigbullapp-cs` (tr), `saimuelbr/saimuelrepo` (pt-br), `med1245/cartoonyrepo` (ar), `yorik100/Cloudstream` (fr), `animesfhd/cloudstream-extensions` (pt-br).

## 2. Vega (Verified New Additions)
| Repository | Direct Manifest URL | Developer | Active / Total | Trust | Status |
|---|---|---|---:|---|---|
| Vega Providers | `https://raw.githubusercontent.com/Zenda-Cross/vega-providers/main/manifest.json` | Zenda-Cross | 42 / 70 | Official | Verified |
| Alowedan Vega Providers | `https://raw.githubusercontent.com/alowedan/vega-providers/main/manifest.json` | alowedan | 39 / 39 | Community | Verified |
| Rifgz24 Vega Providers | `https://raw.githubusercontent.com/Rifgz24/vega-providers/main/manifest.json` | Rifgz24 | 28 / 52 | Community | Verified |
| VikramMaurya Vega Providers | `https://raw.githubusercontent.com/VikramMaurya6789/vega-providers/main/manifest.json` | VikramMaurya6789 | 10 / 10 | Community | Verified |

## 3. Mangayomi JavaScript (Verified New Additions)
*Note: Only `anime_index.json` and `index.json` entries with `sourceCodeLanguage == 1` and `itemType in 0..1` are supported by `JsSources`. `novel_index.json` (`js=0`) was excluded.*

| Repository | Direct Index URL | Developer | JS Sources | Status |
|---|---|---|---:|---|
| Swakshan Mangayomi (Anime) | `https://raw.githubusercontent.com/Swakshan/mangayomi-swak-extensions/main/anime_index.json` | Swakshan | 15 | Verified |
| Swakshan Mangayomi (Manga) | `https://raw.githubusercontent.com/Swakshan/mangayomi-swak-extensions/main/index.json` | Swakshan | 7 | Verified |
| Mallyd11 Mangayomi (Anime) | `https://raw.githubusercontent.com/Mallyd11/mangayomi-anime-extensions/main/anime_index.json` | Mallyd11 | 21 | Verified |
| Mangayomi Forked (Anime JS) | `https://raw.githubusercontent.com/mangayomi-forked/mangayomi-extensions/main/anime_index.json` | mangayomi-forked | 24 | Verified |
| Mangayomi Forked (Manga JS) | `https://raw.githubusercontent.com/mangayomi-forked/mangayomi-extensions/main/index.json` | mangayomi-forked | 76 | Verified |
| Freitez93 Mangayomi JS | `https://raw.githubusercontent.com/Freitez93/mangayomi-extensions/main/index.json` | Freitez93 | 45 | Verified |
| Adam72881 Mangayomi (Anime) | `https://raw.githubusercontent.com/adam72881/mangayomi-anime-extensions/main/anime_index.json` | adam72881 | 17 | Verified |

## 4. SkyStream (Verified New Additions)
| Repository | Direct Manifest URL | Developer | Trust | Compatibility |
|---|---|---|---|---|
| SkyStream Official Plugins | `https://raw.githubusercontent.com/akashdh11/skystream-plugins/main/repo.json` | akashdh11 | Official | Limited |
| TJ-Plugins (SkyStream) | `https://raw.githubusercontent.com/Skywave22/TJ-Plugins/main/repo.json` | Skywave22 | Community | Limited |

*Rejected*: `NivinCNC/skystream` (Flutter app source repo, no `repo.json`).

## 5. Nuvio (Verified New Additions — Stream-Only)
| Repository | Direct Manifest URL | Developer | Scrapers | Status |
|---|---|---|---:|---|
| D3adlyRocket All-in-One Nuvio | `https://raw.githubusercontent.com/D3adlyRocket/All-in-One-Nuvio/main/manifest.json` | D3adlyRocket | 66 | Verified |
| Michat88 Nuvio Providers | `https://raw.githubusercontent.com/michat88/nuvio-providers/main/manifest.json` | michat88 | 30 | Verified |
| Viniciusss100 Nuvio Plugins | `https://raw.githubusercontent.com/viniciusss100/nuvio-plugins/main/manifest.json` | viniciusss100 | 13 | Verified |
| D3adlyRocket Hindi Nuvio | `https://raw.githubusercontent.com/D3adlyRocket/Hindi-Nuvio/main/manifest.json` | D3adlyRocket | 14 | Verified |
| D3adlyRocket Anime Nuvio | `https://raw.githubusercontent.com/D3adlyRocket/Anime-Nuvio/main/manifest.json` | D3adlyRocket | 9 | Verified |
| D3adlyRocket Nuvio-TV | `https://raw.githubusercontent.com/D3adlyRocket/Nuvio-TV/main/manifest.json` | D3adlyRocket | 7 | Verified |
| ShowboxTV Nuvio | `https://raw.githubusercontent.com/D3adlyRocket/ShowboxTV/main/manifest.json` | D3adlyRocket | 4 | Verified |
| Gowaru Nuvio Providers | `https://raw.githubusercontent.com/Gowaru/gowaru-nuvio-providers/main/manifest.json` | Gowaru | 38 | Verified |
| NiakVIO | `https://raw.githubusercontent.com/niakw/NiakVIO/main/manifest.json` | niakw | 86 | Verified |

*Rejected*: `phisher98/phisher-nuvio-providers` (404), `NuvioCommunity/plugins` (404), `SafaaSalam/Arabic-Nuvio` (Arabic-only), `KennethJYS/Nuvio-Providers-Latino` (Spanish-only).

## 6. Stremio (Verified New Additions)
| Addon | Direct Manifest URL | Developer | Trust | Status |
|---|---|---|---|---|
| OpenSubtitles v3 | `https://opensubtitles-v3.strem.io/manifest.json` | Stremio | Official | Verified |
| WatchHub | `https://watchhub.strem.io/manifest.json` | Stremio | Official | Verified |
| The Movie Database Addon | `https://94c8cb9f702d-tmdb-addon.baby-beamup.club/manifest.json` | Stremio Community | Community | Verified |
| DhakaFlix | `https://dhakaflix-five.vercel.app/manifest.json` | Stremio Community | Community | Verified |
| Armation | `https://armation.vercel.app/manifest.json` | Stremio Community | Community | Verified |
| SubMaker | `https://submaker.watcher6.de5.net/manifest.json` | watcher6 | Community | Verified |

*Failed / Excluded*: `1fe84bc728af-stremio-tmdb.baby-beamup.club` (DNS error), `stremio-jackett.elfhosted.com` (non-JSON), `cyberflix.elfhosted.com` (non-JSON).
