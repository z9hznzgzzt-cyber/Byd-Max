package com.bydmax.app.cluster.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.cluster.ClusterAlert
import com.bydmax.app.cluster.ClusterAlertSeverity
import com.bydmax.app.cluster.ClusterCenterPage
import com.bydmax.app.cluster.ClusterTelemetryState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Variante de layout da Tela Central Intercambiável (`ClusterCenterWidget`). */
enum class CenterWidgetLayout {
    HORIZONTAL,
    STANDARD,
}

/** Estilo tabular obrigatório para todos os números dinâmicos do cluster. */
fun tabularStyle(
    fontSize: TextUnit,
    color: Color,
    fontWeight: FontWeight = FontWeight.SemiBold,
    letterSpacing: TextUnit = TextUnit.Unspecified,
): TextStyle = TextStyle(
    fontSize = fontSize,
    color = color,
    fontWeight = fontWeight,
    fontFeatureSettings = "tnum",
    letterSpacing = letterSpacing,
)

/** Barra superior compartilhada: badges de modo, seletor `P R N D` central e relógio + temp. externa. */
@Composable
fun ClusterTopBar(
    telemetry: ClusterTelemetryState,
    palette: ClusterPalette,
    clockText: String,
    compact: Boolean = false,
    pillBadges: Boolean = false,
    leftPrefix: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (compact) 22.dp else 26.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Esquerda: badges de modo
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (pillBadges) {
                if (leftPrefix != null) {
                    ModePillBadge(leftPrefix, palette.accentPrimary, palette)
                }
                telemetry.driveModeLabel?.let {
                    ModePillBadge(it, palette.accentPrimary, palette)
                }
                telemetry.powertrainBadgeLabel?.let {
                    ModePillBadge(it, palette.flowColor(it), palette)
                }
            } else {
                if (leftPrefix != null) {
                    Text(
                        text = leftPrefix,
                        style = tabularStyle(10.sp, palette.accentPrimary, FontWeight.Bold, 0.8.sp),
                        maxLines = 1,
                    )
                }
                telemetry.driveModeLabel?.let { drive ->
                    if (leftPrefix != null) {
                        Text("·", color = palette.textMuted, fontSize = 10.sp)
                    }
                    Text(
                        text = drive,
                        style = tabularStyle(10.sp, palette.accentPrimary, FontWeight.SemiBold, 0.8.sp),
                        maxLines = 1,
                    )
                }
                telemetry.powertrainBadgeLabel?.let { pt ->
                    if (leftPrefix != null || telemetry.driveModeLabel != null) {
                        Text("·", color = palette.textMuted, fontSize = 10.sp)
                    }
                    Text(
                        text = pt,
                        style = tabularStyle(10.sp, palette.flowColor(pt), FontWeight.Bold, 0.8.sp),
                        maxLines = 1,
                    )
                }
            }
        }

        // Centro: seletor P R N D
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 9.dp),
        ) {
            listOf("P", "R", "N", "D").forEach { gear ->
                val active = telemetry.gearLabel.equals(gear, ignoreCase = true)
                if (active) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(palette.accentPrimary.copy(alpha = 0.16f))
                            .border(1.dp, palette.badgeBorder, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = gear,
                            style = tabularStyle(11.sp, palette.textPrimary, FontWeight.Bold),
                        )
                    }
                } else {
                    Text(
                        text = gear,
                        style = tabularStyle(10.sp, palette.textMuted.copy(alpha = 0.7f), FontWeight.Medium),
                    )
                }
            }
        }

        // Direita: relógio + temperatura externa
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            Text(
                text = clockText,
                style = tabularStyle(11.sp, palette.textSecondary, FontWeight.Medium),
                maxLines = 1,
            )
            if (!compact && telemetry.outsideTempC != null) {
                Text(
                    text = "  ·  ${telemetry.outsideTempC}°C",
                    style = tabularStyle(11.sp, palette.textSecondary, FontWeight.Medium),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ModePillBadge(text: String, accent: Color, palette: ClusterPalette) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(accent.copy(alpha = if (palette.isDark) 0.14f else 0.10f))
            .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = tabularStyle(9.sp, accent, FontWeight.Bold, 0.7.sp),
            maxLines = 1,
        )
    }
}

