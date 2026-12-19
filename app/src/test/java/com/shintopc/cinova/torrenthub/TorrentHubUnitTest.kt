package com.shintopc.cinova.torrenthub

import com.shintopc.cinova.torrenthub.domain.TorrentSearchManager
import com.shintopc.cinova.torrenthub.model.MagnetUriState
import com.shintopc.cinova.torrenthub.model.SortCriteria
import com.shintopc.cinova.torrenthub.model.SortOrder
import com.shintopc.cinova.torrenthub.model.TorrentCategory
import com.shintopc.cinova.torrenthub.model.TorrentItem
import com.shintopc.cinova.torrenthub.providers.TorznabCategoryMapper
import com.shintopc.cinova.torrenthub.providers.TorznabResultsXmlParser
import com.shintopc.cinova.torrenthub.providers.TorznabUtils
import com.shintopc.cinova.torrenthub.util.FileSizeUtils
import com.shintopc.cinova.torrenthub.util.TorrentUtils
import com.shintopc.cinova.torrenthub.util.createSortComparator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TorrentHubUnitTest {

    @Test
    fun magnetValidationAndInfoHashExtraction() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        val magnet = TorrentUtils.createMagnetUri(hash)

        assertTrue(TorrentUtils.isValidMagnetUri(magnet))
        assertEquals(hash, TorrentUtils.extractInfoHashOrNull(magnet))
        assertEquals(hash, TorrentUtils.getInfoHashFromMagnetUri(magnet))
        assertFalse(TorrentUtils.isValidMagnetUri("https://example.com/file.torrent"))
        assertFalse(TorrentUtils.isValidMagnetUri("magnet:?xt=urn:btih:short"))
        assertNull(TorrentUtils.extractInfoHashOrNull("not-a-magnet"))
    }

    @Test
    fun torznabUrlNormalizationAndCategoryMapping() {
        assertEquals(
            "https://jackett.local/api/v2.0/indexers/all/results/torznab/api",
            TorznabUtils.normalizeApiUrl("https://jackett.local/api/v2.0/indexers/all/results/torznab/"),
        )
        assertEquals(
            "https://prowlarr.local/1/api",
            TorznabUtils.normalizeApiUrl("https://prowlarr.local/1/api"),
        )
        assertEquals("2000", TorznabCategoryMapper.getCatParamValue(TorrentCategory.Movies))
        assertEquals(TorrentCategory.Anime, TorznabCategoryMapper.fromCategoryId(5070))
        assertEquals(TorrentCategory.Porn, TorznabCategoryMapper.fromCategoryId(6010))
    }

    @Test
    fun torznabXmlParserExtractsAttributesAndMagnet() = runBlocking {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:torznab="http://torznab.com/schemas/2015/feed">
              <channel>
                <item>
                  <title>Big Buck Bunny 1080p</title>
                  <guid>bbb-1080p</guid>
                  <pubDate>Wed, 16 Dec 2026 10:00:00 +0000</pubDate>
                  <size>1073741824</size>
                  <comments>https://example.org/details/bbb</comments>
                  <torznab:attr name="seeders" value="42"/>
                  <torznab:attr name="peers" value="7"/>
                  <torznab:attr name="infohash" value="abcdef0123456789abcdef0123456789abcdef01"/>
                  <torznab:attr name="category" value="2000"/>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val parser = TorznabResultsXmlParser(providerId = "tz1", providerName = "MyTorznab")
        val items = parser.parse(xml)

        assertEquals(1, items.size)
        val item = items.first()
        assertEquals("Big Buck Bunny 1080p", item.name)
        assertEquals("1.00 GB", item.size)
        assertEquals(42u, item.seeders)
        assertEquals(7u, item.peers)
        assertEquals(TorrentCategory.Movies, item.category)
        assertTrue(item.magnetUri is MagnetUriState.Available)
        assertTrue(TorrentUtils.isValidMagnetUri(item.availableMagnetOrNull()))
    }

    @Test
    fun deduplicationPrefersInfoHashThenNameAndSize() {
        val magnetA = TorrentUtils.createMagnetUri("1111111111111111111111111111111111111111")
        val magnetB = TorrentUtils.createMagnetUri("2222222222222222222222222222222222222222")

        val item1 = TorrentItem(
            id = "p1:1",
            name = "Ubuntu ISO",
            size = "4.00 GB",
            seeders = 100u,
            providerId = "p1",
            providerName = "P1",
            magnetUri = MagnetUriState.Available(magnetA),
        )
        val duplicateByHash = item1.copy(id = "p2:1", providerId = "p2", providerName = "P2")
        val distinct = item1.copy(
            id = "p2:2",
            name = "Debian ISO",
            providerId = "p2",
            providerName = "P2",
            magnetUri = MagnetUriState.Available(magnetB),
        )

        val (merged, dups) = TorrentSearchManager.mergeWithDeduplication(
            existing = listOf(item1),
            incoming = listOf(duplicateByHash, distinct),
        )
        assertEquals(2, merged.size)
        assertEquals(1, dups)
    }

    @Test
    fun sortingAndFileSizeParsingWorkAccurately() {
        assertEquals(1024f * 1024f * 1024f, FileSizeUtils.getBytes("1.00 GB"), 10f)
        val a = TorrentItem(
            id = "1",
            name = "Alpha",
            size = "500 MB",
            seeders = 10u,
            peers = 2u,
            providerName = "P",
            uploadDate = Instant.ofEpochSecond(100),
            magnetUri = MagnetUriState.RequiresFetch(""),
        )
        val b = a.copy(
            id = "2",
            name = "Beta",
            size = "2.00 GB",
            seeders = 50u,
            peers = 5u,
            uploadDate = Instant.ofEpochSecond(200),
        )

        val bySeedersDesc = listOf(a, b).sortedWith(createSortComparator(SortCriteria.Seeders, SortOrder.Descending))
        assertEquals("2", bySeedersDesc.first().id)

        val bySizeAsc = listOf(b, a).sortedWith(createSortComparator(SortCriteria.FileSize, SortOrder.Ascending))
        assertEquals("1", bySizeAsc.first().id)

        val byNameAsc = listOf(b, a).sortedWith(createSortComparator(SortCriteria.Name, SortOrder.Ascending))
        assertEquals("1", byNameAsc.first().id)
    }

    @Test
    fun safeModeHidesNsfwCategories() {
        val safeCategories = TorrentCategory.visibleCategories(safeMode = true)
        assertFalse(safeCategories.any { it.isNSFW })

        val allCategories = TorrentCategory.visibleCategories(safeMode = false)
        assertTrue(allCategories.any { it.isNSFW })
    }
}
