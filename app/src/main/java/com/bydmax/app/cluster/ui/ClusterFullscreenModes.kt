package com.bydmax.app.cluster.ui

import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bydmax.app.carplay.CompanionNowPlaying
import com.bydmax.app.carplay.CompanionTurnMetadata
import com.bydmax.app.cluster.ClusterTelemetryState
import com.bydmax.app.cluster.HybridCardPage
import com.bydmax.app.cluster.HybridCustomMetric
import com.bydmax.app.cluster.HybridGraphMetric
import com.bydmax.app.ui.theme.BydClusterPreviews
import com.bydmax.app.ui.theme.DashboardTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Direção visual simplificada para o ícone vetorial de manobra Turn-by-Turn. */
enum class TurnManeuverDirection {
    STRAIGHT,
    RIGHT,
    LEFT,
    SLIGHT_RIGHT,
    SLIGHT_LEFT,
    UTURN,
    ROUNDABOUT,
    DESTINATION,
}

/** Modelo imutável pronto para exibir instrução de navegação, distância e rua atual. */
data class TurnGuidanceUiModel(
    val direction: TurnManeuverDirection,
    val instructionText: String,
    val distanceText: String,
    val nextRoadText: String,
    val currentRoadText: String?,
)

/** Traduz os códigos de manobra iAP2 / CarPlay (`CompanionTurnMetadata`) em português de motorista. */
fun buildTurnGuidanceUiModel(turn: CompanionTurnMetadata): TurnGuidanceUiModel? {
    if (!turn.active) return null
    val (direction, instruction) = when (turn.maneuverCode) {
        1 -> TurnManeuverDirection.LEFT to "Vire à esquerda"
        2 -> TurnManeuverDirection.RIGHT to "Vire à direita"
        3, 4 -> TurnManeuverDirection.STRAIGHT to "Siga em frente"
        5, 6 -> TurnManeuverDirection.UTURN to "Faça o retorno"
        7, 8 -> TurnManeuverDirection.SLIGHT_LEFT to "Mantenha-se à esquerda"
        9, 10 -> TurnManeuverDirection.SLIGHT_RIGHT to "Mantenha-se à direita"
        11, 12, 13, 14 -> {
            val exitLabel = if (turn.roundaboutExit > 0) {
                "Na rotatória, pegue a ${turn.roundaboutExit}ª saída"
            } else {
                "Entre na rotatória"
            }
            TurnManeuverDirection.ROUNDABOUT to exitLabel
        }
        15, 16 -> TurnManeuverDirection.DESTINATION to "Chegando ao destino"
        else -> TurnManeuverDirection.STRAIGHT to "Siga pela rota"
    }
    val distance = formatTurnDistance(turn.distanceMeters)
    val nextRoad = turn.nextRoad.trim()
    val currentRoad = turn.currentRoad.trim().takeIf { it.isNotBlank() }
    return TurnGuidanceUiModel(
        direction = direction,
        instructionText = instruction,
        distanceText = distance,
        nextRoadText = nextRoad,
        currentRoadText = currentRoad,
    )
}

fun formatTurnDistance(distanceMeters: Int): String = when {
    distanceMeters < 0 -> ""
    distanceMeters < 1000 -> "${(distanceMeters / 10) * 10} m"
    else -> String.format(Locale.US, "%.1f km", distanceMeters / 1000.0).replace('.', ',')
}

/**
 * Camada de fundo (`backgroundLayer`) estável em `TextureView` para receber vídeo/mapa limpo
 * do `CarPlay4BydMax` sem conflitos de Z-order com os balões Compose sobrepostos.
 */
@Composable
fun CarPlayClusterBackgroundSurface(
    dpi: Int,
    onSurfaceAvailable: (surface: Surface, widthPx: Int, heightPx: Int, dpi: Int) -> Unit,
    onSurfaceDestroyed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val holder = remember { arrayOfNulls<Surface>(1) }

    DisposableEffect(Unit) {
        onDispose {
            onSurfaceDestroyed()
            holder[0]?.release()
            holder[0] = null
        }
    }

    AndroidView(
        modifier = modifier
            .fillMaxSize()
            .testTag("cluster_carplay_background_surface"),
        factory = { ctx ->
            TextureView(ctx).apply {
                isOpaque = true
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
                        holder[0]?.release()
                        val created = Surface(surfaceTexture)
                        holder[0] = created
                        onSurfaceAvailable(created, width, height, dpi)
                    }

                    override fun onSurfaceTextureSizeChanged(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
                        val current = holder[0] ?: Surface(surfaceTexture).also { holder[0] = it }
                        onSurfaceAvailable(current, width, height, dpi)
                    }

                    override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                        onSurfaceDestroyed()
                        holder[0]?.release()
                        holder[0] = null
                        return true
                    }

                    override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                }
            }
        },
    )
}

/**
 * Tema `Clássico Digital` (`CLASSIC_ARC`) adaptável a Dia Claro (`#FFFFFF`) e Noite OLED (`#000000`),
 * preservando 100% dos ícones obrigatórios (setas, porta aberta, hora, marcha, folha Eco/bandeira Sport,
 * modo de energia, temp. externa, ícone de bateria e ícone de combustível com autonomia igual ao Minimalista).
 */
