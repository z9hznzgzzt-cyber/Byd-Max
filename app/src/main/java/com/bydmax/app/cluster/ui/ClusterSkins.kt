package com.bydmax.app.cluster.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.cluster.ClusterCenterPage
import com.bydmax.app.cluster.ClusterColorStyle
import com.bydmax.app.cluster.ClusterDisplayMode
import com.bydmax.app.cluster.ClusterKartState
import com.bydmax.app.cluster.ClusterTelemetryState
import com.bydmax.app.cluster.KartZeroToHundredPhase
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Resultado geométrico do arco bidirecional de potência/regeneração do Sport Dual-Dial. */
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
// 1. SKIN MINIMALISTA (MINIMAL)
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
) {
    val isHalf = displayMode == ClusterDisplayMode.HALF_17
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = if (hideNativeDuplicateBars) Arrangement.SpaceEvenly else Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!hideNativeDuplicateBars) {
            ClusterTopBar(
                telemetry = telemetry,
                palette = palette,
                clockText = clockText,
                compact = isHalf || compactHeight,
                pillBadges = true,
            )
        }

        // Velocímetro grande na metade superior (acima do aro do volante)
        val speedSp = when {
            compactHeight -> 48.sp
            isHalf -> 56.sp
            else -> 72.sp
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(top = if (isHalf || compactHeight) 0.dp else 4.dp),
        ) {
            Text(
                text = animatedSpeed.roundToInt().toString(),
                style = tabularStyle(
                    fontSize = speedSp,
                    color = palette.textPrimary,
                    fontWeight = FontWeight.Bold,
                ),
                lineHeight = speedSp,
            )
            Text(
                text = "KM/H",
                style = tabularStyle(9.sp, palette.textMuted, FontWeight.SemiBold, 1.4.sp),
            )
        }

        // Barra horizontal bidirecional REGEN ← 0 → POWER
        ClusterBidirectionalPowerBar(
            powerKw = animatedPowerKw,
            palette = palette,
            showLabels = true,
            barHeight = if (isHalf || compactHeight) 4.5.dp else 6.dp,
            modifier = Modifier
                .fillMaxWidth(if (isHalf) 0.92f else 0.72f)
                .padding(vertical = if (compactHeight) 1.dp else 2.dp),
        )

        // Tela Central em layout HORIZONTAL
        ClusterCenterWidget(
            telemetry = telemetry,
            requestedPage = centerPage,
            layout = CenterWidgetLayout.HORIZONTAL,
            palette = palette,
            modifier = Modifier
                .fillMaxWidth(if (isHalf) 0.94f else 0.72f)
                .height(if (compactHeight) 64.dp else if (isHalf) 74.dp else 82.dp),
        )

        if (!hideNativeDuplicateBars) {
            ClusterBottomEnergyBar(telemetry = telemetry, palette = palette, compact = isHalf || compactHeight)
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 2. SKIN SPORT DUAL-DIAL (SPORT)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun SportDualDialSkin(
    telemetry: ClusterTelemetryState,
    animatedSpeed: Float,
    animatedPowerKw: Float,
    centerPage: ClusterCenterPage,
    displayMode: ClusterDisplayMode,
    palette: ClusterPalette,
    clockText: String,
    hideNativeDuplicateBars: Boolean = false,
    compactHeight: Boolean = false,
) {
    val isHalf = displayMode == ClusterDisplayMode.HALF_17
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!hideNativeDuplicateBars) {
            ClusterTopBar(
                telemetry = telemetry,
                palette = palette,
                clockText = clockText,
                compact = isHalf || compactHeight,
                pillBadges = false,
            )
        }

        if (!isHalf) {
            // Modo 16: dois arcos circulares simétricos + ClusterCenterWidget STANDARD no centro
            val dialSize = if (compactHeight) 152.dp else 192.dp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = if (compactHeight) 2.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                SpeedCircularDial(
                    speedKmh = animatedSpeed,
                    palette = palette,
                    diameter = dialSize,
                    speedFontSize = if (compactHeight) 36.sp else 44.sp,
                )

                ClusterCenterWidget(
                    telemetry = telemetry,
                    requestedPage = centerPage,
                    layout = CenterWidgetLayout.STANDARD,
                    palette = palette,
                    modifier = Modifier
                        .width(156.dp)
                        .height(if (compactHeight) 142.dp else 166.dp),
                )

                PowerCircularDial(
                    powerKw = animatedPowerKw,
                    engineRpm = if (telemetry.isBevOnly) null else telemetry.engineRpm,
                    showIceSub = !telemetry.isBevOnly,
                    palette = palette,
                    diameter = dialSize,
                    powerFontSize = if (compactHeight) 28.sp else 36.sp,
                )
            }
        } else {
            // Modo 17: arcos menores acima + ClusterCenterWidget HORIZONTAL abaixo
            val dialSize = if (compactHeight) 104.dp else 132.dp
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 2.dp),
                verticalArrangement = Arrangement.SpaceEvenly,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SpeedCircularDial(
                        speedKmh = animatedSpeed,
                        palette = palette,
                        diameter = dialSize,
                        speedFontSize = if (compactHeight) 26.sp else 32.sp,
                    )
                    PowerCircularDial(
                        powerKw = animatedPowerKw,
                        engineRpm = if (telemetry.isBevOnly) null else telemetry.engineRpm,
                        showIceSub = !telemetry.isBevOnly,
                        palette = palette,
                        diameter = dialSize,
                        powerFontSize = if (compactHeight) 22.sp else 26.sp,
                    )
                }

                ClusterCenterWidget(
                    telemetry = telemetry,
                    requestedPage = centerPage,
                    layout = CenterWidgetLayout.HORIZONTAL,
                    palette = palette,
                    modifier = Modifier
                        .fillMaxWidth(0.94f)
                        .height(if (compactHeight) 62.dp else 74.dp),
                )
            }
        }

        if (!hideNativeDuplicateBars) {
            ClusterBottomEnergyBar(telemetry = telemetry, palette = palette, compact = isHalf || compactHeight)
        }
    }
}

