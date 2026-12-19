package com.shintopc.cinova.desktop.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuOpen
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.desktop.theme.CinovaMotion

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DesktopSidebar(
    currentRoute: DesktopRoute,
    onSelect: (DesktopRoute) -> Unit,
    modifier: Modifier = Modifier,
    collapsed: Boolean = false,
    onToggleCollapsed: () -> Unit = {},
    animationsEnabled: Boolean = true,
    activeProfileName: String = "Me",
) {
    val targetWidth = if (collapsed) 76.dp else 248.dp
    val animatedWidth by animateDpAsState(
        targetValue = targetWidth,
        animationSpec = if (animationsEnabled) {
            tween(CinovaMotion.NavDurationMs, easing = CinovaMotion.StandardEasing)
        } else {
            snap()
        },
        label = "sidebarWidth",
    )

    val labelEnter = if (animationsEnabled) {
        fadeIn(tween(CinovaMotion.NavDurationMs)) + expandHorizontally(tween(CinovaMotion.NavDurationMs))
    } else {
        fadeIn(snap())
    }
    val labelExit = if (animationsEnabled) {
        fadeOut(tween(140)) + shrinkHorizontally(tween(CinovaMotion.NavDurationMs))
    } else {
        fadeOut(snap())
    }

    Column(
        modifier = modifier
            .width(animatedWidth)
            .fillMaxHeight()
            .background(
                Brush.verticalGradient(
                    listOf(CinovaColors.GlassSurfaceElevated, CinovaColors.Background),
                ),
            )
            .border(width = 1.dp, color = CinovaColors.GlassBorder)
            .padding(horizontal = if (collapsed) 10.dp else 14.dp, vertical = 16.dp),
        horizontalAlignment = if (collapsed) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        // Brand header + collapse/expand control
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.Start,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (collapsed) 0.dp else 6.dp, vertical = 4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(CinovaColors.OrangePrimary, CinovaColors.OrangeSecondary),
                        ),
                    )
                    .clickable(onClick = onToggleCollapsed),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "C",
                    color = Color(0xFF0C0D10),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                )
            }
            AnimatedVisibility(visible = !collapsed, enter = labelEnter, exit = labelExit, modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "CINOVA",
                            style = MaterialTheme.typography.titleMedium,
                            color = CinovaColors.TextPrimary,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.4.sp,
                            maxLines = 1,
                        )
                        Text(
                            text = "WINDOWS DESKTOP",
                            style = MaterialTheme.typography.labelMedium,
                            color = CinovaColors.OrangeSecondary,
                            fontSize = 10.sp,
                            maxLines = 1,
                        )
                    }
                    IconButton(
                        onClick = onToggleCollapsed,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.MenuOpen,
                            contentDescription = "Collapse sidebar",
                            tint = CinovaColors.TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        if (collapsed) {
            Spacer(Modifier.height(6.dp))
            IconButton(
                onClick = onToggleCollapsed,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = "Expand sidebar",
                    tint = CinovaColors.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        AnimatedVisibility(visible = !collapsed, enter = labelEnter, exit = labelExit) {
            Text(
                text = "BROWSE",
                style = MaterialTheme.typography.labelMedium,
                color = CinovaColors.TextTertiary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                maxLines = 1,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = if (collapsed) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            DesktopRoute.entries.filter { it != DesktopRoute.DETAILS }.forEach { route ->
                val navItem: @Composable () -> Unit = {
                    SidebarNavItem(
                        route = route,
                        selected = route == currentRoute,
                        collapsed = collapsed,
                        animationsEnabled = animationsEnabled,
                        onClick = { onSelect(route) },
                    )
                }
                if (collapsed) {
                    TooltipArea(
                        tooltip = {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CinovaColors.SurfaceElevated)
                                    .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "${route.label} (${route.shortcutHint})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CinovaColors.TextPrimary,
                                )
                            }
                        },
                        delayMillis = 250,
                    ) {
                        navItem()
                    }
                } else {
                    navItem()
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Active profile / desktop status footer
        if (collapsed) {
            TooltipArea(
                tooltip = {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(CinovaColors.SurfaceElevated)
                            .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text("Profile: $activeProfileName", style = MaterialTheme.typography.labelMedium, color = CinovaColors.TextPrimary)
                    }
                },
                delayMillis = 250,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(CinovaColors.OrangePrimary.copy(alpha = 0.2f))
                        .border(1.dp, CinovaColors.OrangePrimary.copy(alpha = 0.5f), CircleShape)
                        .clickable { onSelect(DesktopRoute.PROFILES) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = activeProfileName.trim().firstOrNull()?.uppercase() ?: "M",
                        color = CinovaColors.OrangeSecondary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CinovaColors.GlassSurfaceElevated)
                    .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(12.dp))
                    .clickable { onSelect(DesktopRoute.PROFILES) }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(CinovaColors.OrangePrimary.copy(alpha = 0.22f))
                        .border(1.dp, CinovaColors.OrangePrimary.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = activeProfileName.trim().firstOrNull()?.uppercase() ?: "M",
                        color = CinovaColors.OrangeSecondary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = activeProfileName,
                        style = MaterialTheme.typography.titleSmall,
                        color = CinovaColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Switch profile · Ctrl+8",
                        style = MaterialTheme.typography.bodySmall,
                        color = CinovaColors.TextTertiary,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SidebarNavItem(
    route: DesktopRoute,
    selected: Boolean,
    collapsed: Boolean,
    animationsEnabled: Boolean,
    onClick: () -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val bg by animateColorAsState(
        targetValue = when {
            selected -> CinovaColors.OrangePrimary.copy(alpha = 0.16f)
            hovered -> CinovaColors.SurfaceHover
            else -> Color.Transparent
        },
        animationSpec = if (animationsEnabled) tween(CinovaMotion.HoverDurationMs) else snap(),
        label = "navBg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            selected -> CinovaColors.OrangePrimary.copy(alpha = 0.5f)
            hovered -> CinovaColors.GlassBorder
            else -> Color.Transparent
        },
        animationSpec = if (animationsEnabled) tween(CinovaMotion.HoverDurationMs) else snap(),
        label = "navBorder",
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            selected -> CinovaColors.OrangeSecondary
            hovered -> CinovaColors.TextPrimary
            else -> CinovaColors.TextSecondary
        },
        animationSpec = if (animationsEnabled) tween(CinovaMotion.HoverDurationMs) else snap(),
        label = "navIcon",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick)
            .padding(horizontal = if (collapsed) 8.dp else 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.Start,
    ) {
        if (!collapsed) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (selected) CinovaColors.OrangePrimary else Color.Transparent),
            )
            Spacer(Modifier.width(8.dp))
        }
        Icon(
            imageVector = route.icon,
            contentDescription = route.label,
            tint = iconTint,
            modifier = Modifier.size(19.dp),
        )
        if (!collapsed) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = route.label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) CinovaColors.TextPrimary else CinovaColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = route.shortcutHint,
                style = MaterialTheme.typography.labelMedium,
                color = CinovaColors.TextTertiary,
                fontSize = 10.sp,
                maxLines = 1,
            )
        }
    }
}
