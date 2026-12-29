package com.bydmax.app.cluster.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.carplay.CompanionNowPlaying
import com.bydmax.app.carplay.CompanionTurnMetadata
import com.bydmax.app.cluster.ClusterTelemetryState
import com.bydmax.app.cluster.DualCardPage
import com.bydmax.app.cluster.HybridCustomMetric
import com.bydmax.app.cluster.HybridGraphMetric
import com.bydmax.app.ui.theme.BydClusterPreviews
import com.bydmax.app.ui.theme.DashboardTheme
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Constantes do mostrador Dual (`0..200 km/h` ajustável no futuro por modelo do carro, e zonas de consumo em `kW`). */
object DualGaugeSpec {
    const val DEFAULT_MAX_SPEED_KMH = 200f
    const val MIN_REGEN_KW = -50f
    const val YELLOW_CONSUMPTION_LIMIT_KW = 30f
    const val MAX_CONSUMPTION_KW = 120f

    const val START_ANGLE_DEG = 150f
    const val TOTAL_SWEEP_DEG = 240f
    // Ponto zero de consumo posicionado a 25% do arco (150° -> 210° = regeneração verde; 210° -> 390° = consumo)
    const val ZERO_FRACTION = 0.25f
    // Limite de 30 kW posicionado a 55% do arco (210° -> 282° = amarelo até 30 kW; 282° -> 390° = vermelho > 30 kW)
    const val YELLOW_END_FRACTION = 0.55f

    /** Resolve a cor semântica do mostrador de consumo: verde (< 0), amarelo (0..30 kW), vermelho (> 30 kW). */
    fun resolvePowerZoneColor(powerKw: Float, neutralColor: Color): Color = when {
        powerKw < -0.5f -> ClusterSemanticColors.PositiveGreen
        powerKw > YELLOW_CONSUMPTION_LIMIT_KW -> ClusterSemanticColors.NegativeRed
        powerKw > 0.5f -> ClusterSemanticColors.WarningAmber
        else -> neutralColor
    }

    /** Fração `0..1` da velocidade no arco (`0..maxSpeedKmh`). */
    fun speedFraction(speedKmh: Float, maxSpeedKmh: Float = DEFAULT_MAX_SPEED_KMH): Float =
        (speedKmh / maxSpeedKmh.coerceAtLeast(100f)).coerceIn(0f, 1f)
}

/**
 * Tema **Dual** (`ClusterSkinId.DUAL`):
 * - **Barra superior unificada** (mesma ordem de Minimalista, Clássico, Híbrido e CarPlay) com bateria, gasolina e autonomia.
 * - **Círculo esquerdo:** velocímetro `0–200 km/h` (ajustável futuramente pela velocidade máxima do veículo).
 * - **Círculo direito:** consumo em `kW` com zonas semânticas:
 *   - **Verde** abaixo de `0 kW` (regeneração)
 *   - **Amarelo** de `0` até `30 kW`
 *   - **Vermelho** acima de `30 kW`
 * - **Centro:** mesmas telas do Computador de Bordo do tema Híbrido + **Mapa do CarPlay** (`DualCardPage.CARPLAY_MAP`),
 *   alternáveis pelos botões do volante.
 * - **Modo Compacto (`compactMode = true`):** reduz os dois círculos laterais (~70–75% menores em área), remove as bordas
 *   dos cards centrais para preencher a tela e, no card **Mapa CarPlay**, deixa o mapa preencher **100% da tela**
 *   atrás dos dois círculos compactos laterais (com `DUAL_COMPACT_SAFE_AREA` protegendo as laterais).
 */
