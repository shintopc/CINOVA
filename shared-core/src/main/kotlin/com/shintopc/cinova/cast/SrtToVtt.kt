package com.shintopc.cinova.cast

/**
 * Converts SubRip (SRT) subtitle text to WebVTT (`WEBVTT`), stripping ASS position tags and
 * escaping `-->` inside cue text.
 */
object SrtToVttConverter {
    private val TIME = Regex("""^\s*(\d{1,2}):(\d{1,2}):(\d{1,2})[,.](\d{1,3})\s*-->\s*(\d{1,2}):(\d{1,2}):(\d{1,2})[,.](\d{1,3})(.*)$""")
    private val ASS_TAG = Regex("""\{\\[^}]*\}""")
    private val FONT_TAG = Regex("""</?font[^>]*>""", RegexOption.IGNORE_CASE)

    fun looksLikeSrt(text: String): Boolean =
        text.lineSequence().take(40).any { l -> TIME.matches(l) && l.contains(',') }

    fun convert(srt: String): String {
        val out = StringBuilder(srt.length + 16).append("WEBVTT\n\n")
        val lines = srt.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').split('\n')
        var i = 0
        while (i < lines.size) {
            val m = TIME.matchEntire(lines[i])
            if (m == null) {
                i++
                continue
            }
            val g = m.groupValues
            out.append(time(g[1], g[2], g[3], g[4])).append(" --> ").append(time(g[5], g[6], g[7], g[8])).append('\n')
            i++
            var any = false
            while (i < lines.size && lines[i].isNotBlank() && TIME.matchEntire(lines[i]) == null) {
                if (i + 1 < lines.size && TIME.matchEntire(lines[i + 1]) != null && lines[i].trim().all(Char::isDigit)) break
                val text = lines[i].replace(ASS_TAG, "").replace(FONT_TAG, "").replace("-->", "->").trimEnd()
                if (text.isNotEmpty()) {
                    out.append(text).append('\n')
                    any = true
                }
                i++
            }
            if (!any) out.append(' ').append('\n')
            out.append('\n')
        }
        return out.toString()
    }

    private fun time(h: String, m: String, s: String, ms: String): String =
        "%02d:%02d:%02d.%s".format(h.toInt(), m.toInt(), s.toInt(), ms.padEnd(3, '0'))
}
