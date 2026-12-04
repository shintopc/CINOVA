/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.extras

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CurrencyBitcoin
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.notify.Reminders
import com.shintopc.cinova.ui.components.AppMessages
import com.shintopc.cinova.ui.components.SubPageHeader
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary
import com.shintopc.cinova.ui.theme.pageBackground

/** Project links and open-source info (CINOVA accepts no donations). */
object SupportInfo {
    data class Entry(val label: String, val value: String, val note: String? = null)
    data class Group(val title: String, val icon: ImageVector, val entries: List<Entry>, val warning: String? = null)

    val groups: List<Group> = emptyList()
}

private fun copy(c: Context, label: String, value: String) {
    c.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, value))
    AppMessages.success(c, "$label copied")
}

@Composable
fun SupportScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().pageBackground().testTag("support_screen")) {
        Column(Modifier.fillMaxSize()) {
            SubPageHeader(title = "About CINOVA", subtitle = "Open source · GPL-3.0", onBack = onBack)
            Column(
                Modifier.fillMaxSize().verticalScroll(com.shintopc.cinova.ui.components.ScrollMemory.scroll("support")).padding(horizontal = 16.dp).padding(bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SupportCinovaCard(full = true, showCoffee = false)
                SupportInfo.groups.forEach { g -> GroupCard(g) { e -> copy(context, e.label, e.value) } }
                Surface(shape = RoundedCornerShape(18.dp), color = GlassFill, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Ways to help", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("A star on GitHub or reporting issues helps CINOVA improve for everyone.", color = TextSecondary, fontSize = 12.sp)
                        Row(Modifier.padding(top = 4.dp)) {
                            TextButton(onClick = { if (Links.open(context, Reminders.GITHUB_URL)) Reminders.recordStar(context) }, modifier = Modifier.testTag("support_star")) {
                                Icon(Icons.Default.Star, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Star on GitHub", color = SpotifyGreen)
                            }
                            TextButton(onClick = { Links.open(context, Reminders.RELEASES_URL) }, modifier = Modifier.testTag("support_website")) {
                                Text("GitHub Releases", color = SpotifyGreen, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupCard(g: SupportInfo.Group, onCopy: (SupportInfo.Entry) -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), color = GlassFill, modifier = Modifier.fillMaxWidth().testTag("support_group")) {
        Column(Modifier.padding(vertical = 10.dp)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(g.icon, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(g.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            g.entries.forEach { e ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.label, color = TextTertiary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(e.value, color = TextPrimary, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
                        e.note?.let { Text(it, color = TextSecondary, fontSize = 11.sp) }
                    }
                    IconButton(onClick = { onCopy(e) }, modifier = Modifier.testTag("support_copy")) {
                        Icon(Icons.Default.ContentCopy, "Copy ${e.label}", tint = TextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
            g.warning?.let {
                Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Default.Warning, null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(it, color = TextSecondary, fontSize = 11.sp)
                }
            }
        }
    }
}
