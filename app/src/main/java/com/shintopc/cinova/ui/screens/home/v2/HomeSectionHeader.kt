/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.ui.components.YuSection

/**
 * Unified Home UI 2.0 section header.
 * Delegates directly to CINOVA's [YuSection] so typography, kana overlines, and accessibility
 * semantics remain consistent across Home, Online Home, and Library.
 */
@Composable
fun HomeSectionHeader(
    kana: String?,
    overline: String,
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    actionTag: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    topSpacing: Dp = 24.dp,
) {
    YuSection(
        kana = kana,
        label = overline,
        title = title,
        modifier = modifier,
        action = actionLabel,
        onAction = onAction,
        actionTag = actionTag,
        trailing = trailing,
        top = topSpacing,
    )
}
