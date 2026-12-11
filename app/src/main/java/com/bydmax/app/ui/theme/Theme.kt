package com.bydmax.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

object DashboardShapes {
    val CardShape = RoundedCornerShape(20.dp)
    val ButtonShape = RoundedCornerShape(13.dp)
}

private val DashboardDarkColorPalette = darkColors(
    primary = DashboardColors.Accent,
    secondary = DashboardColors.Demo,
    background = DashboardColors.Background,
    surface = DashboardColors.Surface,
    onPrimary = DashboardColors.Background,
    onSecondary = DashboardColors.Background,
    onBackground = DashboardColors.Text,
    onSurface = DashboardColors.Text
)

@Composable
fun DashboardTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colors = DashboardDarkColorPalette,
        typography = DashboardMaterialTypography,
        content = content
    )
}
