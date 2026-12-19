package com.bydmax.app.cluster.ui

import androidx.compose.material.Colors
import androidx.compose.ui.graphics.Color
import com.bydmax.app.cluster.ClusterColorStyle
import com.bydmax.app.cluster.ClusterThemeMode

/** Paleta resolvida para renderização das skins do cluster em 640×360 dp. */
data class ClusterPalette(
    val isDark: Boolean,
    val background: Color,
    val surfaceSubtle: Color,
    val hairline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accentPrimary: Color,
    val evGreen: Color,
    val fuelAmber: Color,
    val regenCyan: Color,
    val powerHighRed: Color,
    val trackBackground: Color,
    val badgeBorder: Color,
    val alertWarningBg: Color,
    val alertCriticalBg: Color,
) {
    fun powerColor(powerKw: Double): Color = when {
        powerKw < -1.0 -> regenCyan
        powerKw > 90.0 -> powerHighRed
        powerKw > 45.0 -> fuelAmber
        else -> accentPrimary
    }

    fun flowColor(flow: String?): Color = when (flow?.uppercase()) {
        "EV", "BEV" -> evGreen
        "REGEN" -> regenCyan
        "HEV" -> fuelAmber
        else -> textPrimary
    }

    companion object {
        fun resolve(
            themeMode: ClusterThemeMode,
            colorStyle: ClusterColorStyle,
            appColors: Colors,
        ): ClusterPalette {
            val isDark = when (themeMode) {
                ClusterThemeMode.DARK -> true
                ClusterThemeMode.LIGHT -> false
                ClusterThemeMode.AUTO -> !appColors.isLight
            }

            val bg = if (isDark) Color(0xFF000000) else Color(0xFFF3F6FA)
            val surface = if (isDark) Color(0xFF111827) else Color(0xFFFFFFFF)
            val hairline = if (isDark) Color(0xFF233044) else Color(0xFFD5DDE8)
            val textPrimary = if (isDark) Color(0xFFF8FAFC) else Color(0xFF111827)
            val textSecondary = if (isDark) Color(0xFFCBD5E1) else Color(0xFF334155)
            val textMuted = if (isDark) Color(0xFF7B8BA3) else Color(0xFF64748B)
            val track = if (isDark) Color(0xFF1E293B) else Color(0xFFDCE3EC)

            return when (colorStyle) {
                ClusterColorStyle.MONOCHROME -> {
                    val mono = if (isDark) Color(0xFFF8FAFC) else Color(0xFF111827)
                    val monoSoft = if (isDark) Color(0xFFCBD5E1) else Color(0xFF334155)
                    ClusterPalette(
                        isDark = isDark,
                        background = bg,
                        surfaceSubtle = surface,
                        hairline = hairline,
                        textPrimary = mono,
                        textSecondary = monoSoft,
                        textMuted = textMuted,
                        accentPrimary = mono,
                        evGreen = mono,
                        fuelAmber = monoSoft,
                        regenCyan = monoSoft,
                        powerHighRed = mono,
                        trackBackground = track,
                        badgeBorder = mono.copy(alpha = 0.5f),
                        alertWarningBg = if (isDark) Color(0xFF2A2F3A) else Color(0xFFE2E8F0),
                        alertCriticalBg = if (isDark) Color(0xFF3B2428) else Color(0xFFFEE2E2),
                    )
                }

                ClusterColorStyle.FOLLOW_THEME -> {
                    val primary = appColors.primary
                    val secondary = appColors.secondary
                    ClusterPalette(
                        isDark = isDark,
                        background = bg,
                        surfaceSubtle = surface,
                        hairline = hairline,
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                        textMuted = textMuted,
                        accentPrimary = primary,
                        evGreen = primary,
                        fuelAmber = secondary,
                        regenCyan = primary.copy(alpha = 0.85f),
                        powerHighRed = secondary,
                        trackBackground = track,
                        badgeBorder = primary.copy(alpha = 0.55f),
                        alertWarningBg = secondary.copy(alpha = 0.2f),
                        alertCriticalBg = Color(0xFFDC2626).copy(alpha = 0.25f),
                    )
                }

                ClusterColorStyle.MULTICOLOR -> {
                    val cyan = if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
                    val green = if (isDark) Color(0xFF22C55E) else Color(0xFF15803D)
                    val amber = if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706)
                    val red = if (isDark) Color(0xFFEF4444) else Color(0xFFDC2626)
                    ClusterPalette(
                        isDark = isDark,
                        background = bg,
                        surfaceSubtle = surface,
                        hairline = hairline,
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                        textMuted = textMuted,
                        accentPrimary = cyan,
                        evGreen = green,
                        fuelAmber = amber,
                        regenCyan = cyan,
                        powerHighRed = red,
                        trackBackground = track,
                        badgeBorder = cyan.copy(alpha = 0.55f),
                        alertWarningBg = amber.copy(alpha = 0.22f),
                        alertCriticalBg = red.copy(alpha = 0.28f),
                    )
                }
            }
        }
    }
}
