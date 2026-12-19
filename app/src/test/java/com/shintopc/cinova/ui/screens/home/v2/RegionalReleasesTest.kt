package com.shintopc.cinova.ui.screens.home.v2

import com.shintopc.cinova.profiles.Profiles
import com.shintopc.cinova.ui.theme.AccentTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionalReleasesTest {

    @Test
    fun profileAllowsType_respectsAnimeMoviesAndSeriesToggles() {
        val noAnime = Profiles.Profile("1", "Test", AccentTone.GOLD, allowAnime = false, allowMovies = true, allowSeries = true)
        assertFalse(noAnime.allowsType("Anime"))
        assertFalse(noAnime.allowsType("Anime movie"))
        assertTrue(noAnime.allowsType("Movie"))
        assertTrue(noAnime.allowsType("TV series"))

        val moviesOnly = Profiles.Profile("2", "Movies", AccentTone.GOLD, allowAnime = false, allowMovies = true, allowSeries = false)
        assertTrue(moviesOnly.allowsType("Movie"))
        assertFalse(moviesOnly.allowsType("TV series"))
        assertFalse(moviesOnly.allowsType("Asian drama"))
    }

    @Test
    fun detectLanguage_matchesProviderLangAndRowKeywords() {
        assertEquals(RegionalLang.MALAYALAM, RegionalReleases.detectLanguage("ml", null, "Any Movie"))
        assertEquals(RegionalLang.TAMIL, RegionalReleases.detectLanguage("ta", null, "Any Movie"))
        assertEquals(RegionalLang.MALAYALAM, RegionalReleases.detectLanguage("en", "Latest Malayalam", "Aavesham"))
        assertEquals(RegionalLang.TAMIL, RegionalReleases.detectLanguage("en", "Kollywood Hits", "Amaran"))
        assertNull(RegionalReleases.detectLanguage("en", "Hollywood Latest", "Dune"))
    }

    @Test
    fun merge_filtersByLanguageAndDeduplicatesNormalizedTitles() {
        val ext = listOf(
            RegionalReleaseItem("ext_1", "Manjummel Boys", RegionalLang.MALAYALAM, null),
            RegionalReleaseItem("ext_2", "Maharaja", RegionalLang.TAMIL, null),
        )
        val disc = listOf(
            RegionalReleaseItem("tmdb_1", "Manjummel Boys!", RegionalLang.MALAYALAM, null),
            RegionalReleaseItem("tmdb_2", "Kishkindha Kaandam", RegionalLang.MALAYALAM, null),
            RegionalReleaseItem("tmdb_3", "Amaran", RegionalLang.TAMIL, null),
        )

        val all = RegionalReleases.merge(ext, disc, RegionalLang.ALL)
        assertEquals(4, all.size)

        val mlOnly = RegionalReleases.merge(ext, disc, RegionalLang.MALAYALAM)
        assertEquals(listOf("Manjummel Boys", "Kishkindha Kaandam"), mlOnly.map { it.title })

        val taOnly = RegionalReleases.merge(ext, disc, RegionalLang.TAMIL)
        assertEquals(listOf("Maharaja", "Amaran"), taOnly.map { it.title })
    }
}