@Composable
private fun SpeedCircularDial(
    speedKmh: Float,
    palette: ClusterPalette,
    diameter: Dp,
    speedFontSize: androidx.compose.ui.unit.TextUnit,
) {
    val fraction = (speedKmh / 200f).coerceIn(0f, 1f)
    Box(
        modifier = Modifier.size(diameter),
        contentAlignment = Alignment.Center,
    ) {
        DialArcCanvas(
            fraction = fraction,
            activeColor = palette.accentPrimary,
            trackColor = palette.trackBackground,
            tickColor = palette.textMuted.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxSize(),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = speedKmh.roundToInt().toString(),
                style = tabularStyle(speedFontSize, palette.textPrimary, FontWeight.Bold),
            )
            Text(
                text = "KM/H",
                style = tabularStyle(9.sp, palette.textMuted, FontWeight.SemiBold, 1.2.sp),
            )
        }
    }
}

@Composable
private fun PowerCircularDial(
    powerKw: Float,
    engineRpm: Int?,
    showIceSub: Boolean,
    palette: ClusterPalette,
    diameter: Dp,
    powerFontSize: androidx.compose.ui.unit.TextUnit,
) {
    val arc = computePowerDialArc(powerKw)
    val activeColor = palette.powerColor(powerKw.toDouble())
    Box(
        modifier = Modifier.size(diameter),
        contentAlignment = Alignment.Center,
    ) {
        DialArcCanvas(
            activeStartAngle = arc.startAngle,
            activeSweepAngle = arc.sweepAngle,
            zeroMarkerAngle = arc.zeroAngle,
            activeColor = activeColor,
            trackColor = palette.trackBackground,
            tickColor = palette.textMuted.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxSize(),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val sign = if (powerKw > 0.4f) "+" else ""
            Text(
                text = "$sign${powerKw.roundToInt()}",
                style = tabularStyle(powerFontSize, activeColor, FontWeight.Bold),
            )
            Text(
                text = "kW",
                style = tabularStyle(9.sp, palette.textMuted, FontWeight.SemiBold, 1.sp),
            )
            if (showIceSub) {
                Spacer(modifier = Modifier.height(4.dp))
                val rpmText = if (engineRpm != null && engineRpm > 50) "$engineRpm RPM" else "ICE OFF"
                val rpmColor = if (engineRpm != null && engineRpm > 50) palette.fuelAmber else palette.textMuted
                Text(
                    text = rpmText,
                    style = tabularStyle(8.5.sp, rpmColor, FontWeight.SemiBold, 0.5.sp),
                )
            }
        }
    }
}

