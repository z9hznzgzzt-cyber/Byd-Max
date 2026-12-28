package com.bydmax.app.ui.theme

import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Colors
import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.bydmax.app.ThemeManager

object DashboardShapes {
    val CardShape = RoundedCornerShape(20.dp)
    val ButtonShape = RoundedCornerShape(13.dp)
    val UiSpecCardShape = RoundedCornerShape(24.dp)
    val UiSpecButtonShape = RoundedCornerShape(16.dp)
}

/** Tokens oficiais de cor do `UI_SPEC.md` (Dia Claro e Noite OLED) para Previews e telas Compose. */
object BydUiSpecColors {
    // Semânticas (sistema estrito de 4 cores)
    val Positive = Color(0xFF00A86B) // Verde Esmeralda
    val Negative = Color(0xFFE53935) // Vermelho Térmico
    val Warning = Color(0xFFF59E0B)  // Âmbar
    val Info = Color(0xFF2B82F6)     // Azul Fluxo

    // Modo Claro (Dia)
    val LightCanvas = Color(0xFFF2F4F7)
    val LightElevated = Color(0xFFFFFFFF)
    val LightSubtle = Color(0xFFD8DEE6)
    val LightTextPrimary = Color(0xFF111827)
    val LightTextSecondary = Color(0xFF4B5563)
    val LightDivider = Color(0xFFE5E7EB)

    // Modo Escuro OLED (Noite)
    val DarkCanvas = Color(0xFF000000)
    val DarkElevated = Color(0xFF12161C)
    val DarkSubtle = Color(0xFF1E232B)
    val DarkTextPrimary = Color(0xFFF3F4F6)
    val DarkTextSecondary = Color(0xFF9CA3AF)
    val DarkDivider = Color(0xFF262C36)

    fun materialColors(dark: Boolean): Colors = if (!dark) {
        lightColors(
            primary = Info,
            primaryVariant = LightSubtle,
            secondary = Positive,
            error = Negative,
            background = LightCanvas,
            surface = LightElevated,
            onPrimary = Color.White,
            onSecondary = Color.White,
            onBackground = LightTextPrimary,
            onSurface = LightTextPrimary,
        )
    } else {
        darkColors(
            primary = Info,
            primaryVariant = DarkSubtle,
            secondary = Positive,
            error = Negative,
            background = DarkCanvas,
            surface = DarkElevated,
            onPrimary = Color.White,
            onSecondary = Color.White,
            onBackground = DarkTextPrimary,
            onSurface = DarkTextPrimary,
        )
    }
}

/** Resolve o modo escuro a partir de `Configuration.uiMode` no modo de inspeção (`@Preview`). */
fun resolvePreviewDarkMode(uiMode: Int): Boolean =
    (uiMode and Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_NO

/** Tema determinístico preview-safe usando os tokens do `UI_SPEC.md` (Dia e Noite OLED). */
@Composable
fun DashboardPreviewTheme(
    dark: Boolean = true,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colors = BydUiSpecColors.materialColors(dark = dark),
        typography = DashboardMaterialTypography,
        content = content,
    )
}

@Composable
fun DashboardTheme(content: @Composable () -> Unit) {
    if (LocalInspectionMode.current) {
        val isDark = resolvePreviewDarkMode(LocalConfiguration.current.uiMode)
        DashboardPreviewTheme(dark = isDark, content = content)
        return
    }
    val context = LocalContext.current
    val manager = remember(context) { ThemeManager(context) }
    val uiMode = LocalConfiguration.current.uiMode
    var palette by remember(manager, uiMode) { mutableStateOf(manager.resolve(uiMode)) }
    DisposableEffect(manager, uiMode) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            palette = manager.resolve(uiMode)
        }
        manager.prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { manager.prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val p = palette
    val colors = (if (p.light) lightColors() else darkColors()).copy(
        primary = Color(p.accent), primaryVariant = Color(p.button),
        secondary = Color(p.demo), background = Color(p.base), surface = Color(p.surface),
        onPrimary = Color(p.ink), onSecondary = Color(p.ink),
        onBackground = Color(p.text),
        onSurface = Color(p.text),
    )
    MaterialTheme(colors = colors, typography = DashboardMaterialTypography, content = content)
}
