package com.shintopc.cinova.desktop.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.desktop.theme.CinovaColors

@Composable
fun DesktopSidebar(
    currentRoute: DesktopRoute,
    onSelect: (DesktopRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(232.dp)
            .fillMaxHeight()
            .background(CinovaColors.Surface)
            .border(1.dp, CinovaColors.Border)
            .padding(horizontal = 14.dp, vertical = 18.dp),
    ) {
        // Brand header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(CinovaColors.OrangePrimary, CinovaColors.OrangeSecondary),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "C",
                    color = Color(0xFF0C0D10),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    text = "CINOVA",
                    style = MaterialTheme.typography.titleMedium,
                    color = CinovaColors.TextPrimary,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.4.sp,
                )
                Text(
                    text = "WINDOWS DESKTOP",
                    style = MaterialTheme.typography.labelMedium,
                    color = CinovaColors.OrangeSecondary,
                    fontSize = 10.sp,
                )
            }
        }

        Spacer(Modifier.height(22.dp))

        Text(
            text = "BROWSE",
            style = MaterialTheme.typography.labelMedium,
            color = CinovaColors.TextTertiary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            DesktopRoute.entries.forEach { route ->
                SidebarNavItem(
                    route = route,
                    selected = route == currentRoute,
                    onClick = { onSelect(route) },
                )
            }
        }

        Spacer(Modifier.weight(1f))

        // Footer card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(CinovaColors.SurfaceElevated)
                .border(1.dp, CinovaColors.Border, RoundedCornerShape(12.dp))
                .padding(12.dp),
        ) {
            Text(
                text = "Stage 2 Preview",
                style = MaterialTheme.typography.titleSmall,
                color = CinovaColors.TextPrimary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "UI shell · Sample data\nCtrl+1..6 to switch tabs",
                style = MaterialTheme.typography.bodySmall,
                color = CinovaColors.TextSecondary,
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SidebarNavItem(
    route: DesktopRoute,
    selected: Boolean,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val bg = when {
        selected -> CinovaColors.OrangePrimary.copy(alpha = 0.14f)
        hovered -> CinovaColors.SurfaceHover
        else -> Color.Transparent
    }
    val borderColor = if (selected) CinovaColors.OrangePrimary.copy(alpha = 0.45f) else Color.Transparent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(18.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) CinovaColors.OrangePrimary else Color.Transparent),
        )
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = route.icon,
            contentDescription = route.label,
            tint = if (selected) CinovaColors.OrangeSecondary else CinovaColors.TextSecondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = route.label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) CinovaColors.TextPrimary else CinovaColors.TextSecondary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = route.shortcutHint,
            style = MaterialTheme.typography.labelMedium,
            color = CinovaColors.TextTertiary,
            fontSize = 10.sp,
        )
    }
}
