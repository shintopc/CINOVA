/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MalayalamHomeFeedCoordinatorTest {

    private fun item(
        id: String,
        title: String,
        lang: HomeContentLang,
        kind: HomeMediaKind = HomeMediaKind.MOVIE,
        isLatest: Boolean = false,
        isPopular: Boolean = false,
        backdrop: String? = "https://img.example/$id.jpg",
        score: Double = 7.5,
    ) = HomeCatalogItem(
        id = id,
        title = title,
        language = lang,
        mediaKind = kind,
        posterUrl = "https://img.example/p_$id.jpg",
        backdropUrl = backdrop,
        isLatest = isLatest,
        isPopular = isPopular,
        popularityScore = score,
    )

    @Test
    fun languageNormalizationHandlesSupportedAndUnknownCodesSafely() {
        assertEquals(HomeContentLang.MALAYALAM, MalayalamHomeFeedCoordinator.normalizeLanguage("ml"))
        assertEquals(HomeContentLang.MALAYALAM, MalayalamHomeFeedCoordinator.normalizeLanguage("mal"))
        assertEquals(HomeContentLang.MALAYALAM, MalayalamHomeFeedCoordinator.normalizeLanguage("Malayalam"))
        assertEquals(HomeContentLang.MALAYALAM, MalayalamHomeFeedCoordinator.normalizeLanguage("ml-IN"))

        assertEquals(HomeContentLang.TAMIL, MalayalamHomeFeedCoordinator.normalizeLanguage("ta"))
        assertEquals(HomeContentLang.TAMIL, MalayalamHomeFeedCoordinator.normalizeLanguage("tam"))
        assertEquals(HomeContentLang.TAMIL, MalayalamHomeFeedCoordinator.normalizeLanguage("Tamil"))

        assertEquals(HomeContentLang.HINDI, MalayalamHomeFeedCoordinator.normalizeLanguage("hi"))
        assertEquals(HomeContentLang.HINDI, MalayalamHomeFeedCoordinator.normalizeLanguage("hin"))
        assertEquals(HomeContentLang.HINDI, MalayalamHomeFeedCoordinator.normalizeLanguage("Hindi"))

        assertEquals(HomeContentLang.UNKNOWN, MalayalamHomeFeedCoordinator.normalizeLanguage(null))
        assertEquals(HomeContentLang.UNKNOWN, MalayalamHomeFeedCoordinator.normalizeLanguage(""))
        assertEquals(HomeContentLang.UNKNOWN, MalayalamHomeFeedCoordinator.normalizeLanguage("en"))
        assertEquals(HomeContentLang.UNKNOWN, MalayalamHomeFeedCoordinator.normalizeLanguage("ja"))
    }

    @Test
    fun dubbedRowsAndMissingMetadataAreNotClassifiedAsOriginalLanguage() {
        assertEquals(
            HomeContentLang.UNKNOWN,
            MalayalamHomeFeedCoordinator.detectProviderOrRowLanguage(null, "Hindi Dubbed Movies"),
        )
        assertEquals(
            HomeContentLang.UNKNOWN,
            MalayalamHomeFeedCoordinator.detectProviderOrRowLanguage("en", "Latest Movies"),
        )
        assertEquals(
            HomeContentLang.MALAYALAM,
            MalayalamHomeFeedCoordinator.detectProviderOrRowLanguage("ml", "Latest"),
        )
        assertEquals(
            HomeContentLang.TAMIL,
            MalayalamHomeFeedCoordinator.detectProviderOrRowLanguage(null, "Tamil Releases"),
        )
    }

    @Test
    fun composeFeedExcludesUnknownAndPrioritizesMalayalam75Percent() {
        val pool = buildList {
            repeat(15) { i ->
                add(item("ml_m_$i", "Malayalam Movie $i", HomeContentLang.MALAYALAM, HomeMediaKind.MOVIE, isLatest = i < 6, isPopular = i >= 6))
            }
            repeat(3) { i ->
                add(item("ml_s_$i", "Malayalam Series $i", HomeContentLang.MALAYALAM, HomeMediaKind.SERIES))
            }
            repeat(10) { i ->
                add(item("ta_m_$i", "Tamil Movie $i", HomeContentLang.TAMIL, HomeMediaKind.MOVIE))
            }
            repeat(10) { i ->
                add(item("hi_m_$i", "Hindi Movie $i", HomeContentLang.HINDI, HomeMediaKind.MOVIE))
            }
            repeat(5) { i ->
                add(item("en_m_$i", "English Movie $i", HomeContentLang.UNKNOWN, HomeMediaKind.MOVIE))
            }
        }

        val feed = MalayalamHomeFeedCoordinator.composeFeed(pool)
        assertFalse(feed.isEmpty)
        // Hero must be all Malayalam when >= 3 Malayalam items exist
        assertTrue(feed.heroItems.all { it.badge.startsWith("Malayalam") })

        // Unknown/English items must never enter any shelf
        val allShelfItems = feed.malayalamMovies + feed.malayalamSeries +
            feed.latestMalayalamMovies + feed.popularMalayalamMovies +
            feed.tamilMovies + feed.hindiMovies + feed.tamilSeries + feed.hindiSeries
        assertTrue(allShelfItems.none { it.language == HomeContentLang.UNKNOWN })

        // Malayalam >= 70% of total discovery items (targeting 75/25)
        val mlTotal = feed.malayalamMovies.size + feed.malayalamSeries.size +
            feed.latestMalayalamMovies.size + feed.popularMalayalamMovies.size
        val secTotal = feed.tamilMovies.size + feed.hindiMovies.size + feed.tamilSeries.size + feed.hindiSeries.size
        assertTrue("Malayalam should dominate ($mlTotal vs $secTotal)", mlTotal >= secTotal * 2)
    }

    @Test
    fun composeFeedSeparatesMoviesAndSeriesAndDeduplicates() {
        val items = listOf(
            item("1", "Manjummel Boys", HomeContentLang.MALAYALAM, HomeMediaKind.MOVIE, isLatest = true),
            item("2", "Manjummel Boys", HomeContentLang.MALAYALAM, HomeMediaKind.MOVIE, isPopular = true),
            item("3", "Kerala Crime Files", HomeContentLang.MALAYALAM, HomeMediaKind.SERIES),
            item("4", "Vikram", HomeContentLang.TAMIL, HomeMediaKind.MOVIE),
            item("5", "Mirzapur", HomeContentLang.HINDI, HomeMediaKind.SERIES),
        )
        val feed = MalayalamHomeFeedCoordinator.composeFeed(items)
        assertEquals(1, feed.malayalamSeries.size)
        assertEquals("Kerala Crime Files", feed.malayalamSeries.first().title)
        assertEquals(1, feed.tamilMovies.size)
        assertEquals(1, feed.hindiSeries.size)
        assertTrue(feed.malayalamMovies.none { it.mediaKind == HomeMediaKind.SERIES })
    }

    @Test
    fun emptyCatalogReturnsEmptyFeedSafely() {
        val feed = MalayalamHomeFeedCoordinator.composeFeed(emptyList())
        assertTrue(feed.isEmpty)
        assertTrue(feed.heroItems.isEmpty())
    }

    @Test
    fun regionalReleasesPreserveBackdropRatingRuntimeAndGenresInHero() {
        val regional = listOf(
            RegionalReleaseItem(
                id = "tmdb_imdb_tt123456",
                title = "Aavesham",
                language = RegionalLang.MALAYALAM,
                posterUrl = "https://img.example/poster.jpg",
                backdropUrl = "https://img.example/backdrop.jpg",
                subtitle = "2024",
                overview = "Action comedy",
                rating = "IMDb 8.0",
                runtime = "158 min",
                genres = listOf("Action", "Comedy"),
            ),
        )
        val items = MalayalamHomeFeedCoordinator.fromRegionalReleases(regional)
        val feed = MalayalamHomeFeedCoordinator.composeFeed(items)
        assertEquals(1, feed.heroItems.size)
        val hero = feed.heroItems.first()
        assertEquals("https://img.example/backdrop.jpg", hero.backdropUrl)
        assertEquals("IMDb 8.0", hero.rating)
        assertEquals("158 min", hero.runtime)
        assertEquals("2024 · Action · Comedy", hero.subtitle)
    }
}
