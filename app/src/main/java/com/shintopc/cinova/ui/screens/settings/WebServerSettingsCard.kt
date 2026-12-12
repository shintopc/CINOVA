/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.DangerTone
import com.shintopc.cinova.ui.theme.DarkSurfaceContainerHigh
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary
import com.shintopc.cinova.web.QrCodeGenerator
import com.shintopc.cinova.web.WebServerManager
import com.shintopc.cinova.web.WebServerSettings

@Composable
fun WebServerSettingsCard() {
    val context = LocalContext.current
    LaunchedEffect(context) { WebServerManager.init(context) }

    val state by WebServerManager.state.collectAsState()
    val port by WebServerSettings.port.collectAsState()
    val autoFallback by WebServerSettings.autoFallbackPort.collectAsState()
    val requirePin by WebServerSettings.requirePin.collectAsState()
    val ttlMinutes by WebServerSettings.sessionTtlMinutes.collectAsState()
    val allowLocal by WebServerSettings.allowLocalLibrary.collectAsState()

    var showQrDialog by remember { mutableStateOf(false) }
    var customPortText by remember(port) { mutableStateOf(port.toString()) }

    val qrBitmap = remember(state.pairingUrl) {
        state.pairingUrl?.let { QrCodeGenerator.toBitmap(it, 512) }
    }

    SettingsCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Local Web Application", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                Text(
                    "Host CINOVA on your phone for Windows, laptop, and Smart TV browsers on the same Wi-Fi.",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            state.running -> Color(0xFF4CAF50)
                            state.error != null -> DangerTone
                            else -> TextTertiary.copy(alpha = 0.4f)
                        },
                    ),
            )
        }

        Spacer(Modifier.height(6.dp))
        SettingsToggleRow(
            title = "Enable local web server",
            subtitle = if (state.running) "Running in background foreground service" else "Stopped — not reachable on LAN",
            checked = state.running || state.starting,
            onCheckedChange = { on ->
                if (on) WebServerManager.start(context) else WebServerManager.stop(context)
            },
            testTag = "toggle_web_server",
        )

        state.error?.let { err ->
            Spacer(Modifier.height(6.dp))
            Text(err, color = DangerTone, style = MaterialTheme.typography.bodySmall)
        }

        if (state.running && state.url != null) {
            SettingsDivider()
            Text("Access URL", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(DarkSurfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = state.url.orEmpty(),
                    color = BrandGold,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("CINOVA URL", state.url))
                    Toast.makeText(context, "URL copied", Toast.LENGTH_SHORT).show()
                }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy URL", tint = TextPrimary)
                }
                if (qrBitmap != null) {
                    IconButton(onClick = { showQrDialog = true }) {
                        Icon(Icons.Default.QrCode2, contentDescription = "Show QR Code", tint = BrandGold)
                    }
                }
            }

            if (state.alternateUrls.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Other local URLs: ${state.alternateUrls.joinToString(" · ")}",
                    color = TextSecondary,
                    fontSize = 11.sp,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Tip: If PC gets ERR_CONNECTION_TIMED_OUT, ensure both devices are on the same Wi-Fi (AP/Client Isolation off), disable VPN on phone/PC, or use Phone Hotspot / USB Tethering.",
                color = TextTertiary,
                fontSize = 11.sp,
            )

            if (qrBitmap != null) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(DarkSurfaceContainerHigh)
                        .clickable { showQrDialog = true }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "QR code for ${state.url}",
                        modifier = Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Scan to pair", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Opens CINOVA Web and pairs this browser automatically. Tap to enlarge.",
                            color = TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        "Connected browsers: ${state.activeSessions}",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        "LAN only (${state.host})",
                        color = TextSecondary,
                        fontSize = 12.sp,
                    )
                }
                if (state.activeSessions > 0) {
                    OutlinedButton(onClick = { WebServerManager.disconnectAllClients() }) {
                        Text("Disconnect all", fontSize = 12.sp)
                    }
                }
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    GroupLabel("Security & Pairing")
    SettingsCard {
        SettingsToggleRow(
            title = "Require PIN to connect",
            subtitle = "Protects your CINOVA library from other devices on the same Wi-Fi",
            checked = requirePin,
            onCheckedChange = { WebServerSettings.setRequirePin(context, it) },
            testTag = "toggle_web_require_pin",
        )

        if (requirePin) {
            SettingsDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Pairing PIN", color = TextSecondary, fontSize = 12.sp)
                    Text(
                        text = state.pin,
                        color = TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 3.sp,
                    )
                }
                Button(
                    onClick = { WebServerManager.regeneratePin(context) },
                    colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Regenerate PIN")
                }
            }
        }

        SettingsDivider()
        Text("Session timeout", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        val ttlOptions = listOf(60 to "1 hour", 480 to "8 hours", 1440 to "24 hours")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ttlOptions, key = { it.first }) { (mins, label) ->
                FilterChip(
                    selected = ttlMinutes == mins,
                    onClick = { WebServerSettings.setSessionTtlMinutes(context, mins) },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SpotifyGreen,
                        selectedLabelColor = OnAccent,
                    ),
                )
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    GroupLabel("Network & Content")
    SettingsCard {
        Text("Server port", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        val presetPorts = listOf(8080, 8888, 9090)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(presetPorts, key = { it }) { p ->
                FilterChip(
                    selected = port == p,
                    onClick = {
                        WebServerSettings.setPort(context, p)
                        if (state.running) WebServerManager.restart(context)
                    },
                    label = { Text(":$p") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SpotifyGreen,
                        selectedLabelColor = OnAccent,
                    ),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = customPortText,
                onValueChange = { customPortText = it.filter(Char::isDigit).take(5) },
                label = { Text("Custom port (1024–65535)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = {
                val parsed = customPortText.toIntOrNull()
                if (parsed != null && parsed in WebServerSettings.MIN_PORT..WebServerSettings.MAX_PORT) {
                    WebServerSettings.setPort(context, parsed)
                    if (state.running) WebServerManager.restart(context)
                    Toast.makeText(context, "Port set to $parsed", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Enter a port between 1024 and 65535", Toast.LENGTH_SHORT).show()
                }
            }) {
                Text("Apply")
            }
        }

        SettingsDivider()
        SettingsToggleRow(
            title = "Auto-select free port if busy",
            subtitle = "Tries the next available port if the chosen port is already in use",
            checked = autoFallback,
            onCheckedChange = { WebServerSettings.setAutoFallbackPort(context, it) },
            testTag = "toggle_web_auto_port",
        )

        SettingsDivider()
        SettingsToggleRow(
            title = "Share local device library",
            subtitle = "Allow authenticated browsers to play local videos stored on this phone",
            checked = allowLocal,
            onCheckedChange = { WebServerSettings.setAllowLocalLibrary(context, it) },
            testTag = "toggle_web_local_library",
        )

        SettingsDivider()
        val tmdbSaved by com.shintopc.cinova.online.OnlineSettings.tmdbKey.collectAsState()
        LaunchedEffect(context) { com.shintopc.cinova.online.OnlineSettings.init(context) }
        var tmdbInput by remember(tmdbSaved) { mutableStateOf(tmdbSaved) }
        Text("TMDB Discovery API Key / Token", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Powers TMDB Home Discovery, language shelves, and genres. Stored encrypted on this device; never sent to browsers.",
            color = TextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = tmdbInput,
                onValueChange = { tmdbInput = it },
                label = { Text("TMDB v3 API key or v4 Read Token") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = {
                com.shintopc.cinova.online.OnlineSettings.setTmdbKey(context, tmdbInput)
                Toast.makeText(context, if (tmdbInput.isBlank()) "TMDB key cleared" else "TMDB key saved", Toast.LENGTH_SHORT).show()
            }) {
                Text("Save")
            }
        }
    }

    if (showQrDialog && qrBitmap != null) {
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            title = { Text("Scan to open CINOVA Web") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "CINOVA Pairing QR",
                        modifier = Modifier
                            .size(240.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(state.url.orEmpty(), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = BrandGold)
                    if (requirePin) {
                        Spacer(Modifier.height(4.dp))
                        Text("PIN: ${state.pin}", fontFamily = FontFamily.Monospace, color = TextSecondary)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQrDialog = false }) { Text("Close") }
            },
        )
    }
}