@Composable
private fun DialArcCanvas(
    fraction: Float = 0f,
    activeStartAngle: Float? = null,
    activeSweepAngle: Float? = null,
    zeroMarkerAngle: Float? = null,
    activeColor: Color,
    trackColor: Color,
    tickColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val strokeW = 7.dp.toPx()
        val inset = strokeW + 6.dp.toPx()
        val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
        val topLeft = Offset(inset, inset)
        val startAngle = 140f
        val sweepTotal = 260f

        // Trilha de fundo
        drawArc(
            color = trackColor,
            startAngle = startAngle,
            sweepAngle = sweepTotal,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeW, cap = StrokeCap.Round),
        )

        // Arco ativo (unidirecional para velocidade ou bidirecional a partir de 0 kW)
        val resolvedStart = activeStartAngle ?: startAngle
        val resolvedSweep = activeSweepAngle ?: (sweepTotal * fraction)
        if (abs(resolvedSweep) > 0.5f) {
            drawArc(
                color = activeColor,
                startAngle = resolvedStart,
                sweepAngle = resolvedSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round),
            )
        }

        // Marcação radial de 0 kW no dial bidirecional
        if (zeroMarkerAngle != null) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = (size.minDimension / 2f) - inset
            val rad = zeroMarkerAngle * PI / 180.0
            val x1 = cx + ((r + strokeW * 0.55f) * cos(rad)).toFloat()
            val y1 = cy + ((r + strokeW * 0.55f) * sin(rad)).toFloat()
            val x2 = cx + ((r - strokeW * 0.65f) * cos(rad)).toFloat()
            val y2 = cy + ((r - strokeW * 0.65f) * sin(rad)).toFloat()
            drawLine(
                color = tickColor.copy(alpha = 0.95f),
                start = Offset(x1, y1),
                end = Offset(x2, y2),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        // Marcações radiais (ticks)
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outerR = (size.minDimension / 2f) - inset - strokeW * 0.7f
        val tickCount = 10
        for (i in 0..tickCount) {
            val angleDeg = startAngle + (sweepTotal * i / tickCount)
            val rad = angleDeg * PI / 180.0
            val major = i % 2 == 0
            val len = if (major) 7.dp.toPx() else 4.dp.toPx()
            val x1 = cx + (outerR * cos(rad)).toFloat()
            val y1 = cy + (outerR * sin(rad)).toFloat()
            val x2 = cx + ((outerR - len) * cos(rad)).toFloat()
            val y2 = cy + ((outerR - len) * sin(rad)).toFloat()
            drawLine(
                color = if (major) tickColor else tickColor.copy(alpha = 0.5f),
                start = Offset(x1, y1),
                end = Offset(x2, y2),
                strokeWidth = if (major) 1.4.dp.toPx() else 1.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 3. SKIN TELEMETRIA CLEAN (TELEMETRY)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun TelemetryCleanSkin(
    telemetry: ClusterTelemetryState,
    animatedSpeed: Float,
    animatedPowerKw: Float,
    centerPage: ClusterCenterPage,
    displayMode: ClusterDisplayMode,
    palette: ClusterPalette,
    clockText: String,
    hideNativeDuplicateBars: Boolean = false,
    compactHeight: Boolean = false,
) {
    val isHalf = displayMode == ClusterDisplayMode.HALF_17
    val systemItems = buildSystemTelemetryItems(telemetry, palette, includeAmbient = isHalf)

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        if (!hideNativeDuplicateBars) {
            ClusterTopBar(
                telemetry = telemetry,
                palette = palette,
                clockText = clockText,
                compact = isHalf || compactHeight,
                pillBadges = false,
            )
        }

        if (!isHalf) {
            // Modo 16: 3 blocos lado a lado com divisores hairline
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = if (compactHeight) 3.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Esquerda: Velocidade grande + kW + barra bidirecional compacta
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center,
                ) {
                    val spdSp = if (compactHeight) 48.sp else 62.sp
                    Text(
                        text = animatedSpeed.roundToInt().toString(),
                        style = tabularStyle(spdSp, palette.textPrimary, FontWeight.Bold),
                        lineHeight = spdSp,
                    )
                    Text(
                        text = "KM/H",
                        style = tabularStyle(9.5.sp, palette.textMuted, FontWeight.SemiBold, 1.4.sp),
                    )
                    Spacer(modifier = Modifier.height(if (compactHeight) 8.dp else 14.dp))
                    val sign = if (animatedPowerKw > 0.4f) "+" else ""
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "$sign${animatedPowerKw.roundToInt()}",
                            style = tabularStyle(if (compactHeight) 19.sp else 22.sp, palette.powerColor(animatedPowerKw.toDouble()), FontWeight.Bold),
                        )
                        Text(
                            text = "kW",
                            style = tabularStyle(10.sp, palette.textMuted, FontWeight.Medium),
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    ClusterBidirectionalPowerBar(
                        powerKw = animatedPowerKw,
                        palette = palette,
                        showLabels = false,
                        barHeight = 5.dp,
                        modifier = Modifier.fillMaxWidth(0.92f),
                    )
                }

                // Centro: ClusterCenterWidget STANDARD
                ClusterCenterWidget(
                    telemetry = telemetry,
                    requestedPage = centerPage,
                    layout = CenterWidgetLayout.STANDARD,
                    palette = palette,
                    modifier = Modifier
                        .width(196.dp)
                        .height(if (compactHeight) 144.dp else 174.dp),
                )

                // Direita: Lista limpa de Sistema (sem caixas, apenas divisores hairline)
                Column(
                    modifier = Modifier.weight(1.1f),
                    verticalArrangement = Arrangement.spacedBy(if (compactHeight) 4.dp else 7.dp),
                ) {
                    Text(
                        text = "SISTEMA",
                        style = tabularStyle(9.sp, palette.textMuted, FontWeight.SemiBold, 1.2.sp),
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.End,
                    )
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(palette.hairline))
                    systemItems.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.label,
                                style = tabularStyle(10.sp, palette.textMuted, FontWeight.Normal),
                                maxLines = 1,
                            )
                            Text(
                                text = item.value,
                                style = tabularStyle(11.sp, item.color, FontWeight.Bold),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        } else {
            // Modo 17 (OBRIGATÓRIO: 3 blocos empilhados verticalmente)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 2.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Bloco 1 (Topo): Velocidade (esq) + Potência kW e barra bidirecional (dir)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        val spdSp = if (compactHeight) 36.sp else 48.sp
                        Text(
                            text = animatedSpeed.roundToInt().toString(),
                            style = tabularStyle(spdSp, palette.textPrimary, FontWeight.Bold),
                            lineHeight = spdSp,
                        )
                        Text(
                            text = "KM/H",
                            style = tabularStyle(8.5.sp, palette.textMuted, FontWeight.SemiBold, 1.2.sp),
                        )
                    }
                    Column(
                        modifier = Modifier.width(156.dp),
                        horizontalAlignment = Alignment.End,
                    ) {
                        val sign = if (animatedPowerKw > 0.4f) "+" else ""
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "$sign${animatedPowerKw.roundToInt()}",
                                style = tabularStyle(if (compactHeight) 18.sp else 22.sp, palette.powerColor(animatedPowerKw.toDouble()), FontWeight.Bold),
                            )
                            Text(
                                text = "kW",
                                style = tabularStyle(9.sp, palette.textMuted),
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        ClusterBidirectionalPowerBar(
                            powerKw = animatedPowerKw,
                            palette = palette,
                            showLabels = false,
                            barHeight = 4.5.dp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                // Bloco 2 (Meio): ClusterCenterWidget HORIZONTAL
                ClusterCenterWidget(
                    telemetry = telemetry,
                    requestedPage = centerPage,
                    layout = CenterWidgetLayout.HORIZONTAL,
                    palette = palette,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compactHeight) 60.dp else 74.dp),
                )

                // Bloco 3 (Abaixo): Grade compacta de 2 linhas sem caixas com dados de Sistema
                val row1 = systemItems.take(3)
                val row2 = systemItems.drop(3).take(3)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(if (compactHeight) 3.dp else 6.dp),
                ) {
                    if (row1.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            row1.forEach { item ->
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.shortLabel, style = tabularStyle(7.5.sp, palette.textMuted, FontWeight.SemiBold, 0.7.sp), maxLines = 1)
                                    Text(item.value, style = tabularStyle(11.sp, item.color, FontWeight.Bold), maxLines = 1)
                                }
                            }
                        }
                    }
                    if (row2.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            row2.forEach { item ->
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.shortLabel, style = tabularStyle(7.5.sp, palette.textMuted, FontWeight.SemiBold, 0.7.sp), maxLines = 1)
                                    Text(item.value, style = tabularStyle(11.sp, item.color, FontWeight.Bold), maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (!hideNativeDuplicateBars) {
            ClusterBottomEnergyBar(telemetry = telemetry, palette = palette, compact = isHalf || compactHeight)
        }
    }
}

