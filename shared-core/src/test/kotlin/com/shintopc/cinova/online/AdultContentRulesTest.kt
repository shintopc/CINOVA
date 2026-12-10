package com.shintopc.cinova.online

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdultContentRulesTest {

    @Test
    fun `keyword matcher flags adult terms and ignores safe words`() {
        assertTrue(AdultContentRules.hasAdultKeyword("NSFW Streams"))
        assertTrue(AdultContentRules.hasAdultKeyword("18+ Channels"))
        assertTrue(AdultContentRules.hasAdultKeyword("Best Hentai Hub"))
        assertFalse(AdultContentRules.hasAdultKeyword("Essex County News"))
        assertFalse(AdultContentRules.hasAdultKeyword("Sextant Navigation"))
        assertFalse(AdultContentRules.hasAdultKeyword("Cinova Movies"))
    }

    @Test
    fun `dropNsfw and isNsfwRepo enforce profile rules`() {
        assertTrue(AdultContentRules.isAdultType("NSFW"))
        assertTrue(AdultContentRules.isAdultType("18+"))
        assertFalse(AdultContentRules.isAdultType("Movie"))

        assertTrue(AdultContentRules.dropNsfw(nsfw = true, feed = false, adultOn = false, private = false))
        assertTrue(AdultContentRules.dropNsfw(nsfw = true, feed = true, adultOn = true, private = true))
        assertFalse(AdultContentRules.dropNsfw(nsfw = true, feed = false, adultOn = true, private = true))

        assertTrue(AdultContentRules.isNsfwRepo(AdultContentRules.STURDYFISHSTICK_REPO))
        assertTrue(AdultContentRules.isNsfwRepo("https://example.com/repo.json", name = "18+ Repo"))
        assertFalse(AdultContentRules.isNsfwRepo("https://example.com/repo.json", name = "Public Domain"))
    }
}
