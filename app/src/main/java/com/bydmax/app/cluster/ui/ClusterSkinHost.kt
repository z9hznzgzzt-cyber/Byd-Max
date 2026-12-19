package com.bydmax.app.cluster.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bydmax.app.cluster.ClusterAppearanceConfig
import com.bydmax.app.cluster.ClusterDisplayMode
import com.bydmax.app.cluster.ClusterKartState
import com.bydmax.app.cluster.ClusterSkinId
import com.bydmax.app.cluster.ClusterTelemetryState
import com.bydmax.app.cluster.SecondaryDisplayInfo
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Host extensível das skins do cluster secundário (`displayId = 2`, 640×360 dp).
 *
 * - Suporta `backgroundLayer` opcional atrás do HUD para plugar CarPlay (`0.7.6`) e Mapa (`0.8.1`).
 * - Aplica `safeAreaInsetsDp` respeitando 640×360 dp e adapta Modo `17` à faixa central útil.
 * - Mantém animações curtas (`100 ms`) e recomposição leve a 60 fps.
 * - Exibe faixa discreta de alerta condicional somente no Modo `16`.
 * - Sobrepõe `CalibrationGridOverlay` em tempo real sem reiniciar o daemon.
 */
@Composable
fun ClusterSkinHost(
    telemetry: ClusterTelemetryState,
    config: ClusterAppearanceConfig,
    activeDisplayMode: ClusterDisplayMode,
    modifier: Modifier = Modifier,
    kartState: ClusterKartState = ClusterKartState(),
    displayInfo: SecondaryDisplayInfo = SecondaryDisplayInfo.unavailable(),
    onAutoCycleAdvance: (() -> Unit)? = null,
    backgroundLayer: (@Composable BoxScope.() -> Unit)? = null,
) {
    val palette = ClusterPalette.resolve(
        themeMode = config.themeMode,
        colorStyle = config.colorStyle,
        appColors = MaterialTheme.colors,
    )

    // Animações curtas (100 ms) para velocidade e potência
    val animatedSpeed by animateFloatAsState(
        targetValue = (telemetry.speedKmh ?: 0.0).toFloat().coerceIn(0f, 300f),
        animationSpec = tween(durationMillis = 100),
        label = "cluster_speed",
    )
    val animatedPower by animateFloatAsState(
        targetValue = (telemetry.powerKw ?: 0.0).toFloat().coerceIn(-150f, 300f),
        animationSpec = tween(durationMillis = 100),
        label = "cluster_power",
    )

    // Relógio local HH:mm atualizado a cada 15 s
    var clockText by remember { mutableStateOf(currentClockHm()) }
    LaunchedEffect(Unit) {
        while (true) {
            clockText = currentClockHm()
            delay(15_000L)
        }
    }

    // Rotação automática da Tela Central (0 = desligado, 8 s, 15 s)
    val availablePages = telemetry.availableCenterPages()
    LaunchedEffect(config.centerAutoCycleSec, availablePages.size, onAutoCycleAdvance) {
        val sec = config.centerAutoCycleSec
        if (sec > 0 && availablePages.size > 1 && onAutoCycleAdvance != null) {
            while (true) {
                delay(sec * 1000L)
                onAutoCycleAdvance()
            }
        }
    }

    val safe = config.safeAreaInsetsDp.clamped()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(if (backgroundLayer == null) palette.background else Color.Transparent),
    ) {
        // Camada de fundo extensível (futuro CarPlay 0.7.6 / Mapa 0.8.1)
        backgroundLayer?.invoke(this)

        val viewport = com.bydmax.app.cluster.ClusterViewportMetrics.fromDp(
            totalWidthDp = maxWidth.value.toInt().coerceAtLeast(320),
            totalHeightDp = maxHeight.value.toInt().coerceAtLeast(160),
            safeArea = safe,
        )
        val applyVerticalSafe = maxHeight.value.toInt() - safe.top - safe.bottom >= 160
        val effectiveTop = if (applyVerticalSafe) safe.top else 0
        val effectiveBottom = if (applyVerticalSafe) safe.bottom else 0

        // Container do HUD respeitando Safe Area normalmente (tanto em 640×240 dp quanto em 640×360 dp)
        val isHalf = activeDisplayMode == ClusterDisplayMode.HALF_17
        val hudModifier = Modifier
            .fillMaxSize()
            .padding(
                top = effectiveTop.dp,
                end = safe.right.dp,
                bottom = effectiveBottom.dp,
                start = safe.left.dp,
            )

        Column(modifier = hudModifier) {
            // Faixa discreta de alerta condicional (apenas no Modo 16)
            if (!isHalf && telemetry.activeAlert != null) {
                ClusterAlertBanner(alert = telemetry.activeAlert, palette = palette)
                Spacer(modifier = Modifier.height(3.dp))
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (config.skinId) {
                    ClusterSkinId.MINIMAL -> MinimalSkin(
                        telemetry = telemetry,
                        animatedSpeed = animatedSpeed,
                        animatedPowerKw = animatedPower,
                        centerPage = config.centerPage,
                        displayMode = activeDisplayMode,
                        palette = palette,
                        clockText = clockText,
                        hideNativeDuplicateBars = config.hideNativeDuplicateBars,
                        compactHeight = viewport.compactHeight,
                    )

                    ClusterSkinId.SPORT -> SportDualDialSkin(
                        telemetry = telemetry,
                        animatedSpeed = animatedSpeed,
                        animatedPowerKw = animatedPower,
                        centerPage = config.centerPage,
                        displayMode = activeDisplayMode,
                        palette = palette,
                        clockText = clockText,
                        hideNativeDuplicateBars = config.hideNativeDuplicateBars,
                        compactHeight = viewport.compactHeight,
                    )

                    ClusterSkinId.TELEMETRY -> TelemetryCleanSkin(
                        telemetry = telemetry,
                        animatedSpeed = animatedSpeed,
                        animatedPowerKw = animatedPower,
                        centerPage = config.centerPage,
                        displayMode = activeDisplayMode,
                        palette = palette,
                        clockText = clockText,
                        hideNativeDuplicateBars = config.hideNativeDuplicateBars,
                        compactHeight = viewport.compactHeight,
                    )

                    ClusterSkinId.KART -> KartModeSkin(
                        telemetry = telemetry,
                        kartState = kartState,
                        animatedSpeed = animatedSpeed,
                        animatedPowerKw = animatedPower,
                        displayMode = activeDisplayMode,
                        colorStyle = config.colorStyle,
                        palette = palette,
                        clockText = clockText,
                        hideNativeDuplicateBars = config.hideNativeDuplicateBars,
                        compactHeight = viewport.compactHeight,
                    )
                }
            }
        }

        // Grade de Calibração ao vivo por cima de tudo (sem reiniciar o daemon)
        CalibrationGridOverlay(
            mode = config.calibrationGridMode,
            safeAreaInsetsDp = safe,
            displayMode = activeDisplayMode,
            skinId = config.skinId,
            displayInfo = displayInfo,
        )
    }
}

private fun currentClockHm(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
