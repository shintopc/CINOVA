/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.navigation

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Visual style presets for the CINOVA Bottom Navigation Bar. */
enum class NavBarStyle(val label: String, val subtitle: String) {
    GLASS_GLOW("Glass Glow", "Minimal glassmorphism with soft border"),
    ANIMATED_PILL("Animated Pill", "Smooth sliding active pill indicator"),
    OUTLINE_GLOW("Outline Glow", "Neon outer border and active outline"),
}

/** Selectable active-tab accent colors. */
enum class NavAccentColor(val label: String, val primary: Color, val secondary: Color) {
    RED("Red", Color(0xFFFF2E43), Color(0xFFE50914)),
    GOLD("Gold", Color(0xFFF5C46B), Color(0xFFD9963F)),
    PURPLE("Purple", Color(0xFFBA68C8), Color(0xFF8E24AA)),
    BLUE("Blue", Color(0xFF4FC3F7), Color(0xFF1976D2)),
    GREEN("Green", Color(0xFF66BB6A), Color(0xFF2E7D32)),
}

/** Outer border glow intensity presets. */
enum class NavGlowIntensity(val label: String, val multiplier: Float) {
    LOW("Low", 0.55f),
    MEDIUM("Medium", 1.0f),
    HIGH("High", 1.45f),
}

/** Rotating border animation speed presets. */
enum class NavAnimSpeed(val label: String, val rotationDurationMs: Int) {
    SLOW("Slow", 7000),
    NORMAL("Normal", 5500),
    FAST("Fast", 4000),
}

/** Full customization state for the Bottom Navigation Bar. */
@Immutable
data class NavBarStyleConfig(
    val customEnabled: Boolean = true,
    val style: NavBarStyle = NavBarStyle.GLASS_GLOW,
    val rotatingEdgeGlow: Boolean = true,
    val clickRipple: Boolean = true,
    val iconBounce: Boolean = true,
    val activePulseGlow: Boolean = true,
    val accentColor: NavAccentColor = NavAccentColor.RED,
    val glowIntensity: NavGlowIntensity = NavGlowIntensity.MEDIUM,
    val animationSpeed: NavAnimSpeed = NavAnimSpeed.NORMAL,
    val cornerRadiusDp: Float = 30f,
    val glowStrength: Float = 0.65f,
    val bgTransparency: Float = 0.56f,
)

/**
 * Persistence for Settings → Navigation Bar appearance and animation preferences.
 * Stored in `yu_nav_style` SharedPreferences so settings survive app restarts.
 */
object NavBarStylePrefs {
    private const val PREFS = "yu_nav_style"
    private val _config = MutableStateFlow(NavBarStyleConfig())
    val config: StateFlow<NavBarStyleConfig> = _config.asStateFlow()

    @Volatile
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _config.value = NavBarStyleConfig(
            customEnabled = p.getBoolean("custom_enabled", true),
            style = enumOf(p.getString("style", null), NavBarStyle.GLASS_GLOW),
            rotatingEdgeGlow = p.getBoolean("rotating_edge_glow", true),
            clickRipple = p.getBoolean("click_ripple", true),
            iconBounce = p.getBoolean("icon_bounce", true),
            activePulseGlow = p.getBoolean("active_pulse_glow", true),
            accentColor = enumOf(p.getString("accent_color", null), NavAccentColor.RED),
            glowIntensity = enumOf(p.getString("glow_intensity", null), NavGlowIntensity.MEDIUM),
            animationSpeed = enumOf(p.getString("animation_speed", null), NavAnimSpeed.NORMAL),
            cornerRadiusDp = p.getFloat("corner_radius", 30f).coerceIn(16f, 34f),
            glowStrength = p.getFloat("glow_strength", 0.65f).coerceIn(0.2f, 1.0f),
            bgTransparency = p.getFloat("bg_transparency", 0.56f).coerceIn(0.25f, 0.90f),
        )
        loaded = true
    }

    fun update(context: Context, transform: (NavBarStyleConfig) -> NavBarStyleConfig) {
        val next = transform(_config.value).let { c ->
            c.copy(
                cornerRadiusDp = c.cornerRadiusDp.coerceIn(16f, 34f),
                glowStrength = c.glowStrength.coerceIn(0.2f, 1.0f),
                bgTransparency = c.bgTransparency.coerceIn(0.25f, 0.90f),
            )
        }
        _config.value = next
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("custom_enabled", next.customEnabled)
            .putString("style", next.style.name)
            .putBoolean("rotating_edge_glow", next.rotatingEdgeGlow)
            .putBoolean("click_ripple", next.clickRipple)
            .putBoolean("icon_bounce", next.iconBounce)
            .putBoolean("active_pulse_glow", next.activePulseGlow)
            .putString("accent_color", next.accentColor.name)
            .putString("glow_intensity", next.glowIntensity.name)
            .putString("animation_speed", next.animationSpeed.name)
            .putFloat("corner_radius", next.cornerRadiusDp)
            .putFloat("glow_strength", next.glowStrength)
            .putFloat("bg_transparency", next.bgTransparency)
            .apply()
    }

    fun reset(context: Context) {
        update(context) { NavBarStyleConfig() }
    }

    private inline fun <reified T : Enum<T>> enumOf(name: String?, fallback: T): T =
        if (name == null) fallback else enumValues<T>().firstOrNull { it.name == name } ?: fallback
}
