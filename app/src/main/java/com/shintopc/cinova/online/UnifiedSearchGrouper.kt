/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online

import kotlin.math.abs

/**
 * Canonical media category for cross-provider search grouping.
 * Accepts both [OnlineRepository.typeLabel] values ("TV series", "Anime movie", "Asian drama")
 * and raw CloudStream TvType names ("TvSeries", "AnimeMovie", "AsianDrama").
 */
enum class MediaBucket {
    MOVIE,
    ANIME_MOVIE,
    SERIES,
    ANIME_SERIES,
    LIVE,
    UNKNOWN;

    /** Whether two buckets represent compatible media kinds for merging. */
    fun isCompatibleWith(other: MediaBucket): Boolean {
        if (this == other) return true
        if (this == LIVE || other == LIVE) return false
        if (this == UNKNOWN || other == UNKNOWN) return true
        return (this == MOVIE && other == ANIME_MOVIE) ||
            (this == ANIME_MOVIE && other == MOVIE) ||
            (this == SERIES && other == ANIME_SERIES) ||
            (this == ANIME_SERIES && other == SERIES)
    }

    /** Coarse compatibility family used for remake-ambiguity detection and group IDs. */
    fun familyKey(): String = when (this) {
        MOVIE, ANIME_MOVIE -> "MOVIE"
        SERIES, ANIME_SERIES -> "SERIES"
        LIVE -> "LIVE"
        UNKNOWN -> "UNKNOWN"
    }

    companion object {
        private val MEDIA_SEP_RX = Regex("""[\s_-]+""")

        fun fromType(raw: String?): MediaBucket {
            val normalized = raw?.trim()?.lowercase()?.replace(MEDIA_SEP_RX, "").orEmpty()
            return when (normalized) {
                "movie", "documentary" -> MOVIE
                "animemovie" -> ANIME_MOVIE
                "tvseries", "asiandrama", "cartoon", "series" -> SERIES
                "anime", "ova" -> ANIME_SERIES
                "live", "livestream" -> LIVE
                else -> UNKNOWN
            }
        }
    }
}

/** Confidence tier assigned to a [UnifiedTitleGroup]. */
enum class MatchConfidence(val rank: Int) {
    /** Authoritative external ID match (IMDb/TMDB/MAL/AniList) with zero conflicting IDs. */
    EXACT_ID(3),

    /** Exact normalized title + compatible media bucket + compatible known year (±1). */
    TITLE_YEAR_TYPE(2),

    /** Exact normalized title + compatible media bucket with one/both years missing and no remake ambiguity. */
    TITLE_TYPE_ONLY(1),

    /** Not merged (single item or rejected match). */
    NO_MATCH(0),
}

/** Optional external IDs supplied for a search item (extensible for future metadata enrichment). */
data class ExternalIds(
    val imdbId: String? = null,
    val tmdbId: Int? = null,
    val malId: Int? = null,
    val aniListId: Int? = null,
) {
    fun isEmpty(): Boolean =
        imdbId.isNullOrBlank() && tmdbId == null && malId == null && aniListId == null

    /**
     * Returns `true` if at least one shared ID matches and zero shared IDs conflict;
     * `false` if any shared ID conflicts; `null` if no IDs overlap.
     */
    fun compareWith(other: ExternalIds): Boolean? {
        var matched = false
        if (!imdbId.isNullOrBlank() && !other.imdbId.isNullOrBlank()) {
            if (!imdbId.equals(other.imdbId, ignoreCase = true)) return false
            matched = true
        }
        if (tmdbId != null && other.tmdbId != null) {
            if (tmdbId != other.tmdbId) return false
            matched = true
        }
        if (malId != null && other.malId != null) {
            if (malId != other.malId) return false
            matched = true
        }
        if (aniListId != null && other.aniListId != null) {
            if (aniListId != other.aniListId) return false
            matched = true
        }
        return if (matched) true else null
    }

    fun stableIdKey(): String? = when {
        !imdbId.isNullOrBlank() -> "id:imdb:${imdbId.lowercase()}"
        tmdbId != null -> "id:tmdb:$tmdbId"
        malId != null -> "id:mal:$malId"
        aniListId != null -> "id:al:$aniListId"
        else -> null
    }
}

