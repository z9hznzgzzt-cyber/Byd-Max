package com.bydmax.app.cluster.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.bydmax.app.carplay.CompanionNowPlaying
import com.bydmax.app.carplay.CompanionTurnMetadata
import com.bydmax.app.cluster.ClusterAppearanceConfig
import com.bydmax.app.cluster.ClusterDisplayMode
import com.bydmax.app.cluster.ClusterExperienceStateMachine
import com.bydmax.app.cluster.ClusterKartState
import com.bydmax.app.cluster.ClusterRenderMode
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
    carPlayConnected: Boolean = false,
    carPlayStreamActive: Boolean = false,
    turnMetadata: CompanionTurnMetadata = CompanionTurnMetadata(),
    nowPlaying: CompanionNowPlaying = CompanionNowPlaying(),
    onAutoCycleAdvance: (() -> Unit)? = null,
    backgroundLayer: (@Composable BoxScope.() -> Unit)? = null,
) {
    @Suppress("UNUSED_EXPRESSION")
    kartState
    val palette = ClusterPalette.resolve(
        themeMode = config.themeMode,
        colorStyle = config.colorStyle,
        appColors = MaterialTheme.colors,
    )
    val experienceState = remember(config.skinId, config.dualCompactMode, carPlayConnected, carPlayStreamActive) {
        ClusterExperienceStateMachine.evaluate(
            activeSkin = config.skinId,
            carPlayConnected = carPlayConnected,
            carPlayStreamActive = carPlayStreamActive,
            dualCompactMode = config.dualCompactMode,
        )
    }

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

    val hasVisibleCarPlayBg = backgroundLayer != null && experienceState.keepCarPlaySurfaceMounted

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(if (!hasVisibleCarPlayBg) palette.background else Color.Black),
    ) {
        // Camada de fundo persistente para CarPlay em modos híbrido/tela cheia (sem recriar Surface)
        if (hasVisibleCarPlayBg) {
            backgroundLayer.invoke(this)
        }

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
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Crossfade(
                    targetState = experienceState.renderMode,
                    animationSpec = tween(durationMillis = 180),
                    label = "cluster_theme_mode",
                ) { renderMode ->
                    when (renderMode) {
                        ClusterRenderMode.PURE_MINIMAL -> MinimalSkin(
                            telemetry = telemetry,
                            animatedSpeed = animatedSpeed,
                            animatedPowerKw = animatedPower,
                            centerPage = config.centerPage,
                            displayMode = activeDisplayMode,
                            palette = palette,
                            clockText = clockText,
                            hideNativeDuplicateBars = config.hideNativeDuplicateBars,
                            compactHeight = viewport.compactHeight,
                            hideBottomBar = config.minimalHideBottomBar,
                        )

                        ClusterRenderMode.PURE_CLASSIC_ARC -> ClassicArcSkin(
                            telemetry = telemetry,
                            animatedSpeed = animatedSpeed,
                            animatedPowerKw = animatedPower,
                            palette = palette,
                            clockText = clockText,
                        )

                        ClusterRenderMode.DUAL_DASHBOARD -> DualClusterDial(
                            telemetry = telemetry,
                            isDark = palette.isDark,
                            clockText = clockText,
                            animatedSpeed = animatedSpeed,
                            animatedPowerKw = animatedPower,
                            turnMetadata = turnMetadata,
                            nowPlaying = nowPlaying,
                            cardPage = config.dualCardPage,
                            enabledPages = config.dualEnabledPages,
                            graphMetric = config.hybridGraphMetric,
                            customMetrics = config.hybridCustomMetrics,
                            compactMode = config.dualCompactMode,
                            carPlayLive = carPlayConnected && carPlayStreamActive,
                        )

                        ClusterRenderMode.HYBRID_LIVE_MAP -> ClusterCarPlayHybridOverlay(
                            telemetry = telemetry,
                            isDark = palette.isDark,
                            clockText = clockText,
                            animatedSpeed = animatedSpeed,
                            animatedPowerKw = animatedPower,
                            turnMetadata = turnMetadata,
                            nowPlaying = nowPlaying,
                            cardPage = config.hybridCardPage,
                            enabledPages = config.hybridEnabledPages,
                            graphMetric = config.hybridGraphMetric,
                            customMetrics = config.hybridCustomMetrics,
                        )

                        ClusterRenderMode.CARPLAY_LIVE_FULL -> ClusterCarPlayFullOverlay(
                            telemetry = telemetry,
                            isDark = palette.isDark,
                            clockText = clockText,
                            animatedSpeed = animatedSpeed,
                            turnMetadata = turnMetadata,
                        )

                        ClusterRenderMode.HYBRID_FALLBACK_GAUGE,
                        ClusterRenderMode.CARPLAY_FALLBACK_GAUGE,
                        -> Box(modifier = Modifier.fillMaxSize()) {
                            MinimalSkin(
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
                            experienceState.fallbackBannerText?.let { fallbackMsg ->
                                ClusterCarPlayFallbackChip(
                                    text = fallbackMsg,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(10.dp),
                                )
                            }
                        }
                    }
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
