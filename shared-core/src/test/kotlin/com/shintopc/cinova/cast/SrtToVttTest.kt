package com.shintopc.cinova.cast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtToVttTest {

    @Test
    fun `converts srt cues to webvtt and strips ass tags`() {
        val srt = "\uFEFF1\r\n00:00:01,500 --> 00:00:04,250\r\n{\\an8}<font color=\"#fff\">Hello --> world</font>\r\n\r\n2\r\n00:00:05,000 --> 00:00:07,000\r\n<i>Second line</i>\r\n"
        assertTrue(SrtToVttConverter.looksLikeSrt(srt))
        val vtt = SrtToVttConverter.convert(srt)
        assertTrue(vtt.startsWith("WEBVTT\n\n"))
        assertTrue(vtt.contains("00:00:01.500 --> 00:00:04.250\nHello -> world\n"))
        assertTrue(vtt.contains("00:00:05.000 --> 00:00:07.000\n<i>Second line</i>\n"))
        assertFalse(vtt.contains("{\\an8}"))
        assertFalse(vtt.contains("<font"))
    }
}
