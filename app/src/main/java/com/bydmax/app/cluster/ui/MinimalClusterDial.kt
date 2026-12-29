package com.bydmax.app.cluster.ui

import android.content.res.Configuration
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.cluster.ClusterTelemetryState
import com.bydmax.app.cluster.ClusterThemeMode
import com.bydmax.app.ui.theme.BydClusterPreviews
import com.bydmax.app.ui.theme.DashboardTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Tokens semânticos oficiais do Cluster alinhados ao `UI_SPEC.md`. */
object ClusterSemanticColors {
    val PositiveGreen = Color(0xFF00A86B)
    val NegativeRed = Color(0xFFE53935)
    val WarningAmber = Color(0xFFF59E0B)
    val InfoBlue = Color(0xFF2B82F6)
    val DarkBackground = Color(0xFF000000)
    val LightBackground = Color(0xFFFFFFFF)
    val DarkTextPrimary = Color(0xFFFFFFFF)
    val LightTextPrimary = Color(0xFF111827)
    val DarkTextSecondary = Color(0xFF9CA3AF)
    val LightTextSecondary = Color(0xFF4B5563)
    val DarkDivider = Color(0xFF262C36)
    val LightDivider = Color(0xFFE5E7EB)
    val DarkTrack = Color(0xFF1E232B)
    val LightTrack = Color(0xFFD8DEE6)
    val DarkGlassBg = Color(0xC71A1F28)
    val DarkGlassBorder = Color(0x24FFFFFF)
    val LightGlassBg = Color(0xE0F2F4F7)
    val LightGlassBorder = Color(0xFFD8DEE6)
    val LowBatteryThresholdPercent = 20.0
    val LowFuelThresholdPercent = 20.0
}

/** Direção semântica da barra horizontal de potência/regeneração. */
enum class MinimalPowerDirection {
    NEUTRAL,
    CONSUMPTION,
    REGEN,
}

/** Estado computado da barra de potência/regeneração. */
data class MinimalPowerBarState(
    val direction: MinimalPowerDirection,
    val fillFraction: Float,
    val barColor: Color,
)

/** Modo de condução exibido ao lado da marcha (`Eco` verde / `Sport` vermelho). */
enum class MinimalDriveModeBadge(val label: String, val color: Color) {
    ECO("Eco", ClusterSemanticColors.PositiveGreen),
    SPORT("Sport", ClusterSemanticColors.NegativeRed),
}

/** Modo de energia exibido na barra superior (`EV` verde, `Só EV` = `"EV"` azul, `HEV` amarelo). */
enum class MinimalEnergyModeBadge(val text: String, val color: Color) {
    EV("EV", ClusterSemanticColors.PositiveGreen),
    EV_ONLY("EV", ClusterSemanticColors.InfoBlue),
    HEV("HEV", ClusterSemanticColors.WarningAmber),
}

/** Modelo imutável do card vítreo inferior (Híbrido vs 100% Elétrico). */
data class MinimalEnergyCardModel(
    val isHybrid: Boolean,
    val showFuelRow: Boolean,
    val batteryPercentText: String,
    val batteryPercentColor: Color,
    val fuelPercentText: String?,
    val fuelPercentColor: Color,
    val highlightedRangeKm: Int?,
    val highlightedRangeText: String,
)

/** Resolve se o Mostrador Minimalista usa fundo escuro (`#000000`) ou claro (`#FFFFFF`). */
fun resolveMinimalDialDarkMode(
    themeMode: ClusterThemeMode,
    appIsDark: Boolean,
): Boolean = when (themeMode) {
    ClusterThemeMode.DARK -> true
    ClusterThemeMode.LIGHT -> false
    ClusterThemeMode.AUTO -> appIsDark
}

/** Regra de cor do texto de `%` da bateria: `< 20%` vermelho `#E53935`; `>= 20%` branco no escuro / `#111827` no claro. */
fun resolveBatteryPercentColor(
    socPercent: Double?,
    isDark: Boolean,
): Color {
    if (socPercent != null && socPercent.isFinite() && socPercent < ClusterSemanticColors.LowBatteryThresholdPercent) {
        return ClusterSemanticColors.NegativeRed
    }
    return if (isDark) ClusterSemanticColors.DarkTextPrimary else ClusterSemanticColors.LightTextPrimary
}

