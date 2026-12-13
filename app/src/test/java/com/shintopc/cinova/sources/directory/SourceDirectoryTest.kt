package com.shintopc.cinova.sources.directory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceDirectoryTest {

    @Test
    fun urlSecurityRejectsUnsafeAndPrivateUrls() {
        val invalid = listOf(
            "",
            "http://example.com/repo.json",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "https://localhost/repo.json",
            "https://127.0.0.1/repo.json",
            "https://10.0.0.5/repo.json",
            "https://192.168.1.1/repo.json",
            "https://172.16.0.1/repo.json",
            "https://example.com/../secret/repo.json",
        )
        invalid.forEach { u ->
            assertTrue("Expected invalid for $u", SourceUrlSecurity.validateRepoUrl(u) is SourceUrlSecurity.ValidationResult.Invalid)
        }
        assertTrue(
            SourceUrlSecurity.validateRepoUrl("https://raw.githubusercontent.com/tapframe/nuvio-providers/HEAD/manifest.json")
                is SourceUrlSecurity.ValidationResult.Valid,
        )
    }

    @Test
    fun parseDirectoryJsonAndFilterSortWork() {
        val json = """
            {
              "repositories": [
                {
                  "name": "Alpha CloudStream",
                  "url": "https://example.com/cs/repo.json",
                  "ecosystem": "cloudstream",
                  "developer": "AlphaDev",
                  "description": "Streaming providers",
                  "stars": 300,
                  "updatedAt": 2000,
                  "addonCount": 12,
                  "isOfficial": false,
                  "isFeatured": true
                },
                {
                  "name": "Beta Stremio",
                  "url": "https://example.com/stremio/manifest.json",
                  "ecosystem": "stremio",
                  "developer": "Stremio",
                  "description": "Catalog addon",
                  "stars": 500,
                  "updatedAt": 1000,
                  "isOfficial": true,
                  "isFeatured": true
                },
                {
                  "name": "Insecure HTTP",
                  "url": "http://example.com/bad.json",
                  "ecosystem": "cloudstream"
                }
              ]
            }
        """.trimIndent()
        val parsed = SourceDirectoryCatalog.parseDirectoryJson(json, now = 5000L)
        assertEquals(2, parsed.size)

        val official = SourceDirectoryCatalog.filterAndSort(
            parsed, "", DirectoryCollection.OFFICIAL, null, null, DirectorySort.POPULARITY, includeAdult = false,
        )
        assertEquals(listOf("Beta Stremio"), official.map { it.name })

        val byRecent = SourceDirectoryCatalog.filterAndSort(
            parsed, "", DirectoryCollection.ALL, null, null, DirectorySort.RECENTLY_UPDATED, includeAdult = false,
        )
        assertEquals(listOf("Alpha CloudStream", "Beta Stremio"), byRecent.map { it.name })

        val searchCs = SourceDirectoryCatalog.filterAndSort(
            parsed, "AlphaDev", DirectoryCollection.ALL, SourceEcosystem.CLOUDSTREAM, Compatibility.SUPPORTED, DirectorySort.NAME, includeAdult = false,
        )
        assertEquals(1, searchCs.size)
        assertEquals("Alpha CloudStream", searchCs.first().name)
    }

    @Test
    fun classifyManifestDetectsSupportedLimitedAndUnsupportedFormats() {
        val cs = SourceAdapterRegistry.classifyManifest(
            "https://example.com/repo.json",
            """{"name":"CS Repo","manifestVersion":1,"pluginLists":["https://example.com/plugins.json"]}""",
        )
        assertEquals(SourceEcosystem.CLOUDSTREAM, cs.ecosystem)
        assertEquals(Compatibility.SUPPORTED, cs.compatibility)

        val stremio = SourceAdapterRegistry.classifyManifest(
            "https://example.com/manifest.json",
            """{"id":"org.test.addon","name":"Test Addon","version":"1.0.0","resources":["stream"],"types":["movie"]}""",
        )
        assertEquals(SourceEcosystem.STREMIO, stremio.ecosystem)
        assertEquals(Compatibility.SUPPORTED, stremio.compatibility)
        assertEquals(1, stremio.addons.size)

        val nuvio = SourceAdapterRegistry.classifyManifest(
            "https://example.com/nuvio/manifest.json",
            """{"name":"Nuvio","scrapers":[{"id":"s1","name":"S1","filename":"s1.js"}]}""",
        )
        assertEquals(SourceEcosystem.NUVIO, nuvio.ecosystem)
        assertEquals(Compatibility.SUPPORTED, nuvio.compatibility)

        val unknown = SourceAdapterRegistry.classifyManifest(
            "https://example.com/unknown.json",
            """{"foo":"bar"}""",
        )
        assertEquals(SourceEcosystem.UNSUPPORTED, unknown.ecosystem)
        assertEquals(Compatibility.UNSUPPORTED, unknown.compatibility)
    }

    @Test
    fun mySourcesStoreRoundTripsRecords() {
        val original = listOf(
            AddedSourceRecord(
                url = "https://v3-cinemeta.strem.io/manifest.json",
                name = "Cinemeta",
                ecosystem = SourceEcosystem.STREMIO,
                enabled = true,
                addedAt = 1000L,
                lastSyncedAt = 2000L,
                addonCount = 1,
                isThirdParty = false,
                compatibility = Compatibility.SUPPORTED,
                addons = listOf(AddonSummary("com.linvo.cinemeta", "Cinemeta", "3.0.13", types = listOf("movie", "series"))),
            ),
        )
        val encoded = MySourcesStore.encode(original)
        val decoded = MySourcesStore.decode(encoded)
        assertEquals(1, decoded.size)
        assertEquals("Cinemeta", decoded.first().name)
        assertEquals(SourceEcosystem.STREMIO, decoded.first().ecosystem)
        assertFalse(decoded.first().isThirdParty)
        assertEquals(1, decoded.first().addons.size)
    }

    @Test
    fun seedReposHaveNoDuplicatesAndPassSecurityAndLanguageFilters() {
        val seeds = SourceDirectoryCatalog.seedRepos(now = 10_000L)
        val seenKeys = HashSet<String>()
        seeds.forEach { r ->
            assertTrue("Invalid URL for ${r.name}: ${r.url}", SourceUrlSecurity.validateRepoUrl(r.url) is SourceUrlSecurity.ValidationResult.Valid)
            assertTrue("Filtered out by language rules: ${r.name}", SourceDirectoryCatalog.isAllowedContent(r.languages, r.name, r.description))
            val key = SourceDirectoryCatalog.normalizeKey(r.url)
            assertTrue("Duplicate normalized URL in seedRepos: ${r.url}", seenKeys.add(key))
            assertEquals(if (r.isOfficial) TrustClassification.OFFICIAL else TrustClassification.COMMUNITY, r.trust)
        }
        val ecosystems = seeds.map { it.ecosystem }.toSet()
        assertTrue(SourceEcosystem.CLOUDSTREAM in ecosystems)
        assertTrue(SourceEcosystem.VEGA in ecosystems)
        assertTrue(SourceEcosystem.MANGAYOMI in ecosystems)
        assertTrue(SourceEcosystem.SKYSTREAM in ecosystems)
        assertTrue(SourceEcosystem.NUVIO in ecosystems)
        assertTrue(SourceEcosystem.STREMIO in ecosystems)
        assertTrue(SourceEcosystem.HIKARI in ecosystems)
        assertTrue(SourceEcosystem.ZANGETSU in ecosystems)
    }

    @Test
    fun mergeAllDeduplicatesRefsHeadsVariants() {
        val a = DirectoryRepo(
            id = "a",
            name = "Test Repo",
            url = "https://raw.githubusercontent.com/org/repo/refs/heads/main/manifest.json",
            description = "Community copy",
            ecosystem = SourceEcosystem.NUVIO,
            developer = "org",
            popularityScore = 10.0,
            isOfficial = false,
        )
        val b = a.copy(
            id = "b",
            url = "https://raw.githubusercontent.com/org/repo/main/manifest.json",
            popularityScore = 50.0,
            isOfficial = true,
        )
        val merged = SourceDirectoryCatalog.mergeAll(listOf(a, b), null, null, 1000L)
        val matches = merged.filter { SourceDirectoryCatalog.normalizeKey(it.url) == SourceDirectoryCatalog.normalizeKey(a.url) }
        assertEquals(1, matches.size)
        assertTrue(matches.first().isOfficial)
    }

    @Test
    fun classifyManifestDetectsHikariAndZangetsu() {
        val hikari = SourceAdapterRegistry.classifyManifest(
            "https://example.com/hikari/repo.json",
            """{"name":"Hikari Extensions","plugins":[{"name":"AniKoto","url":"https://example.com/anikoto.hiki","version":2,"tvTypes":["series","movie"]}]}""",
        )
        assertEquals(SourceEcosystem.HIKARI, hikari.ecosystem)
        assertEquals(Compatibility.SUPPORTED, hikari.compatibility)
        assertEquals(1, hikari.addons.size)

        val zangetsu = SourceAdapterRegistry.classifyManifest(
            "https://example.com/zangetsu/index.json",
            """{"name":"Zangetsu Repo","sources":[{"id":"cinejoy","name":"Cinejoy","version":"1.0.0","type":"movie","lang":"en","file":"providers/cinejoy.js"}]}""",
        )
        assertEquals(SourceEcosystem.ZANGETSU, zangetsu.ecosystem)
        assertEquals(Compatibility.SUPPORTED, zangetsu.compatibility)
        assertEquals(1, zangetsu.addons.size)
    }
}
