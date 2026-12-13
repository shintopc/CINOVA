/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online

import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import com.lagradost.cloudstream3.TvType
import com.shintopc.cinova.profiles.Profiles
import java.text.Normalizer
import kotlin.math.abs

/**
 * Identity of the title & episode being resolved across providers.
 * Preserved for the entire duration of a single playback resolution session.
 */
data class TitleIdentity(
    val originApi: String,
    val title: String,
    val originalTitle: String? = null,
    val alternativeTitles: List<String> = emptyList(),
    val year: Int? = null,
    val kind: OnlineKind,
    val type: String,
    val imdbId: String? = null,
    val tmdbId: Int? = null,
    val malId: Int? = null,
    val aniListId: Int? = null,
    val version: String = "",
    val season: Int? = null,
    val episode: Int? = null,
    val episodeName: String? = null,
    val isEpisodic: Boolean = false,
    val isAdult: Boolean = false,
) {
    val allTitles: List<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        buildList {
            add(title)
            originalTitle?.takeIf { it.isNotBlank() }?.let(::add)
            alternativeTitles.filter { it.isNotBlank() }.forEach(::add)
        }.distinct()
    }

    companion object {
        fun from(
            detail: OnlineDetail,
            version: String = "",
            episode: OnlineEpisode? = null,
            originalTitle: String? = null,
            alternativeTitles: List<String> = emptyList(),
        ): TitleIdentity {
            val episodic = episode != null || (detail.episodes.values.any { it.isNotEmpty() } && detail.playData == null)
            val inferredYear = detail.year ?: UniversalTitleMatcher.extractYear(detail.name)
            return TitleIdentity(
                originApi = detail.api,
                title = detail.name,
                originalTitle = originalTitle,
                alternativeTitles = alternativeTitles,
                year = inferredYear,
                kind = detail.kind,
                type = detail.type,
                imdbId = detail.imdbId?.takeIf { it.isNotBlank() },
                tmdbId = detail.tmdbId,
                malId = detail.malId,
                aniListId = detail.aniListId,
                version = version,
                season = episode?.season,
                episode = episode?.episode,
                episodeName = episode?.name,
                isEpisodic = episodic,
                isAdult = AdultContent.isAdult(detail.api, detail.type),
            )
        }
    }
}

/**
 * Strict cross-provider title, identifier, media-type, year, and episode matcher.
 * Rejects uncertain or conflicting matches rather than returning wrong sources.
 */
object UniversalTitleMatcher {
    internal const val MIN_MATCH_SCORE = 85