private data class SystemTelemetryItem(
    val label: String,
    val shortLabel: String,
    val value: String,
    val color: Color,
)

private fun buildSystemTelemetryItems(
    telemetry: ClusterTelemetryState,
    palette: ClusterPalette,
    includeAmbient: Boolean,
): List<SystemTelemetryItem> = buildList {
    telemetry.flowStateLabel?.let { flow ->
        add(SystemTelemetryItem("Fluxo", "FLUXO", flow, palette.flowColor(flow)))
    }
    if (!telemetry.isBevOnly) {
        val iceText = if (telemetry.iceRunning && telemetry.engineRpm != null) "${telemetry.engineRpm} rpm" else "OFF"
        val iceColor = if (telemetry.iceRunning) palette.fuelAmber else palette.textSecondary
        add(SystemTelemetryItem("Motor ICE", "MOTOR ICE", iceText, iceColor))
    }
    telemetry.regenLevelLabel?.let { regen ->
        add(SystemTelemetryItem("Regeneração", "REGENERAÇÃO", regen, palette.textPrimary))
    }
    telemetry.hvBatteryTempC?.let { hvTemp ->
        add(SystemTelemetryItem("Bateria HV", "BATERIA HV", "$hvTemp°C", palette.accentPrimary))
    }
    if (!telemetry.isBevOnly) {
        telemetry.coolantTempC?.let { cool ->
            add(SystemTelemetryItem("Arrefec.", "ARREFEC.", "$cool°C", palette.fuelAmber))
        }
    }
    if (includeAmbient && telemetry.outsideTempC != null) {
        add(SystemTelemetryItem("Ambiente", "AMBIENTE", "${telemetry.outsideTempC}°C", palette.textPrimary))
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 4. SKIN MODO KART (KART)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun KartModeSkin(
    telemetry: ClusterTelemetryState,
    kartState: ClusterKartState,
    animatedSpeed: Float,
    animatedPowerKw: Float,
    displayMode: ClusterDisplayMode,
    colorStyle: ClusterColorStyle,
    palette: ClusterPalette,
    clockText: String,
    hideNativeDuplicateBars: Boolean = false,
    compactHeight: Boolean = false,
) {
    val isHalf = displayMode == ClusterDisplayMode.HALF_17
    val ledCount = if (isHalf) 12 else 16
    val powerFraction = (abs(animatedPowerKw) / 145f).coerceIn(0f, 1f)

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ShiftLightLedBar(
                count = ledCount,
                fillFraction = powerFraction,
                colorStyle = colorStyle,
                palette = palette,
            )
            if (!hideNativeDuplicateBars) {
                ClusterTopBar(
                    telemetry = telemetry,
                    palette = palette,
                    clockText = clockText,
                    compact = isHalf || compactHeight,
                    pillBadges = false,
                    leftPrefix = "KART",
                )
            }
        }

        if (!isHalf) {
            // Modo 16: Esquerda = Força G (ou Picos), Centro = Velocímetro gigante + badge kW, Direita = Volta / 0-100 / Picos
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = if (compactHeight) 2.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    if (kartState.gForceAvailable) {
                        GForceRadarBlock(
                            kartState = kartState,
                            palette = palette,
                            radarSize = if (compactHeight) 92.dp else 116.dp,
                        )
                    } else {
                        KartPowerPeaksFallbackBlock(kartState = kartState, palette = palette)
                    }
                }

                // Centro: Velocímetro gigante + badge kW
                val speedSp = if (compactHeight) 58.sp else 76.sp
                Column(
                    modifier = Modifier.weight(1.25f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = animatedSpeed.roundToInt().toString(),
                        style = tabularStyle(speedSp, palette.textPrimary, FontWeight.Bold),
                        lineHeight = speedSp,
                    )
                    Text(
                        text = "KM/H",
                        style = tabularStyle(9.5.sp, palette.textMuted, FontWeight.SemiBold, 1.5.sp),
                    )
                    Spacer(modifier = Modifier.height(if (compactHeight) 5.dp else 10.dp))
                    KartPowerPill(powerKw = animatedPowerKw, palette = palette)
                }

                // Direita: Volta Atual, 0–100 km/h + 0–60, Picos da Sessão
                KartMetricsColumn(
                    kartState = kartState,
                    palette = palette,
                    compact = compactHeight,
                    modifier = Modifier.weight(1.05f),
                )
            }
        } else {
            // Modo 17: LEDs → Velocidade gigante + kW → Linha dividida (mini Força G esq + Volta/0-100/Picos dir)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 2.dp),
                verticalArrangement = Arrangement.SpaceEvenly,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val speedSp = if (compactHeight) 42.sp else 56.sp
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = animatedSpeed.roundToInt().toString(),
                        style = tabularStyle(speedSp, palette.textPrimary, FontWeight.Bold),
                        lineHeight = speedSp,
                    )
                    KartPowerPill(powerKw = animatedPowerKw, palette = palette)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (kartState.gForceAvailable) {
                            GForceRadarBlock(
                                kartState = kartState,
                                palette = palette,
                                radarSize = if (compactHeight) 66.dp else 78.dp,
                            )
                        } else {
                            KartPowerPeaksFallbackBlock(kartState = kartState, palette = palette)
                        }
                    }
                    KartMetricsColumn(
                        kartState = kartState,
                        palette = palette,
                        compact = true,
                        modifier = Modifier.weight(1.15f),
                    )
                }
            }
        }

        if (!hideNativeDuplicateBars) {
            ClusterBottomEnergyBar(telemetry = telemetry, palette = palette, compact = isHalf || compactHeight)
        }
    }
}

