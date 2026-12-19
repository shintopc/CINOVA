/*
 * Adapted from TorrentSearch (https://github.com/prajwalch/TorrentSearch)
 * Copyright (c) 2026 Prajwal Chapagain
 * Licensed under the MIT License.
 */
package com.shintopc.cinova.torrenthub.util

import java.util.Locale

object FileSizeUtils {
    private const val KB: Float = 1024.0f
    private const val MB: Float = KB * 1024.0f
    private const val GB: Float = MB * 1024.0f
    private const val TB: Float = GB * 1024.0f
    private const val PB: Float = TB * 1024.0f

    object FileSizeUnits {
        const val B = "B"
        const val KB = "KB"
        const val MB = "MB"
        const val GB = "GB"
        const val TB = "TB"
        const val PB = "PB"
    }

    fun normalizeSize(size: String): String = buildString {
        for (idx in size.indices) {
            append(size[idx])
            if ((idx < (size.length - 1)) && size[idx].isDigit() && size[idx + 1].isLetter()) {
                append(' ')
            }
        }
    }

    fun formatBytes(bytes: Float): String {
        val (value, unit) = when {
            bytes >= PB -> Pair(bytes / PB, FileSizeUnits.PB)
            bytes >= TB -> Pair(bytes / TB, FileSizeUnits.TB)
            bytes >= GB -> Pair(bytes / GB, FileSizeUnits.GB)
            bytes >= MB -> Pair(bytes / MB, FileSizeUnits.MB)
            bytes >= KB -> Pair(bytes / KB, FileSizeUnits.KB)
            else -> Pair(bytes.coerceAtLeast(0f), FileSizeUnits.B)
        }
        return String.format(Locale.US, "%.2f %s", value, unit)
    }

    fun formatBytes(bytes: String): String {
        val parsed = bytes.toFloatOrNull() ?: return bytes
        return formatBytes(parsed)
    }

    fun getBytes(formattedSize: String): Float {
        val (value, unit) = getSizeValueAndUnit(formattedSize = formattedSize.trim())
        val valueFloat = value.replace(",", "").toFloatOrNull() ?: return 0f

        return when (unit.trim().uppercase(Locale.US)) {
            "PB", "PIB" -> valueFloat * PB
            "TB", "TIB" -> valueFloat * TB
            "GB", "GIB" -> valueFloat * GB
            "MB", "MIB" -> valueFloat * MB
            "KB", "KIB" -> valueFloat * KB
            "B" -> valueFloat
            else -> 0f
        }
    }

    private fun getSizeValueAndUnit(formattedSize: String): Pair<String, String> {
        if (formattedSize.contains(' ')) {
            val parts = formattedSize.split(' ', limit = 2)
            return Pair(parts[0], parts.getOrElse(1) { "" })
        }
        val unitStartIndex = formattedSize.indexOfFirst { it.isLetter() }.takeIf { it != -1 }
            ?: return Pair(formattedSize, FileSizeUnits.KB)
        return Pair(
            formattedSize.substring(0, unitStartIndex),
            formattedSize.substring(unitStartIndex),
        )
    }
}