@Composable
fun ClassicArcClusterDial(
    telemetry: ClusterTelemetryState,
    isDark: Boolean,
    clockText: String,
    modifier: Modifier = Modifier,
    animatedSpeed: Float = (telemetry.speedKmh ?: 0.0).toFloat(),
    animatedPowerKw: Float = (telemetry.powerKw ?: 0.0).toFloat(),
) {
    val bgColor = if (isDark) ClusterSemanticColors.DarkBackground else ClusterSemanticColors.LightBackground
    val textPrimary = if (isDark) ClusterSemanticColors.DarkTextPrimary else ClusterSemanticColors.LightTextPrimary
    val textSecondary = if (isDark) ClusterSemanticColors.DarkTextSecondary else ClusterSemanticColors.LightTextSecondary
    val trackColor = if (isDark) ClusterSemanticColors.DarkTrack else ClusterSemanticColors.LightTrack
    val glassBg = if (isDark) ClusterSemanticColors.DarkGlassBg else ClusterSemanticColors.LightGlassBg
    val glassBorder = if (isDark) ClusterSemanticColors.DarkGlassBorder else ClusterSemanticColors.LightGlassBorder
    val dividerColor = if (isDark) ClusterSemanticColors.DarkDivider else ClusterSemanticColors.LightDivider

    val energyMode = resolveMinimalEnergyMode(telemetry)
    val driveMode = resolveMinimalDriveMode(telemetry.driveModeLabel)
    val energyCard = buildMinimalEnergyCardModel(telemetry, isDark)
    val speedStr = animatedSpeed.roundToInt().coerceAtLeast(0).toString()
    val powerArc = computePowerDialArc(animatedPowerKw)
    val inactiveTurn = if (isDark) Color(0x28FFFFFF) else Color(0x24111827)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag("classic_arc_cluster_dial"),
    ) {
        val hScale = (maxHeight.value / 240f).coerceIn(0.82f, 1.75f)
        val wScale = (maxWidth.value / 640f).coerceIn(0.75f, 1.75f)
        val scale = min(hScale, wScale)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = (22f * wScale).dp, vertical = (8f * hScale).dp),
        ) {
            // Barra superior unificada (mesma ordem de Minimalista, Híbrido e CarPlay)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((30f * scale).dp),
            ) {
                Row(
                    modifier = Modifier.align(Alignment.CenterStart),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((8f * scale).dp),
                ) {
                    TurnSignalArrowIcon(
                        pointingLeft = true,
                        active = telemetry.turnSignalLeft,
                        inactiveColor = inactiveTurn,
                        size = (18f * scale).dp,
                    )
                    if (driveMode != null) {
                        DriveModeIconBadge(mode = driveMode, showLabel = true, isDark = isDark, scale = scale)
                    }
                    Text(
                        text = energyMode.text,
                        style = clusterTabular((13.5f * scale).coerceAtLeast(12f), energyMode.color, FontWeight.Bold),
                    )
                }

                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape((6f * scale).dp))
                            .background(if (isDark) Color(0xFF1A1F28) else Color(0xFFF2F4F7))
                            .padding(horizontal = (9f * scale).dp, vertical = (1.5f * scale).dp),
                    ) {
                        Text(
                            text = telemetry.gearLabel.ifBlank { "P" },
                            style = clusterTabular((14f * scale).coerceAtLeast(12f), textPrimary, FontWeight.Bold),
                        )
                    }
                }

                Row(
                    modifier = Modifier.align(Alignment.CenterEnd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((8f * scale).dp),
                ) {
                    if (telemetry.isAnyDoorOpen) {
                        OpenDoorStatusIcon(
                            color = ClusterSemanticColors.NegativeRed,
                            size = (18f * scale).dp,
                        )
                    }
                    Text(
                        text = clockText,
                        style = clusterTabular((13.5f * scale).coerceAtLeast(12f), textSecondary, FontWeight.Medium),
                    )
                    telemetry.outsideTempC?.let { temp ->
                        Text(
                            text = "${temp}°C",
                            style = clusterTabular((13.5f * scale).coerceAtLeast(12f), textSecondary, FontWeight.Medium),
                        )
                    }
                    TurnSignalArrowIcon(
                        pointingLeft = false,
                        active = telemetry.turnSignalRight,
                        inactiveColor = inactiveTurn,
                        size = (18f * scale).dp,
                    )
                }
            }

            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(dividerColor))

            // Corpo central: Energia (com ícones) | Arco + Velocidade | Autonomia (igual ao Minimalista)
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape((16f * scale).dp))
                        .background(glassBg)
                        .border(1.dp, glassBorder, RoundedCornerShape((16f * scale).dp))
                        .padding(horizontal = (14f * scale).dp, vertical = (12f * scale).dp),
                    verticalArrangement = Arrangement.spacedBy((10f * scale).dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy((8f * scale).dp),
                    ) {
                        EnergyBoltIcon(
                            color = ClusterSemanticColors.PositiveGreen,
                            size = (18f * scale).dp,
                        )
                        Text(
                            text = energyCard.batteryPercentText,
                            style = clusterTabular((22f * scale).coerceAtLeast(17f), energyCard.batteryPercentColor, FontWeight.Bold),
                        )
                    }
                    if (energyCard.showFuelRow) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy((8f * scale).dp),
                        ) {
                            FuelCanIcon(
                                color = ClusterSemanticColors.WarningAmber,
                                size = (18f * scale).dp,
                            )
                            Text(
                                text = energyCard.fuelPercentText.orEmpty(),
                                style = clusterTabular((20f * scale).coerceAtLeast(16f), energyCard.fuelPercentColor, FontWeight.SemiBold),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.size((184f * scale).dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize().padding((10f * scale).dp)) {
                        val strokePx = (10f * scale).dp.toPx()
                        val inset = strokePx / 2f
                        val arcSize = Size(size.width - strokePx, size.height - strokePx)
                        val topLeft = Offset(inset, inset)
                        drawArc(
                            color = trackColor,
                            startAngle = 140f,
                            sweepAngle = 260f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )
                        if (abs(powerArc.sweepAngle) > 0.5f) {
                            val arcColor = if (powerArc.sweepAngle < 0f) {
                                ClusterSemanticColors.PositiveGreen
                            } else {
                                ClusterSemanticColors.NegativeRed
                            }
                            drawArc(
                                color = arcColor,
                                startAngle = powerArc.startAngle,
                                sweepAngle = powerArc.sweepAngle,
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
                            style = clusterTabular((54f * scale).coerceAtLeast(42f), textPrimary, FontWeight.SemiBold),
                            lineHeight = (54f * scale).sp,
                        )
                        Text(
                            text = "km/h",
                            style = clusterTabular((13f * scale).coerceAtLeast(12f), textSecondary, FontWeight.Medium),
                        )
                        val kwInt = animatedPowerKw.roundToInt()
                        val kwColor = when {
                            kwInt < -1 -> ClusterSemanticColors.PositiveGreen
                            kwInt > 1 -> ClusterSemanticColors.NegativeRed
                            else -> textSecondary
                        }
                        Text(
                            text = "${if (kwInt > 0) "+" else ""}$kwInt kW",
                            style = clusterTabular((13f * scale).coerceAtLeast(12f), kwColor, FontWeight.SemiBold),
                        )
                    }
                }

                // Direita: autonomia seguindo regra do Minimalista (combustível em híbrido / elétrica em EV)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape((16f * scale).dp))
                        .background(glassBg)
                        .border(1.dp, glassBorder, RoundedCornerShape((16f * scale).dp))
                        .padding(horizontal = (14f * scale).dp, vertical = (12f * scale).dp),
                    verticalArrangement = Arrangement.spacedBy((6f * scale).dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy((6f * scale).dp),
                    ) {
                        if (energyCard.showFuelRow) {
                            FuelCanIcon(color = ClusterSemanticColors.WarningAmber, size = (14f * scale).dp)
                        } else {
                            EnergyBoltIcon(color = ClusterSemanticColors.PositiveGreen, size = (14f * scale).dp)
                        }
                        Text(
                            text = "AUTONOMIA",
                            style = clusterTabular((12f * scale).coerceAtLeast(12f), textSecondary, FontWeight.SemiBold),
                        )
                    }
                    val rangeNumber = energyCard.highlightedRangeKm?.toString() ?: "--"
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy((4f * scale).dp),
                    ) {
                        Text(
                            text = rangeNumber,
                            style = clusterTabular((28f * scale).coerceAtLeast(22f), textPrimary, FontWeight.Bold),
                        )
                        Text(
                            text = "km",
                            style = clusterTabular((13f * scale).coerceAtLeast(12f), textSecondary, FontWeight.Medium),
                            modifier = Modifier.padding(bottom = (3f * scale).dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tema `Híbrido` (`CARPLAY_HYBRID`) com **Computador de Bordo interativo pelo volante**:
 * - **Balão superior unificado:** mesma ordem de `Minimalista`, `Clássico Digital` e `CarPlay`.
 *   Quando o motorista muda o card esquerdo para qualquer página do Computador de Bordo (`1..6`),
 *   **velocidade, porcentagens (bateria/gasolina) e autonomia sobem automaticamente para a barra superior**.
 * - **Card esquerdo (Computador de Bordo em 7 páginas via botões do volante):**
 *   0. Principal (velocidade, kW, bateria, gasolina, autonomia)
 *   1. Consumo médio gasolina (viagem + últimos 50 km)
 *   2. Consumo médio elétrico (viagem + últimos 50 km)
 *   3. Consumo médio combinado (viagem + últimos 50 km)
 *   4. Mídia (capa, música, álbum, artista)
 *   5. Gráfico de consumo dos últimos 50 km (Energia ou Gasolina escolhida pelo usuário)
 *   6. Informações personalizáveis (temp. motor, consumo instantâneo, pressão pneus, RPM, etc.)
 * - **Balão Turn-by-Turn** à direita (quando rota ativa) com Safe Area real do CarPlay.
 */
@Composable
fun ClusterCarPlayHybridOverlay(
    telemetry: ClusterTelemetryState,
    isDark: Boolean,
    clockText: String,
    animatedSpeed: Float,
    animatedPowerKw: Float,
    turnMetadata: CompanionTurnMetadata = CompanionTurnMetadata(),
    nowPlaying: CompanionNowPlaying = CompanionNowPlaying(),
    cardPage: HybridCardPage = HybridCardPage.OVERVIEW,
    enabledPages: List<HybridCardPage> = HybridCardPage.entries.toList(),
    graphMetric: HybridGraphMetric = HybridGraphMetric.ELECTRIC,
    customMetrics: List<HybridCustomMetric> = HybridCustomMetric.DEFAULT_SELECTION,
    modifier: Modifier = Modifier,
) {
    val scrimBg = if (isDark) Color(0xD40B0F17) else Color(0xE8F5F7FA)
    val borderCol = if (isDark) Color(0x38FFFFFF) else Color(0x2E111827)
    val textPrimary = if (isDark) ClusterSemanticColors.DarkTextPrimary else ClusterSemanticColors.LightTextPrimary
    val textSecondary = if (isDark) ClusterSemanticColors.DarkTextSecondary else ClusterSemanticColors.LightTextSecondary
    val dividerColor = if (isDark) ClusterSemanticColors.DarkDivider else ClusterSemanticColors.LightDivider

    val availablePages = HybridCardPage.availablePages(telemetry.isBevOnly, enabledPages)
    val effectivePage = if (cardPage in availablePages) cardPage else availablePages.first()
    val promoteSummaryToTopBar = effectivePage.promotesSummaryToTopBar

    val energyMode = resolveMinimalEnergyMode(telemetry)
    val driveMode = resolveMinimalDriveMode(telemetry.driveModeLabel)
    val energyCard = buildMinimalEnergyCardModel(telemetry, isDark)
    val turnUi = buildTurnGuidanceUiModel(turnMetadata)
    val speedStr = animatedSpeed.roundToInt().coerceAtLeast(0).toString()
    val powerState = evaluateMinimalPowerBar(animatedPowerKw.toDouble())

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("cluster_carplay_hybrid_overlay"),
    ) {
        val hScale = (maxHeight.value / 240f).coerceIn(0.82f, 1.75f)
        val wScale = (maxWidth.value / 640f).coerceIn(0.75f, 1.75f)
        val scale = min(hScale, wScale)

        // Gradiente lateral sutil à esquerda garantindo leitura limpa sobre qualquer mapa claro/escuro
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.38f)
                .align(Alignment.CenterStart)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            if (isDark) Color(0xBA000000) else Color(0xC8F2F4F7),
                            Color.Transparent,
                        ),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = (12f * wScale).dp, vertical = (8f * hScale).dp),
            verticalArrangement = Arrangement.spacedBy((8f * hScale).dp),
        ) {
            // 1. Balão superior unificado: promove velocidade, porcentagens e autonomia quando fora da tela Principal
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
                scrimBg = scrimBg,
                borderColor = borderCol,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                scale = scale,
                speedText = if (promoteSummaryToTopBar) speedStr else null,
                energyCard = if (promoteSummaryToTopBar) energyCard else null,
                showRangeInTopBar = promoteSummaryToTopBar,
            )

            // 2. Corpo: Card esquerdo (Computador de Bordo trocado pelo volante) + Balão Turn-by-Turn
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .width((212f * wScale).dp)
                        .fillMaxHeight(0.92f)
                        .clip(RoundedCornerShape((18f * scale).dp))
                        .background(scrimBg)
                        .border(1.dp, borderCol, RoundedCornerShape((18f * scale).dp))
                        .padding(horizontal = (13f * scale).dp, vertical = (9f * scale).dp)
                        .testTag("hybrid_trip_computer_card_${effectivePage.id}"),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        Crossfade(
                            targetState = effectivePage,
                            animationSpec = tween(durationMillis = 150),
                            label = "hybrid_card_page",
                        ) { page ->
                            when (page) {
                                HybridCardPage.OVERVIEW -> HybridOverviewCardContent(
                                    speedStr = speedStr,
                                    animatedPowerKw = animatedPowerKw,
                                    powerState = powerState,
                                    energyCard = energyCard,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    dividerColor = dividerColor,
                                    scale = scale,
                                )
                                HybridCardPage.CONSUMPTION_FUEL -> HybridFuelConsumptionCardContent(
                                    telemetry = telemetry,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    dividerColor = dividerColor,
                                    scale = scale,
                                )
                                HybridCardPage.CONSUMPTION_ELECTRIC -> HybridElectricConsumptionCardContent(
                                    telemetry = telemetry,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    dividerColor = dividerColor,
                                    scale = scale,
                                )
                                HybridCardPage.CONSUMPTION_COMBINED -> HybridCombinedConsumptionCardContent(
                                    telemetry = telemetry,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    dividerColor = dividerColor,
                                    scale = scale,
                                )
                                HybridCardPage.MEDIA -> HybridMediaCardContent(
                                    nowPlaying = nowPlaying,
                                    isDark = isDark,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    scale = scale,
                                )
                                HybridCardPage.CONSUMPTION_GRAPH_50KM -> HybridGraph50KmCardContent(
                                    telemetry = telemetry,
                                    metric = if (telemetry.isBevOnly) HybridGraphMetric.ELECTRIC else graphMetric,
                                    isDark = isDark,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    dividerColor = dividerColor,
                                    scale = scale,
                                )
                                HybridCardPage.CUSTOM_INFO -> HybridCustomInfoCardContent(
                                    telemetry = telemetry,
                                    metrics = customMetrics,
                                    isDark = isDark,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    dividerColor = dividerColor,
                                    scale = scale,
                                )
                            }
                        }
                    }

                    // Indicador discreto de páginas (navegação pelo volante)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = (4f * scale).dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        availablePages.forEach { page ->
                            val selected = page == effectivePage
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

                // Balão de instrução de navegação + rua atual (canto superior direito quando rota ativa)
                if (turnUi != null) {
                    ClusterTurnGuidanceBalloon(
                        model = turnUi,
                        scrimBg = scrimBg,
                        borderColor = borderCol,
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                        scale = scale,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .widthIn(max = (255f * wScale).dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HybridOverviewCardContent(
    speedStr: String,
    animatedPowerKw: Float,
    powerState: MinimalPowerBarState,
    energyCard: MinimalEnergyCardModel,
    textPrimary: Color,
    textSecondary: Color,
    dividerColor: Color,
    scale: Float,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceEvenly,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy((5f * scale).dp),
            ) {
                Text(
                    text = speedStr,
                    style = clusterTabular((48f * scale).coerceAtLeast(38f), textPrimary, FontWeight.SemiBold),
                    lineHeight = (48f * scale).sp,
                )
                Text(
                    text = "km/h",
                    style = clusterTabular((12.5f * scale).coerceAtLeast(12f), textSecondary, FontWeight.Medium),
                    modifier = Modifier.padding(bottom = (7f * scale).dp),
                )
            }
            val kwInt = animatedPowerKw.roundToInt()
            val kwColor = if (powerState.direction == MinimalPowerDirection.NEUTRAL) {
                textSecondary
            } else {
                powerState.barColor
            }
            Text(
                text = "${if (kwInt > 0) "+" else ""}$kwInt kW",
                style = clusterTabular((12.5f * scale).coerceAtLeast(12f), kwColor, FontWeight.SemiBold),
                modifier = Modifier.padding(bottom = (7f * scale).dp),
            )
        }

        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(dividerColor))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy((4f * scale).dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((5f * scale).dp),
                ) {
                    EnergyBoltIcon(color = ClusterSemanticColors.PositiveGreen, size = (14f * scale).dp)
                    Text(
                        text = energyCard.batteryPercentText,
                        style = clusterTabular((14f * scale).coerceAtLeast(12f), energyCard.batteryPercentColor, FontWeight.SemiBold),
                    )
                }
                if (energyCard.showFuelRow) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy((5f * scale).dp),
                    ) {
                        FuelCanIcon(color = ClusterSemanticColors.WarningAmber, size = (14f * scale).dp)
                        Text(
                            text = energyCard.fuelPercentText.orEmpty(),
                            style = clusterTabular((14f * scale).coerceAtLeast(12f), energyCard.fuelPercentColor, FontWeight.SemiBold),
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(((if (energyCard.showFuelRow) 32f else 20f) * scale).dp)
                    .background(dividerColor),
            )

            val rangeNumber = energyCard.highlightedRangeKm?.toString() ?: "--"
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy((3f * scale).dp),
            ) {
                Text(
                    text = rangeNumber,
                    style = clusterTabular((24f * scale).coerceAtLeast(19f), textPrimary, FontWeight.SemiBold),
                )
                Text(
                    text = "km",
                    style = clusterTabular((12f * scale).coerceAtLeast(12f), textSecondary, FontWeight.Medium),
                    modifier = Modifier.padding(bottom = (3f * scale).dp),
                )
            }
        }
    }
}