@Composable
fun DualClusterDial(
    telemetry: ClusterTelemetryState,
    isDark: Boolean,
    clockText: String,
    animatedSpeed: Float,
    animatedPowerKw: Float,
    turnMetadata: CompanionTurnMetadata = CompanionTurnMetadata(),
    nowPlaying: CompanionNowPlaying = CompanionNowPlaying(),
    cardPage: DualCardPage = DualCardPage.CARPLAY_MAP,
    enabledPages: List<DualCardPage> = DualCardPage.entries.toList(),
    graphMetric: HybridGraphMetric = HybridGraphMetric.ELECTRIC,
    customMetrics: List<HybridCustomMetric> = HybridCustomMetric.DEFAULT_SELECTION,
    compactMode: Boolean = false,
    carPlayLive: Boolean = false,
    maxSpeedKmh: Float = DualGaugeSpec.DEFAULT_MAX_SPEED_KMH,
    modifier: Modifier = Modifier,
) {
    val bgColor = if (isDark) ClusterSemanticColors.DarkBackground else ClusterSemanticColors.LightBackground
    val scrimBg = if (isDark) Color(0xD90B0F17) else Color(0xEBFFFFFF)
    val cardBg = if (isDark) Color(0xE011161F) else Color(0xF2F5F7FA)
    val borderCol = if (isDark) Color(0x36FFFFFF) else Color(0x2E111827)
    val textPrimary = if (isDark) ClusterSemanticColors.DarkTextPrimary else ClusterSemanticColors.LightTextPrimary
    val textSecondary = if (isDark) ClusterSemanticColors.DarkTextSecondary else ClusterSemanticColors.LightTextSecondary
    val dividerColor = if (isDark) ClusterSemanticColors.DarkDivider else ClusterSemanticColors.LightDivider
    val trackColor = if (isDark) ClusterSemanticColors.DarkTrack else ClusterSemanticColors.LightTrack

    val availablePages = DualCardPage.availablePages(telemetry.isBevOnly, enabledPages)
    val effectivePage = if (cardPage in availablePages) cardPage else availablePages.first()
    val isLiveCarPlayMapPage = effectivePage == DualCardPage.CARPLAY_MAP && carPlayLive
    val isCompactCarPlayFullscreen = compactMode && isLiveCarPlayMapPage

    val energyMode = resolveMinimalEnergyMode(telemetry)
    val driveMode = resolveMinimalDriveMode(telemetry.driveModeLabel)
    val energyCard = buildMinimalEnergyCardModel(telemetry, isDark)
    val turnUi = buildTurnGuidanceUiModel(turnMetadata)

    // No Modo Compacto + Mapa CarPlay ativo, o fundo fica 100% transparente para o mapa preencher toda a tela.
    // No Modo Normal + Mapa CarPlay ativo, o centro fica vazado para o mapa enquanto as laterais são opacas.
    val rootBg = when {
        isCompactCarPlayFullscreen -> Color.Transparent
        isLiveCarPlayMapPage -> Color.Transparent
        else -> bgColor
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(rootBg)
            .testTag(if (compactMode) "dual_cluster_dial_compact" else "dual_cluster_dial_normal"),
    ) {
        val hScale = (maxHeight.value / 240f).coerceIn(0.82f, 1.75f)
        val wScale = (maxWidth.value / 640f).coerceIn(0.75f, 1.75f)
        val scale = min(hScale, wScale)

        // No Modo Normal com Mapa CarPlay ao vivo, mascaramos topo + laterais dos círculos com fundo sólido
        // para o mapa ficar enquadrado limpo no centro (respeitando DUAL_NORMAL_SAFE_AREA).
        if (isLiveCarPlayMapPage && !compactMode) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((46f * hScale).dp)
                    .align(Alignment.TopCenter)
                    .background(bgColor),
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.285f)
                    .align(Alignment.CenterStart)
                    .background(bgColor),
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.285f)
                    .align(Alignment.CenterEnd)
                    .background(bgColor),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = (12f * wScale).dp, vertical = (8f * hScale).dp),
            verticalArrangement = Arrangement.spacedBy((6f * hScale).dp),
        ) {
            // 1. Barra superior unificada (energia/bateria/gasolina/autonomia na esquerda | Marcha no centro | Hora/Temp na direita)
            ClusterTopStatusBalloon(
                clockText = clockText,
                gearLabel = telemetry.gearLabel,
                driveMode = driveMode,
                energyMode = energyMode,
                outsideTempC = telemetry.outsideTempC,
                doorOpen = telemetry.isAnyDoorOpen,
                turnLeft = telemetry.turnSignalLeft,
                turnRight = telemetry.turnSignalRight,
                isDark = isDark,
                scrimBg = if (isLiveCarPlayMapPage) scrimBg else cardBg,
                borderColor = borderCol,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                scale = scale,
                speedText = null,
                energyCard = if (effectivePage == DualCardPage.OVERVIEW) null else energyCard,
                showRangeInTopBar = effectivePage != DualCardPage.OVERVIEW,
            )

            // 2. Corpo: Círculo Esquerdo (Velocidade) | Centro (Computador de Bordo ou Mapa CarPlay) | Círculo Direito (Consumo kW)
            val dialSize = (if (compactMode) 94f else 164f) * scale
            val bodyHorizontalGap = (if (compactMode) 8f else 10f) * wScale

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(bodyHorizontalGap.dp),
            ) {
                // CÍRCULO ESQUERDO — Velocidade (0–200 km/h)
                DualSpeedCircularGauge(
                    speedKmh = animatedSpeed,
                    hasSpeedData = telemetry.speedKmh != null,
                    maxSpeedKmh = maxSpeedKmh,
                    diameter = dialSize.dp,
                    compact = compactMode,
                    floatingScrim = isCompactCarPlayFullscreen,
                    scrimBg = scrimBg,
                    borderColor = borderCol,
                    trackColor = trackColor,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    scale = scale,
                    modifier = if (compactMode) {
                        Modifier
                            .align(Alignment.Bottom)
                            .padding(bottom = (4f * scale).dp)
                    } else {
                        Modifier
                    },
                )

                // CENTRO — Computador de Bordo (sem bordas no Modo Compacto) ou Mapa CarPlay
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("dual_center_panel_${effectivePage.id}"),
                ) {
                    if (effectivePage == DualCardPage.CARPLAY_MAP) {
                        DualCarPlayMapCenterPanel(
                            carPlayLive = carPlayLive,
                            compactMode = compactMode,
                            turnUi = turnUi,
                            availablePages = availablePages,
                            effectivePage = effectivePage,
                            scrimBg = scrimBg,
                            borderColor = borderCol,
                            textPrimary = textPrimary,
                            textSecondary = textSecondary,
                            scale = scale,
                        )
                    } else {
                        val centerModifier = if (compactMode) {
                            // Modo Compacto: sem bordas, preenche toda a largura/altura central com conforto
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = (8f * scale).dp, vertical = (2f * scale).dp)
                        } else {
                            // Modo Normal: card vítreo elegante entre os dois círculos
                            Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape((18f * scale).dp))
                                .background(cardBg)
                                .border(1.dp, borderCol, RoundedCornerShape((18f * scale).dp))
                                .padding(horizontal = (14f * scale).dp, vertical = (9f * scale).dp)
                        }
                        val contentScale = if (compactMode) scale * 1.12f else scale

                        Column(
                            modifier = centerModifier,
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                Crossfade(
                                    targetState = effectivePage,
                                    animationSpec = tween(durationMillis = 150),
                                    label = "dual_card_page",
                                ) { page ->
                                    when (page) {
                                        DualCardPage.OVERVIEW -> DualEnergyOverviewCardContent(
                                            energyCard = energyCard,
                                            telemetry = telemetry,
                                            textPrimary = textPrimary,
                                            textSecondary = textSecondary,
                                            dividerColor = dividerColor,
                                            scale = contentScale,
                                        )
                                        DualCardPage.CONSUMPTION_FUEL -> HybridFuelConsumptionCardContent(
                                            telemetry = telemetry,
                                            textPrimary = textPrimary,
                                            textSecondary = textSecondary,
                                            dividerColor = dividerColor,
                                            scale = contentScale,
                                        )
                                        DualCardPage.CONSUMPTION_ELECTRIC -> HybridElectricConsumptionCardContent(
                                            telemetry = telemetry,
                                            textPrimary = textPrimary,
                                            textSecondary = textSecondary,
                                            dividerColor = dividerColor,
                                            scale = contentScale,
                                        )
                                        DualCardPage.CONSUMPTION_COMBINED -> HybridCombinedConsumptionCardContent(
                                            telemetry = telemetry,
                                            textPrimary = textPrimary,
                                            textSecondary = textSecondary,
                                            dividerColor = dividerColor,
                                            scale = contentScale,
                                        )
                                        DualCardPage.MEDIA -> HybridMediaCardContent(
                                            nowPlaying = nowPlaying,
                                            isDark = isDark,
                                            textPrimary = textPrimary,
                                            textSecondary = textSecondary,
                                            scale = contentScale,
                                        )
                                        DualCardPage.CONSUMPTION_GRAPH_50KM -> HybridGraph50KmCardContent(
                                            telemetry = telemetry,
                                            metric = if (telemetry.isBevOnly) HybridGraphMetric.ELECTRIC else graphMetric,
                                            isDark = isDark,
                                            textPrimary = textPrimary,
                                            textSecondary = textSecondary,
                                            dividerColor = dividerColor,
                                            scale = contentScale,
                                        )
                                        DualCardPage.CUSTOM_INFO -> HybridCustomInfoCardContent(
                                            telemetry = telemetry,
                                            metrics = customMetrics,
                                            isDark = isDark,
                                            textPrimary = textPrimary,
                                            textSecondary = textSecondary,
                                            dividerColor = dividerColor,
                                            scale = contentScale,
                                        )
                                        DualCardPage.CARPLAY_MAP -> Unit
                                    }
                                }
                            }

                            DualPageIndicatorRow(
                                availablePages = availablePages,
                                activePage = effectivePage,
                                textSecondary = textSecondary,
                                scale = scale,
                            )
                        }
                    }
                }

                // CÍRCULO DIREITO — Consumo (Verde < 0 | Amarelo 0..30 kW | Vermelho > 30 kW)
                DualPowerCircularGauge(
                    powerKw = animatedPowerKw,
                    diameter = dialSize.dp,
                    compact = compactMode,
                    floatingScrim = isCompactCarPlayFullscreen,
                    scrimBg = scrimBg,
                    borderColor = borderCol,
                    trackColor = trackColor,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    scale = scale,
                    modifier = if (compactMode) {
                        Modifier
                            .align(Alignment.Bottom)
                            .padding(bottom = (4f * scale).dp)
                    } else {
                        Modifier
                    },
                )
            }
        }
    }
}