/** Regra de cor do texto de `%` de combustível: `< 20%` vermelho `#E53935`; `>= 20%` branco no escuro / `#111827` no claro. */
fun resolveFuelPercentColor(
    fuelPercent: Double?,
    isDark: Boolean,
): Color {
    if (fuelPercent != null && fuelPercent.isFinite() && fuelPercent < ClusterSemanticColors.LowFuelThresholdPercent) {
        return ClusterSemanticColors.NegativeRed
    }
    return if (isDark) ClusterSemanticColors.DarkTextPrimary else ClusterSemanticColors.LightTextPrimary
}

/** Resolve o badge de modo de condução (`Eco` ou `Sport`) para exibição ao lado da marcha. */
fun resolveMinimalDriveMode(driveModeLabel: String?): MinimalDriveModeBadge? {
    val norm = driveModeLabel?.trim()?.uppercase(Locale.ROOT) ?: return null
    return when {
        norm.contains("SPORT") -> MinimalDriveModeBadge.SPORT
        norm.contains("ECO") -> MinimalDriveModeBadge.ECO
        else -> null
    }
}

/**
 * Resolve o indicador de modo de energia na barra superior:
 * - `EV` → `"EV"` verde (`#00A86B`)
 * - `Só EV` → `"EV"` azul (`#2B82F6`)
 * - `HEV` → `"HEV"` amarelo (`#F59E0B`)
 */
fun resolveMinimalEnergyMode(telemetry: ClusterTelemetryState): MinimalEnergyModeBadge {
    val explicit = telemetry.energyModeLabel?.trim()?.uppercase(Locale.ROOT)
    if (!explicit.isNullOrBlank()) {
        return when {
            explicit.contains("SÓ EV") || explicit.contains("SO EV") || explicit.contains("EV_ONLY") || explicit.contains("SO_EV") ->
                MinimalEnergyModeBadge.EV_ONLY
            explicit.contains("HEV") -> MinimalEnergyModeBadge.HEV
            else -> MinimalEnergyModeBadge.EV
        }
    }
    if (telemetry.isBevOnly) return MinimalEnergyModeBadge.EV
    val badge = telemetry.powertrainBadgeLabel?.trim()?.uppercase(Locale.ROOT)
    val flow = telemetry.flowStateLabel?.trim()?.uppercase(Locale.ROOT)
    return if (badge == "HEV" || flow == "HEV" || telemetry.iceRunning) {
        MinimalEnergyModeBadge.HEV
    } else {
        MinimalEnergyModeBadge.EV
    }
}

/** Avalia direção, preenchimento e cor da barra de potência (consumo = vermelho, regen = verde, 0 kW = neutro). */
fun evaluateMinimalPowerBar(
    powerKw: Double?,
    maxConsumptionKw: Float = 140f,
    maxRegenKw: Float = 55f,
    deadbandKw: Float = 0.5f,
): MinimalPowerBarState {
    val kw = powerKw?.takeIf { it.isFinite() }?.toFloat() ?: 0f
    return when {
        kw > deadbandKw -> MinimalPowerBarState(
            direction = MinimalPowerDirection.CONSUMPTION,
            fillFraction = (kw / maxConsumptionKw).coerceIn(0.06f, 1f),
            barColor = ClusterSemanticColors.NegativeRed,
        )
        kw < -deadbandKw -> MinimalPowerBarState(
            direction = MinimalPowerDirection.REGEN,
            fillFraction = (abs(kw) / maxRegenKw).coerceIn(0.06f, 1f),
            barColor = ClusterSemanticColors.PositiveGreen,
        )
        else -> MinimalPowerBarState(
            direction = MinimalPowerDirection.NEUTRAL,
            fillFraction = 0f,
            barColor = Color.Transparent,
        )
    }
}

/** Constrói os dados do card vítreo inferior diferenciando Híbrido (gasolina) vs 100% Elétrico (sem combustível). */
fun buildMinimalEnergyCardModel(
    telemetry: ClusterTelemetryState,
    isDark: Boolean,
): MinimalEnergyCardModel {
    val hasFuelData = !telemetry.isBevOnly && (telemetry.fuelPercent != null || telemetry.fuelRangeKm != null)
    val batteryText = telemetry.socPercent?.takeIf { it.isFinite() }?.roundToInt()?.let { "$it%" } ?: "--%"
    val batteryColor = resolveBatteryPercentColor(telemetry.socPercent, isDark)
    val fuelText = if (hasFuelData) {
        telemetry.fuelPercent?.takeIf { it.isFinite() }?.roundToInt()?.let { "$it%" } ?: "--%"
    } else {
        null
    }
    val fuelColor = resolveFuelPercentColor(telemetry.fuelPercent, isDark)
    val highlightedKm = if (hasFuelData) telemetry.fuelRangeKm else telemetry.electricRangeKm
    val rangeText = highlightedKm?.let { "$it km" } ?: "-- km"
    return MinimalEnergyCardModel(
        isHybrid = hasFuelData,
        showFuelRow = hasFuelData,
        batteryPercentText = batteryText,
        batteryPercentColor = batteryColor,
        fuelPercentText = fuelText,
        fuelPercentColor = fuelColor,
        highlightedRangeKm = highlightedKm,
        highlightedRangeText = rangeText,
    )
}

