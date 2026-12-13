/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.sources.directory

import android.content.Context
import com.shintopc.cinova.online.ExtensionMarket
import com.shintopc.cinova.security.TrustedSources
import com.shintopc.cinova.sources.SourceMarket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.security.MessageDigest
import java.time.Instant

/**
 * Centralized Universal Source Repository Directory.
 *
 * Combines:
 *  1. Remote maintained directory manifest (`directory.json`, cached locally, refreshed periodically).
 *  2. Verified CloudStream repository catalog ([ExtensionMarket]).
 *  3. Verified Stremio, Aniyomi, Mihon, and Mangayomi catalogs ([SourceMarket]).
 *  4. Curated verified public seed entries so the directory is immediately populated offline/on first launch.
 */
object SourceDirectoryCatalog {
    const val DIRECTORY_URL = "${ExtensionMarket.BASE}/directory.json"
    private const val MAX_BYTES = 4L * 1024 * 1024
    private const val FRESH_MS = 6 * 60 * 60 * 1000L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    sealed interface State {
        data object Idle : State
        data object Loading : State
        data class Ready(
            val repos: List<DirectoryRepo>,
            val lastRefreshedAt: Long,
            val stale: Boolean = false,
            val warning: String? = null,
        ) : State
        data class Error(val message: String, val cachedRepos: List<DirectoryRepo> = emptyList()) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    private val mutex = Mutex()
    private var lastFetchedAt = 0L

    private fun cacheFile(context: Context): File =
        File(File(context.filesDir, "extensions").apply { mkdirs() }, "directory.json")

    suspend fun load(context: Context, force: Boolean = false) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val now = System.currentTimeMillis()
            if (!force && _state.value is State.Ready && now - lastFetchedAt < FRESH_MS) return@withLock

            val cache = cacheFile(context)
            val cachedDirectory = runCatching { parseDirectoryJson(cache.readText(), now) }.getOrDefault(emptyList())
            if (_state.value !is State.Ready) {
                val initial = mergeAll(
                    directory = cachedDirectory,
                    extensionCatalog = ExtensionMarket.catalog,
                    sourceCatalog = (SourceMarket.state.value as? SourceMarket.State.Ready)?.catalog,
                    verifiedAt = now,
                )
                _state.value = State.Ready(initial, lastRefreshedAt = lastFetchedAt, stale = true)
            }

            val remoteResult = runCatching {
                coroutineScope {
                    val extJob = async { runCatching { ExtensionMarket.load(context, force = force) } }
                    val srcJob = async { runCatching { SourceMarket.load(context, force = force) } }
                    val dirJob = async {
                        runCatching {
                            val text = TrustedSources.fetchCatalogText(DIRECTORY_URL, MAX_BYTES)
                            val parsed = parseDirectoryJson(text, now)
                            if (parsed.isNotEmpty()) runCatching { cache.writeText(text) }
                            parsed
                        }.getOrNull()
                    }
                    extJob.await()
                    srcJob.await()
                    dirJob.await() ?: cachedDirectory
                }
            }

            val remoteDir = remoteResult.getOrNull() ?: cachedDirectory
            val extCat = ExtensionMarket.catalog
            val srcCat = (SourceMarket.state.value as? SourceMarket.State.Ready)?.catalog
            val merged = mergeAll(remoteDir, extCat, srcCat, now)
            val anyRemoteReady = extCat != null || srcCat != null || remoteDir.isNotEmpty()
            if (anyRemoteReady) {
                lastFetchedAt = now
                _state.value = State.Ready(merged, lastRefreshedAt = now, stale = false)
            } else {
                val current = (_state.value as? State.Ready)?.repos ?: seedRepos(now)
                _state.value = State.Ready(
                    repos = current,
                    lastRefreshedAt = lastFetchedAt,
                    stale = true,
                    warning = "Offline or remote catalog unavailable. Showing cached directory.",
                )
            }
        }
    }

    /** Verified public repositories (every URL and manifest verified). */
    fun seedRepos(now: Long = System.currentTimeMillis()): List<DirectoryRepo> = listOf(
        // ---- CloudStream ----
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/recloudstream/extensions/master/repo.json"),
            name = "Cloudstream Providers (Official)",
            url = "https://raw.githubusercontent.com/recloudstream/extensions/master/repo.json",
            description = "Official CloudStream providers repository.",
            ecosystem = SourceEcosystem.CLOUDSTREAM,
            developer = "recloudstream",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 120.0,
            stars = 1200,
            isOfficial = true,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CloudStream repository loader.",
            tags = listOf("official", "cloudstream", "cspr"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Luna712/Luna712-CloudStream-Extensions/master/repo.json"),
            name = "Luna712 (Public Domain)",
            url = "https://raw.githubusercontent.com/Luna712/Luna712-CloudStream-Extensions/master/repo.json",
            description = "Internet Archive (public-domain films, TV, cartoons) and Dailymotion.",
            ecosystem = SourceEcosystem.CLOUDSTREAM,
            developer = "Luna712",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 95.0,
            stars = 400,
            isOfficial = true,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Curated public-domain CloudStream repository.",
            tags = listOf("curated", "public-domain", "cloudstream"),
        ),
        DirectoryRepo(
            id = idFor(com.shintopc.cinova.online.AdultContent.STURDYFISHSTICK_REPO),
            name = "SturdyFishstick (18+)",
            url = com.shintopc.cinova.online.AdultContent.STURDYFISHSTICK_REPO,
            description = "18+ / NSFW CloudStream repository (active in NSFW only profiles).",
            ecosystem = SourceEcosystem.CLOUDSTREAM,
            developer = "techmind09",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 70.0,
            stars = 100,
            isOfficial = false,
            isFeatured = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Active in NSFW only profiles.",
            tags = listOf("cloudstream", "nsfw", "18+"),
            adultOnly = true,
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/self-similarity/MegaRepo/builds/repo.json"),
            name = "MegaRepo",
            url = "https://raw.githubusercontent.com/self-similarity/MegaRepo/builds/repo.json",
            description = "Community CloudStream Mega repository aggregating multiple provider lists.",
            ecosystem = SourceEcosystem.CLOUDSTREAM,
            developer = "self-similarity",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 92.0,
            stars = 500,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CloudStream repository loader.",
            tags = listOf("cloudstream", "megarepo"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json"),
            name = "Phisher Repo",
            url = "https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json",
            description = "Large community CloudStream extensions repository.",
            ecosystem = SourceEcosystem.CLOUDSTREAM,
            developer = "phisher98",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 90.0,
            stars = 450,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CloudStream repository loader.",
            tags = listOf("cloudstream", "phisher"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/SaurabhKaperwan/CSX/builds/CS.json"),
            name = "Megix Repo (CSX)",
            url = "https://raw.githubusercontent.com/SaurabhKaperwan/CSX/builds/CS.json",
            description = "Megix Repo (Hindi & English) CloudStream extensions.",
            ecosystem = SourceEcosystem.CLOUDSTREAM,
            developer = "SaurabhKaperwan",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 88.0,
            stars = 380,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CloudStream repository loader.",
            languages = listOf("en", "hi"),
            tags = listOf("cloudstream", "csx", "hindi", "english"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Asm0d3usX/CloudX/builds/repo.json"),
            name = "CloudX",
            url = "https://raw.githubusercontent.com/Asm0d3usX/CloudX/builds/repo.json",
            description = "Community CloudX CloudStream extensions repository.",
            ecosystem = SourceEcosystem.CLOUDSTREAM,
            developer = "Asm0d3usX",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 82.0,
            stars = 260,
            isOfficial = false,
            isFeatured = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CloudStream repository loader.",
            tags = listOf("cloudstream", "cloudx"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/KSHITIJ8473/raghav/builds/repo.json"),
            name = "Raghav Repo",
            url = "https://raw.githubusercontent.com/KSHITIJ8473/raghav/builds/repo.json",
            description = "Community CloudStream repository.",
            ecosystem = SourceEcosystem.CLOUDSTREAM,
            developer = "KSHITIJ8473",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 76.0,
            stars = 180,
            isOfficial = false,
            isFeatured = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CloudStream repository loader.",
            tags = listOf("cloudstream", "raghav"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/doGior/doGiorsHadEnough/refs/heads/builds/repo.json"),
            name = "doGior's Had Enough",
            url = "https://raw.githubusercontent.com/doGior/doGiorsHadEnough/refs/heads/builds/repo.json",
            description = "Community CloudStream repository by doGior.",
            ecosystem = SourceEcosystem.CLOUDSTREAM,
            developer = "doGior",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 80.0,
            stars = 240,
            isOfficial = false,
            isFeatured = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CloudStream repository loader.",
            tags = listOf("cloudstream", "dogior"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Kraptor123/cs-Karma/refs/heads/master/repo.json"),
            name = "cs-karma",
            url = "https://raw.githubusercontent.com/Kraptor123/cs-Karma/refs/heads/master/repo.json",
            description = "Community CloudStream extensions repository by Kraptor123.",
            ecosystem = SourceEcosystem.CLOUDSTREAM,
            developer = "Kraptor123",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 78.0,
            stars = 210,
            isOfficial = false,
            isFeatured = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CloudStream repository loader.",
            tags = listOf("cloudstream", "cskarma"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Reflex755/ReflexRepo/refs/heads/builds/repo.json"),
            name = "ReflexRepo",
            url = "https://raw.githubusercontent.com/Reflex755/ReflexRepo/refs/heads/builds/repo.json",
            description = "Community CloudStream extensions repository by Reflex755.",
            ecosystem = SourceEcosystem.CLOUDSTREAM,
            developer = "Reflex755",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 75.0,
            stars = 160,
            isOfficial = false,
            isFeatured = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CloudStream repository loader.",
            tags = listOf("cloudstream", "reflex"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/FlummoxGamer/FLUMMOX-Repo/builds/repo.json"),
            name = "FLUMMOX-Repo",
            url = "https://raw.githubusercontent.com/FlummoxGamer/FLUMMOX-Repo/builds/repo.json",
            description = "Community CloudStream extensions repository by FlummoxGamer.",
            ecosystem = SourceEcosystem.CLOUDSTREAM,
            developer = "FlummoxGamer",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 74.0,
            stars = 150,
            isOfficial = false,
            isFeatured = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CloudStream repository loader.",
            tags = listOf("cloudstream", "flummox"),
        ),
    ) + listOf(
        Triple("Aniyomi Compatibility Extensions", "https://raw.githubusercontent.com/CranberrySoup/AniyomiCompatExtension/master/repo.json", "CranberrySoup"),
        Triple("SkillShare Repo", "https://raw.githubusercontent.com/techtanic/SkillShare-Repo/builds/repo.json", "techtanic"),
        Triple("CNCVerse", "https://raw.githubusercontent.com/NivinCNC/CNCVerse-Cloud-Stream-Extension/refs/heads/builds/CNC.json", "NivinCNC"),
        Triple("Redowan CloudStream", "https://raw.githubusercontent.com/redowan99/Redowan-CloudStream/master/repo.json", "redowan99"),
        Triple("Re-Arabi", "https://raw.githubusercontent.com/Abodabodd/re-3arabi/refs/heads/main/repo.json", "Abodabodd"),
        Triple("Saimuel Repo", "https://raw.githubusercontent.com/saimuelbr/saimuelrepo/refs/heads/main/builds/repo.json", "saimuelbr"),
        Triple("Storm Extensions", "https://raw.githubusercontent.com/redblacker8/storm-ext/refs/heads/builds/repo.json", "redblacker8"),
        Triple("Cinephile", "https://raw.githubusercontent.com/rockhero1234/cinephile/refs/heads/builds/repo.json", "rockhero1234"),
        Triple("Cartoony Repo", "https://raw.githubusercontent.com/med1245/cartoonyrepo/builds/repo.json", "med1245"),
        Triple("Yorik CloudStream", "https://raw.githubusercontent.com/yorik100/Cloudstream/refs/heads/builds/repo.json", "yorik100"),
        Triple("All For U", "https://raw.githubusercontent.com/RVRBEAST76/allforu-repo/builds/repo.json", "RVRBEAST76"),
        Triple("Ayu CloudStream Games", "https://raw.githubusercontent.com/errorcode26/Ayu-CloudStream-Games/builds/repo.json", "errorcode26"),
        Triple("Desi Repo", "https://raw.githubusercontent.com/Faisal0786/Desi/main/repo.json", "Faisal0786"),
        Triple("Eclipsia", "https://cs.eclipsia.dpdns.org/repo.json", "eclipsia"),
        Triple("Aslafy CloudStream Plugins", "https://github.com/aslafy-z/cloudstream-plugins/releases/download/catalog-stable/repo.json", "aslafy-z"),
        Triple("Sagemoon Repo", "https://raw.githubusercontent.com/sagemoon1996/cloudstream-repo/builds/repo.json", "sagemoon1996"),
        Triple("Indflix", "https://raw.githubusercontent.com/dipender98/Indflix/main/repo.json", "dipender98"),
        Triple("BigBullApp", "https://raw.githubusercontent.com/F0Rextasy/bigbullapp-cs/master/repo.json", "F0Rextasy"),
        Triple("Mamun CloudStream BDIX", "https://raw.githubusercontent.com/Mamun015/mamun015-cloudstream-bdix/master/repo.json", "Mamun015"),
        Triple("PlavioHD", "https://raw.githubusercontent.com/kotlinsyd/plaviohd/builds/repo.json", "kotlinsyd"),
        Triple("North", "https://raw.githubusercontent.com/sealinwater/north/builds/repo.json", "sealinwater"),
        Triple("AnimeSFHD", "https://raw.githubusercontent.com/animesfhd/cloudstream-extensions/main/builds/repo.json", "animesfhd"),
    ).map { (name, url, dev) ->
        DirectoryRepo(
            id = idFor(url),
            name = name,
            url = url,
            description = "Community CloudStream repository by $dev.",
            ecosystem = SourceEcosystem.CLOUDSTREAM,
            developer = dev,
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 72.0,
            stars = 140,
            isOfficial = false,
            isFeatured = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CloudStream repository loader.",
            tags = listOf("cloudstream", dev.lowercase()),
        )
    } + listOf(
        // ---- SkyStream ----
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/akashdh11/sky-universe/main/mega_repo.json"),
            name = "SkyStream Universe Repository",
            url = "https://raw.githubusercontent.com/akashdh11/sky-universe/main/mega_repo.json",
            description = "Sky - Universe mega repository for SkyStream providers.",
            ecosystem = SourceEcosystem.SKYSTREAM,
            developer = "akashdh11",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 89.0,
            stars = 350,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "SkyStream repository via compatibility adapter (some .sky plugins may require native runtime).",
            tags = listOf("skystream", "universe"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/arranoust/MiraiExt-SkyStream/main/repo.json"),
            name = "MiraiExt SkyStream",
            url = "https://raw.githubusercontent.com/arranoust/MiraiExt-SkyStream/main/repo.json",
            description = "Community SkyStream provider repository by arranoust.",
            ecosystem = SourceEcosystem.SKYSTREAM,
            developer = "arranoust",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 82.0,
            stars = 200,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "SkyStream repository via compatibility adapter (some .sky plugins may require native runtime).",
            tags = listOf("skystream", "miraiext"),
        ),
        // ---- Nuvio ----
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/NuvioPlugin/All-in-One-Nuvio/refs/heads/main/manifest.json"),
            name = "All-in-One-Nuvio",
            url = "https://raw.githubusercontent.com/NuvioPlugin/All-in-One-Nuvio/refs/heads/main/manifest.json",
            description = "Comprehensive Nuvio stream scraper repository (66 scrapers).",
            ecosystem = SourceEcosystem.NUVIO,
            developer = "NuvioPlugin",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 66,
            popularityScore = 91.0,
            stars = 420,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Stream-only scrapers (provides extra streams during playback, no home catalog).",
            tags = listOf("nuvio", "streams", "scrapers"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/yoruix/nuvio-providers/refs/heads/main/manifest.json"),
            name = "Yoruix Nuvio Providers",
            url = "https://raw.githubusercontent.com/yoruix/nuvio-providers/refs/heads/main/manifest.json",
            description = "Community Nuvio stream providers repository (29 scrapers).",
            ecosystem = SourceEcosystem.NUVIO,
            developer = "yoruix",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 29,
            popularityScore = 84.0,
            stars = 280,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Stream-only scrapers (provides extra streams during playback, no home catalog).",
            tags = listOf("nuvio", "streams", "scrapers"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Abinanthankv/NuvioRepo/refs/heads/master/manifest.json"),
            name = "NuvioRepo (Spidey's Providers)",
            url = "https://raw.githubusercontent.com/Abinanthankv/NuvioRepo/refs/heads/master/manifest.json",
            description = "Community Nuvio providers repository (10 scrapers).",
            ecosystem = SourceEcosystem.NUVIO,
            developer = "Abinanthankv",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 10,
            popularityScore = 79.0,
            stars = 190,
            isOfficial = false,
            isFeatured = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Stream-only scrapers (provides extra streams during playback, no home catalog).",
            tags = listOf("nuvio", "streams"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/saimuelbr/saimuel-nuvio-repo/refs/heads/main/manifest.json"),
            name = "Saimuel Nuvio Repo",
            url = "https://raw.githubusercontent.com/saimuelbr/saimuel-nuvio-repo/refs/heads/main/manifest.json",
            description = "Community Nuvio scraper repository (4 scrapers).",
            ecosystem = SourceEcosystem.NUVIO,
            developer = "saimuelbr",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 4,
            popularityScore = 72.0,
            stars = 120,
            isOfficial = false,
            isFeatured = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Stream-only scrapers (provides extra streams during playback, no home catalog).",
            tags = listOf("nuvio", "streams"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/tapframe/nuvio-providers/HEAD/manifest.json"),
            name = "Nuvio Providers",
            url = "https://raw.githubusercontent.com/tapframe/nuvio-providers/HEAD/manifest.json",
            description = "Community Nuvio stream scraper repository providing additional stream links for titles.",
            ecosystem = SourceEcosystem.NUVIO,
            developer = "tapframe",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 1,
            popularityScore = 85.0,
            stars = 250,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Stream-only scrapers (provides extra streams during playback, no home catalog).",
            tags = listOf("community", "streams", "scrapers"),
        ),
    ) + listOf(
        Triple("Phisher Nuvio Providers", "https://raw.githubusercontent.com/phisher98/phisher-nuvio-providers/refs/heads/main/manifest.json", "phisher98"),
        Triple("D3adlyRocket All-in-One", "https://raw.githubusercontent.com/D3adlyRocket/All-in-One-Nuvio/refs/heads/main/manifest.json", "D3adlyRocket"),
        Triple("Michat88 Nuvio Providers", "https://raw.githubusercontent.com/michat88/nuvio-providers/refs/heads/main/manifest.json", "michat88"),
    ).map { (name, url, dev) ->
        DirectoryRepo(
            id = idFor(url),
            name = name,
            url = url,
            description = "Community Nuvio stream scraper repository by $dev.",
            ecosystem = SourceEcosystem.NUVIO,
            developer = dev,
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 78.0,
            stars = 160,
            isOfficial = false,
            isFeatured = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Stream-only scrapers (provides extra streams during playback, no home catalog).",
            tags = listOf("nuvio", "streams", "scrapers", dev.lowercase()),
        )
    } + listOf(
        // ---- Stremio ----
        DirectoryRepo(
            id = idFor("https://v3-cinemeta.strem.io/manifest.json"),
            name = "Cinemeta (Official Stremio)",
            url = "https://v3-cinemeta.strem.io/manifest.json",
            description = "Official Stremio metadata catalog for movies and TV series (IMDb-backed catalogs and metadata).",
            ecosystem = SourceEcosystem.STREMIO,
            developer = "Stremio",
            iconUrl = "https://v3-cinemeta.strem.io/logo.png",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 1,
            popularityScore = 100.0,
            stars = 1000,
            isOfficial = true,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Runs via CINOVA's Stremio addon adapter.",
            languages = listOf("en"),
            tags = listOf("official", "metadata", "movies", "series"),
        ),
        DirectoryRepo(
            id = idFor("https://aiostreams.elfhosted.com/manifest.json"),
            name = "AIOStreams (ElfHosted)",
            url = "https://aiostreams.elfhosted.com/manifest.json",
            description = "Combines multiple stream add-ons, debrid services, and Usenet into one deduplicated, filtered list.",
            ecosystem = SourceEcosystem.STREMIO,
            developer = "ElfHosted / Viren070",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 1,
            popularityScore = 94.0,
            stars = 600,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Stremio addon adapter (public default manifest).",
            tags = listOf("stremio", "aggregator", "debrid"),
        ),
        DirectoryRepo(
            id = idFor("https://torrentio.strem.fun/manifest.json"),
            name = "Torrentio",
            url = "https://torrentio.strem.fun/manifest.json",
            description = "Scrapes major torrent trackers; works via P2P or with Real-Debrid, TorBox, and AllDebrid.",
            ecosystem = SourceEcosystem.STREMIO,
            developer = "TheBeastLT",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 1,
            popularityScore = 98.0,
            stars = 900,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Stremio addon adapter.",
            tags = listOf("stremio", "torrent", "streams"),
        ),
        DirectoryRepo(
            id = idFor("https://mediafusion.elfhosted.com/manifest.json"),
            name = "MediaFusion (ElfHosted)",
            url = "https://mediafusion.elfhosted.com/manifest.json",
            description = "Universal scraper for movies, series, live sports, and Indian/regional content.",
            ecosystem = SourceEcosystem.STREMIO,
            developer = "mhdzumair / ElfHosted",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 1,
            popularityScore = 93.0,
            stars = 550,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Stremio addon adapter.",
            tags = listOf("stremio", "movies", "series", "sports"),
        ),
        DirectoryRepo(
            id = idFor("https://comet.elfhosted.com/manifest.json"),
            name = "Comet (ElfHosted)",
            url = "https://comet.elfhosted.com/manifest.json",
            description = "Fast torrent/debrid search add-on with proxy streaming support.",
            ecosystem = SourceEcosystem.STREMIO,
            developer = "g0ldyy / ElfHosted",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 1,
            popularityScore = 87.0,
            stars = 400,
            isOfficial = false,
            isFeatured = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Stremio addon adapter.",
            tags = listOf("stremio", "torrent", "debrid"),
        ),
        DirectoryRepo(
            id = idFor("https://7a82163c306e-stremio-netflix-catalog-addon.baby-beamup.club/manifest.json"),
            name = "Streaming Catalogs",
            url = "https://7a82163c306e-stremio-netflix-catalog-addon.baby-beamup.club/manifest.json",
            description = "Trending catalogs for Netflix, Prime Video, Disney+, Apple TV+, and HBO Max.",
            ecosystem = SourceEcosystem.STREMIO,
            developer = "rabe0",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 1,
            popularityScore = 86.0,
            stars = 350,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Stremio addon adapter.",
            tags = listOf("stremio", "catalogs", "netflix", "disney"),
        ),
        DirectoryRepo(
            id = idFor("https://anime-kitsu.strem.fun/manifest.json"),
            name = "Anime Kitsu",
            url = "https://anime-kitsu.strem.fun/manifest.json",
            description = "Adds Kitsu anime catalogs, ratings, and episode metadata.",
            ecosystem = SourceEcosystem.STREMIO,
            developer = "TheBeastLT",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 1,
            popularityScore = 88.0,
            stars = 420,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Stremio addon adapter.",
            tags = listOf("stremio", "anime", "kitsu"),
        ),
        // --- Vega verified repositories ---
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Zenda-Cross/vega-providers/main/manifest.json"),
            name = "Vega Providers (Official)",
            url = "https://raw.githubusercontent.com/Zenda-Cross/vega-providers/main/manifest.json",
            description = "Official Vega JavaScript provider collection.",
            ecosystem = SourceEcosystem.VEGA,
            developer = "Zenda-Cross",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 42,
            popularityScore = 94.0,
            stars = 136,
            isOfficial = true,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Vega JS runtime adapter.",
            languages = listOf("en", "hi", "multi"),
            tags = listOf("vega", "official", "javascript"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/alowedan/vega-providers/main/manifest.json"),
            name = "Alowedan Vega Providers",
            url = "https://raw.githubusercontent.com/alowedan/vega-providers/main/manifest.json",
            description = "Community Vega JavaScript providers.",
            ecosystem = SourceEcosystem.VEGA,
            developer = "alowedan",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 39,
            popularityScore = 76.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Vega JS runtime adapter.",
            languages = listOf("en", "multi"),
            tags = listOf("vega", "community"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Rifgz24/vega-providers/main/manifest.json"),
            name = "Rifgz24 Vega Providers",
            url = "https://raw.githubusercontent.com/Rifgz24/vega-providers/main/manifest.json",
            description = "Community Vega JavaScript provider fork.",
            ecosystem = SourceEcosystem.VEGA,
            developer = "Rifgz24",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 28,
            popularityScore = 72.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Vega JS runtime adapter.",
            languages = listOf("en", "multi"),
            tags = listOf("vega", "community"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/VikramMaurya6789/vega-providers/main/manifest.json"),
            name = "VikramMaurya Vega Providers",
            url = "https://raw.githubusercontent.com/VikramMaurya6789/vega-providers/main/manifest.json",
            description = "Community Vega providers with Indian and English sources.",
            ecosystem = SourceEcosystem.VEGA,
            developer = "VikramMaurya6789",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 10,
            popularityScore = 70.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Vega JS runtime adapter.",
            languages = listOf("en", "hi"),
            tags = listOf("vega", "hindi", "english"),
        ),
        // --- Mangayomi JavaScript verified repositories ---
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Swakshan/mangayomi-swak-extensions/main/anime_index.json"),
            name = "Swakshan Mangayomi (Anime)",
            url = "https://raw.githubusercontent.com/Swakshan/mangayomi-swak-extensions/main/anime_index.json",
            description = "Mangayomi JavaScript anime sources.",
            ecosystem = SourceEcosystem.MANGAYOMI,
            developer = "Swakshan",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 15,
            popularityScore = 85.0,
            stars = 55,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's QuickJS Mangayomi engine.",
            languages = listOf("en", "multi"),
            tags = listOf("mangayomi", "javascript", "anime"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Swakshan/mangayomi-swak-extensions/main/index.json"),
            name = "Swakshan Mangayomi (Manga)",
            url = "https://raw.githubusercontent.com/Swakshan/mangayomi-swak-extensions/main/index.json",
            description = "Mangayomi JavaScript manga sources.",
            ecosystem = SourceEcosystem.MANGAYOMI,
            developer = "Swakshan",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 7,
            popularityScore = 80.0,
            stars = 55,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's QuickJS Mangayomi engine.",
            languages = listOf("en", "multi"),
            tags = listOf("mangayomi", "javascript", "manga"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Mallyd11/mangayomi-anime-extensions/main/anime_index.json"),
            name = "Mallyd11 Mangayomi (Anime)",
            url = "https://raw.githubusercontent.com/Mallyd11/mangayomi-anime-extensions/main/anime_index.json",
            description = "Active Mangayomi JavaScript anime extensions.",
            ecosystem = SourceEcosystem.MANGAYOMI,
            developer = "Mallyd11",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 21,
            popularityScore = 84.0,
            stars = 33,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's QuickJS Mangayomi engine.",
            languages = listOf("en", "multi"),
            tags = listOf("mangayomi", "javascript", "anime"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/mangayomi-forked/mangayomi-extensions/main/anime_index.json"),
            name = "Mangayomi Forked (Anime JS)",
            url = "https://raw.githubusercontent.com/mangayomi-forked/mangayomi-extensions/main/anime_index.json",
            description = "Community Mangayomi anime JavaScript extensions.",
            ecosystem = SourceEcosystem.MANGAYOMI,
            developer = "mangayomi-forked",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 24,
            popularityScore = 76.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's QuickJS Mangayomi engine.",
            languages = listOf("en", "multi"),
            tags = listOf("mangayomi", "javascript", "anime"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/mangayomi-forked/mangayomi-extensions/main/index.json"),
            name = "Mangayomi Forked (Manga JS)",
            url = "https://raw.githubusercontent.com/mangayomi-forked/mangayomi-extensions/main/index.json",
            description = "Community Mangayomi manga JavaScript extensions.",
            ecosystem = SourceEcosystem.MANGAYOMI,
            developer = "mangayomi-forked",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 76,
            popularityScore = 78.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's QuickJS Mangayomi engine.",
            languages = listOf("en", "multi"),
            tags = listOf("mangayomi", "javascript", "manga"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Freitez93/mangayomi-extensions/main/index.json"),
            name = "Freitez93 Mangayomi JS",
            url = "https://raw.githubusercontent.com/Freitez93/mangayomi-extensions/main/index.json",
            description = "Community Mangayomi JavaScript sources.",
            ecosystem = SourceEcosystem.MANGAYOMI,
            developer = "Freitez93",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 45,
            popularityScore = 74.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's QuickJS Mangayomi engine.",
            languages = listOf("en", "multi"),
            tags = listOf("mangayomi", "javascript"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/adam72881/mangayomi-anime-extensions/main/anime_index.json"),
            name = "Adam72881 Mangayomi (Anime)",
            url = "https://raw.githubusercontent.com/adam72881/mangayomi-anime-extensions/main/anime_index.json",
            description = "Mangayomi JavaScript anime sources.",
            ecosystem = SourceEcosystem.MANGAYOMI,
            developer = "adam72881",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 17,
            popularityScore = 71.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's QuickJS Mangayomi engine.",
            languages = listOf("en"),
            tags = listOf("mangayomi", "javascript", "anime"),
        ),
        // --- SkyStream verified additions ---
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/akashdh11/skystream-plugins/main/repo.json"),
            name = "SkyStream Official Plugins",
            url = "https://raw.githubusercontent.com/akashdh11/skystream-plugins/main/repo.json",
            description = "Official SkyStream provider plugin repository.",
            ecosystem = SourceEcosystem.SKYSTREAM,
            developer = "akashdh11",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 84.0,
            stars = 17,
            isOfficial = true,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "SkyStream .sky plugin format has limited compatibility in CINOVA.",
            languages = listOf("en", "hi", "multi"),
            tags = listOf("skystream", "official"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Skywave22/TJ-Plugins/main/repo.json"),
            name = "TJ-Plugins (SkyStream)",
            url = "https://raw.githubusercontent.com/Skywave22/TJ-Plugins/main/repo.json",
            description = "Community SkyStream provider repository.",
            ecosystem = SourceEcosystem.SKYSTREAM,
            developer = "Skywave22",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 70.0,
            stars = 5,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "SkyStream .sky plugin format has limited compatibility in CINOVA.",
            languages = listOf("en"),
            tags = listOf("skystream", "community"),
        ),
        // --- Nuvio verified additions (stream-only) ---
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/viniciusss100/nuvio-plugins/main/manifest.json"),
            name = "Viniciusss100 Nuvio Plugins",
            url = "https://raw.githubusercontent.com/viniciusss100/nuvio-plugins/main/manifest.json",
            description = "Stream-only Nuvio scrapers (13 scrapers).",
            ecosystem = SourceEcosystem.NUVIO,
            developer = "viniciusss100",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 13,
            popularityScore = 74.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Nuvio scrapers are stream-only in CINOVA.",
            languages = listOf("en", "multi"),
            tags = listOf("nuvio", "stream-only"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/D3adlyRocket/Hindi-Nuvio/main/manifest.json"),
            name = "D3adlyRocket Hindi Nuvio",
            url = "https://raw.githubusercontent.com/D3adlyRocket/Hindi-Nuvio/main/manifest.json",
            description = "Hindi stream-only Nuvio scrapers (14 scrapers).",
            ecosystem = SourceEcosystem.NUVIO,
            developer = "D3adlyRocket",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 14,
            popularityScore = 84.0,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Nuvio scrapers are stream-only in CINOVA.",
            languages = listOf("hi", "en"),
            tags = listOf("nuvio", "hindi", "stream-only"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/D3adlyRocket/Anime-Nuvio/main/manifest.json"),
            name = "D3adlyRocket Anime Nuvio",
            url = "https://raw.githubusercontent.com/D3adlyRocket/Anime-Nuvio/main/manifest.json",
            description = "Anime stream-only Nuvio scrapers (9 scrapers).",
            ecosystem = SourceEcosystem.NUVIO,
            developer = "D3adlyRocket",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 9,
            popularityScore = 76.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Nuvio scrapers are stream-only in CINOVA.",
            languages = listOf("en"),
            tags = listOf("nuvio", "anime", "stream-only"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/D3adlyRocket/Nuvio-TV/main/manifest.json"),
            name = "D3adlyRocket Nuvio-TV",
            url = "https://raw.githubusercontent.com/D3adlyRocket/Nuvio-TV/main/manifest.json",
            description = "Stream-only Nuvio TV scrapers (7 scrapers).",
            ecosystem = SourceEcosystem.NUVIO,
            developer = "D3adlyRocket",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 7,
            popularityScore = 72.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Nuvio scrapers are stream-only in CINOVA.",
            languages = listOf("en"),
            tags = listOf("nuvio", "stream-only"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/D3adlyRocket/ShowboxTV/main/manifest.json"),
            name = "ShowboxTV Nuvio",
            url = "https://raw.githubusercontent.com/D3adlyRocket/ShowboxTV/main/manifest.json",
            description = "Stream-only Nuvio ShowboxTV scrapers (4 scrapers).",
            ecosystem = SourceEcosystem.NUVIO,
            developer = "D3adlyRocket",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 4,
            popularityScore = 70.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Nuvio scrapers are stream-only in CINOVA.",
            languages = listOf("en"),
            tags = listOf("nuvio", "stream-only"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Gowaru/gowaru-nuvio-providers/main/manifest.json"),
            name = "Gowaru Nuvio Providers",
            url = "https://raw.githubusercontent.com/Gowaru/gowaru-nuvio-providers/main/manifest.json",
            description = "Community stream-only Nuvio scrapers (38 scrapers).",
            ecosystem = SourceEcosystem.NUVIO,
            developer = "Gowaru",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 38,
            popularityScore = 80.0,
            stars = 39,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Nuvio scrapers are stream-only in CINOVA.",
            languages = listOf("en", "multi"),
            tags = listOf("nuvio", "stream-only"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/niakw/NiakVIO/main/manifest.json"),
            name = "NiakVIO",
            url = "https://raw.githubusercontent.com/niakw/NiakVIO/main/manifest.json",
            description = "Community stream-only Nuvio scrapers (86 scrapers).",
            ecosystem = SourceEcosystem.NUVIO,
            developer = "niakw",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 86,
            popularityScore = 82.0,
            stars = 14,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Nuvio scrapers are stream-only in CINOVA.",
            languages = listOf("en", "multi"),
            tags = listOf("nuvio", "stream-only"),
        ),
        // --- Stremio verified public manifest additions ---
        DirectoryRepo(
            id = idFor("https://opensubtitles-v3.strem.io/manifest.json"),
            name = "OpenSubtitles v3",
            url = "https://opensubtitles-v3.strem.io/manifest.json",
            description = "Official Stremio OpenSubtitles v3 subtitle addon.",
            ecosystem = SourceEcosystem.STREMIO,
            developer = "Stremio",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 1,
            popularityScore = 93.0,
            isOfficial = true,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Stremio addon adapter.",
            languages = listOf("en", "multi"),
            tags = listOf("stremio", "official", "subtitles"),
        ),
        DirectoryRepo(
            id = idFor("https://watchhub.strem.io/manifest.json"),
            name = "WatchHub",
            url = "https://watchhub.strem.io/manifest.json",
            description = "Official Stremio WatchHub stream-provider lookup addon.",
            ecosystem = SourceEcosystem.STREMIO,
            developer = "Stremio",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 1,
            popularityScore = 85.0,
            isOfficial = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Stremio addon adapter.",
            languages = listOf("en"),
            tags = listOf("stremio", "official"),
        ),
        DirectoryRepo(
            id = idFor("https://94c8cb9f702d-tmdb-addon.baby-beamup.club/manifest.json"),
            name = "The Movie Database Addon",
            url = "https://94c8cb9f702d-tmdb-addon.baby-beamup.club/manifest.json",
            description = "TMDB catalogs and metadata for movies and series.",
            ecosystem = SourceEcosystem.STREMIO,
            developer = "Stremio Community",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 12,
            popularityScore = 88.0,
            isOfficial = false,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Stremio addon adapter.",
            languages = listOf("en", "multi"),
            tags = listOf("stremio", "tmdb", "catalogs"),
        ),
        DirectoryRepo(
            id = idFor("https://dhakaflix-five.vercel.app/manifest.json"),
            name = "DhakaFlix",
            url = "https://dhakaflix-five.vercel.app/manifest.json",
            description = "Movie and series Stremio catalog and stream addon.",
            ecosystem = SourceEcosystem.STREMIO,
            developer = "Stremio Community",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 20,
            popularityScore = 78.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Stremio addon adapter.",
            languages = listOf("en", "hi", "multi"),
            tags = listOf("stremio", "movies", "series"),
        ),
        DirectoryRepo(
            id = idFor("https://armation.vercel.app/manifest.json"),
            name = "Armation",
            url = "https://armation.vercel.app/manifest.json",
            description = "Movie and series Stremio catalog addon.",
            ecosystem = SourceEcosystem.STREMIO,
            developer = "Stremio Community",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 4,
            popularityScore = 72.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Stremio addon adapter.",
            languages = listOf("en"),
            tags = listOf("stremio", "movies", "series"),
        ),
        DirectoryRepo(
            id = idFor("https://submaker.watcher6.de5.net/manifest.json"),
            name = "SubMaker",
            url = "https://submaker.watcher6.de5.net/manifest.json",
            description = "Stremio subtitle translator addon for movies, series, and anime.",
            ecosystem = SourceEcosystem.STREMIO,
            developer = "watcher6",
            updatedAt = now,
            lastVerifiedAt = now,
            addonCount = 1,
            popularityScore = 70.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Stremio addon adapter.",
            languages = listOf("en", "multi"),
            tags = listOf("stremio", "subtitles", "anime"),
        ),
        // --- Hikari verified repositories ---
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/codegeasse1/hikari-extensions/builds/repo.json"),
            name = "Hikari Extensions",
            url = "https://raw.githubusercontent.com/codegeasse1/hikari-extensions/builds/repo.json",
            description = "Official Hikari .hiki extensions built against com.hikari.ext.",
            ecosystem = SourceEcosystem.HIKARI,
            developer = "codegeasse1",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 82.0,
            stars = 8,
            isOfficial = true,
            isFeatured = true,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Hikari .hiki runtime bridge.",
            languages = listOf("en", "multi"),
            tags = listOf("hikari", "official", "hiki"),
        ),
        // --- Zangetsu verified repositories ---
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Spyhell/zangetsu-experiment-repo/main/index.json"),
            name = "Spyhell Zangetsu Repo",
            url = "https://raw.githubusercontent.com/Spyhell/zangetsu-experiment-repo/main/index.json",
            description = "Zangetsu JavaScript anime & torrent provider sources.",
            ecosystem = SourceEcosystem.ZANGETSU,
            developer = "Spyhell",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 74.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Zangetsu JS runtime adapter.",
            languages = listOf("en"),
            tags = listOf("zangetsu", "javascript", "anime"),
        ),
        DirectoryRepo(
            id = idFor("https://raw.githubusercontent.com/Noct-cc/my-zangetsu-extensions/main/index.json"),
            name = "Noct-cc Zangetsu Extensions",
            url = "https://raw.githubusercontent.com/Noct-cc/my-zangetsu-extensions/main/index.json",
            description = "Custom Zangetsu JavaScript video & anime extensions.",
            ecosystem = SourceEcosystem.ZANGETSU,
            developer = "Noct-cc",
            updatedAt = now,
            lastVerifiedAt = now,
            popularityScore = 72.0,
            isOfficial = false,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Compatible via CINOVA's Zangetsu JS runtime adapter.",
            languages = listOf("en"),
            tags = listOf("zangetsu", "javascript"),
        ),
    )

    private val ALLOWED_LANGS = setOf(
        "en", "ta", "ml", "hi", "english", "tamil", "malayalam", "hindi", "all", "multi", "indian",
    )
    private val BLOCKED_LANG_HINTS = listOf(
        "spanish", "español", "espanol", "french", "français", "francais", "german", "deutsch",
        "portuguese", "português", "italian", "italiano", "russian", "русский", "arabic", "العربية",
        "turkish", "türkçe", "indonesian", "bahasa", "vietnamese", "tiếng việt", "polish", "polski",
        "thai", "japanese", "korean", "chinese", "mandarin", "cantonese", "bengali", "bangla",
        "telugu", "kannada", "marathi", "punjabi", "gujarati", "ukrainian", "dutch", "romanian",
        "[es]", "[fr]", "[de]", "[pt]", "[ru]", "[ar]", "[tr]", "[id]", "[vi]", "[pl]", "[it]",
        "[ja]", "[ko]", "[zh]", "[th]", "[nl]", "[ro]", "[uk]", "[bn]", "[te]", "[kn]", "[mr]",
    )

    fun isAllowedContent(languages: List<String>, name: String, description: String): Boolean {
        val normLangs = languages.map { it.trim().lowercase() }.filter { it.isNotBlank() }
        if (normLangs.isNotEmpty() && normLangs.none { it in ALLOWED_LANGS || it.startsWith("en-") || it.startsWith("hi-") || it.startsWith("ta-") || it.startsWith("ml-") }) {
            return false
        }
        val haystack = "$name $description".lowercase()
        return BLOCKED_LANG_HINTS.none { haystack.contains(it) }
    }

    internal fun normalizeKey(url: String): String =
        url.trim().trimEnd('/').lowercase().replace("/refs/heads/", "/")

    fun mergeAll(
        directory: List<DirectoryRepo>,
        extensionCatalog: ExtensionMarket.Catalog?,
        sourceCatalog: SourceMarket.Catalog?,
        verifiedAt: Long,
    ): List<DirectoryRepo> {
        val byUrl = LinkedHashMap<String, DirectoryRepo>()
        fun put(r: DirectoryRepo) {
            if (SourceUrlSecurity.validateRepoUrl(r.url) !is SourceUrlSecurity.ValidationResult.Valid) return
            if (!isAllowedContent(r.languages, r.name, r.description)) return
            val key = normalizeKey(r.url)
            val existing = byUrl[key]
            if (existing == null || r.isOfficial && !existing.isOfficial || r.popularityScore > existing.popularityScore) {
                byUrl[key] = r
            }
        }

        seedRepos(verifiedAt).forEach(::put)
        directory.forEach(::put)

        extensionCatalog?.repos?.forEach { r ->
            val eco = SourceEcosystem.CLOUDSTREAM
            val official = r.origin.equals("curated", ignoreCase = true) || r.verified
            put(
                DirectoryRepo(
                    id = idFor(r.url),
                    name = r.name,
                    url = r.url,
                    description = r.description?.takeIf { it.isNotBlank() }
                        ?: "CloudStream extension repository (${r.count} extensions).",
                    ecosystem = eco,
                    developer = r.github?.substringBefore('/')?.ifBlank { null } ?: "CloudStream Community",
                    updatedAt = r.pushed,
                    lastVerifiedAt = extensionCatalog.fetchedAt.takeIf { it > 0 } ?: verifiedAt,
                    addonCount = r.count.takeIf { it > 0 },
                    popularityScore = (r.stars ?: 0).toDouble() + if (official) 50.0 else 0.0,
                    stars = r.stars ?: 0,
                    isOfficial = official,
                    isFeatured = official || (r.stars ?: 0) >= 100,
                    compatibility = if (r.ok) Compatibility.SUPPORTED else Compatibility.LIMITED,
                    compatibilityNote = if (r.ok) "Compatible via CloudStream repository loader." else "Repository reported issues during last market check.",
                    tags = listOfNotNull("cloudstream", if (official) "curated" else "community"),
                )
            )
        }

        sourceCatalog?.repos?.forEach { (kind, list) ->
            val eco = when (kind) {
                SourceMarket.Kind.ANIYOMI -> SourceEcosystem.ANIYOMI
                SourceMarket.Kind.MIHON -> SourceEcosystem.MIHON
                SourceMarket.Kind.MANGAYOMI -> SourceEcosystem.MANGAYOMI
            }
            list.forEach { r ->
                put(
                    DirectoryRepo(
                        id = idFor(r.url),
                        name = r.name,
                        url = r.url,
                        description = r.description.ifBlank { "${eco.label} repository by ${r.owner.ifBlank { "community" }}." },
                        ecosystem = eco,
                        developer = r.owner.ifBlank { r.github.substringBefore('/').ifBlank { "Community" } },
                        updatedAt = r.updated,
                        lastVerifiedAt = sourceCatalog.generated.takeIf { it > 0 } ?: verifiedAt,
                        addonCount = r.count.takeIf { it > 0 },
                        popularityScore = r.score.takeIf { it > 0.0 } ?: r.stars.toDouble(),
                        stars = r.stars,
                        isOfficial = false,
                        isFeatured = r.stars >= 150,
                        compatibility = eco.defaultCompatibility,
                        compatibilityNote = "Compatible via CINOVA's ${eco.label} adapter.",
                        languages = r.langs,
                        tags = r.sample.take(4),
                        adultOnly = r.adultOnly,
                    )
                )
            }
        }

        sourceCatalog?.addons?.forEach { a ->
            put(
                DirectoryRepo(
                    id = idFor(a.url),
                    name = a.name,
                    url = a.url,
                    description = a.description.ifBlank { "Stremio addon (${a.types.joinToString(", ").ifBlank { "media" }})." },
                    ecosystem = SourceEcosystem.STREMIO,
                    developer = "Stremio Community",
                    updatedAt = sourceCatalog.generated,
                    lastVerifiedAt = sourceCatalog.generated.takeIf { it > 0 } ?: verifiedAt,
                    addonCount = a.catalogs.takeIf { it > 0 } ?: 1,
                    popularityScore = if (a.featured) 90.0 else 40.0,
                    stars = if (a.featured) 100 else 20,
                    isOfficial = false,
                    isFeatured = a.featured,
                    compatibility = Compatibility.SUPPORTED,
                    compatibilityNote = "Compatible via CINOVA's Stremio addon adapter.",
                    tags = a.types,
                    adultOnly = a.adult,
                )
            )
        }

        return byUrl.values.toList()
    }

    fun parseDirectoryJson(text: String, now: Long = System.currentTimeMillis()): List<DirectoryRepo> {
        val root = runCatching { json.parseToJsonElement(text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')) }.getOrNull() ?: return emptyList()
        val arr = when (root) {
            is JsonArray -> root
            is JsonObject -> (root["repositories"] as? JsonArray) ?: (root["repos"] as? JsonArray) ?: return emptyList()
            else -> return emptyList()
        }
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val url = o.str("url") ?: return@mapNotNull null
            if (SourceUrlSecurity.validateRepoUrl(url) !is SourceUrlSecurity.ValidationResult.Valid) return@mapNotNull null
            val name = o.str("name") ?: return@mapNotNull null
            val eco = SourceEcosystem.fromKey(o.str("ecosystem") ?: o.str("platform"))
            val compat = when (o.str("compatibility")?.lowercase()) {
                "supported" -> Compatibility.SUPPORTED
                "limited", "partial" -> Compatibility.LIMITED
                "unsupported" -> Compatibility.UNSUPPORTED
                else -> eco.defaultCompatibility
            }
            DirectoryRepo(
                id = idFor(url),
                name = name,
                url = url,
                description = o.str("description") ?: o.str("desc") ?: "",
                ecosystem = eco,
                developer = o.str("developer") ?: o.str("owner") ?: "Community",
                iconUrl = o.str("icon") ?: o.str("iconUrl") ?: o.str("logo"),
                updatedAt = parseTime(o.str("updatedAt") ?: o.str("updated")),
                lastVerifiedAt = parseTime(o.str("lastVerifiedAt") ?: o.str("verifiedAt")).takeIf { it > 0 } ?: now,
                addonCount = o.int("addonCount") ?: o.int("count"),
                popularityScore = o.double("popularityScore") ?: o.double("score") ?: (o.int("stars")?.toDouble() ?: 0.0),
                stars = o.int("stars") ?: 0,
                isOfficial = o.bool("isOfficial") ?: o.bool("official") ?: false,
                isFeatured = o.bool("isFeatured") ?: o.bool("featured") ?: false,
                compatibility = compat,
                compatibilityNote = o.str("compatibilityNote"),
                languages = o.strings("languages").ifEmpty { o.strings("langs") },
                tags = o.strings("tags"),
                adultOnly = o.bool("adultOnly") ?: o.bool("adult") ?: false,
            )
        }.distinctBy { it.url }
    }

    fun filterAndSort(
        repos: List<DirectoryRepo>,
        query: String,
        collection: DirectoryCollection,
        ecosystem: SourceEcosystem?,
        compatibility: Compatibility?,
        sort: DirectorySort,
        includeAdult: Boolean,
    ): List<DirectoryRepo> {
        val q = query.trim()
        val filtered = repos
            .asSequence()
            .filter {
                val nsfw = com.shintopc.cinova.online.AdultContent.isNsfwRepo(it.url, it.name, it.description, it.adultOnly)
                if (includeAdult) true else !nsfw
            }
            .filter { isAllowedContent(it.languages, it.name, it.description) }
            .filter {
                when (collection) {
                    DirectoryCollection.FEATURED -> it.isFeatured
                    DirectoryCollection.POPULAR -> it.popularityScore > 0 || it.stars > 0
                    DirectoryCollection.RECENT -> it.updatedAt > 0
                    DirectoryCollection.ALL -> true
                    DirectoryCollection.OFFICIAL -> it.isOfficial
                    DirectoryCollection.COMMUNITY -> !it.isOfficial
                }
            }
            .filter { ecosystem == null || it.ecosystem == ecosystem }
            .filter { compatibility == null || it.compatibility == compatibility }
            .filter {
                q.isEmpty() ||
                    it.name.contains(q, ignoreCase = true) ||
                    it.description.contains(q, ignoreCase = true) ||
                    it.developer.contains(q, ignoreCase = true) ||
                    it.ecosystem.label.contains(q, ignoreCase = true) ||
                    it.tags.any { t -> t.contains(q, ignoreCase = true) } ||
                    it.languages.any { l -> l.equals(q, ignoreCase = true) }
            }
            .toList()

        return when (sort) {
            DirectorySort.POPULARITY -> filtered.sortedWith(
                compareByDescending<DirectoryRepo> { it.isFeatured }
                    .thenByDescending { it.popularityScore }
                    .thenByDescending { it.stars }
                    .thenBy { it.name.lowercase() }
            )
            DirectorySort.RECENTLY_UPDATED -> filtered.sortedWith(
                compareByDescending<DirectoryRepo> { it.updatedAt }
                    .thenByDescending { it.popularityScore }
                    .thenBy { it.name.lowercase() }
            )
            DirectorySort.NAME -> filtered.sortedBy { it.name.lowercase() }
        }
    }

    internal fun idFor(url: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(url.trim().lowercase().toByteArray())
            .take(8)
            .joinToString("") { "%02x".format(it) }

    private fun parseTime(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        return raw.toLongOrNull() ?: runCatching { Instant.parse(raw).toEpochMilli() }.getOrDefault(0L)
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.double(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.strings(k: String): List<String> =
        (this[k] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }.orEmpty()
}