/** Barra bidirecional `REGEN ← 0 → POWER` usada na Minimalista e Telemetria Clean. */
@Composable
fun ClusterBidirectionalPowerBar(
    powerKw: Float,
    palette: ClusterPalette,
    modifier: Modifier = Modifier,
    showLabels: Boolean = true,
    barHeight: Dp = 6.dp,
) {
    Column(modifier = modifier) {
        if (showLabels) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("REGEN", style = tabularStyle(9.sp, palette.regenCyan, FontWeight.SemiBold, 0.8.sp))
                val sign = if (powerKw > 0.4f) "+" else ""
                Text(
                    text = "$sign${powerKw.roundToInt()} kW",
                    style = tabularStyle(11.sp, palette.powerColor(powerKw.toDouble()), FontWeight.Bold),
                )
                Text("POWER", style = tabularStyle(9.sp, palette.fuelAmber, FontWeight.SemiBold, 0.8.sp))
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight),
        ) {
            val h = size.height
            val w = size.width
            val midX = w * 0.5f
            val radius = CornerRadius(h / 2f, h / 2f)

            drawRoundRect(
                color = palette.trackBackground,
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = radius,
            )

            if (powerKw < -0.5f) {
                val frac = (abs(powerKw) / 55f).coerceIn(0f, 1f)
                val barW = midX * frac
                drawRoundRect(
                    color = palette.regenCyan,
                    topLeft = Offset(midX - barW, 0f),
                    size = Size(barW, h),
                    cornerRadius = radius,
                )
            } else if (powerKw > 0.5f) {
                val frac = (powerKw / 145f).coerceIn(0f, 1f)
                val barW = midX * frac
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(palette.evGreen, palette.fuelAmber, palette.powerHighRed),
                        startX = midX,
                        endX = w,
                    ),
                    topLeft = Offset(midX, 0f),
                    size = Size(barW, h),
                    cornerRadius = radius,
                )
            }

            // Marcação central (0)
            drawLine(
                color = palette.textPrimary.copy(alpha = 0.8f),
                start = Offset(midX, -1.dp.toPx()),
                end = Offset(midX, h + 1.dp.toPx()),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

/**
 * Faixa Inferior Fixa de Energia (SEM caixas/cards): presente na base de todas as 4 skins.
 * Em veículos BEV puros, oculta o lado de combustível e centraliza a Bateria EV.
 */
@Composable
fun ClusterBottomEnergyBar(
    telemetry: ClusterTelemetryState,
    palette: ClusterPalette,
    compact: Boolean = false,
) {
    val showFuel = !telemetry.isBevOnly && (telemetry.fuelPercent != null || telemetry.fuelRangeKm != null)
    val soc = telemetry.socPercent?.coerceIn(0.0, 100.0)
    val fuel = telemetry.fuelPercent?.coerceIn(0.0, 100.0)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (compact) 4.dp else 18.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (showFuel) Arrangement.spacedBy(16.dp) else Arrangement.Center,
    ) {
        EnergyStripItem(
            isBattery = true,
            percent = soc,
            rangeKm = telemetry.electricRangeKm,
            accent = palette.evGreen,
            palette = palette,
            modifier = if (showFuel) Modifier.weight(1f) else Modifier.fillMaxWidth(0.58f),
        )

        if (showFuel) {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(22.dp)
                    .background(palette.hairline),
            )
            EnergyStripItem(
                isBattery = false,
                percent = fuel,
                rangeKm = telemetry.fuelRangeKm,
                accent = palette.fuelAmber,
                palette = palette,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun EnergyStripItem(
    isBattery: Boolean,
    percent: Double?,
    rangeKm: Int?,
    accent: Color,
    palette: ClusterPalette,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isBattery) {
                BatteryVectorIcon(color = accent, modifier = Modifier.size(15.dp, 10.dp))
            } else {
                FuelVectorIcon(color = accent, modifier = Modifier.size(12.dp, 12.dp))
            }
            if (percent != null) {
                Text(
                    text = "${percent.roundToInt()}%",
                    style = tabularStyle(14.sp, accent, FontWeight.Bold),
                    maxLines = 1,
                )
            }
            if (rangeKm != null) {
                Text(
                    text = "$rangeKm km",
                    style = tabularStyle(12.sp, palette.textSecondary, FontWeight.Medium),
                    maxLines = 1,
                )
            }
        }
        val fraction = ((percent ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.8.dp),
        ) {
            val h = size.height
            val radius = CornerRadius(h / 2f, h / 2f)
            drawRoundRect(
                color = palette.trackBackground,
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = radius,
            )
            if (fraction > 0f) {
                drawRoundRect(
                    color = accent,
                    topLeft = Offset.Zero,
                    size = Size(size.width * fraction, h),
                    cornerRadius = radius,
                )
            }
        }
    }
}