/**
 * Mostrador Minimalista definitivo para o Cluster (`640×240 dp` / `1280×480`, escalável para `1920×720`):
 * - Fundo `#000000` (escuro OLED) ou `#FFFFFF` (claro).
 * - Barra de status superior compacta com porta aberta, hora `HH:mm`, marcha `P/R/N/D`, modo Eco/Sport,
 *   modo de energia (`EV` verde / `EV` azul = Só EV / `HEV` amarelo), temp. externa e setas.
 * - Velocidade central grande (`tnum`) com `km/h` ao lado + barra horizontal de potência/regeneração com marcador de zero.
 * - Card vítreo inferior centralizado adaptativo para Híbrido ou 100% Elétrico.
 */
@Composable
fun MinimalClusterDial(
    telemetry: ClusterTelemetryState,
    isDark: Boolean,
    clockText: String,
    modifier: Modifier = Modifier,
    animatedSpeed: Float = (telemetry.speedKmh ?: 0.0).toFloat(),
    animatedPowerKw: Float = (telemetry.powerKw ?: 0.0).toFloat(),
    hideBottomBar: Boolean = false,
) {
    val bgColor = if (isDark) ClusterSemanticColors.DarkBackground else ClusterSemanticColors.LightBackground
    val textPrimary = if (isDark) ClusterSemanticColors.DarkTextPrimary else ClusterSemanticColors.LightTextPrimary
    val textSecondary = if (isDark) ClusterSemanticColors.DarkTextSecondary else ClusterSemanticColors.LightTextSecondary
    val dividerColor = if (isDark) ClusterSemanticColors.DarkDivider else ClusterSemanticColors.LightDivider
    val trackColor = if (isDark) ClusterSemanticColors.DarkTrack else ClusterSemanticColors.LightTrack

    val powerState = evaluateMinimalPowerBar(animatedPowerKw.toDouble())
    val signedFillTarget = when (powerState.direction) {
        MinimalPowerDirection.CONSUMPTION -> powerState.fillFraction
        MinimalPowerDirection.REGEN -> -powerState.fillFraction
        MinimalPowerDirection.NEUTRAL -> 0f
    }
    val smoothSignedFill by animateFloatAsState(
        targetValue = signedFillTarget,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "minimal_power_bar",
    )

    val energyCard = buildMinimalEnergyCardModel(telemetry = telemetry, isDark = isDark)
    val driveModeBadge = resolveMinimalDriveMode(telemetry.driveModeLabel)
    val energyModeBadge = resolveMinimalEnergyMode(telemetry)
    val speedDisplay = animatedSpeed.roundToInt().coerceAtLeast(0).toString()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag("minimal_cluster_dial"),
    ) {
        val containerWidth = maxWidth
        val hScale = (maxHeight.value / 240f).coerceIn(0.82f, 1.75f)
        val wScale = (containerWidth.value / 640f).coerceIn(0.75f, 1.75f)
        val scale = min(hScale, wScale)
        val horizontalPad = (24f * wScale).dp
        val verticalPad = (8f * hScale).dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPad, vertical = verticalPad),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 1. Barra de status superior compacta + separação horizontal sutil
            MinimalStatusTopBar(
                clockText = clockText,
                gearLabel = telemetry.gearLabel,
                driveMode = driveModeBadge,
                energyMode = energyModeBadge,
                energyCard = if (hideBottomBar) energyCard else null,
                outsideTempC = telemetry.outsideTempC,
                doorOpen = telemetry.isAnyDoorOpen,
                turnLeft = telemetry.turnSignalLeft,
                turnRight = telemetry.turnSignalRight,
                isDark = isDark,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                scale = scale,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(dividerColor),
            )

            // 2. Centro: velocidade grande com km/h ao lado + barra horizontal de potência/regeneração com marcador zero
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val speedSize = (64f * scale).sp
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = speedDisplay,
                        style = minimalTabularStyle(
                            fontSize = speedSize.value,
                            color = textPrimary,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        lineHeight = (64f * scale).sp,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.width((7f * scale).dp))
                    Text(
                        text = "km/h",
                        style = minimalTabularStyle(
                            fontSize = (14f * scale).coerceAtLeast(12f),
                            color = textSecondary,
                            fontWeight = FontWeight.Medium,
                        ),
                        modifier = Modifier.padding(bottom = (11f * scale).dp),
                        maxLines = 1,
                    )
                }

                Spacer(modifier = Modifier.height((8f * scale).dp))

                MinimalHorizontalPowerBar(
                    signedFillFraction = smoothSignedFill,
                    trackColor = trackColor,
                    zeroMarkerColor = if (isDark) Color(0xD9F3F4F6) else Color(0xBF111827),
                    barHeight = (7f * scale).dp,
                    modifier = Modifier.fillMaxWidth(if (containerWidth < 460.dp) 0.78f else 0.48f),
                )
            }

            // 3. Inferior: pequeno card vítreo centralizado (oculto quando o usuário ativa "Ocultar Barra Inferior")
            if (!hideBottomBar) {
                MinimalBottomGlassCard(
                    model = energyCard,
                    isDark = isDark,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    dividerColor = dividerColor,
                    scale = scale,
                )
            }
        }
    }
}