/** Página 1: Consumo médio gasolina da viagem + últimos 50 km. */
@Composable
internal fun HybridFuelConsumptionCardContent(
    telemetry: ClusterTelemetryState,
    textPrimary: Color,
    textSecondary: Color,
    dividerColor: Color,
    scale: Float,
) {
    val tripKmL = formatKmPerLiterFromL100(telemetry.avgFuelLitersPer100)
    val last50KmL = formatKmPerLiterFromL100(telemetry.last50KmFuelLitersPer100 ?: telemetry.avgFuelLitersPer100)
    HybridDualStatCard(
        headerIcon = { FuelCanIcon(color = ClusterSemanticColors.WarningAmber, size = (14f * scale).dp) },
        headerTitle = "CONSUMO GASOLINA",
        accentColor = ClusterSemanticColors.WarningAmber,
        firstLabel = "Média da viagem",
        firstValue = tripKmL,
        firstUnit = "km/L",
        secondLabel = "Últimos 50 km",
        secondValue = last50KmL,
        secondUnit = "km/L",
        textPrimary = textPrimary,
        textSecondary = textSecondary,
        dividerColor = dividerColor,
        scale = scale,
    )
}

/** Página 2: Consumo médio elétrico da viagem + últimos 50 km. */
@Composable
internal fun HybridElectricConsumptionCardContent(
    telemetry: ClusterTelemetryState,
    textPrimary: Color,
    textSecondary: Color,
    dividerColor: Color,
    scale: Float,
) {
    val tripKwh = formatDecimalPt(telemetry.avgElectricKwhPer100)
    val last50Kwh = formatDecimalPt(telemetry.last50KmElectricKwhPer100 ?: telemetry.avgElectricKwhPer100)
    HybridDualStatCard(
        headerIcon = { EnergyBoltIcon(color = ClusterSemanticColors.PositiveGreen, size = (14f * scale).dp) },
        headerTitle = "CONSUMO ELÉTRICO",
        accentColor = ClusterSemanticColors.PositiveGreen,
        firstLabel = "Média da viagem",
        firstValue = tripKwh,
        firstUnit = "kWh/100km",
        secondLabel = "Últimos 50 km",
        secondValue = last50Kwh,
        secondUnit = "kWh/100km",
        textPrimary = textPrimary,
        textSecondary = textSecondary,
        dividerColor = dividerColor,
        scale = scale,
    )
}

