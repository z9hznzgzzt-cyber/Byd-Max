package com.bydmax.app.ui.theme

import android.content.SharedPreferences
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bydmax.app.ThemeManager

object DashboardShapes {
    val CardShape = RoundedCornerShape(20.dp)
    val ButtonShape = RoundedCornerShape(13.dp)
}

@Composable
fun DashboardTheme(content: @Composable () -> Unit) {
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
