package com.bydmax.app.ui.theme

import androidx.compose.material.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object DashboardTypography {
    val Body = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        color = DashboardColors.Muted,
        platformStyle = PlatformTextStyle(includeFontPadding = true),
    )

    val CardTitle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 24.sp,
        color = DashboardColors.Text,
        platformStyle = PlatformTextStyle(includeFontPadding = true),
    )

    val ButtonLabel = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        color = DashboardColors.Text,
        platformStyle = PlatformTextStyle(includeFontPadding = true),
    )
}

val DashboardMaterialTypography = Typography(
    defaultFontFamily = FontFamily.SansSerif,
    h5 = DashboardTypography.CardTitle.copy(color = Color.Unspecified),
    body2 = DashboardTypography.Body.copy(color = Color.Unspecified),
    button = DashboardTypography.ButtonLabel.copy(color = Color.Unspecified),
    /* Example override for additional styles if defined in dashboard_styles.xml:
    h6 = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp
    )
    */
)
