/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.shintopc.cinova.ui.theme.ThemeSettings
import java.util.Locale

/**
 * Accent vocabulary helper (English-only; Japanese overlines removed).
 */
object Kana {
    /** Returns null so no non-English overline is attached to page titles. */
    fun forTitle(title: String): String? = null

    /** Word-boundary scan (retained for compatibility). */
    internal fun containsWord(text: String, key: String): Boolean {
        var from = 0
        while (true) {
            val i = text.indexOf(key, from)
            if (i < 0) return false
            val before = if (i == 0) ' ' else text[i - 1]
            val end = i + key.length
            val after = if (end >= text.length) ' ' else text[end]
            if (before !in 'a'..'z' && after !in 'a'..'z') return true
            from = i + 1
        }
    }

    /** Returns the English overline text (non-English kana prefixes are omitted). */
    fun overline(kana: String?, english: String?, enabled: Boolean): String? = english
}

/** Non-English accents are disabled across the app. */
@Composable
fun kanaEnabled(): Boolean = false