@Composable
private fun ShiftLightLedBar(
    count: Int,
    fillFraction: Float,
    colorStyle: ClusterColorStyle,
    palette: ClusterPalette,
) {
    val activeSegments = (fillFraction * count).roundToInt().coerceIn(0, count)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (i in 0 until count) {
            val lit = i < activeSegments
            val ratio = (i + 1).toFloat() / count.toFloat()
            val segColor = when {
                !lit -> palette.trackBackground
                colorStyle == ClusterColorStyle.MONOCHROME -> palette.textPrimary
                colorStyle == ClusterColorStyle.FOLLOW_THEME -> {
                    if (ratio > 0.78f) palette.powerHighRed else palette.accentPrimary
                }
                else -> when {
                    ratio <= 0.45f -> palette.evGreen
                    ratio <= 0.78f -> palette.fuelAmber
                    else -> palette.powerHighRed
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(segColor),
            )
        }
    }
}

@Composable
private fun KartPowerPill(powerKw: Float, palette: ClusterPalette) {
    val accent = palette.powerColor(powerKw.toDouble())
    val sign = if (powerKw > 0.4f) "+" else ""
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .padding(horizontal = 18.dp, vertical = 4.dp),
    ) {
        Text(
            text = "$sign${powerKw.roundToInt()} kW",
            style = tabularStyle(13.sp, accent, FontWeight.Bold),
        )
    }
}