@Composable
private fun MinimalStatusTopBar(
    clockText: String,
    gearLabel: String,
    driveMode: MinimalDriveModeBadge?,
    energyMode: MinimalEnergyModeBadge,
    energyCard: MinimalEnergyCardModel?,
    outsideTempC: Int?,
    doorOpen: Boolean,
    turnLeft: Boolean,
    turnRight: Boolean,
    isDark: Boolean,
    textPrimary: Color,
    textSecondary: Color,
    scale: Float,
) {
    val barHeight = (32f * scale).dp
    val statusFont = (13.5f * scale).coerceAtLeast(12f)
    val gearFont = (14f * scale).coerceAtLeast(12f)
    val arrowSize = (18f * scale).dp
    val inactiveTurnColor = if (isDark) Color(0x28FFFFFF) else Color(0x24111827)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(barHeight)
            .padding(bottom = (4f * scale).dp),
    ) {
        // Esquerda: seta esq. + modo Eco/Sport + modo de energia (+ bateria, gasolina e autonomia quando barra inferior oculta)
        Row(
            modifier = Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((7f * scale).dp),
        ) {
            TurnSignalArrowIcon(
                pointingLeft = true,
                active = turnLeft,
                inactiveColor = inactiveTurnColor,
                size = arrowSize,
            )
            if (driveMode != null) {
                MinimalDriveModePill(
                    mode = driveMode,
                    isDark = isDark,
                    scale = scale,
                )
            }
            Text(
                text = energyMode.text,
                style = minimalTabularStyle(
                    fontSize = (13.5f * scale).coerceAtLeast(12f),
                    color = energyMode.color,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
                modifier = Modifier.testTag("minimal_energy_mode_badge"),
            )
            if (energyCard != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((3f * scale).dp),
                ) {
                    EnergyBoltIcon(color = ClusterSemanticColors.PositiveGreen, size = (13f * scale).dp)
                    Text(
                        text = energyCard.batteryPercentText,
                        style = minimalTabularStyle((12.5f * scale).coerceAtLeast(12f), energyCard.batteryPercentColor, FontWeight.SemiBold),
                        maxLines = 1,
                    )
                }
                if (energyCard.showFuelRow) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy((3f * scale).dp),
                    ) {
                        FuelCanIcon(color = ClusterSemanticColors.WarningAmber, size = (13f * scale).dp)
                        Text(
                            text = energyCard.fuelPercentText.orEmpty(),
                            style = minimalTabularStyle((12.5f * scale).coerceAtLeast(12f), energyCard.fuelPercentColor, FontWeight.SemiBold),
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = energyCard.highlightedRangeText,
                    style = minimalTabularStyle((12.5f * scale).coerceAtLeast(12f), textSecondary, FontWeight.Medium),
                    maxLines = 1,
                    modifier = Modifier.testTag("minimal_topbar_promoted_range"),
                )
            }
        }

        // Centro: marcha centralizada
        Row(
            modifier = Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape((6f * scale).dp))
                    .background(if (isDark) Color(0xFF1A1F28) else Color(0xFFF2F4F7))
                    .padding(horizontal = (9f * scale).dp, vertical = (1.5f * scale).dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = gearLabel.ifBlank { "P" },
                    style = minimalTabularStyle(gearFont, textPrimary, FontWeight.Bold),
                    maxLines = 1,
                )
            }
        }

        // Direita: porta aberta (quando aberta) + hora + temperatura externa + seta direita
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((8f * scale).dp),
        ) {
            if (doorOpen) {
                OpenDoorStatusIcon(
                    color = ClusterSemanticColors.NegativeRed,
                    size = (18f * scale).dp,
                )
            }
            Text(
                text = clockText,
                style = minimalTabularStyle(statusFont, textSecondary, FontWeight.Medium),
                maxLines = 1,
            )
            if (outsideTempC != null) {
                Text(
                    text = "${outsideTempC}°C",
                    style = minimalTabularStyle(statusFont, textSecondary, FontWeight.Medium),
                    maxLines = 1,
                )
            }
            TurnSignalArrowIcon(
                pointingLeft = false,
                active = turnRight,
                inactiveColor = inactiveTurnColor,
                size = arrowSize,
            )
        }
    }
}