/** Página 3: Consumo médio combinado da viagem + últimos 50 km (equivalente em km/L). */
@Composable
internal fun HybridCombinedConsumptionCardContent(
    telemetry: ClusterTelemetryState,
    textPrimary: Color,
    textSecondary: Color,
    dividerColor: Color,
    scale: Float,
) {
    val tripComb = formatCombinedKmPerLiter(telemetry.avgFuelLitersPer100, telemetry.avgElectricKwhPer100)
    val last50Comb = formatCombinedKmPerLiter(
        telemetry.last50KmFuelLitersPer100 ?: telemetry.avgFuelLitersPer100,
        telemetry.last50KmElectricKwhPer100 ?: telemetry.avgElectricKwhPer100,
    )
    HybridDualStatCard(
        headerIcon = {
            Row(horizontalArrangement = Arrangement.spacedBy((2f * scale).dp), verticalAlignment = Alignment.CenterVertically) {
                EnergyBoltIcon(color = ClusterSemanticColors.PositiveGreen, size = (13f * scale).dp)
                FuelCanIcon(color = ClusterSemanticColors.WarningAmber, size = (13f * scale).dp)
            }
        },
        headerTitle = "CONSUMO COMBINADO",
        accentColor = ClusterSemanticColors.InfoBlue,
        firstLabel = "Média da viagem",
        firstValue = tripComb,
        firstUnit = "km/L eq.",
        secondLabel = "Últimos 50 km",
        secondValue = last50Comb,
        secondUnit = "km/L eq.",
        textPrimary = textPrimary,
        textSecondary = textSecondary,
        dividerColor = dividerColor,
        scale = scale,
    )
}

@Composable
private fun HybridDualStatCard(
    headerIcon: @Composable () -> Unit,
    headerTitle: String,
    accentColor: Color,
    firstLabel: String,
    firstValue: String,
    firstUnit: String,
    secondLabel: String,
    secondValue: String,
    secondUnit: String,
    textPrimary: Color,
    textSecondary: Color,
    dividerColor: Color,
    scale: Float,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((6f * scale).dp),
        ) {
            headerIcon()
            Text(
                text = headerTitle,
                style = clusterTabular((11.5f * scale).coerceAtLeast(11f), accentColor, FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy((1f * scale).dp)) {
            Text(
                text = firstLabel,
                style = clusterTabular((11.5f * scale).coerceAtLeast(11f), textSecondary, FontWeight.Medium),
                maxLines = 1,
            )
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy((4f * scale).dp),
            ) {
                Text(
                    text = firstValue,
                    style = clusterTabular((24f * scale).coerceAtLeast(19f), textPrimary, FontWeight.Bold),
                    maxLines = 1,
                )
                Text(
                    text = firstUnit,
                    style = clusterTabular((11.5f * scale).coerceAtLeast(11f), textSecondary, FontWeight.Medium),
                    modifier = Modifier.padding(bottom = (3f * scale).dp),
                    maxLines = 1,
                )
            }
        }

        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(dividerColor))

        Column(verticalArrangement = Arrangement.spacedBy((1f * scale).dp)) {
            Text(
                text = secondLabel,
                style = clusterTabular((11.5f * scale).coerceAtLeast(11f), textSecondary, FontWeight.Medium),
                maxLines = 1,
            )
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy((4f * scale).dp),
            ) {
                Text(
                    text = secondValue,
                    style = clusterTabular((22f * scale).coerceAtLeast(18f), textPrimary, FontWeight.SemiBold),
                    maxLines = 1,
                )
                Text(
                    text = secondUnit,
                    style = clusterTabular((11.5f * scale).coerceAtLeast(11f), textSecondary, FontWeight.Medium),
                    modifier = Modifier.padding(bottom = (2.5f * scale).dp),
                    maxLines = 1,
                )
            }
        }
    }
}

