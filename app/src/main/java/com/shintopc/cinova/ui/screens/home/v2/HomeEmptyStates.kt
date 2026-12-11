/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.ui.components.EmptyMediaView
import com.shintopc.cinova.ui.theme.LocalMtPalette

/**
 * Standardized empty and error states for Home UI 2.0, preserving profile-aware
 * copy and reusing CINOVA's [EmptyMediaView].
 */
@Composable
fun HomeSourcesEmptyState(
    isNsfwOnly: Boolean,
    onOpenMarket: () -> Unit,
    onAddSource: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.padding(top = 24.dp)) {
        if (isNsfwOnly) {
            EmptyMediaView(
                title = "No 18+ sources yet",
                subtitle = "Install 18+ extensions from Market to browse and watch here.",
                buttonText = "Open Market",
                onButtonClick = onOpenMarket,
            )
        } else {
            EmptyMediaView(
                title = "No streaming sources yet",
                subtitle = "Add CloudStream, Stremio, or Nuvio repositories from Settings → Add Source, or watch YouTube & Live TV.",
                buttonText = "Add Source",
                onButtonClick = onAddSource,
            )
        }
    }
}

@Composable
fun HomeSectionErrorCard(
    title: String,
    message: String,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
    testTag: String = "home_section_error",
) {
    val p = LocalMtPalette.current
    Surface(
        shape = HomeDesignTokens.CardShape,
        color = p.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.CloudOff,
                contentDescription = null,
                tint = p.accent,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = p.textPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = message,
                    color = p.textSecondary,
                    fontSize = 12.sp,
                )
            }
            if (onRetry != null) {
                TextButton(onClick = onRetry) {
                    Text("Retry", color = p.accent, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
