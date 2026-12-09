/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.developer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.developer.DeveloperMode
import com.shintopc.cinova.ui.components.SubPageHeader
import com.shintopc.cinova.ui.theme.BrandCoral
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary
import kotlinx.coroutines.delay

/**
 * Hidden Developer Access gate opened by tapping the app version number 7 times.
 * Requires a valid configurable Developer PIN before revealing Developer Options.
 */
@Composable
fun DeveloperAccessScreen(
    onBack: () -> Unit,
    onUnlocked: () -> Unit,
) {
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var lockoutMs by remember { mutableLongStateOf(DeveloperMode.lockoutRemainingMs(context)) }
    val pinConfigured = remember { DeveloperMode.hasConfiguredPin(context) }

    LaunchedEffect(Unit) {
        DeveloperMode.init(context)
        if (DeveloperMode.currentEnabled()) {
            onUnlocked()
        }
    }

    LaunchedEffect(lockoutMs) {
        if (lockoutMs > 0L) {
            delay(1_000L)
            lockoutMs = DeveloperMode.lockoutRemainingMs(context)
        }
    }

    fun submit() {
        val result = DeveloperMode.unlock(context, pin)
        pin = ""
        when (result) {
            DeveloperMode.PinCheck.OK -> {
                error = null
                onUnlocked()
            }
            DeveloperMode.PinCheck.WRONG -> {
                error = "Invalid Developer PIN."
                lockoutMs = DeveloperMode.lockoutRemainingMs(context)
            }
            DeveloperMode.PinCheck.LOCKED_OUT -> {
                lockoutMs = DeveloperMode.lockoutRemainingMs(context)
                error = "Too many attempts. Try again in ${(lockoutMs / 1000L).coerceAtLeast(1L)}s."
            }
            DeveloperMode.PinCheck.NOT_CONFIGURED -> {
                error = "Developer PIN is not configured for this build."
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("developer_access_screen"),
    ) {
        SubPageHeader(
            title = "Developer Access",
            subtitle = "Restricted verification",
            onBack = onBack,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(GlassFill)
                    .border(1.dp, BrandGold.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(BrandGold.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.Shield, contentDescription = null, tint = BrandGold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "Enter Developer PIN",
                            color = TextPrimary,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "Built-in repository & extension tools require authorization.",
                            color = TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                }

                if (!pinConfigured) {
                    Text(
                        "No Developer PIN is configured in this build. Set CINOVA_DEV_PIN at build time or provision a local PIN hash to enable access.",
                        color = BrandCoral,
                        fontSize = 12.sp,
                        modifier = Modifier.testTag("developer_pin_not_configured"),
                    )
                }

                OutlinedTextField(
                    value = pin,
                    onValueChange = { value ->
                        if (value.length <= DeveloperMode.MAX_PIN_LENGTH) {
                            pin = value
                            error = null
                        }
                    },
                    label = { Text("Developer PIN") },
                    leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    enabled = lockoutMs <= 0L && pinConfigured,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { if (pin.isNotBlank()) submit() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("developer_pin_input"),
                )

                val displayError = when {
                    lockoutMs > 0L -> "Locked out for ${(lockoutMs / 1000L).coerceAtLeast(1L)}s."
                    else -> error
                }
                if (displayError != null) {
                    Text(
                        displayError,
                        color = BrandCoral,
                        fontSize = 12.sp,
                        modifier = Modifier.testTag("developer_pin_error"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onBack,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = { submit() },
                        enabled = pinConfigured && lockoutMs <= 0L && pin.length >= DeveloperMode.MIN_PIN_LENGTH,
                        colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("developer_pin_submit"),
                    ) {
                        Text("Verify", fontWeight = FontWeight.Bold)
                    }
                }
            }

            Text(
                "PIN attempts are rate-limited and never logged.",
                color = TextTertiary,
                fontSize = 11.sp,
            )
        }
    }
}
