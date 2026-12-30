/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online

import com.shintopc.cinova.cache.OnlineCodec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedSearchGrouperTest {

    private fun ranked(
        name: String,
        api: String,
        url: String = "https://$api.example/${name.hashCode()}",
        type: String? = "Movie",
        year: Int? = null,
        score: Int = 100,
    ) = SearchRanker.Ranked(
        item = OnlineItem(
            name = name,
            url = url,
            api = api,
            posterUrl = "https://$api.example/poster.jpg",
            type = type,
            year = year,
        ),
        score = score,
        alsoOn = 0,
    )

    @Test
    fun identicalMovieFromTwoProvidersMerges() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("Dune (2021) [1080p WEB-DL]", "ProvA", type = "Movie"),
                ranked("Dune", "ProvB", type = "Movie", year = 2021),
            ),
            sourceOrder = listOf("ProvA", "ProvB"),
            speedStats = { null },
        )
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].sourceCount)
        assertEquals(MatchConfidence.TITLE_YEAR_TYPE, groups[0].confidence)
        assertEquals(setOf("ProvA", "ProvB"), groups[0].variants.map { it.api }.toSet())
    }

    @Test
    fun identicalMovieFromThreeProvidersMerges() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("Inception", "A", type = "Movie", year = 2010),
                ranked("The Inception (2010)", "B", type = "Movie"),
                ranked("Inception (2010) [Bluray]", "C", type = "Movie"),
            ),
            sourceOrder = listOf("A", "B", "C"),
            speedStats = { null },
        )
        assertEquals(1, groups.size)
        assertEquals(3, groups[0].sourceCount)
        assertEquals(3, groups[0].variants.size)
    }

    @Test
    fun differentReleaseYearsStaySeparate() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("Dune", "A", type = "Movie", year = 1984),
                ranked("Dune", "B", type = "Movie", year = 2021),
            ),
            speedStats = { null },
        )
        assertEquals(2, groups.size)
    }

    @Test
    fun remakeMissingYearAmbiguityRefusesToMerge() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("The Lion King", "A", type = "Movie", year = 1994),
                ranked("The Lion King", "B", type = "Movie", year = 2019),
                ranked("The Lion King", "C", type = "Movie", year = null),
            ),
            speedStats = { null },
        )
        assertEquals(3, groups.size)
    }

    @Test
    fun movieAndTvSeriesWithLabelFormatStaySeparate() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("Shogun", "A", type = "Movie", year = 2024),
                ranked("Shogun", "B", type = "TV series", year = 2024),
            ),
            speedStats = { null },
        )
        assertEquals(2, groups.size)
    }

    @Test
    fun movieAndAnimeMovieMerge() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("Suzume", "A", type = "Movie", year = 2022),
                ranked("Suzume", "B", type = "Anime movie", year = 2022),
            ),
            speedStats = { null },
        )
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].sourceCount)
        assertEquals(MatchConfidence.TITLE_YEAR_TYPE, groups[0].confidence)
    }

    @Test
    fun asianDramaNormalizesToSeriesBucketAndDoesNotMergeWithMovie() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("Signal", "A", type = "Asian drama", year = 2016),
                ranked("Signal", "B", type = "TV series", year = 2016),
                ranked("Signal", "C", type = "Movie", year = 2016),
            ),
            speedStats = { null },
        )
        assertEquals(2, groups.size)
        assertTrue(groups.any { it.sourceCount == 2 })
        assertTrue(groups.any { it.sourceCount == 1 && it.primary.api == "C" })
    }

    @Test
    fun differentSeasonsNeverMerge() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("Attack on Titan Season 2", "A", type = "Anime"),
                ranked("Attack on Titan Season 3", "B", type = "Anime"),
            ),
            speedStats = { null },
        )
        assertEquals(2, groups.size)
    }

    @Test
    fun diacriticsNormalizeAndMerge() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("Pokémon", "A", type = "Anime movie", year = 2020),
                ranked("Pokemon", "B", type = "Anime movie", year = 2020),
            ),
            speedStats = { null },
        )
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].sourceCount)
    }

    @Test
    fun numericTitle1917Preserved() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("1917", "A", type = "Movie", year = 2019),
                ranked("1917 (2019)", "B", type = "Movie"),
                ranked("1917", "C", type = "Movie", year = 1968),
            ),
            speedStats = { null },
        )
        assertEquals(2, groups.size)
        assertTrue(groups.any { it.sourceCount == 2 })
        assertTrue(groups.any { it.sourceCount == 1 && it.primary.api == "C" })
    }

    @Test
    fun numericTitle2001Preserved() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("2001", "A", type = "Movie", year = 2001),
                ranked("2001", "B", type = "Movie", year = 2010),
            ),
            speedStats = { null },
        )
        assertEquals(2, groups.size)
    }

    @Test
    fun standaloneSubWordIsPreserved() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("The Sub", "A", type = "Movie", year = 2017),
                ranked("The", "B", type = "Movie", year = 2017),
            ),
            speedStats = { null },
        )
        assertEquals(2, groups.size)
    }

    @Test
    fun conflictingExternalIdsPreventMerge() {
        val a = ranked("Avatar", "A", type = "Movie", year = 2009)
        val b = ranked("Avatar", "B", type = "Movie", year = 2009)
        val groups = UnifiedSearchGrouper.group(
            listOf(a, b),
            externalIdsByKey = mapOf(
                a.item.key to ExternalIds(imdbId = "tt0499549"),
                b.item.key to ExternalIds(imdbId = "tt9999999"),
            ),
            speedStats = { null },
        )
        assertEquals(2, groups.size)
    }

    @Test
    fun matchingExternalIdsMergeLocalizedTitles() {
        val a = ranked("Spirited Away", "A", type = "Anime movie", year = 2001)
        val b = ranked("Sen to Chihiro no Kamikakushi", "B", type = "Anime movie", year = 2001)
        val groups = UnifiedSearchGrouper.group(
            listOf(a, b),
            externalIdsByKey = mapOf(
                a.item.key to ExternalIds(imdbId = "tt0245429"),
                b.item.key to ExternalIds(imdbId = "tt0245429"),
            ),
            speedStats = { null },
        )
        assertEquals(1, groups.size)
        assertEquals(MatchConfidence.EXACT_ID, groups[0].confidence)
        assertEquals(2, groups[0].sourceCount)
    }

    @Test
    fun sameProviderDifferentUrlsStaySeparate() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("Dune", "A", url = "https://a.example/dune-1", type = "Movie", year = 2021),
                ranked("Dune", "A", url = "https://a.example/dune-2", type = "Movie", year = 2021),
            ),
            speedStats = { null },
        )
        assertEquals(2, groups.size)
        assertEquals(2, groups.map { it.groupId }.toSet().size)
    }

    @Test
    fun duplicateTitleSameProviderKnownYearProducesUniqueGroupIds() {
        // Reproduces real device crash: IllegalArgumentException: Key "t:cosmicsamson|2026|ns|MOVIE" was already used.
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("Cosmic Samson", "ProvA", url = "https://a.example/cosmic-samson-1", type = "Movie", year = 2026),
                ranked("Cosmic Samson", "ProvA", url = "https://a.example/cosmic-samson-2", type = "Movie", year = 2026),
                ranked("Cosmic Samson", "ProvB", url = "https://b.example/cosmic-samson", type = "Movie", year = 2026),
            ),
            speedStats = { null },
        )
        assertEquals(2, groups.size)
        assertEquals(groups.size, groups.map { it.groupId }.toSet().size)
    }

    @Test
    fun sameProviderDuplicateNormalizedUrlCollapses() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("Dune", "A", url = "http://a.example/dune/", type = "Movie", year = 2021),
                ranked("Dune", "A", url = "https://a.example/dune", type = "Movie", year = 2021),
            ),
            speedStats = { null },
        )
        assertEquals(1, groups.size)
        assertEquals(1, groups[0].variants.size)
    }

    @Test
    fun differentLocalizedTitlesWithoutExternalIdsStaySeparate() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("Spirited Away", "A", type = "Anime movie", year = 2001),
                ranked("Sen to Chihiro no Kamikakushi", "B", type = "Anime movie", year = 2001),
            ),
            speedStats = { null },
        )
        assertEquals(2, groups.size)
    }

    @Test
    fun similarUnrelatedTitlesStaySeparate() {
        val groups = UnifiedSearchGrouper.group(
            listOf(
                ranked("Dune", "A", type = "Movie", year = 2021),
                ranked("Dune: Part Two", "B", type = "Movie", year = 2024),
                ranked("Dune: Prophecy", "C", type = "TV series", year = 2024),
            ),
            speedStats = { null },
        )
        assertEquals(3, groups.size)
    }

    @Test
    fun groupingIsDeterministicRegardlessOfArrivalOrder() {
        val a = ranked("Dune", "A", type = "Movie", year = 2021)
        val b = ranked("Dune (2021)", "B", type = "Movie")
        val c = ranked("Dune", "C", type = "Movie", year = 1984)
        val d = ranked("Dune", "D", type = "Movie", year = null)
        val order = listOf("A", "B", "C", "D")

        val g1 = UnifiedSearchGrouper.group(listOf(a, b, c, d), sourceOrder = order, speedStats = { null })
        val g2 = UnifiedSearchGrouper.group(listOf(d, c, b, a), sourceOrder = order, speedStats = { null })

        assertEquals(g1.map { it.groupId }, g2.map { it.groupId })
        assertEquals(g1.map { it.primary.key }, g2.map { it.primary.key })
        assertEquals(g1.map { it.variants.map { v -> v.key } }, g2.map { it.variants.map { v -> v.key } })
    }

    @Test
    fun progressiveUpdatesAndProviderRemoval() {
        val p1 = ranked("Interstellar", "A", type = "Movie", year = 2014)
        val p2 = ranked("Interstellar (2014)", "B", type = "Movie")
        val other = ranked("Arrival", "C", type = "Movie", year = 2016)

        val step1 = UnifiedSearchGrouper.group(listOf(p1), sourceOrder = listOf("A", "B", "C"), speedStats = { null })
        assertEquals(1, step1.size)
        assertEquals(1, step1[0].sourceCount)

        val step2 = UnifiedSearchGrouper.group(listOf(p1, p2, other), sourceOrder = listOf("A", "B", "C"), speedStats = { null })
        assertEquals(2, step2.size)
        val interstellarStep2 = step2.first { it.primary.name.startsWith("Interstellar") }
        assertEquals(step1[0].groupId, interstellarStep2.groupId)
        assertEquals(2, interstellarStep2.sourceCount)

        // Provider A dropped -> B becomes primary with same groupId.
        val step3 = UnifiedSearchGrouper.group(listOf(p2, other), sourceOrder = listOf("A", "B", "C"), speedStats = { null })
        val interstellarStep3 = step3.first { it.primary.name.startsWith("Interstellar") }
        assertEquals(interstellarStep2.groupId, interstellarStep3.groupId)
        assertEquals("B", interstellarStep3.primary.api)
        assertEquals(1, interstellarStep3.sourceCount)
    }

    @Test
    fun laterRemakeSplitsAmbiguousYearlessEntrySafely() {
        val first = ranked("The Lion King", "A", type = "Movie", year = 1994)
        val yearless = ranked("The Lion King", "B", type = "Movie", year = null)
        val remake = ranked("The Lion King", "C", type = "Movie", year = 2019)

        val beforeRemake = UnifiedSearchGrouper.group(listOf(first, yearless), speedStats = { null })
        assertEquals(1, beforeRemake.size)
        assertEquals(2, beforeRemake[0].sourceCount)

        val afterRemake = UnifiedSearchGrouper.group(listOf(first, yearless, remake), speedStats = { null })
        assertEquals(3, afterRemake.size)
        assertNotEquals(afterRemake[0].groupId, afterRemake[1].groupId)
    }

    @Test
    fun pinnedAndFasterProviderWinsPreferredSelection() {
        val slow = ranked("Matrix", "Slow", type = "Movie", year = 1999)
        val fast = ranked("Matrix", "Fast", type = "Movie", year = 1999)
        val pinned = ranked("Matrix", "Pinned", type = "Movie", year = 1999)

        val stats = mapOf(
            "Slow" to ExtensionSpeed.Stat(avgMs = 5000, fails = 2, lastFailAt = 0),
            "Fast" to ExtensionSpeed.Stat(avgMs = 300, fails = 0, lastFailAt = 0),
            "Pinned" to ExtensionSpeed.Stat(avgMs = 2000, fails = 0, lastFailAt = 0),
        )

        val withoutPin = UnifiedSearchGrouper.group(
            listOf(slow, fast),
            sourceOrder = listOf("Slow", "Fast"),
            speedStats = { stats[it] },
        )
        assertEquals("Fast", withoutPin[0].primary.api)

        val withPin = UnifiedSearchGrouper.group(
            listOf(slow, fast, pinned),
            sourceOrder = listOf("Slow", "Fast", "Pinned"),
            pinnedNames = listOf("Pinned"),
            speedStats = { stats[it] },
        )
        assertEquals("Pinned", withPin[0].primary.api)
    }

    @Test
    fun onlineCodecBackwardCompatibilityForYear() {
        // Old JSON without "y" must decode cleanly with year = null.
        val legacyJson = JSONObject()
            .put("n", "Dune")
            .put("u", "https://example.com/dune")
            .put("a", "Origin")
            .put("p", "https://example.com/p.jpg")
            .put("h", JSONObject())
            .put("t", "Movie")
            .put("q", "HD")
            .put("s", 8.2)
            .put("d", org.json.JSONArray())

        val decodedLegacy = OnlineCodec.item(legacyJson)
        assertNull(decodedLegacy.year)
        assertEquals("Dune", decodedLegacy.name)

        // New JSON with "y" round-trips cleanly.
        val withYear = decodedLegacy.copy(year = 2021)
        val encoded = OnlineCodec.item(withYear)
        assertEquals(2021, encoded.getInt("y"))
        val decodedNew = OnlineCodec.item(encoded)
        assertEquals(2021, decodedNew.year)
    }

    @Test
    fun unifiedSearchMemoryPreservesPreviousSearchAndConsumesManualPickOnce() {
        UnifiedSearchMemory.clear()
        val g1 = UnifiedSearchGrouper.group(
            listOf(
                ranked("Dune", "A", url = "https://a.example/dune", type = "Movie", year = 2021),
                ranked("Dune", "B", url = "https://b.example/dune", type = "Movie", year = 2021),
            ),
            speedStats = { null },
        )
        val g2 = UnifiedSearchGrouper.group(
            listOf(
                ranked("Inception", "A", url = "https://a.example/inc", type = "Movie", year = 2010),
                ranked("Inception", "C", url = "https://c.example/inc", type = "Movie", year = 2010),
            ),
            speedStats = { null },
        )
        UnifiedSearchMemory.put(g1)
        UnifiedSearchMemory.put(g2)

        // Both earlier and newer search groups remain available in bounded memory.
        assertEquals(2, UnifiedSearchMemory.groupFor("A", "https://a.example/dune")?.sourceCount)
        assertEquals(2, UnifiedSearchMemory.groupFor("C", "https://c.example/inc")?.sourceCount)

        // Manual pick marker is one-shot.
        UnifiedSearchMemory.markManualPick("B", "https://b.example/dune")
        assertTrue(UnifiedSearchMemory.consumeManualPick("B", "https://b.example/dune"))
        assertTrue(!UnifiedSearchMemory.consumeManualPick("B", "https://b.example/dune"))
        UnifiedSearchMemory.clear()
    }

    @Test
    fun benchmarkGroupingPerformance() {
        val sample = (0 until 600).map { i ->
            val titleIdx = i / 3 // 200 unique titles, 3 providers each
            val api = "Provider${i % 30}"
            val type = when (titleIdx % 4) {
                0 -> "Movie"
                1 -> "TV series"
                2 -> "Anime movie"
                else -> "Asian drama"
            }
            ranked(
                name = "Title $titleIdx (${2000 + (titleIdx % 25)}) [1080p]",
                api = api,
                url = "https://$api.example/t/$titleIdx",
                type = type,
                score = 100 - (titleIdx % 40),
            )
        }
        // Warmup
        repeat(2) { UnifiedSearchGrouper.group(sample, speedStats = { null }) }
        val t0 = System.nanoTime()
        val runs = 5
        repeat(runs) {
            UnifiedSearchGrouper.group(sample, speedStats = { null })
        }
        val avgMs = (System.nanoTime() - t0) / 1_000_000.0 / runs
        println("BENCHMARK UnifiedSearchGrouper.group(600 items, 200 titles, 30 providers): avg=${"%.2f".format(avgMs)} ms")
        assertTrue("Grouping 600 items took ${avgMs}ms", avgMs < 500.0)
    }
}