@Composable
private fun BatteryVectorIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = 1.4.dp.toPx()
        val bodyW = size.width * 0.84f
        drawRoundRect(
            color = color,
            topLeft = Offset(0f, stroke / 2f),
            size = Size(bodyW, size.height - stroke),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = Stroke(width = stroke),
        )
        // Terminal positivo
        drawRoundRect(
            color = color,
            topLeft = Offset(bodyW + 1.dp.toPx(), size.height * 0.28f),
            size = Size(size.width - bodyW - 1.dp.toPx(), size.height * 0.44f),
            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
        )
        // Carga interna
        drawRoundRect(
            color = color,
            topLeft = Offset(stroke * 1.4f, stroke * 1.6f),
            size = Size((bodyW - stroke * 2.8f) * 0.65f, size.height - stroke * 3.2f),
            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
        )
    }
}

@Composable
private fun FuelVectorIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = 1.3.dp.toPx()
        val bodyW = size.width * 0.65f
        drawRoundRect(
            color = color,
            topLeft = Offset(0f, stroke / 2f),
            size = Size(bodyW, size.height - stroke),
            cornerRadius = CornerRadius(1.8.dp.toPx(), 1.8.dp.toPx()),
            style = Stroke(width = stroke),
        )
        // Visor da bomba
        drawRect(
            color = color,
            topLeft = Offset(stroke * 1.4f, stroke * 1.6f),
            size = Size(bodyW - stroke * 2.8f, size.height * 0.28f),
        )
        // Mangueira lateral
        drawLine(
            color = color,
            start = Offset(bodyW, size.height * 0.35f),
            end = Offset(size.width * 0.92f, size.height * 0.22f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.92f, size.height * 0.22f),
            end = Offset(size.width * 0.92f, size.height * 0.78f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

/** Faixa discreta de alerta condicional (ativa somente no Modo 16). */
@Composable
fun ClusterAlertBanner(
    alert: ClusterAlert,
    palette: ClusterPalette,
) {
    val bg = when (alert.severity) {
        ClusterAlertSeverity.CRITICAL -> palette.alertCriticalBg
        ClusterAlertSeverity.WARNING -> palette.alertWarningBg
    }
    val fg = when (alert.severity) {
        ClusterAlertSeverity.CRITICAL -> palette.powerHighRed
        ClusterAlertSeverity.WARNING -> palette.fuelAmber
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, fg.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = alert.message,
            style = tabularStyle(10.sp, palette.textPrimary, FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Tela Central Intercambiável (`ClusterCenterWidget`): 5 páginas com indicadores de paginação (`• • • • •`),
 * suportando variantes `HORIZONTAL` (Minimalista e Modo 17) e `STANDARD` vertical (Sport e Telemetria Modo 16).
 */
@Composable
fun ClusterCenterWidget(
    telemetry: ClusterTelemetryState,
    requestedPage: ClusterCenterPage,
    layout: CenterWidgetLayout,
    palette: ClusterPalette,
    modifier: Modifier = Modifier,
) {
    val availablePages = telemetry.availableCenterPages()
    val page = telemetry.resolveCenterPage(requestedPage)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = palette.surfaceSubtle.copy(alpha = if (palette.isDark) 0.72f else 0.92f),
        border = BorderStroke(1.dp, palette.hairline),
        elevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (layout == CenterWidgetLayout.HORIZONTAL) 12.dp else 10.dp,
                vertical = if (layout == CenterWidgetLayout.HORIZONTAL) 7.dp else 9.dp,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = page.header,
                style = tabularStyle(8.5.sp, palette.textMuted, FontWeight.SemiBold, 1.sp),
                maxLines = 1,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                when (page) {
                    ClusterCenterPage.RANGE -> RangeCenterPage(telemetry, layout, palette)
                    ClusterCenterPage.AVG_CONSUMPTION -> AvgConsumptionCenterPage(telemetry, layout, palette)
                    ClusterCenterPage.INSTANT_CONSUMPTION -> InstantConsumptionCenterPage(telemetry, layout, palette)
                    ClusterCenterPage.TRIP_AB -> TripAbCenterPage(telemetry, layout, palette)
                    ClusterCenterPage.TPMS -> TpmsCenterPage(telemetry, layout, palette)
                }
            }

            // Indicadores de paginação (• • • • •)
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                availablePages.forEach { item ->
                    val active = item == page
                    Box(
                        modifier = Modifier
                            .size(if (active) 5.dp else 3.8.dp)
                            .clip(CircleShape)
                            .background(if (active) palette.accentPrimary else palette.textMuted.copy(alpha = 0.45f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun RangeCenterPage(
    telemetry: ClusterTelemetryState,
    layout: CenterWidgetLayout,
    palette: ClusterPalette,
) {
    if (telemetry.isBevOnly) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = telemetry.electricRangeKm?.let { "$it km" } ?: "—",
                style = tabularStyle(if (layout == CenterWidgetLayout.HORIZONTAL) 20.sp else 24.sp, palette.evGreen, FontWeight.Bold),
            )
            Text("ELÉTRICA", style = tabularStyle(8.sp, palette.textMuted, FontWeight.Medium, 0.8.sp))
        }
        return
    }

    if (layout == CenterWidgetLayout.HORIZONTAL) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            telemetry.totalRangeKm?.let {
                MetricCol("$it", "km", "TOTAL", palette.textPrimary, palette)
            }
            telemetry.electricRangeKm?.let {
                MetricCol("$it", "km", "ELÉTRICA", palette.evGreen, palette)
            }
            telemetry.fuelRangeKm?.let {
                MetricCol("$it", "km", "GASOLINA", palette.fuelAmber, palette)
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            telemetry.totalRangeKm?.let {
                Text("$it", style = tabularStyle(26.sp, palette.textPrimary, FontWeight.Bold))
                Text("KM COMBINADO", style = tabularStyle(8.sp, palette.textMuted, FontWeight.Medium, 0.8.sp))
            }
            Box(modifier = Modifier.fillMaxWidth(0.8f).height(1.dp).background(palette.hairline))
            telemetry.electricRangeKm?.let {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Elétrica", style = tabularStyle(10.sp, palette.textMuted))
                    Text("$it km", style = tabularStyle(11.sp, palette.evGreen, FontWeight.Bold))
                }
            }
            telemetry.fuelRangeKm?.let {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Gasolina", style = tabularStyle(10.sp, palette.textMuted))
                    Text("$it km", style = tabularStyle(11.sp, palette.fuelAmber, FontWeight.Bold))
                }
            }
        }
    }
}

@Composable
private fun AvgConsumptionCenterPage(
    telemetry: ClusterTelemetryState,
    layout: CenterWidgetLayout,
    palette: ClusterPalette,
) {
    val elecStr = telemetry.avgElectricKwhPer100?.let { String.format(Locale.US, "%.1f", it) }
    val fuelStr = if (telemetry.isBevOnly) null else telemetry.avgFuelLitersPer100?.let { String.format(Locale.US, "%.1f", it) }
    val kmPerL = telemetry.avgFuelLitersPer100?.takeIf { !telemetry.isBevOnly && it > 0.2 }
        ?.let { String.format(Locale.US, "%.1f km/L", 100.0 / it) }

    if (layout == CenterWidgetLayout.HORIZONTAL) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (elecStr != null) {
                MetricCol(elecStr, "kWh/100", "ELÉTRICO MÉD.", palette.evGreen, palette)
            }
            if (elecStr != null && fuelStr != null) {
                Box(modifier = Modifier.width(1.dp).height(26.dp).background(palette.hairline))
            }
            if (fuelStr != null) {
                MetricCol(fuelStr, "L/100", kmPerL ?: "COMBUSTÍVEL", palette.fuelAmber, palette)
            }
            if (elecStr == null && fuelStr == null) {
                Text("Aguardando percurso", style = tabularStyle(11.sp, palette.textMuted))
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (elecStr != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(elecStr, style = tabularStyle(22.sp, palette.evGreen, FontWeight.Bold))
                    Text("kWh / 100 km", style = tabularStyle(8.5.sp, palette.textMuted))
                }
            }
            if (elecStr != null && fuelStr != null) {
                Box(modifier = Modifier.fillMaxWidth(0.85f).height(1.dp).background(palette.hairline))
            }
            if (fuelStr != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(fuelStr, style = tabularStyle(20.sp, palette.fuelAmber, FontWeight.Bold))
                    Text(
                        text = if (kmPerL != null) "L / 100 km ($kmPerL)" else "L / 100 km",
                        style = tabularStyle(8.5.sp, palette.textMuted),
                    )
                }
            }
            if (elecStr == null && fuelStr == null) {
                Text("Aguardando percurso", style = tabularStyle(11.sp, palette.textMuted))
            }
        }
    }
}

