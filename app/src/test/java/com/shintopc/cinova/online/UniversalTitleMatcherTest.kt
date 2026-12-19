/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online

import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.shintopc.cinova.profiles.Profiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UniversalTitleMatcherTest {

    private fun fakeApi(name: String, types: Set<TvType> = setOf(TvType.Movie, TvType.TvSeries)) = object : MainAPI() {
        override var name = name
        override val supportedTypes = types
    }

    private val helperApi = fakeApi("Helper")

    private fun movieRes(name: String, url: String, type: TvType = TvType.Movie, year: Int? = null) =
        with(helperApi) { newMovieSearchResponse(name, url, type, fix = false) { this.year = year } }

    private fun tvRes(name: String, url: String, type: TvType = TvType.TvSeries, year: Int? = null) =
        with(helperApi) { newTvSeriesSearchResponse(name, url, type, fix = false) { this.year = year } }

    private fun movieDetail(
        api: String = "Origin",
        name: String = "Dune",
        year: Int? = 2021,
        imdbId: String? = "tt1160419",
        tmdbId: Int? = 438631,
    ) = OnlineDetail(
        api = api,
        url = "https://origin.example/dune",
        name = name,
        kind = OnlineKind.MOVIE,
        type = "Movie",
        posterUrl = null,
        backgroundUrl = null,
        posterHeaders = emptyMap(),
        plot = null,
        year = year,
        tags = emptyList(),
        durationMin = 155,
        score = null,
        contentRating = null,
        playData = "play:dune",
        episodes = emptyMap(),
        seasonNames = emptyMap(),
        recommendations = emptyList(),
        imdbId = imdbId,
        tmdbId = tmdbId,
    )

    private fun seriesDetail(
        api: String = "Origin",
        name: String = "Attack on Titan",
        kind: OnlineKind = OnlineKind.ANIME,
        type: String = "Anime",
        year: Int? = 2013,
        episodes: Map<String, List<OnlineEpisode>> = emptyMap(),
    ) = OnlineDetail(
        api = api,
        url = "https://origin.example/aot",
        name = name,
        kind = kind,
        type = type,
        posterUrl = null,
        backgroundUrl = null,
        posterHeaders = emptyMap(),
        plot = null,
        year = year,
        tags = emptyList(),
        durationMin = 24,
        score = null,
        contentRating = null,
        playData = null,
        episodes = episodes,
        seasonNames = emptyMap(),
        recommendations = emptyList(),
    )

    @Test
    fun rejectsRemakeWithDifferentYearAndSequelsWithExtraWords() {
        val identity = TitleIdentity.from(movieDetail(name = "Dune", year = 2021))
        val results = listOf(
            movieRes("Dune", "https://p.example/dune-1984", TvType.Movie, year = 1984),
            movieRes("Dune: Part Two", "https://p.example/dune-2", TvType.Movie, year = 2024),
            movieRes("Dune (2021) [1080p WEB-DL]", "https://p.example/dune-2021", TvType.Movie),
        )
        val ranked = UniversalTitleMatcher.rankSearchCandidates(
            identity, results, "OtherProvider", adultOn = false, adultPrivate = false, contentMode = Profiles.ContentMode.STANDARD,
        )
        assertEquals(listOf("https://p.example/dune-2021"), ranked.map { it.url })
    }

    @Test
    fun rejectsSeriesResultsWhenResolvingMovieAndViceVersa() {
        val movieId = TitleIdentity.from(movieDetail(name = "Fargo", year = 1996, imdbId = null, tmdbId = null))
        val movieCandidates = listOf(
            tvRes("Fargo", "https://p.example/fargo-tv", TvType.TvSeries, year = 2014),
            tvRes("Fargo", "https://p.example/fargo-tv-noyear", TvType.TvSeries),
            movieRes("Fargo", "https://p.example/fargo-film", TvType.Movie, year = 1996),
        )
        val matchedMovie = UniversalTitleMatcher.rankSearchCandidates(
            movieId, movieCandidates, "P", adultOn = false, adultPrivate = false, contentMode = Profiles.ContentMode.STANDARD,
        )
        assertEquals(listOf("https://p.example/fargo-film"), matchedMovie.map { it.url })

        val seriesId = TitleIdentity.from(
            seriesDetail(
                name = "Fargo",
                kind = OnlineKind.SERIES,
                type = "TV series",
                year = 2014,
                episodes = mapOf("" to listOf(OnlineEpisode("e1", "Ep 1", 1, 1, null, null, null))),
            ),
            episode = OnlineEpisode("e1", "Ep 1", 1, 1, null, null, null),
        )
        val matchedSeries = UniversalTitleMatcher.rankSearchCandidates(
            seriesId, movieCandidates, "P", adultOn = false, adultPrivate = false, contentMode = Profiles.ContentMode.STANDARD,
        )
        assertEquals("https://p.example/fargo-tv", matchedSeries.first().url)
        assertFalse(matchedSeries.any { it.url == "https://p.example/fargo-film" })
    }

    @Test
    fun externalIdsConfirmLocalizedTitleAndRejectMismatchedId() {
        val identity = TitleIdentity.from(
            movieDetail(name = "Spirited Away", year = 2001, imdbId = "tt0245429", tmdbId = 129),
        )
        val localizedMatch = movieDetail(
            api = "JPProvider",
            name = "Sen to Chihiro no Kamikakushi",
            year = 2001,
            imdbId = "tt0245429",
            tmdbId = 129,
        )
        assertTrue(UniversalTitleMatcher.validateLoadedDetail(identity, localizedMatch))

        val wrongMovieSameTitle = movieDetail(
            api = "Other",
            name = "Spirited Away",
            year = 2001,
            imdbId = "tt9999999",
            tmdbId = 999999,
        )
        assertFalse(UniversalTitleMatcher.validateLoadedDetail(identity, wrongMovieSameTitle))
    }

    @Test
    fun matchesOriginalAndAlternativeTitles() {
        val identity = TitleIdentity.from(
            movieDetail(name = "Money Heist", year = 2017, imdbId = null, tmdbId = null),
            originalTitle = "La Casa de Papel",
            alternativeTitles = listOf("The Paper House"),
        )
        val queries = UniversalTitleMatcher.searchQueries(identity)
        assertTrue("Money Heist" in queries)
        assertTrue("La Casa de Papel" in queries)

        val candidate = movieRes("La Casa de Papel (2017)", "https://es.example/lcdp", TvType.Movie)
        val ranked = UniversalTitleMatcher.rankSearchCandidates(
            identity, listOf(candidate), "ES", adultOn = false, adultPrivate = false, contentMode = Profiles.ContentMode.STANDARD,
        )
        assertEquals(1, ranked.size)
    }

    @Test
    fun rejectsNumericTitleFalseStrippingLike1917() {
        val identity = TitleIdentity.from(movieDetail(name = "1917", year = 2019, imdbId = null, tmdbId = null))
        assertEquals(listOf("1917"), UniversalTitleMatcher.searchQueries(identity))
        val good = movieRes("1917 (2019)", "https://p.example/1917", TvType.Movie)
        val wrongYear = movieRes("1917", "https://p.example/1917-old", TvType.Movie, year = 1968)
        val ranked = UniversalTitleMatcher.rankSearchCandidates(
            identity, listOf(wrongYear, good), "P", adultOn = false, adultPrivate = false, contentMode = Profiles.ContentMode.STANDARD,
        )
        assertEquals(listOf("https://p.example/1917"), ranked.map { it.url })
    }

    @Test
    fun matchesSeriesEpisodeBySeasonAndNumberNeverByListIndex() {
        val targetEp = OnlineEpisode("origin:s2e3", "Hero Returns", season = 2, episode = 3, null, null, null)
        val identity = TitleIdentity.from(
            seriesDetail(
                name = "My Show",
                kind = OnlineKind.SERIES,
                type = "TV series",
                episodes = mapOf("" to listOf(targetEp)),
            ),
            version = "",
            episode = targetEp,
        )
        // Other provider lists episodes in reverse order and skips episode 2!
        val otherLoaded = seriesDetail(
            api = "Other",
            name = "My Show",
            kind = OnlineKind.SERIES,
            type = "TV series",
            episodes = mapOf(
                "" to listOf(
                    OnlineEpisode("other:s2e4", "Ep 4", 2, 4, null, null, null),
                    OnlineEpisode("other:s2e3", "Hero Returns", 2, 3, null, null, null),
                    OnlineEpisode("other:s1e3", "S1 Ep 3", 1, 3, null, null, null),
                ),
            ),
        )
        assertEquals("other:s2e3", UniversalTitleMatcher.selectPlaybackData(identity, otherLoaded))

        // Provider with only Season 1 must NOT match Season 2 Episode 3!
        val onlySeason1 = seriesDetail(
            api = "Other",
            name = "My Show",
            kind = OnlineKind.SERIES,
            type = "TV series",
            episodes = mapOf("" to listOf(OnlineEpisode("other:ep3", "Ep 3", null, 3, null, null, null))),
        )
        assertNull(UniversalTitleMatcher.selectPlaybackData(identity, onlySeason1))
    }

    @Test
    fun preservesAnimeSubAndDubVersionSelection() {
        val targetEp = OnlineEpisode("origin:dub:5", "Episode 5", season = 1, episode = 5, null, null, null)
        val identity = TitleIdentity.from(
            seriesDetail(name = "Anime X", episodes = mapOf("Dub" to listOf(targetEp))),
            version = "Dub",
            episode = targetEp,
        )
        val loadedWithBoth = seriesDetail(
            api = "OtherAnime",
            name = "Anime X",
            episodes = mapOf(
                "Sub" to listOf(OnlineEpisode("sub:5", "Ep 5", 1, 5, null, null, null)),
                "Dub" to listOf(OnlineEpisode("dub:5", "Ep 5", 1, 5, null, null, null)),
            ),
        )
        assertEquals("dub:5", UniversalTitleMatcher.selectPlaybackData(identity, loadedWithBoth))

        // If user chose Dub and provider only has Sub, do not substitute Sub silently.
        val loadedSubOnly = seriesDetail(
            api = "SubOnly",
            name = "Anime X",
            episodes = mapOf("Sub" to listOf(OnlineEpisode("sub:5", "Ep 5", 1, 5, null, null, null))),
        )
        assertNull(UniversalTitleMatcher.selectPlaybackData(identity, loadedSubOnly))
    }

    @Test
    fun excludesCatalogMetaUrlsAndRespectsProviderCompatibility() {
        val movieId = TitleIdentity.from(movieDetail(name = "Inception", year = 2010))
        assertTrue(UniversalTitleMatcher.isProviderCompatible(fakeApi("MovieSite", setOf(TvType.Movie)), movieId))
        assertFalse(UniversalTitleMatcher.isProviderCompatible(fakeApi("AnimeOnly", setOf(TvType.Anime)), movieId))
        assertFalse(UniversalTitleMatcher.isProviderCompatible(fakeApi("LiveOnly", setOf(TvType.Live)), movieId))

        val catalogItem = movieRes("Inception", "catalog:movie:27205", TvType.Movie, year = 2010)
        val realItem = movieRes("Inception", "https://site.example/inception", TvType.Movie, year = 2010)
        val ranked = UniversalTitleMatcher.rankSearchCandidates(
            movieId, listOf(catalogItem, realItem), "P", adultOn = false, adultPrivate = false, contentMode = Profiles.ContentMode.STANDARD,
        )
        assertEquals(listOf("https://site.example/inception"), ranked.map { it.url })
    }
}