/** One unified search result representing a single title across one or more providers. */
data class UnifiedTitleGroup(
    val groupId: String,
    val primary: OnlineItem,
    val variants: List<OnlineItem>,
    val confidence: MatchConfidence,
) {
    /** Number of distinct providers offering this title. */
    val sourceCount: Int
        get() = variants.map { it.api }.distinct().size
}

/**
 * Pure, deterministic cross-provider search grouper.
 *
 * Designed to run on `Dispatchers.Default` over the complete accumulated output of [SearchRanker.rank]
 * so grouping is 100% independent of provider arrival order and safe against remake ambiguities.
 */
object UnifiedSearchGrouper {

    private val BRACKETS_RX = Regex("""[\[(（【{][^\]\)）】}]*[\])）】}]""")
    private val SEASON_WORD_RX = Regex("""\bseason\s*(\d{1,2})\b""", RegexOption.IGNORE_CASE)
    private val SEASON_SHORT_RX = Regex("""\bs0?(\d{1,2})\b(?!\s*e\d)""", RegexOption.IGNORE_CASE)
    private val SEASON_ORDINAL_RX = Regex("""\b(\d{1,2})(?:st|nd|rd|th)\s+season\b""", RegexOption.IGNORE_CASE)
    private val TRAILING_YEAR_RX = Regex("""(?<![0-9])(19\d{2}|20\d{2})\s*$""")
    private val LEADING_ARTICLE_RX = Regex("""^(the|a|an)\s+""")

    /**
     * Conservative release-noise regex: intentionally does NOT strip standalone "sub", "dub", "hd",
     * "complete", or "season \d+" so real title words (e.g. "The Sub") and seasons remain intact.
     */
    private val SAFE_NOISE_RX = Regex(
        """\b(""" +
            """2160p|1080p|720p|480p|360p|uhd|fhd|hdr10|hdr|10bit|x26[45]|h\.?26[45]|hevc|avc|""" +
            """web[ ._-]?dl|web[ ._-]?rip|webrip|hdrip|brrip|bluray|blu[ ._-]?ray|dvdrip|hdtc|hdcam|camrip|hdts|pre[ ._-]?dvd|""" +
            """dual[ ._-]?audio|multi[ ._-]?audio|hindi[ ._-]?dubbed|full[ ._-]?movie|watch[ ._-]?online|free[ ._-]?download""" +
            """)\b""",
        RegexOption.IGNORE_CASE,
    )

    data class ParsedEntry(
        val item: OnlineItem,
        val searchScore: Int,
        val normalizedUrl: String,
        val canonicalTitle: String,
        val articleStripped: String,
        val compact: String,
        val year: Int?,
        val season: Int?,
        val bucket: MediaBucket,
        val externalIds: ExternalIds,
    )

    /** Normalizes a URL only for intra-provider duplicate detection (never discards distinct paths/queries). */
    fun normalizeUrl(url: String): String {
        var u = url.trim().substringBefore('#')
        while (u.endsWith("/") && u.length > 8) u = u.dropLast(1)
        if (u.startsWith("http://", ignoreCase = true)) {
            u = "https://" + u.substring(7)
        }
        return u
    }