/** Círculo esquerdo do tema Dual: velocímetro `0–200 km/h` com velocidade centralizada. */
@Composable
private fun DualSpeedCircularGauge(
    speedKmh: Float,
    hasSpeedData: Boolean,
    maxSpeedKmh: Float,
    diameter: Dp,
    compact: Boolean,
    floatingScrim: Boolean,
    scrimBg: Color,
    borderColor: Color,
    trackColor: Color,
    textPrimary: Color,
    textSecondary: Color,
    scale: Float,
    modifier: Modifier = Modifier,
) {
    val fraction = if (hasSpeedData) DualGaugeSpec.speedFraction(speedKmh, maxSpeedKmh) else 0f
    val speedStr = speedKmh.roundToInt().coerceAtLeast(0).toString()

    Box(
        modifier = modifier
            .size(diameter)
            .clip(CircleShape)
            .then(
                if (floatingScrim) {
                    Modifier
                        .background(scrimBg)
                        .border(1.dp, borderColor, CircleShape)
                } else {
                    Modifier
                },
            )
            .testTag("dual_speed_gauge"),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(((if (compact) 6f else 8f) * scale).dp)) {
            val strokePx = ((if (compact) 6.5f else 9.5f) * scale).dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(inset, inset)

            // Trilha de fundo 0..200 km/h
            drawArc(
                color = trackColor,
                startAngle = DualGaugeSpec.START_ANGLE_DEG,
                sweepAngle = DualGaugeSpec.TOTAL_SWEEP_DEG,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )

            // Marcações discretas a cada 40 km/h (0, 40, 80, 120, 160, 200)
            if (!compact) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val outerR = size.minDimension / 2f - strokePx - 3f
                val innerR = outerR - 6f
                for (step in 0..5) {
                    val deg = DualGaugeSpec.START_ANGLE_DEG + DualGaugeSpec.TOTAL_SWEEP_DEG * (step / 5f)
                    val rad = Math.toRadians(deg.toDouble())
                    drawLine(
                        color = textSecondary.copy(alpha = 0.45f),
                        start = Offset(
                            center.x + (outerR * cos(rad)).toFloat(),
                            center.y + (outerR * sin(rad)).toFloat(),
                        ),
                        end = Offset(
                            center.x + (innerR * cos(rad)).toFloat(),
                            center.y + (innerR * sin(rad)).toFloat(),
                        ),
                        strokeWidth = 1.6f,
                        cap = StrokeCap.Round,
                    )
                }
            }

            // Arco ativo da velocidade
            if (fraction > 0.005f) {
                drawArc(
                    color = ClusterSemanticColors.InfoBlue,
                    startAngle = DualGaugeSpec.START_ANGLE_DEG,
                    sweepAngle = DualGaugeSpec.TOTAL_SWEEP_DEG * fraction,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = speedStr,
                style = clusterTabular(
                    fontSize = (if (compact) 25f else 44f) * scale,
                    color = textPrimary,
                    fontWeight = FontWeight.Bold,
                ),
                lineHeight = ((if (compact) 26f else 44f) * scale).sp,
                maxLines = 1,
            )
            Text(
                text = "km/h",
                style = clusterTabular(
                    fontSize = (if (compact) 10.5f else 12.5f) * scale,
                    color = textSecondary,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
        }
    }
}

/**
 * Círculo direito do tema Dual: consumo em `kW`:
 * - **Verde** abaixo de `0 kW` (regeneração)
 * - **Amarelo** de `0` até `30 kW`
 * - **Vermelho** acima de `30 kW`
 */
@Composable
private fun DualPowerCircularGauge(
    powerKw: Float,
    diameter: Dp,
    compact: Boolean,
    floatingScrim: Boolean,
    scrimBg: Color,
    borderColor: Color,
    trackColor: Color,
    textPrimary: Color,
    textSecondary: Color,
    scale: Float,
    modifier: Modifier = Modifier,
) {
    val kwInt = powerKw.roundToInt()
    val valueColor = DualGaugeSpec.resolvePowerZoneColor(powerKw, textPrimary)
    val kwText = if (kwInt > 0) "+$kwInt" else "$kwInt"

    Box(
        modifier = modifier
            .size(diameter)
            .clip(CircleShape)
            .then(
                if (floatingScrim) {
                    Modifier
                        .background(scrimBg)
                        .border(1.dp, borderColor, CircleShape)
                } else {
                    Modifier
                },
            )
            .testTag("dual_power_gauge"),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(((if (compact) 6f else 8f) * scale).dp)) {
            val strokePx = ((if (compact) 6.5f else 9.5f) * scale).dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(inset, inset)

            val startDeg = DualGaugeSpec.START_ANGLE_DEG
            val totalSweep = DualGaugeSpec.TOTAL_SWEEP_DEG
            val zeroDeg = startDeg + totalSweep * DualGaugeSpec.ZERO_FRACTION
            val yellowEndDeg = startDeg + totalSweep * DualGaugeSpec.YELLOW_END_FRACTION
            val regenSpanDeg = totalSweep * DualGaugeSpec.ZERO_FRACTION
            val yellowSpanDeg = totalSweep * (DualGaugeSpec.YELLOW_END_FRACTION - DualGaugeSpec.ZERO_FRACTION)
            val redSpanDeg = totalSweep * (1f - DualGaugeSpec.YELLOW_END_FRACTION)

            // Trilha de fundo com dicas sutis das 3 zonas (verde / amarelo / vermelho)
            drawArc(
                color = ClusterSemanticColors.PositiveGreen.copy(alpha = 0.22f),
                startAngle = startDeg,
                sweepAngle = regenSpanDeg,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            drawArc(
                color = ClusterSemanticColors.WarningAmber.copy(alpha = 0.20f),
                startAngle = zeroDeg,
                sweepAngle = yellowSpanDeg,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Butt),
            )
            drawArc(
                color = ClusterSemanticColors.NegativeRed.copy(alpha = 0.20f),
                startAngle = yellowEndDeg,
                sweepAngle = redSpanDeg,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )

            // Preenchimento ativo conforme zona (verde < 0 | amarelo 0..30 kW | vermelho > 30 kW)
            when {
                powerKw < -0.5f -> {
                    val regenFrac = (abs(powerKw) / abs(DualGaugeSpec.MIN_REGEN_KW)).coerceIn(0.05f, 1f)
                    drawArc(
                        color = ClusterSemanticColors.PositiveGreen,
                        startAngle = zeroDeg,
                        sweepAngle = -(regenSpanDeg * regenFrac),
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                }
                powerKw > 0.5f && powerKw <= DualGaugeSpec.YELLOW_CONSUMPTION_LIMIT_KW -> {
                    val yellowFrac = (powerKw / DualGaugeSpec.YELLOW_CONSUMPTION_LIMIT_KW).coerceIn(0.05f, 1f)
                    drawArc(
                        color = ClusterSemanticColors.WarningAmber,
                        startAngle = zeroDeg,
                        sweepAngle = yellowSpanDeg * yellowFrac,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                }
                powerKw > DualGaugeSpec.YELLOW_CONSUMPTION_LIMIT_KW -> {
                    // Segmento amarelo completo (0..30 kW) + segmento vermelho acima de 30 kW
                    drawArc(
                        color = ClusterSemanticColors.WarningAmber,
                        startAngle = zeroDeg,
                        sweepAngle = yellowSpanDeg,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                    val overKw = powerKw - DualGaugeSpec.YELLOW_CONSUMPTION_LIMIT_KW
                    val redRange = (DualGaugeSpec.MAX_CONSUMPTION_KW - DualGaugeSpec.YELLOW_CONSUMPTION_LIMIT_KW).coerceAtLeast(10f)
                    val redFrac = (overKw / redRange).coerceIn(0.06f, 1f)
                    drawArc(
                        color = ClusterSemanticColors.NegativeRed,
                        startAngle = yellowEndDeg,
                        sweepAngle = redSpanDeg * redFrac,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                }
            }

            // Marcador nítido do ponto ZERO (0 kW)
            val center = Offset(size.width / 2f, size.height / 2f)
            val rad = Math.toRadians(zeroDeg.toDouble())
            val rIn = size.minDimension / 2f - strokePx - 2f
            val rOut = size.minDimension / 2f + 1f
            drawLine(
                color = textPrimary.copy(alpha = 0.9f),
                start = Offset(center.x + (rIn * cos(rad)).toFloat(), center.y + (rIn * sin(rad)).toFloat()),
                end = Offset(center.x + (rOut * cos(rad)).toFloat(), center.y + (rOut * sin(rad)).toFloat()),
                strokeWidth = (if (compact) 2f else 2.5f),
                cap = StrokeCap.Round,
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = kwText,
                style = clusterTabular(
                    fontSize = (if (compact) 20f else 34f) * scale,
                    color = valueColor,
                    fontWeight = FontWeight.Bold,
                ),
                lineHeight = ((if (compact) 22f else 36f) * scale).sp,
                maxLines = 1,
            )
            Text(
                text = "kW",
                style = clusterTabular(
                    fontSize = (if (compact) 10.5f else 12.5f) * scale,
                    color = textSecondary,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
        }
    }
}

/** Painel central quando o card ativo no tema Dual é o Mapa do CarPlay. */
@Composable
private fun DualCarPlayMapCenterPanel(
    carPlayLive: Boolean,
    compactMode: Boolean,
    turnUi: TurnGuidanceUiModel?,
    availablePages: List<DualCardPage>,
    effectivePage: DualCardPage,
    scrimBg: Color,
    borderColor: Color,
    textPrimary: Color,
    textSecondary: Color,
    scale: Float,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (!compactMode) {
                    Modifier
                        .clip(RoundedCornerShape((18f * scale).dp))
                        .border(1.dp, borderColor, RoundedCornerShape((18f * scale).dp))
                } else {
                    Modifier
                },
            )
            .padding(horizontal = (6f * scale).dp, vertical = (4f * scale).dp),
    ) {
        if (!carPlayLive) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape((14f * scale).dp))
                    .background(scrimBg)
                    .border(1.dp, borderColor, RoundedCornerShape((14f * scale).dp))
                    .padding(horizontal = (14f * scale).dp, vertical = (10f * scale).dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy((4f * scale).dp),
            ) {
                Text(
                    text = "Mapa CarPlay",
                    style = clusterTabular((14f * scale).coerceAtLeast(12f), ClusterSemanticColors.InfoBlue, FontWeight.Bold),
                )
                Text(
                    text = "Conecte o iPhone para ver o mapa",
                    style = clusterTabular((12f * scale).coerceAtLeast(11.5f), textSecondary, FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else if (turnUi != null) {
            ClusterTurnGuidanceBalloon(
                model = turnUi,
                scrimBg = scrimBg,
                borderColor = borderColor,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                scale = scale * 0.84f,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = ((if (compactMode) 270f else 225f) * scale).dp),
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .clip(CircleShape)
                .background(scrimBg.copy(alpha = 0.78f))
                .padding(horizontal = (8f * scale).dp, vertical = (3f * scale).dp),
        ) {
            DualPageIndicatorRow(
                availablePages = availablePages,
                activePage = effectivePage,
                textSecondary = textSecondary,
                scale = scale,
                wrapWidth = true,
            )
        }
    }
}

/** Card central de Energia & Autonomia no tema Dual (regra idêntica ao Minimalista). */
@Composable
private fun DualEnergyOverviewCardContent(
    energyCard: MinimalEnergyCardModel,
    telemetry: ClusterTelemetryState,
    textPrimary: Color,
    textSecondary: Color,
    dividerColor: Color,
    scale: Float,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "ENERGIA E AUTONOMIA",
            style = clusterTabular((11f * scale).coerceAtLeast(11f), ClusterSemanticColors.PositiveGreen, FontWeight.Bold),
            maxLines = 1,
        )

        val rangeNum = energyCard.highlightedRangeKm?.toString() ?: "--"
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy((4f * scale).dp),
        ) {
            Text(
                text = rangeNum,
                style = clusterTabular((34f * scale).coerceAtLeast(26f), textPrimary, FontWeight.Bold),
                lineHeight = (34f * scale).sp,
            )
            Text(
                text = "km",
                style = clusterTabular((13f * scale).coerceAtLeast(12f), textSecondary, FontWeight.Medium),
                modifier = Modifier.padding(bottom = (4f * scale).dp),
            )
        }

        Box(modifier = Modifier.fillMaxWidth(0.85f).height(1.dp).background(dividerColor))

        Row(
            horizontalArrangement = Arrangement.spacedBy((18f * scale).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((5f * scale).dp),
            ) {
                EnergyBoltIcon(color = ClusterSemanticColors.PositiveGreen, size = (16f * scale).dp)
                Text(
                    text = energyCard.batteryPercentText,
                    style = clusterTabular((16f * scale).coerceAtLeast(14f), energyCard.batteryPercentColor, FontWeight.Bold),
                )
            }
            if (energyCard.showFuelRow) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((5f * scale).dp),
                ) {
                    FuelCanIcon(color = ClusterSemanticColors.WarningAmber, size = (16f * scale).dp)
                    Text(
                        text = energyCard.fuelPercentText.orEmpty(),
                        style = clusterTabular((16f * scale).coerceAtLeast(14f), energyCard.fuelPercentColor, FontWeight.Bold),
                    )
                }
            }
            if (!energyCard.showFuelRow && telemetry.electricRangeKm != null) {
                Text(
                    text = "100% EV",
                    style = clusterTabular((13f * scale).coerceAtLeast(12f), ClusterSemanticColors.PositiveGreen, FontWeight.SemiBold),
                )
            }
        }
    }
}

@Composable
private fun DualPageIndicatorRow(
    availablePages: List<DualCardPage>,
    activePage: DualCardPage,
    textSecondary: Color,
    scale: Float,
    wrapWidth: Boolean = false,
) {
    Row(
        modifier = if (wrapWidth) {
            Modifier.padding(vertical = (1f * scale).dp)
        } else {
            Modifier
                .fillMaxWidth()
                .padding(top = (2f * scale).dp)
        },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        availablePages.forEach { page ->
            val selected = page == activePage
            Box(
                modifier = Modifier
                    .padding(horizontal = (2.5f * scale).dp)
                    .width(((if (selected) 12f else 4.5f) * scale).dp)
                    .height((4f * scale).dp)
                    .clip(CircleShape)
                    .background(
                        if (selected) ClusterSemanticColors.PositiveGreen
                        else textSecondary.copy(alpha = 0.35f),
                    ),
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// @Preview — Tema Dual (Normal + Modo Compacto + Zonas Verde/Amarelo/Vermelho)
// ─────────────────────────────────────────────────────────────────────────────

@BydClusterPreviews
@Composable
private fun DualClusterNormalMapPreview() {
    DashboardTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            PreviewCarPlayMapBackdrop()
            DualClusterDial(
                telemetry = sampleClusterTelemetry().copy(powerKw = 22.0),
                isDark = true,
                clockText = "14:35",
                animatedSpeed = 84f,
                animatedPowerKw = 22f,
                turnMetadata = sampleTurnMetadata(),
                nowPlaying = sampleNowPlaying(),
                cardPage = DualCardPage.CARPLAY_MAP,
                compactMode = false,
                carPlayLive = true,
            )
        }
    }
}

@BydClusterPreviews
@Composable
private fun DualClusterNormalGraphPreview() {
    DashboardTheme {
        DualClusterDial(
            telemetry = sampleClusterTelemetry().copy(
                speedKmh = 118.0,
                powerKw = 54.0,
                driveModeLabel = "SPORT",
                energyModeLabel = "HEV",
            ),
            isDark = true,
            clockText = "14:35",
            animatedSpeed = 118f,
            animatedPowerKw = 54f,
            turnMetadata = sampleTurnMetadata(),
            nowPlaying = sampleNowPlaying(),
            cardPage = DualCardPage.CONSUMPTION_GRAPH_50KM,
            graphMetric = HybridGraphMetric.ELECTRIC,
            compactMode = false,
            carPlayLive = false,
        )
    }
}

@BydClusterPreviews
@Composable
private fun DualClusterCompactCarPlayPreview() {
    DashboardTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            PreviewCarPlayMapBackdrop()
            DualClusterDial(
                telemetry = sampleClusterTelemetry().copy(powerKw = -18.0),
                isDark = true,
                clockText = "14:35",
                animatedSpeed = 72f,
                animatedPowerKw = -18f,
                turnMetadata = sampleTurnMetadata(),
                nowPlaying = sampleNowPlaying(),
                cardPage = DualCardPage.CARPLAY_MAP,
                compactMode = true,
                carPlayLive = true,
            )
        }
    }
}

@BydClusterPreviews
@Composable
private fun DualClusterCompactInfoPreview() {
    DashboardTheme {
        DualClusterDial(
            telemetry = sampleClusterTelemetry().copy(powerKw = 26.0),
            isDark = true,
            clockText = "14:35",
            animatedSpeed = 84f,
            animatedPowerKw = 26f,
            turnMetadata = sampleTurnMetadata(),
            nowPlaying = sampleNowPlaying(),
            cardPage = DualCardPage.CUSTOM_INFO,
            compactMode = true,
            carPlayLive = false,
        )
    }
}