/** Página 4: Mídia (capa, música, álbum e artista). */
@Composable
internal fun HybridMediaCardContent(
    nowPlaying: CompanionNowPlaying,
    isDark: Boolean,
    textPrimary: Color,
    textSecondary: Color,
    scale: Float,
) {
    val artworkBitmap = remember(nowPlaying.artworkJpeg) {
        nowPlaying.artworkJpeg?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "MÍDIA",
                style = clusterTabular((11.5f * scale).coerceAtLeast(11f), ClusterSemanticColors.InfoBlue, FontWeight.Bold),
            )
            if (nowPlaying.hasTrack) {
                Text(
                    text = if (nowPlaying.isPlaying) "Tocando" else "Pausado",
                    style = clusterTabular(
                        (11f * scale).coerceAtLeast(11f),
                        if (nowPlaying.isPlaying) ClusterSemanticColors.PositiveGreen else textSecondary,
                        FontWeight.SemiBold,
                    ),
                )
            }
        }

        if (nowPlaying.hasTrack) {
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((10f * scale).dp),
            ) {
                // Capa do álbum
                Box(
                    modifier = Modifier
                        .size((62f * scale).dp)
                        .clip(RoundedCornerShape((12f * scale).dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    ClusterSemanticColors.InfoBlue.copy(alpha = 0.85f),
                                    ClusterSemanticColors.PositiveGreen.copy(alpha = 0.75f),
                                ),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (artworkBitmap != null) {
                        Image(
                            bitmap = artworkBitmap,
                            contentDescription = "Capa do álbum",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        MusicNoteIcon(color = Color.White, size = (28f * scale).dp)
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy((3f * scale).dp),
                ) {
                    Text(
                        text = nowPlaying.title.ifBlank { "Sem título" },
                        style = clusterTabular((14.5f * scale).coerceAtLeast(12.5f), textPrimary, FontWeight.Bold),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (nowPlaying.artist.isNotBlank()) {
                        Text(
                            text = nowPlaying.artist,
                            style = clusterTabular((12.5f * scale).coerceAtLeast(12f), textPrimary.copy(alpha = 0.85f), FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (nowPlaying.album.isNotBlank()) {
                        Text(
                            text = nowPlaying.album,
                            style = clusterTabular((11.5f * scale).coerceAtLeast(11f), textSecondary, FontWeight.Normal),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy((6f * scale).dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size((42f * scale).dp)
                            .clip(RoundedCornerShape((12f * scale).dp))
                            .background(if (isDark) Color(0xFF1E2430) else Color(0xFFE5E7EB)),
                        contentAlignment = Alignment.Center,
                    ) {
                        MusicNoteIcon(color = textSecondary, size = (20f * scale).dp)
                    }
                    Text(
                        text = "Nenhuma mídia ativa",
                        style = clusterTabular((12.5f * scale).coerceAtLeast(12f), textSecondary, FontWeight.Medium),
                    )
                }
            }
        }
    }
}

/** Página 5: Gráfico de consumo dos últimos 50 km (Energia ou Gasolina escolhida pelo usuário). */
@Composable
internal fun HybridGraph50KmCardContent(
    telemetry: ClusterTelemetryState,
    metric: HybridGraphMetric,
    isDark: Boolean,
    textPrimary: Color,
    textSecondary: Color,
    dividerColor: Color,
    scale: Float,
) {
    val isFuel = metric == HybridGraphMetric.FUEL
    val accent = if (isFuel) ClusterSemanticColors.WarningAmber else ClusterSemanticColors.PositiveGreen
    val samples = if (isFuel) {
        telemetry.last50KmFuelSamples.ifEmpty {
            val base = telemetry.last50KmFuelLitersPer100?.takeIf { it > 0.1 }?.let { 100.0 / it }
                ?: telemetry.avgFuelLitersPer100?.takeIf { it > 0.1 }?.let { 100.0 / it }
                ?: 0.0
            if (base > 0.0) List(10) { base } else emptyList()
        }
    } else {
        telemetry.last50KmElectricSamples.ifEmpty {
            val base = telemetry.last50KmElectricKwhPer100 ?: telemetry.avgElectricKwhPer100 ?: 0.0
            if (base > 0.0) List(10) { base } else emptyList()
        }
    }
    val avgValue = if (samples.isNotEmpty()) samples.average() else null
    val avgText = if (avgValue != null) formatDecimalPt(avgValue) else "--"
    val maxVal = (samples.maxOrNull() ?: if (isFuel) 25.0 else 20.0).coerceAtLeast(if (isFuel) 10.0 else 8.0)

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((5f * scale).dp),
            ) {
                if (isFuel) {
                    FuelCanIcon(color = accent, size = (13f * scale).dp)
                } else {
                    EnergyBoltIcon(color = accent, size = (13f * scale).dp)
                }
                Text(
                    text = "50 KM",
                    style = clusterTabular((11.5f * scale).coerceAtLeast(11f), accent, FontWeight.Bold),
                    maxLines = 1,
                )
            }
            Text(
                text = "$avgText ${metric.unit}",
                style = clusterTabular((11.5f * scale).coerceAtLeast(11f), textPrimary, FontWeight.SemiBold),
                maxLines = 1,
            )
        }

        // Gráfico de 10 barras (cada barra = 5 km)
        val gridCol = dividerColor.copy(alpha = if (isDark) 0.7f else 0.9f)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = (6f * scale).dp),
        ) {
            val w = size.width
            val h = size.height
            // Linhas horizontais de referência (topo, meio, base)
            drawLine(gridCol, Offset(0f, h * 0.25f), Offset(w, h * 0.25f), strokeWidth = 1f)
            drawLine(gridCol, Offset(0f, h * 0.62f), Offset(w, h * 0.62f), strokeWidth = 1f)
            drawLine(gridCol, Offset(0f, h), Offset(w, h), strokeWidth = 1.5f)

            val bars = if (samples.isNotEmpty()) samples.takeLast(10) else List(10) { 0.0 }
            val count = bars.size.coerceAtLeast(1)
            val gap = (w * 0.03f).coerceAtLeast(3f)
            val barW = ((w - gap * (count - 1)) / count).coerceAtLeast(4f)
            bars.forEachIndexed { idx, value ->
                val frac = (value / maxVal).toFloat().coerceIn(0.08f, 1f)
                val barH = if (value <= 0.0) 3f else (h * frac).coerceAtLeast(6f)
                val x = idx * (barW + gap)
                val isLast = idx == count - 1
                drawRoundRect(
                    color = if (isLast) accent else accent.copy(alpha = 0.65f),
                    topLeft = Offset(x, h - barH),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW * 0.28f, barW * 0.28f),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("-50 km", style = clusterTabular((10.5f * scale).coerceAtLeast(10f), textSecondary, FontWeight.Medium))
            Text("-25 km", style = clusterTabular((10.5f * scale).coerceAtLeast(10f), textSecondary, FontWeight.Medium))
            Text("Agora", style = clusterTabular((10.5f * scale).coerceAtLeast(10f), textPrimary, FontWeight.SemiBold))
        }
    }
}

/** Página 6: Informações personalizáveis (até 4 métricas escolhidas pelo motorista). */
@Composable
internal fun HybridCustomInfoCardContent(
    telemetry: ClusterTelemetryState,
    metrics: List<HybridCustomMetric>,
    isDark: Boolean,
    textPrimary: Color,
    textSecondary: Color,
    dividerColor: Color,
    scale: Float,
) {
    val activeMetrics = metrics.distinct().take(HybridCustomMetric.MAX_SELECTED)
        .ifEmpty { HybridCustomMetric.DEFAULT_SELECTION }
    val cellBg = if (isDark) Color(0x661E2430) else Color(0x99E5E7EB)

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "INFORMAÇÕES",
            style = clusterTabular((11.5f * scale).coerceAtLeast(11f), ClusterSemanticColors.InfoBlue, FontWeight.Bold),
            maxLines = 1,
        )

        val rows = activeMetrics.chunked(2)
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(top = (4f * scale).dp),
            verticalArrangement = Arrangement.spacedBy((6f * scale).dp),
        ) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy((6f * scale).dp),
                ) {
                    rowItems.forEach { metric ->
                        val (valueText, valueColor) = resolveCustomMetricReading(metric, telemetry, textPrimary)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape((10f * scale).dp))
                                .background(cellBg)
                                .border(0.75.dp, dividerColor, RoundedCornerShape((10f * scale).dp))
                                .padding(horizontal = (7f * scale).dp, vertical = (4f * scale).dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = metric.shortLabel,
                                style = clusterTabular((10f * scale).coerceAtLeast(10f), textSecondary, FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = valueText,
                                style = clusterTabular((13f * scale).coerceAtLeast(12f), valueColor, FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

internal fun resolveCustomMetricReading(
    metric: HybridCustomMetric,
    telemetry: ClusterTelemetryState,
    defaultPrimary: Color,
): Pair<String, Color> = when (metric) {
    HybridCustomMetric.ENGINE_TEMP -> {
        val temp = telemetry.coolantTempC
        val color = when {
            temp != null && temp >= 105 -> ClusterSemanticColors.NegativeRed
            temp != null && temp >= 95 -> ClusterSemanticColors.WarningAmber
            else -> defaultPrimary
        }
        (temp?.let { "${it}°C" } ?: "--°C") to color
    }
    HybridCustomMetric.INSTANT_CONSUMPTION -> {
        val fuel = telemetry.instantFuelLitersPer100
        val elec = telemetry.instantElectricKwhPer100
        val label = when {
            telemetry.iceRunning && fuel != null && fuel > 0.1 -> "${formatDecimalPt(fuel)} L"
            elec != null -> "${formatDecimalPt(elec)} kWh"
            else -> "--"
        }
        label to defaultPrimary
    }
    HybridCustomMetric.TIRE_PRESSURE -> {
        val t = telemetry.tpms
        val label = if (t.hasAny) {
            "${t.frontLeftPsi ?: "-"}·${t.frontRightPsi ?: "-"}/${t.rearLeftPsi ?: "-"}·${t.rearRightPsi ?: "-"}"
        } else {
            "-- PSI"
        }
        val color = if (t.hasAlert) ClusterSemanticColors.NegativeRed else defaultPrimary
        label to color
    }
    HybridCustomMetric.ENGINE_RPM -> {
        val rpm = telemetry.engineRpm
        val label = when {
            telemetry.isBevOnly -> "EV"
            rpm == null -> "--"
            rpm == 0 -> "0 (EV)"
            else -> "$rpm"
        }
        label to if (rpm != null && rpm == 0) ClusterSemanticColors.PositiveGreen else defaultPrimary
    }
    HybridCustomMetric.BATTERY_TEMP -> {
        val temp = telemetry.hvBatteryTempC
        val color = if (temp != null && temp >= 45) ClusterSemanticColors.WarningAmber else defaultPrimary
        (temp?.let { "${it}°C" } ?: "--°C") to color
    }
    HybridCustomMetric.TRIP_DISTANCE -> {
        val dist = telemetry.tripA.distanceKm
        "${formatDecimalPt(dist)} km" to defaultPrimary
    }
}

private fun formatDecimalPt(value: Double?): String {
    if (value == null || !value.isFinite()) return "--"
    return String.format(Locale.US, "%.1f", value).replace('.', ',')
}

private fun formatKmPerLiterFromL100(litersPer100Km: Double?): String {
    if (litersPer100Km == null || !litersPer100Km.isFinite() || litersPer100Km <= 0.1) return "--"
    val kmPerL = (100.0 / litersPer100Km).coerceIn(1.0, 99.9)
    return String.format(Locale.US, "%.1f", kmPerL).replace('.', ',')
}

/** Converte consumo combinado (L/100km + kWh/100km usando 1 L gasolina ≈ 8,9 kWh) em `km/L eq.`. */
private fun formatCombinedKmPerLiter(litersPer100Km: Double?, kwhPer100Km: Double?): String {
    val l = litersPer100Km?.takeIf { it.isFinite() && it >= 0.0 }
    val e = kwhPer100Km?.takeIf { it.isFinite() && it >= 0.0 }
    if (l == null && e == null) return "--"
    val eqLitersPer100 = (l ?: 0.0) + ((e ?: 0.0) / 8.9)
    if (eqLitersPer100 <= 0.1) return "--"
    val kmPerLEq = (100.0 / eqLitersPer100).coerceIn(1.0, 99.9)
    return String.format(Locale.US, "%.1f", kmPerLEq).replace('.', ',')
}

@Composable
private fun MusicNoteIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = (w * 0.11f).coerceAtLeast(2f)
        drawLine(color, Offset(w * 0.36f, h * 0.74f), Offset(w * 0.36f, h * 0.24f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.76f, h * 0.66f), Offset(w * 0.76f, h * 0.18f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.36f, h * 0.24f), Offset(w * 0.76f, h * 0.18f), strokeWidth = stroke * 1.3f, cap = StrokeCap.Round)
        drawCircle(color, radius = w * 0.13f, center = Offset(w * 0.26f, h * 0.76f))
        drawCircle(color, radius = w * 0.13f, center = Offset(w * 0.66f, h * 0.68f))
    }
}

/**
 * Tema `CarPlay` (`CARPLAY_FULL`):
 * - Mapa em tela cheia com balão superior compacto preservando todos os ícones obrigatórios
 *   (setas, porta aberta, velocidade, marcha, folha Eco/bandeira Sport, EV/HEV, ícones de bateria/combustível,
 *   hora e temp. externa) + balão discreto de manobra/rua atual quando em navegação.
 * - Protegido por `CARPLAY_FULL_SAFE_AREA` (`top=22%`) para não cobrir informações vitais do mapa.
 */
@Composable
fun ClusterCarPlayFullOverlay(
    telemetry: ClusterTelemetryState,
    isDark: Boolean,
    clockText: String,
    animatedSpeed: Float,
    turnMetadata: CompanionTurnMetadata = CompanionTurnMetadata(),
    modifier: Modifier = Modifier,
) {
    val scrimBg = if (isDark) Color(0xD40B0F17) else Color(0xE8F5F7FA)
    val borderCol = if (isDark) Color(0x38FFFFFF) else Color(0x2E111827)
    val textPrimary = if (isDark) ClusterSemanticColors.DarkTextPrimary else ClusterSemanticColors.LightTextPrimary
    val textSecondary = if (isDark) ClusterSemanticColors.DarkTextSecondary else ClusterSemanticColors.LightTextSecondary
    val inactiveTurn = if (isDark) Color(0x28FFFFFF) else Color(0x24111827)

    val energyMode = resolveMinimalEnergyMode(telemetry)
    val driveMode = resolveMinimalDriveMode(telemetry.driveModeLabel)
    val energyCard = buildMinimalEnergyCardModel(telemetry, isDark)
    val turnUi = buildTurnGuidanceUiModel(turnMetadata)
    val speedStr = animatedSpeed.roundToInt().coerceAtLeast(0).toString()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("cluster_carplay_full_overlay"),
    ) {
        val hScale = (maxHeight.value / 240f).coerceIn(0.82f, 1.75f)
        val wScale = (maxWidth.value / 640f).coerceIn(0.75f, 1.75f)
        val scale = min(hScale, wScale)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = (12f * wScale).dp, vertical = (8f * hScale).dp),
            verticalArrangement = Arrangement.spacedBy((8f * hScale).dp),
        ) {
            // Balão superior compartilhado (mesma ordem do modo Híbrido):
            // Esquerda: seta esq + Eco/Sport + EV/HEV + bateria + gasolina | Centro: Velocidade + Marcha | Direita: porta aberta + hora + temp + seta dir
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
                scrimBg = scrimBg,
                borderColor = borderCol,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                scale = scale,
                speedText = speedStr,
                energyCard = energyCard,
            )

            // Balão Turn-by-Turn no canto superior esquerdo abaixo da barra (quando navegação ativa)
            if (turnUi != null) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    ClusterTurnGuidanceBalloon(
                        model = turnUi,
                        scrimBg = scrimBg,
                        borderColor = borderCol,
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                        scale = scale,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .widthIn(max = (275f * wScale).dp),
                    )
                }
            }
        }
    }
}