    /** Extracts explicit season number from a title without modifying bare movie titles. */
    fun extractSeason(raw: String): Int? {
        SEASON_WORD_RX.find(raw)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..99 }?.let { return it }
        SEASON_ORDINAL_RX.find(raw)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..99 }?.let { return it }
        SEASON_SHORT_RX.find(raw)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..99 }?.let { return it }
        return null
    }

    fun parse(
        ranked: SearchRanker.Ranked,
        externalIds: ExternalIds = ExternalIds(),
    ): ParsedEntry {
        val item = ranked.item
        val rawName = item.name.trim()
        val year = item.year ?: UniversalTitleMatcher.extractYear(rawName)
        val season = extractSeason(rawName)

        val noBrackets = BRACKETS_RX.replace(rawName, " ")
        val noNoise = SAFE_NOISE_RX.replace(noBrackets, " ")
        val strippedYear = TRAILING_YEAR_RX.replace(noNoise, " ").trim().takeIf { it.isNotEmpty() } ?: noNoise.trim()
        val canonical = UniversalTitleMatcher.normalizePlain(strippedYear)
            .ifEmpty { UniversalTitleMatcher.normalizePlain(rawName) }
        val noArticle = LEADING_ARTICLE_RX.replace(canonical, "").trim().ifEmpty { canonical }
        val compact = noArticle.replace(" ", "")

        return ParsedEntry(
            item = item,
            searchScore = ranked.score,
            normalizedUrl = normalizeUrl(item.url),
            canonicalTitle = canonical,
            articleStripped = noArticle,
            compact = compact,
            year = year,
            season = season,
            bucket = MediaBucket.fromType(item.type),
            externalIds = externalIds,
        )
    }

    /** Checks whether two parsed entries share an exact normalized title (strict; never fuzzy). */
    fun titlesMatch(a: ParsedEntry, b: ParsedEntry): Boolean {
        if (a.canonicalTitle.isEmpty() || b.canonicalTitle.isEmpty()) return false
        if (a.canonicalTitle == b.canonicalTitle) return true
        if (a.articleStripped.isNotEmpty() && a.articleStripped == b.articleStripped) return true
        return a.compact.length >= 4 && a.compact == b.compact
    }

    private fun titleIdentityKey(e: ParsedEntry): String {
        val base = if (e.compact.length >= 4) e.compact else e.articleStripped
        return "$base|s:${e.season ?: 0}|b:${e.bucket.familyKey()}"
    }

    private class MutableCluster(
        val entries: MutableList<ParsedEntry>,
        var bestConfidence: MatchConfidence = MatchConfidence.NO_MATCH,
    ) {
        val apis: MutableSet<String> = entries.mapTo(HashSet()) { it.item.api }
        val knownYears: MutableSet<Int> = entries.mapNotNullTo(HashSet()) { it.year }
        val ids: MutableList<ExternalIds> = entries.mapNotNullTo(ArrayList()) { it.externalIds.takeUnless { id -> id.isEmpty() } }

        fun hasApi(api: String): Boolean = api in apis

        fun matchAgainst(candidate: ParsedEntry, hasRemakeAmbiguity: Boolean): MatchConfidence {
            // Never collapse distinct URLs from the same provider into one card.
            if (hasApi(candidate.item.api)) return MatchConfidence.NO_MATCH

            // Check external IDs first across every member that has IDs.
            var idMatched = false
            if (!candidate.externalIds.isEmpty()) {
                for (existingId in ids) {
                    when (candidate.externalIds.compareWith(existingId)) {
                        false -> return MatchConfidence.NO_MATCH // Hard reject on any conflicting ID.
                        true -> idMatched = true
                        null -> Unit
                    }
                }
            }
            if (idMatched) return MatchConfidence.EXACT_ID

            val rep = entries.first()
            // Hard refusal: incompatible media buckets.
            if (!rep.bucket.isCompatibleWith(candidate.bucket)) return MatchConfidence.NO_MATCH
            // Hard refusal: different explicit season numbers.
            if (rep.season != candidate.season) return MatchConfidence.NO_MATCH
            // Strict title match only (no fuzzy similarity merging).
            if (!titlesMatch(rep, candidate)) return MatchConfidence.NO_MATCH

            // Year checks.
            val candYear = candidate.year
            if (candYear != null && knownYears.isNotEmpty()) {
                // Reject if candidate conflicts with ANY known year in this cluster by > 1 year.
                if (knownYears.any { abs(it - candYear) > 1 }) return MatchConfidence.NO_MATCH
                return MatchConfidence.TITLE_YEAR_TYPE
            }

            // One or both sides lack a release year:
            // If UNKNOWN bucket is paired with a known bucket and year is missing, keep separate.
            if (rep.bucket == MediaBucket.UNKNOWN || candidate.bucket == MediaBucket.UNKNOWN) {
                if (rep.bucket != candidate.bucket) return MatchConfidence.NO_MATCH
            }
            // Refuse to attach a yearless result when multiple distinct remake years exist.
            if (hasRemakeAmbiguity) return MatchConfidence.NO_MATCH
            return MatchConfidence.TITLE_TYPE_ONLY
        }

        fun add(entry: ParsedEntry, confidence: MatchConfidence) {
            entries.add(entry)
            apis.add(entry.item.api)
            entry.year?.let { knownYears.add(it) }
            if (!entry.externalIds.isEmpty()) ids.add(entry.externalIds)
            if (confidence.rank > bestConfidence.rank) bestConfidence = confidence
        }
    }

    /**
     * Deterministically groups ranked search results into [UnifiedTitleGroup]s.
     *
     * Output is invariant to provider response order because entries are canonically sorted
     * before clustering and clusters are re-ordered by their best variant's relevance score.
     */
    fun group(
        ranked: List<SearchRanker.Ranked>,
        sourceOrder: List<String> = emptyList(),
        pinnedNames: List<String> = emptyList(),
        speedStats: (String) -> ExtensionSpeed.Stat? = { ExtensionSpeed.stat("search|$it") },
        externalIdsByKey: Map<String, ExternalIds> = emptyMap(),
    ): List<UnifiedTitleGroup> {
        if (ranked.isEmpty()) return emptyList()

        val sourceRank = sourceOrder.withIndex().associate { it.value to it.index }
        val pinRank = pinnedNames.withIndex().associate { it.value to it.index }

        // 1. Parse and deduplicate exact same-provider normalized URLs only.
        val seenProviderUrls = HashSet<String>()
        val parsed = ArrayList<ParsedEntry>(ranked.size)
        for (r in ranked) {
            val entry = parse(r, externalIdsByKey[r.item.key] ?: ExternalIds())
            val dedupeKey = "${entry.item.api}|${entry.normalizedUrl}"
            if (seenProviderUrls.add(dedupeKey)) {
                parsed.add(entry)
            }
        }

        // 2. Detect remake ambiguity: titles sharing the same normalized key across >= 2 distinct years (> 1 yr apart).
        val yearsByTitleKey = HashMap<String, MutableSet<Int>>()
        for (e in parsed) {
            if (e.year != null) {
                yearsByTitleKey.getOrPut(titleIdentityKey(e)) { HashSet() }.add(e.year)
            }
        }
        fun isAmbiguousRemake(e: ParsedEntry): Boolean {
            val years = yearsByTitleKey[titleIdentityKey(e)] ?: return false
            if (years.size < 2) return false
            val min = years.min()
            val max = years.max()
            return (max - min) > 1
        }

        // 3. Canonical sort so clustering is 100% independent of provider arrival order:
        //    entries WITH external IDs and known years seed clusters before yearless entries.
        val orderedForClustering = parsed.sortedWith(
            compareByDescending<ParsedEntry> { !it.externalIds.isEmpty() }
                .thenByDescending { it.year != null }
                .thenBy { it.year ?: Int.MAX_VALUE }
                .thenBy { it.canonicalTitle }
                .thenBy { it.season ?: 0 }
                .thenBy { it.bucket.ordinal }
                .thenBy { sourceRank[it.item.api] ?: Int.MAX_VALUE }
                .thenBy { it.item.api }
                .thenBy { it.normalizedUrl },
        )

        // 4. Cluster entries deterministically using indexed lookup buckets (O(N) amortized instead of O(N^2)).
        val clusters = ArrayList<MutableCluster>()
        val clustersByTitleBucket = HashMap<String, MutableList<MutableCluster>>()
        val clustersByIdKey = HashMap<String, MutableList<MutableCluster>>()

        fun indexKeyFor(e: ParsedEntry): String {
            val base = if (e.compact.length >= 4) e.compact else e.articleStripped
            return "$base|s:${e.season ?: 0}"
        }

        fun indexCluster(c: MutableCluster, e: ParsedEntry) {
            val tList = clustersByTitleBucket.getOrPut(indexKeyFor(e)) { ArrayList(2) }
            if (c !in tList) tList.add(c)
            if (!e.externalIds.isEmpty()) {
                e.externalIds.imdbId?.takeIf { it.isNotBlank() }?.let {
                    val l = clustersByIdKey.getOrPut("imdb:${it.lowercase()}") { ArrayList(2) }
                    if (c !in l) l.add(c)
                }
                e.externalIds.tmdbId?.let {
                    val l = clustersByIdKey.getOrPut("tmdb:$it") { ArrayList(2) }
                    if (c !in l) l.add(c)
                }
                e.externalIds.malId?.let {
                    val l = clustersByIdKey.getOrPut("mal:$it") { ArrayList(2) }
                    if (c !in l) l.add(c)
                }
                e.externalIds.aniListId?.let {
                    val l = clustersByIdKey.getOrPut("al:$it") { ArrayList(2) }
                    if (c !in l) l.add(c)
                }
            }
        }

        for (entry in orderedForClustering) {
            val ambiguous = isAmbiguousRemake(entry)
            var bestCluster: MutableCluster? = null
            var bestConf = MatchConfidence.NO_MATCH

            // Fast path: check clusters sharing any external ID first.
            if (!entry.externalIds.isEmpty()) {
                val idCandidates = LinkedHashSet<MutableCluster>()
                entry.externalIds.imdbId?.takeIf { it.isNotBlank() }?.let {
                    clustersByIdKey["imdb:${it.lowercase()}"]?.let(idCandidates::addAll)
                }
                entry.externalIds.tmdbId?.let {
                    clustersByIdKey["tmdb:$it"]?.let(idCandidates::addAll)
                }
                entry.externalIds.malId?.let {
                    clustersByIdKey["mal:$it"]?.let(idCandidates::addAll)
                }
                entry.externalIds.aniListId?.let {
                    clustersByIdKey["al:$it"]?.let(idCandidates::addAll)
                }
                for (c in idCandidates) {
                    val conf = c.matchAgainst(entry, ambiguous)
                    if (conf.rank > bestConf.rank) {
                        bestConf = conf
                        bestCluster = c
                        if (bestConf == MatchConfidence.EXACT_ID) break
                    }
                }
            }

            // Title/season bucket lookup (avoids scanning unrelated titles).
            if (bestConf != MatchConfidence.EXACT_ID) {
                val titleCandidates = clustersByTitleBucket[indexKeyFor(entry)]
                if (titleCandidates != null) {
                    for (c in titleCandidates) {
                        val conf = c.matchAgainst(entry, ambiguous)
                        if (conf.rank > bestConf.rank) {
                            bestConf = conf
                            bestCluster = c
                            if (bestConf == MatchConfidence.EXACT_ID) break
                        }
                    }
                }
            }

            if (bestCluster != null && bestConf != MatchConfidence.NO_MATCH) {
                bestCluster.add(entry, bestConf)
                indexCluster(bestCluster, entry)
            } else {
                val created = MutableCluster(mutableListOf(entry))
                clusters.add(created)
                indexCluster(created, entry)
            }
        }

        // 5. Rank variants inside each cluster & build stable group IDs.
        val variantComparator = compareBy<ParsedEntry>(
            { pinRank[it.item.api] ?: Int.MAX_VALUE },
            { -it.searchScore },
            { speedStats(it.item.api)?.fails ?: 0 },
            { speedStats(it.item.api)?.avgMs ?: (Long.MAX_VALUE / 2) },
            { sourceRank[it.item.api] ?: Int.MAX_VALUE },
            { it.item.api },
            { it.normalizedUrl },
        )

        val usedIds = HashSet<String>(clusters.size * 2)
        val groups = clusters.map { cluster ->
            val sortedEntries = cluster.entries.sortedWith(variantComparator)
            val primaryEntry = sortedEntries.first()
            val baseId = computeGroupId(cluster, primaryEntry, sortedEntries.size)
            val groupId = ensureUniqueId(baseId, primaryEntry.item.key, usedIds)
            val confidence = if (sortedEntries.size == 1) MatchConfidence.NO_MATCH else cluster.bestConfidence
            UnifiedTitleGroup(
                groupId = groupId,
                primary = primaryEntry.item,
                variants = sortedEntries.map { it.item },
                confidence = confidence,
            )
        }

        // 6. Order groups for display by best search score, then source count, then source order.
        val scoreByKey = parsed.associate { it.item.key to it.searchScore }
        return groups.sortedWith(
            compareByDescending<UnifiedTitleGroup> { g -> g.variants.maxOfOrNull { scoreByKey[it.key] ?: 0 } ?: 0 }
                .thenBy { pinRank[it.primary.api] ?: Int.MAX_VALUE }
                .thenBy { sourceRank[it.primary.api] ?: Int.MAX_VALUE }
                .thenByDescending { it.sourceCount }
                .thenBy { it.groupId },
        )
    }

    private fun computeGroupId(
        cluster: MutableCluster,
        primary: ParsedEntry,
        size: Int,
    ): String {
        val idKey = cluster.ids.firstNotNullOfOrNull { it.stableIdKey() }
        if (idKey != null) return idKey
        val titlePart = if (primary.compact.length >= 4) primary.compact else primary.articleStripped
        val yearPart = cluster.knownYears.minOrNull()?.toString() ?: "ny"
        val seasonPart = primary.season?.toString() ?: "ns"
        val bucketPart = primary.bucket.familyKey()
        // Include api|url suffix only when isolated as a single unmerged item with potential ambiguity,
        // keeping multi-source merged groups stable regardless of which provider arrives first.
        return if (size == 1 && primary.year == null) {
            "t:$titlePart|$yearPart|$seasonPart|$bucketPart|${primary.item.key}"
        } else {
            "t:$titlePart|$yearPart|$seasonPart|$bucketPart"
        }
    }

    /** Guarantees every emitted [UnifiedTitleGroup.groupId] is unique (prevents Compose LazyGrid duplicate-key crashes). */
    internal fun ensureUniqueId(baseId: String, itemKey: String, usedIds: MutableSet<String>): String {
        if (usedIds.add(baseId)) return baseId
        val withKey = "$baseId|$itemKey"
        if (usedIds.add(withKey)) return withKey
        var n = 2
        while (!usedIds.add("$withKey#$n")) n++
        return "$withKey#$n"
    }
}

