package com.bydmax.app.ui.theme

import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Colors
import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp

object DashboardShapes {
    val CardShape = RoundedCornerShape(20.dp)
    val ButtonShape = RoundedCornerShape(13.dp)
    val UiSpecCardShape = RoundedCornerShape(24.dp)
    val UiSpecButtonShape = RoundedCornerShape(16.dp)
    val TileShape = RoundedCornerShape(16.dp)
    val CapsuleShape = CircleShape
}

/** Tokens oficiais de cor do `UI_SPEC.md` (Dia Claro e Noite OLED) para Previews e telas Compose. */
object BydUiSpecColors {
    // Semânticas (sistema estrito de 4 cores — sem seletor de cor de destaque)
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
    val LightGlassControlBg = Color(0xC7FFFFFF)
    val LightGlassBorderTop = Color(0xB3FFFFFF)
    val LightGlassBorderBottom = Color(0x47CBD5E1)
    val LightVeilHome = Color(0x6BF2F4F7)
    val LightVeilDeep = Color(0x9EF2F4F7)

    // Modo Escuro OLED (Noite)
    val DarkCanvas = Color(0xFF000000)
    val DarkElevated = Color(0xFF12161C)
    val DarkSubtle = Color(0xFF1E232B)
    val DarkTextPrimary = Color(0xFFF3F4F6)
    val DarkTextSecondary = Color(0xFF9CA3AF)
    val DarkDivider = Color(0xFF262C36)
    val DarkGlassControlBg = Color(0xC71A1F28)
    val DarkGlassBorderTop = Color(0x24FFFFFF)
    val DarkGlassBorderBottom = Color(0x12FFFFFF)
    val DarkVeilHome = Color(0x70000000)
    val DarkVeilDeep = Color(0xA8000000)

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

/** Exposição reativa do tema efetivo (Dia vs Noite OLED) para qualquer composable filho. */
val LocalBydDarkTheme = compositionLocalOf { true }

/** Modo selecionado atualmente (`Automático`, `Dia` ou `Noite`). */
val LocalBydThemeMode = compositionLocalOf { BydThemeMode.AUTO }

/** Nível global de transparência das superfícies (`Padrão` ou `Vidro`). */
val LocalBydGlassLevel = compositionLocalOf { BydGlassLevel.DEFAULT }

/** Resolve o modo escuro a partir de `Configuration.uiMode` no modo de inspeção (`@Preview`). */
fun resolvePreviewDarkMode(uiMode: Int): Boolean =
    (uiMode and Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_NO

/** Tema determinístico preview-safe usando os tokens do `UI_SPEC.md` (Dia e Noite). */
@Composable
fun DashboardPreviewTheme(
    dark: Boolean = true,
    mode: BydThemeMode = if (dark) BydThemeMode.NIGHT_OLED else BydThemeMode.DAY,
    glassLevel: BydGlassLevel = BydGlassLevel.DEFAULT,
    content: @Composable () -> Unit,
) {
    val windowMetrics = rememberBydWindowMetrics()
    CompositionLocalProvider(
        LocalBydWindowMetrics provides windowMetrics,
        LocalBydDarkTheme provides dark,
        LocalBydThemeMode provides mode,
        LocalBydGlassLevel provides glassLevel,
    ) {
        MaterialTheme(
            colors = BydUiSpecColors.materialColors(dark = dark),
            typography = DashboardMaterialTypography,
            content = content,
        )
    }
}

/**
 * Tema global do BYD Max (`UI_SPEC.md` §2.1):
 * observa [BydThemeRepository] e `Configuration.uiMode` para atualizar ao vivo
 * todas as telas Compose (`Início`, `Barra`, `Configurações`, `Cluster`, `CarPlay`, `Bem-vindo`).
 */
@Composable
fun DashboardTheme(content: @Composable () -> Unit) {
    if (LocalInspectionMode.current) {
        val isDark = resolvePreviewDarkMode(LocalConfiguration.current.uiMode)
        DashboardPreviewTheme(dark = isDark, content = content)
        return
    }
    val context = LocalContext.current
    val repo = remember(context) { BydThemeRepository.shared(context) }
    val prefs = remember(context) {
        context.applicationContext.getSharedPreferences(
            SharedPrefsBydThemePreferencesStore.PREFS_NAME,
            android.content.Context.MODE_PRIVATE,
        )
    }
    DisposableEffect(repo, prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == SharedPrefsBydThemePreferencesStore.KEY_GLOBAL_THEME_MODE ||
                key == SharedPrefsBydThemePreferencesStore.KEY_GLOBAL_GLASS_LEVEL ||
                key == SharedPrefsBydThemePreferencesStore.KEY_LEGACY_MODE ||
                key == null
            ) {
                repo.reload()
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val mode by repo.mode.collectAsState()
    val glassLevel by repo.glassLevel.collectAsState()
    val uiMode = LocalConfiguration.current.uiMode
    val isDark = resolveBydDarkThemeFromUiMode(mode, uiMode)
    val windowMetrics = rememberBydWindowMetrics()
    CompositionLocalProvider(
        LocalBydWindowMetrics provides windowMetrics,
        LocalBydDarkTheme provides isDark,
        LocalBydThemeMode provides mode,
        LocalBydGlassLevel provides glassLevel,
    ) {
        MaterialTheme(
            colors = BydUiSpecColors.materialColors(dark = isDark),
            typography = DashboardMaterialTypography,
            content = content,
        )
    }
}