@Composable
private fun InstantConsumptionCenterPage(
    telemetry: ClusterTelemetryState,
    layout: CenterWidgetLayout,
    palette: ClusterPalette,
) {
    val elecStr = telemetry.instantElectricKwhPer100?.let { String.format(Locale.US, "%.1f", it) }
    val fuelStr = if (telemetry.isBevOnly) null else telemetry.instantFuelLitersPer100?.let { String.format(Locale.US, "%.1f", it) }
    val flow = telemetry.flowStateLabel ?: "EV"
    val iceSub = if (telemetry.isBevOnly) {
        "FLUXO $flow"
    } else if (telemetry.iceRunning && telemetry.engineRpm != null) {
        "ICE ${telemetry.engineRpm} RPM"
    } else {
        "MOTOR ICE (OFF)"
    }

    if (layout == CenterWidgetLayout.HORIZONTAL) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (elecStr != null) {
                MetricCol(elecStr, "kWh/100", "ELÉTRICO INST.", palette.accentPrimary, palette)
            }
            if (elecStr != null && fuelStr != null) {
                Box(modifier = Modifier.width(1.dp).height(26.dp).background(palette.hairline))
            }
            if (fuelStr != null) {
                MetricCol(fuelStr, "L/100 · $flow", iceSub, palette.flowColor(flow), palette)
            } else if (elecStr == null) {
                Text(flow, style = tabularStyle(16.sp, palette.flowColor(flow), FontWeight.Bold))
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (elecStr != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(elecStr, style = tabularStyle(21.sp, palette.accentPrimary, FontWeight.Bold))
                    Text("kWh / 100 km", style = tabularStyle(8.5.sp, palette.textMuted))
                }
            }
            if (fuelStr != null) {
                Box(modifier = Modifier.fillMaxWidth(0.85f).height(1.dp).background(palette.hairline))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(fuelStr, style = tabularStyle(19.sp, palette.flowColor(flow), FontWeight.Bold))
                    Text("L / 100 km · $flow", style = tabularStyle(8.5.sp, palette.textMuted))
                }
            }
            Text(iceSub, style = tabularStyle(8.5.sp, palette.textSecondary, FontWeight.SemiBold))
        }
    }
}