/**
 * Balão superior unificado entre `Híbrido` e `CarPlay` mantendo rigorosamente a mesma ordem espacial:
 * - **Esquerda (junto à seta esq.):** modo de condução (Eco/Sport), modo de energia (`EV`/`HEV`) e,
 *   no modo `CarPlay`, bateria (`⚡%`) e gasolina (`⛽%`).
 * - **Centro:** velocidade + marcha no modo `CarPlay`; marcha centralizada no modo `Híbrido`.
 * - **Direita (junto à seta dir.):** alerta de porta aberta (quando aberto), hora e temperatura externa.
 */
@Composable
internal fun ClusterTopStatusBalloon(
    clockText: String,
    gearLabel: String,
    driveMode: MinimalDriveModeBadge?,
    energyMode: MinimalEnergyModeBadge,
    outsideTempC: Int?,
    doorOpen: Boolean,
    turnLeft: Boolean,
    turnRight: Boolean,
    isDark: Boolean,
    scrimBg: Color,
    borderColor: Color,
    textPrimary: Color,
    textSecondary: Color,
    scale: Float,
    speedText: String? = null,
    energyCard: MinimalEnergyCardModel? = null,
    showRangeInTopBar: Boolean = false,
) {
    val inactiveTurn = if (isDark) Color(0x28FFFFFF) else Color(0x24111827)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height((36f * scale).dp)
            .clip(RoundedCornerShape((14f * scale).dp))
            .background(scrimBg)
            .border(1.dp, borderColor, RoundedCornerShape((14f * scale).dp))
            .padding(horizontal = (12f * scale).dp)
            .testTag("cluster_top_status_balloon"),
    ) {
        // ESQUERDA: seta esq. + modo de condução + modo de energia (+ bateria, gasolina e autonomia quando promovidos)
        Row(
            modifier = Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((6f * scale).dp),
        ) {
            TurnSignalArrowIcon(
                pointingLeft = true,
                active = turnLeft,
                inactiveColor = inactiveTurn,
                size = (16f * scale).dp,
            )
            if (driveMode != null) {
                DriveModeIconBadge(mode = driveMode, showLabel = false, isDark = isDark, scale = scale)
            }
            Text(
                text = energyMode.text,
                style = clusterTabular((12.5f * scale).coerceAtLeast(12f), energyMode.color, FontWeight.Bold),
            )
            if (energyCard != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((2.5f * scale).dp),
                ) {
                    EnergyBoltIcon(color = ClusterSemanticColors.PositiveGreen, size = (12.5f * scale).dp)
                    Text(
                        text = energyCard.batteryPercentText,
                        style = clusterTabular((12f * scale).coerceAtLeast(11.5f), energyCard.batteryPercentColor, FontWeight.SemiBold),
                    )
                }
                if (energyCard.showFuelRow) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy((2.5f * scale).dp),
                    ) {
                        FuelCanIcon(color = ClusterSemanticColors.WarningAmber, size = (12.5f * scale).dp)
                        Text(
                            text = energyCard.fuelPercentText.orEmpty(),
                            style = clusterTabular((12f * scale).coerceAtLeast(11.5f), energyCard.fuelPercentColor, FontWeight.SemiBold),
                        )
                    }
                }
                if (showRangeInTopBar) {
                    Text(
                        text = energyCard.highlightedRangeText,
                        style = clusterTabular((12f * scale).coerceAtLeast(11.5f), textSecondary, FontWeight.Medium),
                    )
                }
            }
        }

        // CENTRO: velocidade (no modo CarPlay) + marcha ao lado (ou marcha centralizada no modo Híbrido)
        Row(
            modifier = Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((7f * scale).dp),
        ) {
            if (speedText != null) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy((3f * scale).dp),
                ) {
                    Text(
                        text = speedText,
                        style = clusterTabular((21f * scale).coerceAtLeast(17f), textPrimary, FontWeight.Bold),
                    )
                    Text(
                        text = "km/h",
                        style = clusterTabular((12f * scale).coerceAtLeast(12f), textSecondary, FontWeight.Medium),
                        modifier = Modifier.padding(bottom = (1.5f * scale).dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape((5f * scale).dp))
                    .background(if (isDark) Color(0xFF1E2430) else Color(0xFFE5E7EB))
                    .padding(horizontal = (7f * scale).dp, vertical = (1.5f * scale).dp),
            ) {
                Text(
                    text = gearLabel.ifBlank { "P" },
                    style = clusterTabular((13.5f * scale).coerceAtLeast(12f), textPrimary, FontWeight.Bold),
                )
            }
        }

        // DIREITA: porta aberta (se aberta) + hora + temp. externa + seta direita
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((8f * scale).dp),
        ) {
            if (doorOpen) {
                OpenDoorStatusIcon(
                    color = ClusterSemanticColors.NegativeRed,
                    size = (16f * scale).dp,
                )
            }
            Text(
                text = clockText,
                style = clusterTabular((13f * scale).coerceAtLeast(12f), textSecondary, FontWeight.Medium),
            )
            outsideTempC?.let { temp ->
                Text(
                    text = "${temp}°C",
                    style = clusterTabular((13f * scale).coerceAtLeast(12f), textSecondary, FontWeight.Medium),
                )
            }
            TurnSignalArrowIcon(
                pointingLeft = false,
                active = turnRight,
                inactiveColor = inactiveTurn,
                size = (16f * scale).dp,
            )
        }
    }
}