/**
 * Lightweight bounded in-memory lookup store mapping `OnlineItem.key` ("api|url") to its [UnifiedTitleGroup],
 * plus one-shot manual-selection markers for explicit picks from Search's Quick Source Picker.
 *
 * Keeps the existing `OnlineDetailScreen(api, url)` navigation route completely unchanged so
 * bookmarks, history, recommendations, widgets, and deep links require zero modifications.
 */
object UnifiedSearchMemory {
    private const val MAX_ITEM_KEYS = 600
    private const val MAX_MANUAL_PICKS = 64

    private val lock = Any()
    private val byItemKey = object : LinkedHashMap<String, UnifiedTitleGroup>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, UnifiedTitleGroup>?): Boolean =
            size > MAX_ITEM_KEYS
    }
    private val manualPicks = object : LinkedHashMap<String, Boolean>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean =
            size > MAX_MANUAL_PICKS
    }

    fun put(groups: List<UnifiedTitleGroup>) {
        synchronized(lock) {
            for (g in groups) {
                // Only multi-variant groups need lookup entries in Details.
                if (g.variants.size <= 1) continue
                for (v in g.variants) {
                    byItemKey[v.key] = g
                }
            }
        }
    }

    fun groupFor(api: String, url: String): UnifiedTitleGroup? =
        synchronized(lock) { byItemKey["$api|$url"] }

    /** Records that the user explicitly picked `(api, url)` from Search's quick source picker. */
    fun markManualPick(api: String, url: String) {
        synchronized(lock) {
            manualPicks["$api|$url"] = true
        }
    }

    /** Consumes and returns true once if `(api, url)` came from an explicit quick-picker choice. */
    fun consumeManualPick(api: String, url: String): Boolean =
        synchronized(lock) { manualPicks.remove("$api|$url") == true }

    fun clear() {
        synchronized(lock) {
            byItemKey.clear()
            manualPicks.clear()
        }
    }
}
