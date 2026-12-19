/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.sources.ecosystem

import com.shintopc.cinova.sources.SourceHub
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZangetsuAdapterTest {
    @Test
    fun parsesZangetsuIndexManifest() {
        val raw = """
            {
              "name": "Zangetsu Repo",
              "sources": [
                {
                  "id": "z1",
                  "name": "Zangetsu One",
                  "version": "2.0.1",
                  "type": "anime",
                  "lang": "en",
                  "file": "https://zangetsu.example/z1.js",
                  "logo": "https://zangetsu.example/z1.png"
                },
                {
                  "id": "z2",
                  "name": "Zangetsu Off",
                  "file": "https://zangetsu.example/z2.js",
                  "disabled": true
                }
              ]
            }
        """.trimIndent()
        val parsed = RepoFormats.parse(raw, "https://zangetsu.example/index.json")!!
        assertEquals(SourceHub.Ecosystem.ZANGETSU, parsed.ecosystem)
        assertEquals("Zangetsu Repo", parsed.name)
        assertEquals(2, parsed.plugins.size)
        assertEquals("provider.js", parsed.plugins[0].files.keys.single())
        assertEquals("https://zangetsu.example/z1.js", parsed.plugins[0].files["provider.js"])
        assertEquals(listOf("anime"), parsed.plugins[0].types)
        assertTrue(parsed.plugins[1].disabled)
    }

    @Test
    fun adapterDeclaresRequiredFileAndFlag() {
        val entry = PluginEntry("z1", "Zangetsu One", "1.0", mapOf("provider.js" to "https://zangetsu.example/z1.js"))
        assertEquals(setOf("provider.js"), ZangetsuAdapter.required(entry))
        assertEquals("scripts_zangetsu", ZangetsuAdapter.flag.key)
        assertTrue(ZangetsuAdapter.flag.default)
        assertTrue(ZangetsuAdapter.BRIDGE_JS.contains("exports.streams"))
    }
}
