package com.bydmax.app.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode

/**
 * Classes de largura lógica em `dp` para as centrais BYD em proporção 16:9 (`UI_SPEC.md` §5):
 * - [Compact]: `< 1120 dp` (ex.: `10,1"` `1024×576 dp` ou modo retrato)
 * - [Regular]: `1120..1400 dp` (ex.: `12,8"` `1280×720 dp`)
 * - [Wide]: `> 1400 dp` (ex.: `15,6"` `1536×864 dp`)
 */
enum class BydWindowSizeClass {
    Compact,
    Regular,
    Wide,
}

@Immutable
data class BydWindowMetrics(
    val sizeClass: BydWindowSizeClass = BydWindowSizeClass.Regular,
    val widthDp: Int = 1280,
    val heightDp: Int = 720,
    val isPortrait: Boolean = false,
    val supportsRotation: Boolean = true,
) {
    val isCompact: Boolean get() = sizeClass == BydWindowSizeClass.Compact
    val isWide: Boolean get() = sizeClass == BydWindowSizeClass.Wide
}

const val BYD_COMPACT_BREAKPOINT_DP = 1120
const val BYD_WIDE_BREAKPOINT_DP = 1400

fun resolveBydWindowSizeClass(widthDp: Int): BydWindowSizeClass = when {
    widthDp < BYD_COMPACT_BREAKPOINT_DP -> BydWindowSizeClass.Compact
    widthDp > BYD_WIDE_BREAKPOINT_DP -> BydWindowSizeClass.Wide
    else -> BydWindowSizeClass.Regular
}

/**
 * Respeita `EXIST_ROTATION` exposto pelo DiLink/Google OS:
 * quando `EXIST_ROTATION == 0` (ex.: centrais fixas `15,6"`), rotação deve ficar oculta/desativada.
 */
fun resolveBydRotationSupport(existRotationFlag: Int): Boolean = existRotationFlag != 0

fun readBydRotationSupport(context: Context): Boolean = try {
    val flag = Settings.System.getInt(context.contentResolver, "EXIST_ROTATION", -1)
    resolveBydRotationSupport(flag)
} catch (_: RuntimeException) {
    true
}

val LocalBydWindowMetrics = compositionLocalOf { BydWindowMetrics() }

@Composable
fun rememberBydWindowMetrics(): BydWindowMetrics {
    val config = LocalConfiguration.current
    val widthDp = config.screenWidthDp
    val heightDp = config.screenHeightDp
    val isInspection = LocalInspectionMode.current
    val context = LocalContext.current
    val supportsRotation = remember(context, isInspection) {
        if (isInspection) true else readBydRotationSupport(context)
    }
    return remember(widthDp, heightDp, supportsRotation) {
        BydWindowMetrics(
            sizeClass = resolveBydWindowSizeClass(widthDp),
            widthDp = widthDp,
            heightDp = heightDp,
            isPortrait = heightDp > widthDp,
            supportsRotation = supportsRotation,
        )
    }
}
