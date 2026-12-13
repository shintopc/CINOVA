/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.runtime.Immutable
import com.shintopc.cinova.online.OnlineItem

/**
 * Immutable UI models for Home UI 2.0 presentation components.
 * These models decouple visual rendering from raw repository/database types while
 * preserving existing CINOVA callbacks and data sources.
 */
@Immutable
data class HomeHeroItem(
    val id: String,
    val title: String,
    val badge: String,
    val isFresh: Boolean = false,
    val subtitle: String? = null,
    val description: String? = null,
    val backdropUrl: String? = null,
    val posterUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val rating: String? = null,
    val runtime: String? = null,
    val certification: String? = null,
    val status: String? = null,
    val sourceName: String? = null,
    val metaLine: String? = null,
    val primaryCtaLabel: String = "Play",
    val secondaryCtaLabel: String = "Details",
    val onlineItem: OnlineItem? = null,
)

@Immutable
data class HomeContinueItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val eyebrow: String,
    val thumbnail: Any?,
    val headers: Map<String, String> = emptyMap(),
    val progress: Float = 0f,
    val isAudio: Boolean = false,
    val kanji: String = "映",
    val onlineItem: OnlineItem? = null,
)

@Immutable
data class HomeShelfUiModel(
    val id: String,
    val kana: String?,
    val overline: String,
    val title: String,
    val subtitle: String? = null,
    val items: List<OnlineItem>,
    val isHorizontal: Boolean = false,
    val actionLabel: String? = null,
)
