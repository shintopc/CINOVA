package com.shintopc.cinova.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.online.PluginNotifications
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.LocalMtPalette
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary

/**
 * Compact, collapsed-by-default tray for non-critical extension/plugin messages.
 * Displays a small "Show" button so users can inspect or clear notices manually.
 */
@Composable
fun BoxScope.PluginNotificationHost(bottomPadding: Dp = 96.dp) {
    val entries by PluginNotifications.entries.collectAsState()
    val expanded by PluginNotifications.expanded.collectAsState()
    if (entries.isEmpty()) return

    val p = LocalMtPalette.current
    Box(
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 16.dp, start = 16.dp, bottom = bottomPadding),
    ) {
        if (!expanded) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(p.surfaceContainerHigh.copy(alpha = 0.94f))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                    .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
                    .testTag("plugin_notifications_collapsed"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Notifications, contentDescription = null, tint = BrandGold, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Plugin notices (${entries.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Show",
                    color = BrandGold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { PluginNotifications.setExpanded(true) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("plugin_notifications_show"),
                )
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear plugin notices",
                    tint = TextSecondary,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { PluginNotifications.clear() }
                        .padding(4.dp)
                        .testTag("plugin_notifications_clear_collapsed"),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(p.surfaceContainerHigh.copy(alpha = 0.97f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                    .padding(14.dp)
                    .testTag("plugin_notifications_list"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Notifications, contentDescription = null, tint = BrandGold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Plugin notices (${entries.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { PluginNotifications.clear() }) {
                        Text("Clear", color = TextSecondary, fontSize = 12.sp)
                    }
                    TextButton(onClick = { PluginNotifications.setExpanded(false) }) {
                        Text("Hide", color = BrandGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(entries, key = { it.id }) { item ->
                        Text(
                            text = item.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(GlassFill)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}