/** Ícone (ou ícone + texto) do modo de condução: folha verde para Eco ou bandeira quadriculada vermelha para Sport. */
@Composable
private fun DriveModeIconBadge(
    mode: MinimalDriveModeBadge,
    showLabel: Boolean,
    isDark: Boolean,
    scale: Float,
) {
    val accent = mode.color
    val shape = RoundedCornerShape((8f * scale).dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(accent.copy(alpha = if (isDark) 0.22f else 0.16f))
            .border(1.dp, accent.copy(alpha = 0.75f), shape)
            .padding(
                horizontal = (if (showLabel) 7f else 5f * scale).dp,
                vertical = (2f * scale).dp,
            )
            .testTag("cluster_drive_mode_icon_${mode.name.lowercase(Locale.ROOT)}"),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((4f * scale).dp),
        ) {
            when (mode) {
                MinimalDriveModeBadge.ECO -> EcoLeafIcon(color = accent, size = (13f * scale).dp)
                MinimalDriveModeBadge.SPORT -> SportFlagIcon(color = accent, size = (13f * scale).dp)
            }
            if (showLabel) {
                Text(
                    text = mode.label,
                    style = clusterTabular((12f * scale).coerceAtLeast(12f), accent, FontWeight.SemiBold),
                )
            }
        }
    }
}

/**
 * Balão de instrução Turn-by-Turn sobre o mapa CarPlay:
 * exibe ícone vetorial de manobra, distância, instrução (*Vire à direita*), próxima via e **rua atual**.
 */
