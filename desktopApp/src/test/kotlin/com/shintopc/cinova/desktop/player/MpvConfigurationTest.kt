package com.shintopc.cinova.desktop.player

import org.junit.Assert.assertEquals
import org.junit.Test

class MpvConfigurationTest {
    @Test
    fun toOptionListIncludesDefaults() {
        val c = MpvConfiguration()
        val opts = c.toOptionList().toMap()
        assertEquals("auto-safe", opts["hwdec"])
        assertEquals("gpu", opts["vo"])
        assertEquals("no", opts["ytdl"])
        assertEquals("yes", MpvConfiguration(ytdl = true).toOptionList().toMap()["ytdl"])
    }
}
