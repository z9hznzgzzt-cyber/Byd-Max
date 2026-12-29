package com.bydmax.app.ui.theme

import android.content.res.Configuration
import androidx.compose.ui.tooling.preview.Preview

/**
 * MultiPreview padrão para telas da Central BYD (`UI_SPEC.md` §5):
 * - 10,1" Compacta (`1024×576 dp`) Noite OLED e Dia Claro
 * - 12,8" Regular (`1280×720 dp`) Noite OLED e Dia Claro
 * - 15,6" Ampla (`1536×864 dp`) Noite OLED e Dia Claro
 * - 12,8" Retrato (`720×1280 dp`) Noite OLED
 */
@Preview(
    name = "BYD 10.1 Compacta (1024x576 dp) Dark",
    widthDp = 1024,
    heightDp = 576,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Preview(
    name = "BYD 10.1 Compacta (1024x576 dp) Light",
    widthDp = 1024,
    heightDp = 576,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
    showBackground = true,
    backgroundColor = 0xFFF2F4F7,
)
@Preview(
    name = "BYD 12.8 Regular (1280x720 dp) Dark",
    widthDp = 1280,
    heightDp = 720,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Preview(
    name = "BYD 12.8 Regular (1280x720 dp) Light",
    widthDp = 1280,
    heightDp = 720,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
    showBackground = true,
    backgroundColor = 0xFFF2F4F7,
)
@Preview(
    name = "BYD 15.6 Ampla (1536x864 dp) Dark",
    widthDp = 1536,
    heightDp = 864,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Preview(
    name = "BYD 15.6 Ampla (1536x864 dp) Light",
    widthDp = 1536,
    heightDp = 864,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
    showBackground = true,
    backgroundColor = 0xFFF2F4F7,
)
@Preview(
    name = "BYD 12.8 Retrato (720x1280 dp) Dark",
    widthDp = 720,
    heightDp = 1280,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF000000,
)
annotation class BydCentralPreviews

/**
 * MultiPreview padrão para mostradores do Cluster BYD (`UI_SPEC.md` §5):
 * - Cluster Compacto 8,8" (`640×240 dp` / `1280×480`)
 * - Cluster Wide HD 10,25"–12,3" (`960×360 dp` / `1920×720`)
 */
@Preview(
    name = "Cluster 8.8 Compacto (640x240 dp)",
    widthDp = 640,
    heightDp = 240,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Preview(
    name = "Cluster Wide HD (960x360 dp)",
    widthDp = 960,
    heightDp = 360,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF000000,
)
annotation class BydClusterPreviews