/**
 * Balão do modo de condução (`Eco` verde com folha / `Sport` vermelho com bandeira de corrida):
 * borda externa na cor do modo + preenchimento mais claro recuado alguns pixels dentro da borda.
 */
@Composable
private fun MinimalDriveModePill(
    mode: MinimalDriveModeBadge,
    isDark: Boolean,
    scale: Float,
) {
    val outerShape = RoundedCornerShape((9f * scale).dp)
    val innerShape = RoundedCornerShape((7f * scale).dp)
    val fillAlpha = if (isDark) 0.22f else 0.16f
    val accent = mode.color

    Box(
        modifier = Modifier
            .border(
                width = (1.25f * scale).dp,
                color = accent,
                shape = outerShape,
            )
            .padding((2f * scale).dp)
            .clip(innerShape)
            .background(accent.copy(alpha = fillAlpha))
            .padding(horizontal = (7f * scale).dp, vertical = (1.5f * scale).dp)
            .testTag("minimal_drive_mode_${mode.name.lowercase(Locale.ROOT)}"),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((4f * scale).dp),
        ) {
            when (mode) {
                MinimalDriveModeBadge.ECO -> EcoLeafIcon(
                    color = accent,
                    size = (12f * scale).dp,
                )
                MinimalDriveModeBadge.SPORT -> SportFlagIcon(
                    color = accent,
                    size = (12f * scale).dp,
                )
            }
            Text(
                text = mode.label,
                style = minimalTabularStyle(
                    fontSize = (12f * scale).coerceAtLeast(12f),
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MinimalHorizontalPowerBar(
    signedFillFraction: Float,
    trackColor: Color,
    zeroMarkerColor: Color,
    barHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val markerOverflow = 4.dp
    Canvas(
        modifier = modifier
            .height(barHeight + markerOverflow * 2)
            .testTag("minimal_power_bar"),
    ) {
        val w = size.width
        val overflowPx = markerOverflow.toPx()
        val barH = (size.height - overflowPx * 2f).coerceAtLeast(2f)
        val barTop = overflowPx
        val radius = CornerRadius(barH / 2f, barH / 2f)
        val midX = w * 0.5f

        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, barTop),
            size = Size(w, barH),
            cornerRadius = radius,
        )

        val clamped = signedFillFraction.coerceIn(-1f, 1f)
        if (clamped > 0.01f) {
            val fillW = (midX * clamped).coerceAtLeast(barH)
            drawRoundRect(
                color = ClusterSemanticColors.NegativeRed,
                topLeft = Offset(midX, barTop),
                size = Size(fillW.coerceAtMost(w - midX), barH),
                cornerRadius = radius,
            )
        } else if (clamped < -0.01f) {
            val fillW = (midX * abs(clamped)).coerceAtLeast(barH)
            drawRoundRect(
                color = ClusterSemanticColors.PositiveGreen,
                topLeft = Offset((midX - fillW).coerceAtLeast(0f), barTop),
                size = Size(fillW.coerceAtMost(midX), barH),
                cornerRadius = radius,
            )
        }

        // Marcador vertical nítido do zero dividindo regeneração (esq.) e consumo (dir.)
        drawLine(
            color = zeroMarkerColor,
            start = Offset(midX, 0f),
            end = Offset(midX, size.height),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun MinimalBottomGlassCard(
    model: MinimalEnergyCardModel,
    isDark: Boolean,
    textPrimary: Color,
    textSecondary: Color,
    dividerColor: Color,
    scale: Float,
) {
    val glassBg = if (isDark) ClusterSemanticColors.DarkGlassBg else ClusterSemanticColors.LightGlassBg
    val glassBorder = if (isDark) ClusterSemanticColors.DarkGlassBorder else ClusterSemanticColors.LightGlassBorder
    val corner = (16f * scale).dp
    val percentFont = (if (model.showFuelRow) 14f else 16f) * scale
    val rangeValueFont = (26f * scale).coerceAtLeast(20f)
    val rangeUnitFont = (12.5f * scale).coerceAtLeast(12f)
    val iconSize = (if (model.showFuelRow) 14f else 16f) * scale

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(corner))
            .background(glassBg)
            .border(1.dp, glassBorder, RoundedCornerShape(corner))
            .padding(horizontal = (18f * scale).dp, vertical = (7f * scale).dp)
            .testTag("minimal_energy_glass_card"),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((16f * scale).dp),
        ) {
            if (model.showFuelRow) {
                // Híbrido: pilha de 2 linhas (energia verde + bateria % / gasolina amarela + %)
                Column(
                    verticalArrangement = Arrangement.spacedBy((3f * scale).dp),
                    horizontalAlignment = Alignment.Start,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy((6f * scale).dp),
                    ) {
                        EnergyBoltIcon(
                            color = ClusterSemanticColors.PositiveGreen,
                            size = iconSize.dp,
                        )
                        Text(
                            text = model.batteryPercentText,
                            style = minimalTabularStyle(
                                fontSize = percentFont.coerceAtLeast(12f),
                                color = model.batteryPercentColor,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            maxLines = 1,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy((6f * scale).dp),
                    ) {
                        FuelCanIcon(
                            color = ClusterSemanticColors.WarningAmber,
                            size = iconSize.dp,
                        )
                        Text(
                            text = model.fuelPercentText.orEmpty(),
                            style = minimalTabularStyle(
                                fontSize = percentFont.coerceAtLeast(12f),
                                color = model.fuelPercentColor,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            } else {
                // 100% Elétrico: oculta completamente espaço e ícone de combustível
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((6f * scale).dp),
                ) {
                    EnergyBoltIcon(
                        color = ClusterSemanticColors.PositiveGreen,
                        size = iconSize.dp,
                    )
                    Text(
                        text = model.batteryPercentText,
                        style = minimalTabularStyle(
                            fontSize = percentFont.coerceAtLeast(12f),
                            color = model.batteryPercentColor,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 1,
                    )
                }
            }

            // Divisória vertical sutil separando percentuais da autonomia destacada
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(((if (model.showFuelRow) 32f else 22f) * scale).dp)
                    .background(dividerColor),
            )

            // Direita: autonomia em destaque maior (gasolina no híbrido; elétrica no 100% EV)
            val rangeNumber = model.highlightedRangeKm?.toString() ?: "--"
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy((4f * scale).dp),
            ) {
                Text(
                    text = rangeNumber,
                    style = minimalTabularStyle(
                        fontSize = rangeValueFont,
                        color = textPrimary,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    lineHeight = (rangeValueFont + 2f).sp,
                    maxLines = 1,
                )
                Text(
                    text = "km",
                    style = minimalTabularStyle(
                        fontSize = rangeUnitFont,
                        color = textSecondary,
                        fontWeight = FontWeight.Medium,
                    ),
                    modifier = Modifier.padding(bottom = (3f * scale).dp),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun EcoLeafIcon(
    color: Color,
    size: Dp,
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = (w * 0.11f).coerceAtLeast(1.2f)
        val leaf = Path().apply {
            moveTo(w * 0.18f, h * 0.82f)
            cubicTo(w * 0.14f, h * 0.34f, w * 0.44f, h * 0.12f, w * 0.86f, h * 0.14f)
            cubicTo(w * 0.84f, h * 0.56f, w * 0.62f, h * 0.84f, w * 0.18f, h * 0.82f)
            close()
        }
        drawPath(path = leaf, color = color.copy(alpha = 0.25f))
        drawPath(
            path = leaf,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        // Nervura / caule diagonal
        drawLine(
            color = color,
            start = Offset(w * 0.14f, h * 0.86f),
            end = Offset(w * 0.64f, h * 0.36f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
internal fun SportFlagIcon(
    color: Color,
    size: Dp,
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = (w * 0.11f).coerceAtLeast(1.2f)
        // Mastro da bandeira
        drawLine(
            color = color,
            start = Offset(w * 0.18f, h * 0.14f),
            end = Offset(w * 0.18f, h * 0.88f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        // Bandeira quadriculada 3×2
        val flagLeft = w * 0.24f
        val flagTop = h * 0.16f
        val flagW = w * 0.64f
        val flagH = h * 0.44f
        val cellW = flagW / 3f
        val cellH = flagH / 2f
        for (row in 0 until 2) {
            for (col in 0 until 3) {
                if ((row + col) % 2 == 0) {
                    drawRect(
                        color = color,
                        topLeft = Offset(flagLeft + col * cellW, flagTop + row * cellH),
                        size = Size(cellW, cellH),
                    )
                }
            }
        }
        drawRect(
            color = color,
            topLeft = Offset(flagLeft, flagTop),
            size = Size(flagW, flagH),
            style = Stroke(width = (stroke * 0.85f).coerceAtLeast(1f)),
        )
    }
}

@Composable
internal fun TurnSignalArrowIcon(
    pointingLeft: Boolean,
    active: Boolean,
    inactiveColor: Color,
    size: Dp,
) {
    val tint = if (active) ClusterSemanticColors.PositiveGreen else inactiveColor
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            if (pointingLeft) {
                moveTo(w * 0.10f, h * 0.50f)
                lineTo(w * 0.52f, h * 0.16f)
                lineTo(w * 0.52f, h * 0.36f)
                lineTo(w * 0.90f, h * 0.36f)
                lineTo(w * 0.90f, h * 0.64f)
                lineTo(w * 0.52f, h * 0.64f)
                lineTo(w * 0.52f, h * 0.84f)
                close()
            } else {
                moveTo(w * 0.90f, h * 0.50f)
                lineTo(w * 0.48f, h * 0.16f)
                lineTo(w * 0.48f, h * 0.36f)
                lineTo(w * 0.10f, h * 0.36f)
                lineTo(w * 0.10f, h * 0.64f)
                lineTo(w * 0.48f, h * 0.64f)
                lineTo(w * 0.48f, h * 0.84f)
                close()
            }
        }
        drawPath(path = path, color = tint)
    }
}

@Composable
internal fun OpenDoorStatusIcon(
    color: Color,
    size: Dp,
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = (w * 0.09f).coerceAtLeast(1.4f)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.30f, h * 0.12f),
            size = Size(w * 0.40f, h * 0.76f),
            cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
            style = Stroke(width = stroke),
        )
        drawLine(
            color = color,
            start = Offset(w * 0.30f, h * 0.38f),
            end = Offset(w * 0.08f, h * 0.56f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(w * 0.70f, h * 0.38f),
            end = Offset(w * 0.92f, h * 0.56f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
internal fun EnergyBoltIcon(
    color: Color,
    size: Dp,
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val bolt = Path().apply {
            moveTo(w * 0.58f, h * 0.06f)
            lineTo(w * 0.18f, h * 0.54f)
            lineTo(w * 0.48f, h * 0.54f)
            lineTo(w * 0.40f, h * 0.94f)
            lineTo(w * 0.82f, h * 0.44f)
            lineTo(w * 0.52f, h * 0.44f)
            close()
        }
        drawPath(path = bolt, color = color)
    }
}

@Composable
internal fun FuelCanIcon(
    color: Color,
    size: Dp,
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = (w * 0.10f).coerceAtLeast(1.3f)
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.16f, h * 0.22f),
            size = Size(w * 0.48f, h * 0.66f),
            cornerRadius = CornerRadius(w * 0.09f, w * 0.09f),
            style = Stroke(width = stroke, join = StrokeJoin.Round),
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.26f, h * 0.34f),
            size = Size(w * 0.28f, h * 0.20f),
            cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
        )
        val hose = Path().apply {
            moveTo(w * 0.64f, h * 0.40f)
            lineTo(w * 0.80f, h * 0.40f)
            lineTo(w * 0.80f, h * 0.74f)
            lineTo(w * 0.88f, h * 0.74f)
            lineTo(w * 0.88f, h * 0.28f)
            lineTo(w * 0.76f, h * 0.18f)
        }
        drawPath(
            path = hose,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

private fun minimalTabularStyle(
    fontSize: Float,
    color: Color,
    fontWeight: FontWeight,
): TextStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontSize = fontSize.sp,
    color = color,
    fontWeight = fontWeight,
    fontFeatureSettings = "tnum",
)

// ─────────────────────────────────────────────────────────────────────────────
// @Preview — Mostrador Minimalista (640×240 dp e 960×360 dp)
// ─────────────────────────────────────────────────────────────────────────────

@BydClusterPreviews
@Composable
fun PreviewMinimalDialClusterSizes() {
    DashboardTheme {
        MinimalClusterDial(
            telemetry = ClusterTelemetryState.demoSample(speedKmh = 88.0, bevOnly = false).copy(
                powerKw = 42.0,
                socPercent = 74.0,
                fuelPercent = 62.0,
                fuelRangeKm = 608,
                outsideTempC = 28,
                gearLabel = "D",
                driveModeLabel = "ECO",
                energyModeLabel = "EV",
                turnSignalLeft = true,
            ),
            isDark = true,
            clockText = "14:32",
        )
    }
}

@BydClusterPreviews
@Composable
fun PreviewMinimalDialNoBottomBar() {
    DashboardTheme {
        MinimalClusterDial(
            telemetry = ClusterTelemetryState.demoSample(speedKmh = 88.0, bevOnly = false).copy(
                powerKw = -16.0,
                socPercent = 74.0,
                fuelPercent = 62.0,
                fuelRangeKm = 608,
                outsideTempC = 28,
                gearLabel = "D",
                driveModeLabel = "ECO",
                energyModeLabel = "EV",
                turnSignalLeft = true,
            ),
            isDark = true,
            clockText = "14:32",
            hideBottomBar = true,
        )
    }
}

@Preview(
    name = "Minimalista Escuro (Híbrido · Eco · EV)",
    widthDp = 640,
    heightDp = 240,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun PreviewMinimalDialDarkHybrid() {
    DashboardTheme {
        MinimalClusterDial(
            telemetry = ClusterTelemetryState.demoSample(speedKmh = 88.0, bevOnly = false).copy(
                powerKw = 42.0,
                socPercent = 74.0,
                fuelPercent = 62.0,
                fuelRangeKm = 608,
                outsideTempC = 28,
                gearLabel = "D",
                driveModeLabel = "ECO",
                energyModeLabel = "EV",
                turnSignalLeft = true,
            ),
            isDark = true,
            clockText = "14:32",
        )
    }
}

@Preview(
    name = "Minimalista Claro (Híbrido · Sport · HEV)",
    widthDp = 640,
    heightDp = 240,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
    showBackground = true,
    backgroundColor = 0xFFFFFFFF,
)
@Composable
fun PreviewMinimalDialLightHybrid() {
    DashboardTheme {
        MinimalClusterDial(
            telemetry = ClusterTelemetryState.demoSample(speedKmh = 64.0, bevOnly = false).copy(
                powerKw = -18.0,
                socPercent = 68.0,
                fuelPercent = 55.0,
                fuelRangeKm = 540,
                outsideTempC = 26,
                gearLabel = "D",
                driveModeLabel = "SPORT",
                energyModeLabel = "HEV",
                turnSignalRight = true,
            ),
            isDark = false,
            clockText = "10:15",
        )
    }
}

@Preview(
    name = "Minimalista Escuro (Bateria e Gasolina < 20% · Só EV)",
    widthDp = 640,
    heightDp = 240,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun PreviewMinimalDialDarkLowBattery() {
    DashboardTheme {
        MinimalClusterDial(
            telemetry = ClusterTelemetryState.demoSample(speedKmh = 48.0, bevOnly = false).copy(
                powerKw = 24.0,
                socPercent = 14.0,
                fuelPercent = 16.0,
                fuelRangeKm = 128,
                outsideTempC = 29,
                gearLabel = "D",
                driveModeLabel = "ECO",
                energyModeLabel = "SÓ EV",
                openDoorLabel = "Motorista",
                anyDoorOpen = true,
            ),
            isDark = true,
            clockText = "19:45",
        )
    }
}

@Preview(
    name = "Minimalista 100% Elétrico (Sport · Só EV)",
    widthDp = 640,
    heightDp = 240,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun PreviewMinimalDialElectric() {
    DashboardTheme {
        MinimalClusterDial(
            telemetry = ClusterTelemetryState.demoSample(speedKmh = 102.0, bevOnly = true).copy(
                powerKw = 35.0,
                socPercent = 82.0,
                electricRangeKm = 390,
                fuelPercent = null,
                fuelRangeKm = null,
                outsideTempC = 24,
                gearLabel = "D",
                driveModeLabel = "SPORT",
                energyModeLabel = "SÓ EV",
            ),
            isDark = true,
            clockText = "08:20",
        )
    }
}