@Composable
private fun GForceRadarBlock(
    kartState: ClusterKartState,
    palette: ClusterPalette,
    radarSize: Dp,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("FORÇA G", style = tabularStyle(8.5.sp, palette.textMuted, FontWeight.SemiBold, 1.sp))
        Canvas(modifier = Modifier.size(radarSize)) {
            val r = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            // Fundo circular sutil
            drawCircle(color = palette.surfaceSubtle.copy(alpha = 0.5f), radius = r, center = center)
            // Anel 1.0G
            drawCircle(
                color = palette.hairline,
                radius = r,
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )
            // Anel 0.5G tracejado
            drawCircle(
                color = palette.hairline.copy(alpha = 0.8f),
                radius = r * 0.5f,
                center = center,
                style = Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)),
                ),
            )
            // Mira cruzada
            drawLine(palette.hairline, Offset(center.x - r, center.y), Offset(center.x + r, center.y), 0.8.dp.toPx())
            drawLine(palette.hairline, Offset(center.x, center.y - r), Offset(center.x, center.y + r), 0.8.dp.toPx())

            // Ponto de aceleração (1.0G = borda)
            val dx = (kartState.lateralG.coerceIn(-1.0f, 1.0f)) * r * 0.9f
            val dy = (kartState.longitudinalG.coerceIn(-1.0f, 1.0f)) * r * 0.9f
            val dotPos = Offset(center.x + dx, center.y + dy)
            drawCircle(color = palette.accentPrimary.copy(alpha = 0.28f), radius = 8.dp.toPx(), center = dotPos)
            drawCircle(color = palette.accentPrimary, radius = 4.dp.toPx(), center = dotPos)
        }
        Text(
            text = String.format(Locale.US, "%.2f G (PICO %.2fG)", kartState.currentG, kartState.peakG),
            style = tabularStyle(9.sp, palette.textSecondary, FontWeight.SemiBold),
            maxLines = 1,
        )
    }
}