@Composable
private fun TripAbCenterPage(
    telemetry: ClusterTelemetryState,
    layout: CenterWidgetLayout,
    palette: ClusterPalette,
) {
    val a = telemetry.tripA
    val b = telemetry.tripB
    if (layout == CenterWidgetLayout.HORIZONTAL) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(String.format(Locale.US, "%.1f km", a.distanceKm), style = tabularStyle(15.sp, palette.textPrimary, FontWeight.Bold))
                    Text("· ${a.formatElapsed()}", style = tabularStyle(10.sp, palette.textMuted))
                }
                Text("TRIP A · ${a.avgSpeedKmh} km/h", style = tabularStyle(8.sp, palette.textMuted, FontWeight.Medium))
            }
            Box(modifier = Modifier.width(1.dp).height(26.dp).background(palette.hairline))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(String.format(Locale.US, "%.1f km", b.distanceKm), style = tabularStyle(15.sp, palette.textPrimary, FontWeight.Bold))
                    Text("· ${b.formatElapsed()}", style = tabularStyle(10.sp, palette.textMuted))
                }
                Text("TRIP B · ${b.avgSpeedKmh} km/h", style = tabularStyle(8.sp, palette.textMuted, FontWeight.Medium))
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("TRIP A", style = tabularStyle(8.sp, palette.textMuted, FontWeight.SemiBold))
                Text(String.format(Locale.US, "%.1f km", a.distanceKm), style = tabularStyle(18.sp, palette.textPrimary, FontWeight.Bold))
                Text("${a.formatElapsed()} · ${a.avgSpeedKmh} km/h", style = tabularStyle(9.sp, palette.textSecondary))
            }
            Box(modifier = Modifier.fillMaxWidth(0.85f).height(1.dp).background(palette.hairline))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("TRIP B", style = tabularStyle(8.sp, palette.textMuted, FontWeight.SemiBold))
                Text(String.format(Locale.US, "%.1f km", b.distanceKm), style = tabularStyle(18.sp, palette.textPrimary, FontWeight.Bold))
                Text("${b.formatElapsed()} · ${b.avgSpeedKmh} km/h", style = tabularStyle(9.sp, palette.textSecondary))
            }
        }
    }
}

