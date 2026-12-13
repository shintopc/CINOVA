/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.R
import com.shintopc.cinova.ui.theme.LocalMtPalette

/**
 * Compact CINOVA Home UI 2.0 header with branding, search access, profile access,
 * and quick Home customization trigger.
 */
@Composable
fun HomeHeader(
    onOpenSearch: () -> Unit,
    onOpenProfiles: () -> Unit,
    modifier: Modifier = Modifier,
    profileName: String? = null,
    showSearch: Boolean = true,
    showProfile: Boolean = true,
) {
    val p = LocalMtPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 6.dp)
            .testTag("home_v2_header"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_app_logo),
                contentDescription = "CINOVA",
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "CINOVA",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.4.sp,
                color = p.textPrimary,
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showSearch) {
                HeaderIconPill(
                    onClick = onOpenSearch,
                    contentDescription = "Search",
                    testTag = "home_v2_search",
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = p.textPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (showProfile) {
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(HomeDesignTokens.PillShape)
                        .background(p.surfaceContainerHigh)
                        .border(1.dp, p.outlineVariant, HomeDesignTokens.PillShape)
                        .clickable(role = Role.Button, onClickLabel = "Profiles", onClick = onOpenProfiles)
                        .padding(horizontal = 10.dp)
                        .testTag("home_v2_profile"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.AccountCircle,
                        contentDescription = "Profile",
                        tint = p.accent,
                        modifier = Modifier.size(18.dp),
                    )
                    if (!profileName.isNullOrBlank()) {
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = profileName,
                            color = p.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderIconPill(
    onClick: () -> Unit,
    contentDescription: String,
    testTag: String,
    content: @Composable () -> Unit,
) {
    val p = LocalMtPalette.current
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(p.surfaceContainerHigh)
            .border(1.dp, p.outlineVariant, CircleShape)
            .testTag(testTag),
    ) {
        content()
    }
}
