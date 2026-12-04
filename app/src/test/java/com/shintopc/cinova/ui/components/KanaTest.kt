/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KanaTest {
    @Test fun forTitleAlwaysReturnsNull() {
        assertNull(Kana.forTitle("Settings"))
        assertNull(Kana.forTitle("Watch together"))
        assertNull(Kana.forTitle("Source status"))
        assertNull(Kana.forTitle("Downloads"))
        assertNull(Kana.forTitle("Look & feel"))
        assertNull(Kana.forTitle("Frieren: Beyond Journey's End"))
        assertNull(Kana.forTitle("Musicals"))
    }
    @Test fun overlineReturnsEnglishOnly() {
        assertEquals("Music", Kana.overline("音楽", "Music", true))
        assertEquals("Music", Kana.overline("音楽", "Music", false))
        assertNull(Kana.overline("設定", null, true))
        assertNull(Kana.overline(null, null, true))
        assertNull(Kana.overline("設定", null, false))
    }
}