@Composable
private fun TpmsCenterPage(
    telemetry: ClusterTelemetryState,
    layout: CenterWidgetLayout,
    palette: ClusterPalette,
) {
    val tpms = telemetry.tpms
    if (layout == CenterWidgetLayout.HORIZONTAL) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TpmsCell("DE", tpms.frontLeftPsi, palette)
            TpmsCell("DD", tpms.frontRightPsi, palette)
            CarSilhouetteMini(palette = palette, modifier = Modifier.size(18.dp, 34.dp))
            TpmsCell("TE", tpms.rearLeftPsi, palette)
            TpmsCell("TD", tpms.rearRightPsi, palette)
        }
    } else {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    TpmsCell("DE", tpms.frontLeftPsi, palette)
                    TpmsCell("TE", tpms.rearLeftPsi, palette)
                }
                CarSilhouetteMini(palette = palette, modifier = Modifier.size(28.dp, 64.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.Start,
                ) {
                    TpmsCell("DD", tpms.frontRightPsi, palette)
                    TpmsCell("TD", tpms.rearRightPsi, palette)
                }
            }
            Text(
                text = tpms.statusLabel,
                style = tabularStyle(
                    8.sp,
                    if (tpms.hasAlert) palette.powerHighRed else palette.textMuted,
                    FontWeight.SemiBold,
                    0.8.sp,
                ),
            )
        }
    }
}

@Composable
private fun TpmsCell(label: String, psi: Int?, palette: ClusterPalette) {
    val alert = psi != null && (psi < 28 || psi > 45)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = psi?.toString() ?: "—",
            style = tabularStyle(14.sp, if (alert) palette.powerHighRed else palette.textPrimary, FontWeight.Bold),
        )
        Text(label, style = tabularStyle(7.5.sp, palette.textMuted, FontWeight.Medium))
    }
}

@Composable
private fun CarSilhouetteMini(palette: ClusterPalette, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = 1.4.dp.toPx()
        drawRoundRect(
            color = palette.accentPrimary.copy(alpha = 0.14f),
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = CornerRadius(size.width * 0.36f, size.width * 0.36f),
        )
        drawRoundRect(
            color = palette.accentPrimary.copy(alpha = 0.72f),
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = CornerRadius(size.width * 0.36f, size.width * 0.36f),
            style = Stroke(width = stroke),
        )
        // Para-brisa minimalista
        drawLine(
            color = palette.accentPrimary.copy(alpha = 0.5f),
            start = Offset(size.width * 0.22f, size.height * 0.28f),
            end = Offset(size.width * 0.78f, size.height * 0.28f),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun MetricCol(
    value: String,
    unit: String,
    label: String,
    valueColor: Color,
    palette: ClusterPalette,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(value, style = tabularStyle(16.sp, valueColor, FontWeight.Bold), maxLines = 1)
            Text(unit, style = tabularStyle(9.sp, palette.textMuted, FontWeight.Medium), maxLines = 1)
        }
        Text(
            text = label,
            style = tabularStyle(7.5.sp, palette.textMuted, FontWeight.Medium, 0.6.sp),
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}