@Composable
internal fun ClusterTurnGuidanceBalloon(
    model: TurnGuidanceUiModel,
    scrimBg: Color,
    borderColor: Color,
    textPrimary: Color,
    textSecondary: Color,
    scale: Float,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape((16f * scale).dp))
            .background(scrimBg)
            .border(1.dp, borderColor, RoundedCornerShape((16f * scale).dp))
            .padding(horizontal = (12f * scale).dp, vertical = (8f * scale).dp)
            .testTag("cluster_turn_guidance_balloon"),
        verticalArrangement = Arrangement.spacedBy((4f * scale).dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((10f * scale).dp),
        ) {
            Box(
                modifier = Modifier
                    .size((32f * scale).dp)
                    .clip(RoundedCornerShape((10f * scale).dp))
                    .background(ClusterSemanticColors.InfoBlue.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                TurnManeuverIcon(
                    direction = model.direction,
                    color = ClusterSemanticColors.InfoBlue,
                    size = (20f * scale).dp,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy((1f * scale).dp)) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy((6f * scale).dp),
                ) {
                    if (model.distanceText.isNotBlank()) {
                        Text(
                            text = model.distanceText,
                            style = clusterTabular((16f * scale).coerceAtLeast(14f), textPrimary, FontWeight.Bold),
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = model.instructionText,
                        style = clusterTabular((13f * scale).coerceAtLeast(12f), ClusterSemanticColors.InfoBlue, FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (model.nextRoadText.isNotBlank()) {
                    Text(
                        text = model.nextRoadText,
                        style = clusterTabular((13f * scale).coerceAtLeast(12f), textPrimary, FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (!model.currentRoadText.isNullOrBlank()) {
            Text(
                text = "Em: ${model.currentRoadText}",
                style = clusterTabular((12f * scale).coerceAtLeast(12f), textSecondary, FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TurnManeuverIcon(
    direction: TurnManeuverDirection,
    color: Color,
    size: Dp,
) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = (w * 0.14f).coerceAtLeast(2f)
        val path = Path()
        when (direction) {
            TurnManeuverDirection.RIGHT -> {
                path.moveTo(w * 0.30f, h * 0.86f)
                path.lineTo(w * 0.30f, h * 0.36f)
                path.lineTo(w * 0.78f, h * 0.36f)
                drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                val head = Path().apply {
                    moveTo(w * 0.62f, h * 0.18f)
                    lineTo(w * 0.84f, h * 0.36f)
                    lineTo(w * 0.62f, h * 0.54f)
                }
                drawPath(head, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            TurnManeuverDirection.LEFT -> {
                path.moveTo(w * 0.70f, h * 0.86f)
                path.lineTo(w * 0.70f, h * 0.36f)
                path.lineTo(w * 0.22f, h * 0.36f)
                drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                val head = Path().apply {
                    moveTo(w * 0.38f, h * 0.18f)
                    lineTo(w * 0.16f, h * 0.36f)
                    lineTo(w * 0.38f, h * 0.54f)
                }
                drawPath(head, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            TurnManeuverDirection.UTURN -> {
                path.moveTo(w * 0.68f, h * 0.84f)
                path.lineTo(w * 0.68f, h * 0.34f)
                path.cubicTo(w * 0.68f, h * 0.14f, w * 0.32f, h * 0.14f, w * 0.32f, h * 0.34f)
                path.lineTo(w * 0.32f, h * 0.72f)
                drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                val head = Path().apply {
                    moveTo(w * 0.18f, h * 0.58f)
                    lineTo(w * 0.32f, h * 0.76f)
                    lineTo(w * 0.46f, h * 0.58f)
                }
                drawPath(head, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            TurnManeuverDirection.ROUNDABOUT -> {
                drawCircle(color, radius = w * 0.22f, center = Offset(w * 0.46f, h * 0.52f), style = Stroke(stroke))
                drawLine(color, Offset(w * 0.46f, h * 0.74f), Offset(w * 0.46f, h * 0.90f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.68f, h * 0.52f), Offset(w * 0.86f, h * 0.52f), strokeWidth = stroke, cap = StrokeCap.Round)
                val head = Path().apply {
                    moveTo(w * 0.74f, h * 0.38f)
                    lineTo(w * 0.90f, h * 0.52f)
                    lineTo(w * 0.74f, h * 0.66f)
                }
                drawPath(head, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            TurnManeuverDirection.SLIGHT_RIGHT -> {
                path.moveTo(w * 0.34f, h * 0.86f)
                path.lineTo(w * 0.34f, h * 0.52f)
                path.lineTo(w * 0.72f, h * 0.22f)
                drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                val head = Path().apply {
                    moveTo(w * 0.50f, h * 0.20f)
                    lineTo(w * 0.76f, h * 0.18f)
                    lineTo(w * 0.72f, h * 0.44f)
                }
                drawPath(head, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            TurnManeuverDirection.SLIGHT_LEFT -> {
                path.moveTo(w * 0.66f, h * 0.86f)
                path.lineTo(w * 0.66f, h * 0.52f)
                path.lineTo(w * 0.28f, h * 0.22f)
                drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                val head = Path().apply {
                    moveTo(w * 0.50f, h * 0.20f)
                    lineTo(w * 0.24f, h * 0.18f)
                    lineTo(w * 0.28f, h * 0.44f)
                }
                drawPath(head, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            TurnManeuverDirection.STRAIGHT,
            TurnManeuverDirection.DESTINATION,
            -> {
                drawLine(color, Offset(w * 0.50f, h * 0.86f), Offset(w * 0.50f, h * 0.20f), strokeWidth = stroke, cap = StrokeCap.Round)
                val head = Path().apply {
                    moveTo(w * 0.30f, h * 0.38f)
                    lineTo(w * 0.50f, h * 0.16f)
                    lineTo(w * 0.70f, h * 0.38f)
                }
                drawPath(head, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

/** Badge discreto exibido no canto quando o tema CarPlay faz fallback gracioso para o mostrador. */
@Composable
fun ClusterCarPlayFallbackChip(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(ClusterSemanticColors.InfoBlue.copy(alpha = 0.20f))
            .border(1.dp, ClusterSemanticColors.InfoBlue.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .testTag("cluster_carplay_fallback_chip"),
    ) {
        Text(
            text = text,
            style = clusterTabular(12f, ClusterSemanticColors.InfoBlue, FontWeight.SemiBold),
            maxLines = 1,
        )
    }
}

internal fun clusterTabular(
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

@Composable
internal fun PreviewCarPlayMapBackdrop() {
    Canvas(modifier = Modifier.fillMaxSize().background(Color(0xFF101826))) {
        val w = size.width
        val h = size.height
        val roadMuted = Color(0xFF1D2A3D)
        drawLine(roadMuted, Offset(w * 0.12f, h * 0.25f), Offset(w * 0.95f, h * 0.20f), strokeWidth = 10f)
        drawLine(roadMuted, Offset(w * 0.22f, h * 0.72f), Offset(w * 0.92f, h * 0.65f), strokeWidth = 10f)
        drawLine(roadMuted, Offset(w * 0.35f, 0f), Offset(w * 0.45f, h), strokeWidth = 8f)
        drawLine(roadMuted, Offset(w * 0.78f, 0f), Offset(w * 0.84f, h), strokeWidth = 12f)
        val routeColor = Color(0xFF2B82F6)
        // Rota posicionada dentro da Safe Area (x ~ 62%, y ~ 62%) sem conflito com balões
        drawLine(
            color = routeColor.copy(alpha = 0.28f),
            start = Offset(w * 0.62f, h),
            end = Offset(w * 0.64f, h * 0.36f),
            strokeWidth = 24f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = routeColor,
            start = Offset(w * 0.62f, h),
            end = Offset(w * 0.64f, h * 0.36f),
            strokeWidth = 11f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = routeColor,
            start = Offset(w * 0.64f, h * 0.36f),
            end = Offset(w * 0.90f, h * 0.36f),
            strokeWidth = 10f,
            cap = StrokeCap.Round,
        )
        drawCircle(color = Color.White, radius = 11f, center = Offset(w * 0.63f, h * 0.68f))
        drawCircle(color = routeColor, radius = 6.5f, center = Offset(w * 0.63f, h * 0.68f))
    }
}

internal fun sampleClusterTelemetry(): ClusterTelemetryState =
    ClusterTelemetryState.demoSample(speedKmh = 84.0, bevOnly = false).copy(
        powerKw = 26.0,
        socPercent = 74.0,
        fuelPercent = 62.0,
        fuelRangeKm = 608,
        outsideTempC = 28,
        gearLabel = "D",
        driveModeLabel = "ECO",
        energyModeLabel = "EV",
        turnSignalRight = true,
    )

internal fun sampleTurnMetadata(): CompanionTurnMetadata = CompanionTurnMetadata(
    active = true,
    maneuverCode = 2,
    currentRoad = "Av. Brasil",
    nextRoad = "Av. Paulista",
    distanceMeters = 250,
)

internal fun sampleNowPlaying(): CompanionNowPlaying = CompanionNowPlaying(
    title = "Blinding Lights",
    artist = "The Weeknd",
    album = "After Hours",
    durationMs = 200_000L,
    positionMs = 84_000L,
    isPlaying = true,
)

@BydClusterPreviews
@Composable
private fun ClassicArcClusterDialPreview() {
    DashboardTheme {
        ClassicArcClusterDial(
            telemetry = sampleClusterTelemetry(),
            isDark = true,
            clockText = "14:35",
        )
    }
}

@BydClusterPreviews
@Composable
private fun ClusterHybridOverlayPreview() {
    DashboardTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            PreviewCarPlayMapBackdrop()
            ClusterCarPlayHybridOverlay(
                telemetry = sampleClusterTelemetry(),
                isDark = true,
                clockText = "14:35",
                animatedSpeed = 84f,
                animatedPowerKw = 26f,
                turnMetadata = sampleTurnMetadata(),
                nowPlaying = sampleNowPlaying(),
                cardPage = HybridCardPage.OVERVIEW,
            )
        }
    }
}

@BydClusterPreviews
@Composable
private fun ClusterHybridTripConsumptionPreview() {
    DashboardTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            PreviewCarPlayMapBackdrop()
            ClusterCarPlayHybridOverlay(
                telemetry = sampleClusterTelemetry(),
                isDark = true,
                clockText = "14:35",
                animatedSpeed = 84f,
                animatedPowerKw = 26f,
                turnMetadata = sampleTurnMetadata(),
                nowPlaying = sampleNowPlaying(),
                cardPage = HybridCardPage.CONSUMPTION_FUEL,
            )
        }
    }
}

@BydClusterPreviews
@Composable
private fun ClusterHybridMediaPreview() {
    DashboardTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            PreviewCarPlayMapBackdrop()
            ClusterCarPlayHybridOverlay(
                telemetry = sampleClusterTelemetry(),
                isDark = true,
                clockText = "14:35",
                animatedSpeed = 84f,
                animatedPowerKw = 26f,
                turnMetadata = sampleTurnMetadata(),
                nowPlaying = sampleNowPlaying(),
                cardPage = HybridCardPage.MEDIA,
            )
        }
    }
}

@BydClusterPreviews
@Composable
private fun ClusterHybridGraph50KmPreview() {
    DashboardTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            PreviewCarPlayMapBackdrop()
            ClusterCarPlayHybridOverlay(
                telemetry = sampleClusterTelemetry(),
                isDark = true,
                clockText = "14:35",
                animatedSpeed = 84f,
                animatedPowerKw = 26f,
                turnMetadata = sampleTurnMetadata(),
                nowPlaying = sampleNowPlaying(),
                cardPage = HybridCardPage.CONSUMPTION_GRAPH_50KM,
                graphMetric = HybridGraphMetric.ELECTRIC,
            )
        }
    }
}

@BydClusterPreviews
@Composable
private fun ClusterHybridCustomInfoPreview() {
    DashboardTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            PreviewCarPlayMapBackdrop()
            ClusterCarPlayHybridOverlay(
                telemetry = sampleClusterTelemetry(),
                isDark = true,
                clockText = "14:35",
                animatedSpeed = 84f,
                animatedPowerKw = 26f,
                turnMetadata = sampleTurnMetadata(),
                nowPlaying = sampleNowPlaying(),
                cardPage = HybridCardPage.CUSTOM_INFO,
            )
        }
    }
}

@BydClusterPreviews
@Composable
private fun ClusterCarPlayFullPreview() {
    DashboardTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            PreviewCarPlayMapBackdrop()
            ClusterCarPlayFullOverlay(
                telemetry = sampleClusterTelemetry().copy(driveModeLabel = "SPORT", energyModeLabel = "HEV"),
                isDark = true,
                clockText = "14:35",
                animatedSpeed = 84f,
                turnMetadata = sampleTurnMetadata(),
            )
        }
    }
}
