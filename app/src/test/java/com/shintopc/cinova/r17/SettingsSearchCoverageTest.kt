/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.r17

import com.shintopc.cinova.ui.screens.settings.SettingsCatalog
import com.shintopc.cinova.ui.screens.settings.SettingsCatalog.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * R17 G9 S23 (ledger ST-3): typing a setting's own name in Settings search must open the page
 * that holds it. Before the fix 42 of 51 names found nothing.
 */
class SettingsSearchCoverageTest {

    /** Every switch and main action, mapped to the page it lives on (SettingsScreen.kt). */
    private val where: Map<String, Set<Category>> = buildMap {
        fun put(c: Category, vararg names: String) = names.forEach { put(it, setOf(c)) }
        put(Category.APPEARANCE, "Pure black (AMOLED)", "Ambient colour from artwork")
        // FINAL-47: one subject per page (Profiles, Video player, Video quality, Subtitles, Music, Downloads).
        put(Category.PROFILES, "Add profile", "Show 18+ content", "Keep 18+ activity private")
        put(Category.PLAYER, "Background play", "Picture-in-picture", "Volume boost up to 200 %", "Player info overlay", "Back button while a video plays",
            // PC-1: player controls moved here from Video quality.
            "Previous and next video", "Rewind and forward 10 s", "Fullscreen button")
        put(Category.VIDEO_QUALITY, "Default quality", "Default audio", "Default speed", "Resume playback", "Video decoder", "Video renderer",
            "Anime4K enhancement", "Anime4K preset", "Default player", "Torrent streaming")
        put(Category.SUBTITLES, "Captions on by default", "Subtitle style", "Subtitle search language", "Skip intro & outro", "Skip automatically")
        put(Category.DOWNLOADS, "Ask before each download", "Permanent by default", "Save YouTube and link downloads to phone", "Show tips on the Downloads page",
            "Hide the Private entry")
        put(Category.TRACKING, "Scrobble what I play", "Tracking V2")
        put(Category.BACKGROUND, "Background checks", "Wi-Fi only")
        put(Category.NETWORK, "Get around blocked sites automatically", "Only when system DNS fails", "Automatic DNS fallback")
        put(Category.WEB_SERVER, "Enable local web server", "Require PIN to connect", "Auto-select free port if busy", "Share local device library")
        put(Category.PRIVACY, "Incognito", "Lock CINOVA", "Hide content in recents", "Clear watch history",
            "Clear 18+ history", "Clear listening history", "Clear search history", "Clear notifications",
            "Clear cache", "All app permissions")
        put(Category.BACKUP, "Back up automatically", "Save loaded pages on the phone", "Erase everything")
    }

    @Test fun `every setting name finds its own page`() {
        val misses = where.filter { (name, pages) -> SettingsCatalog.search(name).none { it in pages } }
        assertTrue("not found by their own name: ${misses.keys}", misses.isEmpty())
    }

    @Test fun `a setting name ranks its page near the top`() {
        // A full name should not be buried under pages that only share one common word.
        where.forEach { (name, pages) ->
            val r = SettingsCatalog.search(name)
            val at = r.indexOfFirst { it in pages }
            assertTrue("$name: page at $at in $r", at in 0..2)
        }
    }

    @Test fun `partial and case-insensitive names work`() {
        assertEquals(Category.VIDEO_QUALITY, SettingsCatalog.search("anime4k").first())
        assertTrue(Category.APPEARANCE in SettingsCatalog.search("AMOLED"))
        assertTrue(Category.TRACKING in SettingsCatalog.search("scrobble"))
        assertTrue(Category.BACKUP in SettingsCatalog.search("back up auto"))
    }

    @Test fun `every literal switch in the code is in the table`() {
        // Guard so a new switch cannot be added without being searchable.
        val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        val ui = File(root, "com/shintopc/cinova/ui")
        val titles = ui.walkTopDown().filter { it.extension == "kt" }
            .flatMap { f -> TOGGLE.findAll(f.readText()).map { it.groupValues[1] } }
            .toSet()
        assertTrue("scan found too few switches (${titles.size}); pattern broken?", titles.size >= 20)
        val missing = titles - where.keys
        assertTrue("switches missing from search table: $missing", missing.isEmpty())
    }

    private companion object {
        val TOGGLE = Regex("""SettingsToggleRow\(\s*(?:title\s*=\s*)?"([^"$]+)"""")
    }
}
