package com.bydmax.app.cluster.engine

import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.bydmax.app.cluster.ClusterTelemetryState
import com.bydmax.app.cluster.ClusterThemeMode
import com.bydmax.app.cluster.SecondaryDisplayInfo
import com.bydmax.app.cluster.ui.MinimalClusterDial
import com.bydmax.app.cluster.ui.resolveMinimalDialDarkMode
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Projeção direta do mostrador Minimalista definitivo para o cluster secundário.
 * Substitui o antigo layout diagnóstico simples mantendo compatibilidade de assinatura.
 */
@Composable
fun SimpleClusterProjection(
    telemetry: ClusterTelemetryState,
    mode: ClusterMode,
    displayInfo: SecondaryDisplayInfo,
    themeMode: ClusterThemeMode = ClusterThemeMode.AUTO,
) {
    @Suppress("UNUSED_EXPRESSION")
    mode
    @Suppress("UNUSED_EXPRESSION")
    displayInfo

    var clock by remember { mutableStateOf(formatClock()) }
    LaunchedEffect(Unit) {
        while (true) {
            clock = formatClock()
            delay(15_000L)
        }
    }

    val isDark = resolveMinimalDialDarkMode(
        themeMode = themeMode,
        appIsDark = !MaterialTheme.colors.isLight,
    )

    MinimalClusterDial(
        telemetry = telemetry,
        isDark = isDark,
        clockText = clock,
    )
}

private fun formatClock(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
