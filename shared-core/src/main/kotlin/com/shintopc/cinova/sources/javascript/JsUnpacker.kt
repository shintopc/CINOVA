package com.shintopc.cinova.sources.javascript

/**
 * Pure-JVM Dean Edwards `p,a,c,k,e,d` JavaScript unpacker used by SkyStream and HTML player extractors.
 */
object JsUnpacker {
    private val PACKED = Regex("""\}\s*\('(.*)',\s*(\d+|\[\]),\s*(\d+),\s*'(.*?)'\.split\('\|'\)""", RegexOption.DOT_MATCHES_ALL)
    private val WORD = Regex("""\b\w+\b""")
    private const val ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"

    fun isPacked(source: String): Boolean = PACKED.containsMatchIn(source)

    fun unpack(source: String): String {
        val m = PACKED.find(source) ?: return source
        val payload = m.groupValues[1]
        val radix = m.groupValues[2].toIntOrNull() ?: 36
        val count = m.groupValues[3].toIntOrNull() ?: return source
        val symtab = m.groupValues[4].split('|')
        if (radix < 2 || radix > 62 || symtab.size < count) return source

        val lookup = HashMap<String, String>(count)
        for (i in 0 until count) {
            val replacement = symtab[i]
            if (replacement.isNotEmpty()) lookup[encodeBase(i, radix)] = replacement
        }
        return WORD.replace(payload) { mr -> lookup[mr.value] ?: mr.value }
    }

    private fun encodeBase(n: Int, radix: Int): String =
        if (n < radix) ALPHABET[n].toString() else encodeBase(n / radix, radix) + ALPHABET[n % radix]
}
