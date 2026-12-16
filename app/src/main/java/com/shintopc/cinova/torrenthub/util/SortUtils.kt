/*
 * Adapted from TorrentSearch (https://github.com/prajwalch/TorrentSearch)
 * Copyright (c) 2026 Prajwal Chapagain
 * Licensed under the MIT License.
 */
package com.shintopc.cinova.torrenthub.util

import com.shintopc.cinova.torrenthub.model.SortCriteria
import com.shintopc.cinova.torrenthub.model.SortOrder
import com.shintopc.cinova.torrenthub.model.TorrentItem

fun createSortComparator(criteria: SortCriteria, order: SortOrder): Comparator<TorrentItem> {
    val comparator: Comparator<TorrentItem> = when (criteria) {
        SortCriteria.Name -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        SortCriteria.Seeders -> compareBy { it.seeders ?: 0u }
        SortCriteria.Peers -> compareBy { it.peers ?: 0u }
        SortCriteria.FileSize -> compareBy { it.size?.let(FileSizeUtils::getBytes) ?: 0f }
        SortCriteria.Date -> compareBy { it.uploadDate?.epochSecond ?: 0L }
    }

    return when (order) {
        SortOrder.Ascending -> comparator
        SortOrder.Descending -> comparator.reversed()
    }
}
