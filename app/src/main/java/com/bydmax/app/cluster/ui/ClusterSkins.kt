package com.bydmax.app.cluster.ui

import androidx.compose.runtime.Composable
import com.bydmax.app.cluster.ClusterCenterPage
import com.bydmax.app.cluster.ClusterDisplayMode
import com.bydmax.app.cluster.ClusterTelemetryState
import kotlin.math.abs

/** Resultado geométrico utilitário de arco bidirecional de potência/regeneração. */
data class PowerDialArc(
    val startAngle: Float,
    val sweepAngle: Float,
    val zeroAngle: Float,
)

/**
 * Calcula ângulo inicial e varredura do arco de potência/regen (`-55..+145 kW`):
 * - `|powerKw| < 0.5`: sweep `0f` (nenhum arco aceso em 0 kW).
 * - `powerKw < -0.5`: sweep negativo a partir de `zeroAngle` (zona de regeneração).
 * - `powerKw > 0.5`: sweep positivo a partir de `zeroAngle` (zona de potência).
 */
fun computePowerDialArc(
    powerKw: Float,
    dialStartAngle: Float = 140f,
    dialSweepTotal: Float = 260f,
): PowerDialArc {
    val zeroFraction = 55f / 200f
    val zeroAngle = dialStartAngle + dialSweepTotal * zeroFraction
    if (abs(powerKw) < 0.5f) {
        return PowerDialArc(startAngle = zeroAngle, sweepAngle = 0f, zeroAngle = zeroAngle)
    }
    val sweep = if (powerKw < 0f) {
        val regenFrac = (abs(powerKw) / 55f).coerceIn(0f, 1f)
        -(regenFrac * (dialSweepTotal * zeroFraction))
    } else {
        val powerFrac = (powerKw / 145f).coerceIn(0f, 1f)
        powerFrac * (dialSweepTotal * (1f - zeroFraction))
    }
    return PowerDialArc(startAngle = zeroAngle, sweepAngle = sweep, zeroAngle = zeroAngle)
}

// ─────────────────────────────────────────────────────────────────────────────
// SKINS DO CLUSTER (`0.7.9`): MINIMALISTA + CLÁSSICO DIGITAL
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun MinimalSkin(
    telemetry: ClusterTelemetryState,
    animatedSpeed: Float,
    animatedPowerKw: Float,
    centerPage: ClusterCenterPage,
    displayMode: ClusterDisplayMode,
    palette: ClusterPalette,
    clockText: String,
    hideNativeDuplicateBars: Boolean = false,
    compactHeight: Boolean = false,
    hideBottomBar: Boolean = false,
) {
    @Suppress("UNUSED_EXPRESSION")
    centerPage
    @Suppress("UNUSED_EXPRESSION")
    displayMode
    @Suppress("UNUSED_EXPRESSION")
    hideNativeDuplicateBars
    @Suppress("UNUSED_EXPRESSION")
    compactHeight

    MinimalClusterDial(
        telemetry = telemetry,
        isDark = palette.isDark,
        clockText = clockText,
        animatedSpeed = animatedSpeed,
        animatedPowerKw = animatedPowerKw,
        hideBottomBar = hideBottomBar,
    )
}

@Composable
fun ClassicArcSkin(
    telemetry: ClusterTelemetryState,
    animatedSpeed: Float,
    animatedPowerKw: Float,
    palette: ClusterPalette,
    clockText: String,
) {
    ClassicArcClusterDial(
        telemetry = telemetry,
        isDark = palette.isDark,
        clockText = clockText,
        animatedSpeed = animatedSpeed,
        animatedPowerKw = animatedPowerKw,
    )
}
