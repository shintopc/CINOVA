package com.shintopc.cinova.desktop.components

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.desktop.state.DesktopMediaItem
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.desktop.ui.PosterCard
import kotlinx.coroutines.launch

@Composable
fun ContentCarousel(
    title: String,
    subtitle: String,
    items: List<DesktopMediaItem>,
    onItemClick: (DesktopMediaItem) -> Unit,
    wideCards: Boolean = false,
    cardWidth: Dp = if (wideCards) 268.dp else 182.dp,
    animationsEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = CinovaColors.TextPrimary,
                    fontSize = 19.sp,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = CinovaColors.TextSecondary,
                )
            }
            if (items.size > 3) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassButton(
                        onClick = { scope.launch { listState.animateScrollBy(-420f) } },
                        shape = CircleShape,
                        contentPadding = PaddingValues(6.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "Scroll left",
                            tint = CinovaColors.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    GlassButton(
                        onClick = { scope.launch { listState.animateScrollBy(420f) } },
                        shape = CircleShape,
                        contentPadding = PaddingValues(6.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Scroll right",
                            tint = CinovaColors.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (items.isEmpty()) {
            GlassPanel(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "No items available yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CinovaColors.TextSecondary,
                )
            }
        } else {
            LazyRow(
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(items, key = { it.id }) { item ->
                    PosterCard(
                        item = item,
                        wide = wideCards,
                        animationsEnabled = animationsEnabled,
                        onClick = { onItemClick(item) },
                        modifier = Modifier.width(cardWidth),
                    )
                }
            }
        }
    }
}