@Composable
private fun KartPowerPeaksFallbackBlock(
    kartState: ClusterKartState,
    palette: ClusterPalette,
) {
    Column(
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("PICOS POTÊNCIA", style = tabularStyle(8.5.sp, palette.textMuted, FontWeight.SemiBold, 0.9.sp))
        Column {
            Text("MÁX. POTÊNCIA", style = tabularStyle(7.5.sp, palette.textMuted))
            Text(
                text = "+${kartState.peakPowerKw.roundToInt()} kW",
                style = tabularStyle(18.sp, palette.fuelAmber, FontWeight.Bold),
            )
        }
        Column {
            Text("MÁX. REGEN", style = tabularStyle(7.5.sp, palette.textMuted))
            Text(
                text = "-${kartState.peakRegenKw.roundToInt()} kW",
                style = tabularStyle(18.sp, palette.regenCyan, FontWeight.Bold),
            )
        }
    }
}

@Composable
private fun KartMetricsColumn(
    kartState: ClusterKartState,
    palette: ClusterPalette,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
    ) {
        Column(horizontalAlignment = Alignment.End) {
            Text("VOLTA ATUAL", style = tabularStyle(8.sp, palette.textMuted, FontWeight.SemiBold, 0.8.sp))
            Text(
                text = kartState.formatLapTime(),
                style = tabularStyle(if (compact) 16.sp else 20.sp, palette.textPrimary, FontWeight.Bold),
                maxLines = 1,
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            Text("0–100 KM/H", style = tabularStyle(8.sp, palette.textMuted, FontWeight.SemiBold, 0.8.sp))
            val main0100 = when (kartState.phase) {
                KartZeroToHundredPhase.RUNNING -> kartState.formatSeconds(kartState.currentRunElapsedMs)
                KartZeroToHundredPhase.FINISHED -> kartState.formatSeconds(kartState.lastZeroTo100Ms)
                KartZeroToHundredPhase.ARMED -> kartState.lastZeroTo100Ms?.let { kartState.formatSeconds(it) } ?: "ARMADO"
                KartZeroToHundredPhase.WAITING_STOP -> kartState.lastZeroTo100Ms?.let { kartState.formatSeconds(it) } ?: "PARE 0 km/h"
            }
            Text(
                text = main0100,
                style = tabularStyle(if (compact) 15.sp else 19.sp, palette.accentPrimary, FontWeight.Bold),
                maxLines = 1,
            )
            kartState.lastZeroTo60Ms?.let { split ->
                Text(
                    text = "0–60: ${kartState.formatSeconds(split)}",
                    style = tabularStyle(8.5.sp, palette.textMuted),
                    maxLines = 1,
                )
            }
        }

        Column(horizontalAlignment = Alignment.End) {
            Text("PICOS DA SESSÃO", style = tabularStyle(8.sp, palette.textMuted, FontWeight.SemiBold, 0.8.sp))
            Text(
                text = "${kartState.peakSpeedKmh.roundToInt()} km/h · +${kartState.peakPowerKw.roundToInt()} kW",
                style = tabularStyle(if (compact) 10.sp else 11.5.sp, palette.textSecondary, FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