    private val BRACKETS_RX = Regex("""[\[(（【{][^\]\)）】}]*[\])）】}]""")
    private val BRACKET_YEAR_RX = Regex("""[\[(（【{]\s*(19\d{2}|20\d{2})\s*[\])）】}]""")
    private val TRAILING_YEAR_RX = Regex("""(?<![0-9])(19\d{2}|20\d{2})\s*$""")
    private val NOISE_RX = Regex(
        """\b(""" +
            """2160p|1080p|720p|480p|360p|4k|uhd|fhd|hd|hdr10|hdr|10bit|x26[45]|h\.?26[45]|hevc|avc|""" +
            """web[ ._-]?dl|web[ ._-]?rip|webrip|hdrip|brrip|bluray|blu[ ._-]?ray|dvdrip|hdtc|hdcam|camrip|hdts|pre[ ._-]?dvd|""" +
            """dual[ ._-]?audio|multi[ ._-]?audio|hindi[ ._-]?dubbed|dubbed|dub|subbed|sub|esubs?|msubs?|""" +
            """full[ ._-]?movie|watch[ ._-]?online|free[ ._-]?download|complete|season\s*\d+""" +
            """)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val DIACRITICS_RX = Regex("""\p{Mn}+""")
    private val NON_WORD_RX = Regex("""[^\p{L}\p{N}]+""")
    private val LEADING_ARTICLE_RX = Regex("""^(the|a|an)\s+""")

    fun extractYear(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val bracketed = BRACKET_YEAR_RX.findAll(raw).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
        if (bracketed != null && bracketed in 1900..2035) return bracketed
        val stripped = BRACKETS_RX.replace(raw, " ").trim()
        val trailing = TRAILING_YEAR_RX.find(stripped)
        if (trailing != null) {
            val prefix = stripped.substring(0, trailing.range.first).trim()
            val y = trailing.groupValues[1].toIntOrNull()
            // Only treat a trailing bare year as release year when there is a real title before it.
            if (prefix.isNotEmpty() && y != null && y in 1900..2035) return y
        }
        return null
    }

    /** Clean search query string (keeps letters/digits/spaces, strips trailing year/noise brackets). */
    fun searchQueries(identity: TitleIdentity): List<String> =
        identity.allTitles
            .map { cleanQuery(it) }
            .filter { it.isNotBlank() }
            .distinct()

    internal fun cleanQuery(raw: String): String {
        val noBrackets = BRACKETS_RX.replace(raw, " ")
        val noNoise = NOISE_RX.replace(noBrackets, " ")
        val noTrailingYear = TRAILING_YEAR_RX.replace(noNoise, " ").trim().takeIf { it.isNotEmpty() } ?: noNoise.trim()
        return buildString {
            for (c in noTrailingYear) append(if (c.isLetterOrDigit()) c else ' ')
        }.trim().split(' ').filter { it.isNotEmpty() }.take(8).joinToString(" ")
    }

    /**
     * Produces normalized title forms for matching:
     * first without brackets/noise, second also without a trailing release year (if non-empty).
     */
    internal fun normalizedForms(raw: String): List<String> {
        val noBrackets = BRACKETS_RX.replace(raw, " ")
        val noNoise = NOISE_RX.replace(noBrackets, " ")
        val formA = normalizePlain(noNoise)
        val noTrailingYear = TRAILING_YEAR_RX.replace(noNoise, " ").trim()
        val formB = if (noTrailingYear.isNotEmpty()) normalizePlain(noTrailingYear) else ""
        return listOf(formA, formB).filter { it.isNotEmpty() }.distinct()
    }

    internal fun normalizePlain(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(DIACRITICS_RX, "")
            .lowercase()
            .replace(NON_WORD_RX, " ")
            .trim()

    /** Checks whether [api] supports the requested media type of [identity]. */
    fun isProviderCompatible(api: MainAPI, identity: TitleIdentity): Boolean {
        if (api.name == identity.originApi) return true
        val types = runCatching { api.supportedTypes }.getOrDefault(emptySet())
        if (types.isEmpty() || TvType.Others in types) return true
        if (identity.kind == OnlineKind.LIVE || identity.type.equals("Live", ignoreCase = true)) {
            return TvType.Live in types
        }
        if (identity.kind == OnlineKind.ANIME) {
            return if (identity.isEpisodic) {
                types.any { it == TvType.Anime || it == TvType.OVA || it == TvType.TvSeries || it == TvType.Cartoon }
            } else {
                types.any { it == TvType.AnimeMovie || it == TvType.Movie || it == TvType.Anime || it == TvType.OVA }
            }
        }
        if (!identity.isEpisodic && (identity.kind == OnlineKind.MOVIE || identity.type.equals("Movie", true) || identity.type.equals("Anime movie", true) || identity.type.equals("Documentary", true))) {
            return types.any { it == TvType.Movie || it == TvType.AnimeMovie || it == TvType.Documentary }
        }
        if (identity.isEpisodic || identity.kind == OnlineKind.SERIES) {
            return types.any { it == TvType.TvSeries || it == TvType.AsianDrama || it == TvType.Cartoon || it == TvType.Anime || it == TvType.OVA || it == TvType.Documentary }
        }
        return types.any {
            it == TvType.Movie || it == TvType.TvSeries || it == TvType.Anime || it == TvType.AnimeMovie ||
                it == TvType.AsianDrama || it == TvType.Cartoon || it == TvType.Documentary || it == TvType.OVA
        }
    }

    /** Rejects incompatible media types on search results (e.g. Movie vs Series). */
    fun isSearchTypeCompatible(identity: TitleIdentity, type: TvType?): Boolean {
        if (type == null || type == TvType.Others) return true
        if (type == TvType.Audio || type == TvType.AudioBook || type == TvType.Music || type == TvType.Podcast || type == TvType.Torrent) {
            return identity.type.equals(type.name, ignoreCase = true)
        }
        if (identity.kind == OnlineKind.LIVE || identity.type.equals("Live", ignoreCase = true)) {
            return type == TvType.Live
        }
        if (identity.kind == OnlineKind.ANIME) {
            return if (identity.isEpisodic) {
                type == TvType.Anime || type == TvType.OVA || type == TvType.TvSeries || type == TvType.Cartoon
            } else {
                type == TvType.AnimeMovie || type == TvType.Movie || type == TvType.Anime || type == TvType.OVA
            }
        }
        return if (!identity.isEpisodic && identity.kind == OnlineKind.MOVIE) {
            type == TvType.Movie || type == TvType.AnimeMovie || type == TvType.Documentary
        } else {
            type == TvType.TvSeries || type == TvType.AsianDrama || type == TvType.Cartoon || type == TvType.Anime || type == TvType.OVA || type == TvType.Documentary
        }
    }

    /** Rejects incompatible media types on loaded detail responses. */
    fun isDetailTypeCompatible(identity: TitleIdentity, loaded: OnlineDetail): Boolean {
        if (loaded.unsupportedReason != null) return false
        if (identity.kind == OnlineKind.LIVE) return loaded.kind == OnlineKind.LIVE && !loaded.playData.isNullOrBlank()
        if (loaded.kind == OnlineKind.LIVE) return false
        val hasEpisodes = loaded.episodes.values.any { it.isNotEmpty() }
        val hasPlayData = !loaded.playData.isNullOrBlank()
        if (identity.isEpisodic) {
            // A series/episodic anime must actually expose episodes on the target provider.
            return hasEpisodes
        }
        // A movie must expose playData (or at most a single movie-like entry), not a multi-episode series.
        return hasPlayData
    }

    /** Scores normalized title similarity strictly (0..100). Returns < MIN_MATCH_SCORE for unrelated or sequel titles. */
    fun scoreTitleMatch(identity: TitleIdentity, candidateTitle: String): Int {
        val candidateForms = normalizedForms(candidateTitle)
        if (candidateForms.isEmpty()) return 0
        var best = 0
        for (targetTitle in identity.allTitles) {
            val targetForms = normalizedForms(targetTitle)
            for (t in targetForms) {
                for (c in candidateForms) {
                    val s = scoreNormalizedPair(t, c)
                    if (s > best) best = s
                }
            }
        }
        return best
    }

    private fun scoreNormalizedPair(t: String, c: String): Int {
        if (t.isEmpty() || c.isEmpty()) return 0
        if (t == c) return 100
        val tNoArt = LEADING_ARTICLE_RX.replace(t, "")
        val cNoArt = LEADING_ARTICLE_RX.replace(c, "")
        if (tNoArt.isNotEmpty() && tNoArt == cNoArt) return 96
        val tCompact = t.replace(" ", "")
        val cCompact = c.replace(" ", "")
        if (tCompact.length >= 4 && tCompact == cCompact) return 92
        val tNoArtCompact = tNoArt.replace(" ", "")
        val cNoArtCompact = cNoArt.replace(" ", "")
        if (tNoArtCompact.length >= 4 && tNoArtCompact == cNoArtCompact) return 90
        return 0
    }

    internal fun yearOfSearchResponse(r: SearchResponse): Int? = when (r) {
        is MovieSearchResponse -> r.year
        is TvSeriesSearchResponse -> r.year
        is AnimeSearchResponse -> r.year
        else -> null
    } ?: extractYear(r.name)

    /**
     * Filters and ranks search candidates from a provider.
     * Rejects adult-restricted items, meta-catalog (`catalog:`) items, wrong media types,
     * mismatched years (> 1 year difference), and low-confidence title matches.
     */
    fun rankSearchCandidates(
        identity: TitleIdentity,
        results: List<SearchResponse>,
        providerApi: String,
        adultOn: Boolean,
        adultPrivate: Boolean,
        contentMode: Profiles.ContentMode,
    ): List<SearchResponse> {
        return results.asSequence()
            .filter { r -> r.name.isNotBlank() && r.url.isNotBlank() }
            // Never recursively trigger CINOVA's own meta-catalog sweep from UniversalSourceResolver.
            .filter { r -> !r.url.contains("catalog:") }
            .filter { r ->
                AdultContent.allowItem(
                    api = providerApi,
                    title = r.name,
                    type = r.type?.name,
                    feed = false,
                    adultOn = adultOn,
                    adultPrivate = adultPrivate,
                    mode = contentMode,
                )
            }
            .filter { r ->
                identity.isAdult || (r.type != TvType.NSFW && !AdultContent.hasAdultKeyword(r.name))
            }
            .filter { r -> isSearchTypeCompatible(identity, r.type) }
            .mapNotNull { r ->
                val titleScore = scoreTitleMatch(identity, r.name)
                if (titleScore < MIN_MATCH_SCORE) return@mapNotNull null
                val candYear = yearOfSearchResponse(r)
                if (identity.year != null && candYear != null && abs(identity.year - candYear) > 1) {
                    return@mapNotNull null
                }
                val yearBonus = when {
                    identity.year != null && candYear == identity.year -> 10
                    identity.year != null && candYear != null -> 2
                    else -> 0
                }
                r to (titleScore + yearBonus)
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .distinctBy { it.url }
            .toList()
    }

    /**
     * Validates a provider's loaded [OnlineDetail] against [identity].
     * External IDs (IMDb, TMDB, MAL, AniList) take priority when available on both sides.
     */
    fun validateLoadedDetail(identity: TitleIdentity, loaded: OnlineDetail): Boolean {
        if (!isDetailTypeCompatible(identity, loaded)) return false

        // 1. Authoritative external identifiers (reject on mismatch, confirm on match).
        var idConfirmed = false
        if (!identity.imdbId.isNullOrBlank() && !loaded.imdbId.isNullOrBlank()) {
            if (!identity.imdbId.equals(loaded.imdbId, ignoreCase = true)) return false
            idConfirmed = true
        }
        if (identity.tmdbId != null && loaded.tmdbId != null) {
            if (identity.tmdbId != loaded.tmdbId) return false
            idConfirmed = true
        }
        if (identity.malId != null && loaded.malId != null) {
            if (identity.malId != loaded.malId) return false
            idConfirmed = true
        }
        if (identity.aniListId != null && loaded.aniListId != null) {
            if (identity.aniListId != loaded.aniListId) return false
            idConfirmed = true
        }

        val loadedYear = loaded.year ?: extractYear(loaded.name)
        if (!idConfirmed && identity.year != null && loadedYear != null && abs(identity.year - loadedYear) > 1) {
            return false
        }
        if (!idConfirmed && scoreTitleMatch(identity, loaded.name) < MIN_MATCH_SCORE) {
            return false
        }
        return true
    }

    /**
     * Extracts provider-specific playback `data` from [loaded] for [identity].
     * Never assumes episode indices match across providers; matches by season + episode number (or name).
     */
    fun selectPlaybackData(identity: TitleIdentity, loaded: OnlineDetail): String? {
        if (!identity.isEpisodic) {
            return loaded.playData?.takeIf { it.isNotBlank() }
        }
        val candidateLists = selectVersionEpisodeLists(identity.version, loaded.episodes)
        if (candidateLists.isEmpty()) return null
        val targetEp = OnlineEpisode(
            data = "",
            name = identity.episodeName,
            season = identity.season,
            episode = identity.episode,
            posterUrl = null,
            description = null,
            runtimeMin = null,
        )
        for (list in candidateLists) {
            val match = findEpisodeMatch(targetEp, list)
            if (match != null && match.data.isNotBlank()) return match.data
        }
        return null
    }

    /**
     * Picks episode lists compatible with the requested [targetVersion] ("Sub", "Dub", "").
     * Preserves language/version-specific playback when providers separate Sub and Dub.
     */
    internal fun selectVersionEpisodeLists(
        targetVersion: String,
        episodes: Map<String, List<OnlineEpisode>>,
    ): List<List<OnlineEpisode>> {
        val nonEmpty = episodes.filterValues { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) return emptyList()
        val wantDub = targetVersion.contains("dub", ignoreCase = true)
        val wantSub = targetVersion.contains("sub", ignoreCase = true)

        if (!wantDub && !wantSub) {
            val preferred = nonEmpty[targetVersion]
            return if (preferred != null) listOf(preferred) + nonEmpty.filterKeys { it != targetVersion }.values
            else nonEmpty.values.toList()
        }

        val exact = nonEmpty.filterKeys { it.equals(targetVersion, ignoreCase = true) }.values
        val sameKind = nonEmpty.filterKeys { k ->
            if (wantDub) k.contains("dub", ignoreCase = true)
            else k.contains("sub", ignoreCase = true)
        }.values
        val neutral = nonEmpty.filterKeys { k ->
            k.isBlank() || k.equals("Original", ignoreCase = true) || k.equals("Default", ignoreCase = true)
        }.values

        return (exact + sameKind + neutral).distinct()
    }

    /**
     * Cross-provider episode matcher: matches by exact (season, episode), treating null season as 1
     * only when target season is also null/1; falls back to normalized episode title when needed.
     */
    internal fun findEpisodeMatch(target: OnlineEpisode, candidates: List<OnlineEpisode>): OnlineEpisode? {
        if (candidates.isEmpty()) return null
        val targetSeason = target.season ?: 1
        val targetNumber = target.episode

        if (targetNumber != null) {
            // Exact season + episode match (null season == 1 when target is season 1).
            val exact = candidates.firstOrNull { c ->
                c.episode == targetNumber && (c.season ?: 1) == targetSeason
            }
            if (exact != null) return exact

            // Single unseasoned match only when target is Season 1 (or unspecified).
            if (target.season == null || target.season == 1) {
                val byNum = candidates.filter { it.episode == targetNumber && it.season == null }
                if (byNum.size == 1) return byNum.first()
            }
        }

        // Fallback to normalized episode title when episode number is absent or differently numbered.
        val key = EpisodeMatcher.normalize(target.name)
        if (key.length >= 3) {
            val byName = candidates.firstOrNull { c ->
                (c.season == null || target.season == null || c.season == target.season) &&
                    EpisodeMatcher.normalize(c.name) == key
            }
            if (byName != null) return byName
        }
        return null
    }
}
