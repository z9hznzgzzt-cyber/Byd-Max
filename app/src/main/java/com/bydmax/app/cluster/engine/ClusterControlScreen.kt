package com.bydmax.app.cluster.engine

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Surface
import androidx.compose.material.Switch
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.cluster.CalibrationGridMode
import com.bydmax.app.cluster.ClusterAppearanceConfig
import com.bydmax.app.cluster.ClusterCenterPage
import com.bydmax.app.cluster.ClusterColorStyle
import com.bydmax.app.cluster.ClusterDisplayMode
import com.bydmax.app.cluster.ClusterKartEngine
import com.bydmax.app.cluster.ClusterKartState
import com.bydmax.app.cluster.ClusterSkinId
import com.bydmax.app.cluster.ClusterTelemetryState
import com.bydmax.app.cluster.ClusterThemeMode
import com.bydmax.app.cluster.SafeAreaInsetsDp
import com.bydmax.app.cluster.SecondaryDisplayInfo
import com.bydmax.app.cluster.ui.ClusterSkinHost
import com.bydmax.app.ui.theme.DashboardShapes
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Interface única e completa do Cluster de Produção (Kotlin + Jetpack Compose).
 * Reutiliza exclusivamente os tokens visuais de `ui/theme/` (`MaterialTheme.colors` e `DashboardShapes`).
 *
 * Trocas de skin, tema, cor, tela central, barras e Safe Area atualizam a `Presentation` /
 * `SecondaryClusterActivity` ativa imediatamente via `StateFlow`, sem derrubar a projeção.
 */
@Composable
fun ClusterControlScreen(
    state: ClusterEngineState,
    config: ClusterAppearanceConfig,
    telemetry: ClusterTelemetryState,
    kartState: ClusterKartState,
    displayInfo: SecondaryDisplayInfo,
    onBack: () -> Unit,
    onPrimaryAction: () -> Unit,
    onSelectMode: (ClusterMode) -> Unit,
    onToggleAutoStart: (Boolean) -> Unit,
    onSelectSkin: (ClusterSkinId) -> Unit,
    onSelectTheme: (ClusterThemeMode) -> Unit,
    onSelectColorStyle: (ClusterColorStyle) -> Unit,
    onSelectCenterPage: (ClusterCenterPage) -> Unit,
    onStepCenterPage: (Int) -> Unit,
    onSelectAutoCycleSec: (Int) -> Unit,
    onResetTripA: () -> Unit,
    onResetTripB: () -> Unit,
    onKartToggleLap: () -> Unit,
    onKartRecordLap: () -> Unit,
    onKartReset: () -> Unit,
    onToggleWheelPageControl: (Boolean) -> Unit,
    onToggleHideDuplicateBars: (Boolean) -> Unit,
    onSelectCalibrationGrid: (CalibrationGridMode) -> Unit,
    onUpdateSafeArea: (SafeAreaInsetsDp) -> Unit,
    onResetSafeArea: () -> Unit,
    onApplyDefaultBydSafeArea: () -> Unit,
    onRestoreOriginalEmergency: () -> Unit,
) {
    val colors = MaterialTheme.colors
    val mutedColor = colors.onSurface.copy(alpha = 0.72f)
    var diagExpanded by remember { mutableStateOf(false) }
    var calibrationExpanded by remember { mutableStateOf(false) }
    var previewModeOverride by remember { mutableStateOf<ClusterDisplayMode?>(null) }

    val availablePages = telemetry.availableCenterPages()
    val activeDisplayMode = ClusterDisplayMode.fromClusterMode(state.mode.toLegacyMode())
    val effectivePreviewMode = if (state.isActive()) activeDisplayMode else (previewModeOverride ?: activeDisplayMode)
    val previewAspect = if (displayInfo.width != null && displayInfo.height != null && displayInfo.height > 0) {
        (displayInfo.width.toFloat() / displayInfo.height.toFloat()).coerceIn(1.6f, 2.8f)
    } else {
        16f / 9f
    }

    LaunchedEffect(kartState.lapRunning) {
        while (kartState.lapRunning) {
            ClusterKartEngine.shared.tick(SystemClock.elapsedRealtime())
            delay(40L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
            .testTag("cluster_control_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Cabeçalho
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Cluster no Painel",
                    color = colors.onBackground,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Projeção unificada multi-multimídia",
                    color = mutedColor,
                    fontSize = 13.sp,
                )
            }
            OutlinedButton(
                onClick = onBack,
                shape = DashboardShapes.ButtonShape,
                border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
            ) {
                Text("Voltar", color = colors.onSurface)
            }
        }

        // 1. Card de status no topo
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("cluster_status_card"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = state.statusLabel(),
                        color = colors.onSurface,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Box(
                        modifier = Modifier
                            .clip(DashboardShapes.ButtonShape)
                            .background(
                                if (state.isActive()) colors.primary.copy(alpha = 0.20f)
                                else colors.onSurface.copy(alpha = 0.10f),
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = if (state.isActive()) "ATIVO" else if (state.transitioning) "AGUARDE" else "OFF",
                            color = if (state.isActive()) colors.primary else mutedColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                StatusInfoRow("Multimídia / transporte", state.transportLabel, mutedColor)
                StatusInfoRow("Painel detectado", state.displaySummary, mutedColor)
                StatusInfoRow("Daemon", state.daemonStatus.label, mutedColor)
                if (!state.lastError.isNullOrBlank()) {
                    Text(
                        text = state.lastError,
                        color = colors.secondary,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        // 2. Botão principal grande com in-flight guard
        val primaryLabel = when {
            state.transitioning -> "Iniciando projeção…"
            state.isActive() -> "Interromper Projeção no Painel"
            else -> "Iniciar Projeção no Cluster"
        }
        Button(
            onClick = onPrimaryAction,
            enabled = !state.transitioning,
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .testTag("cluster_primary_action_button"),
            shape = DashboardShapes.ButtonShape,
            colors = ButtonDefaults.buttonColors(
                backgroundColor = if (state.isActive()) colors.secondary else colors.primary,
                contentColor = if (state.isActive()) colors.onSecondary else colors.onPrimary,
            ),
        ) {
            Text(
                text = primaryLabel,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // 3. Seletor de modo em 3 opções (segmented control)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("cluster_mode_selector_card"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Modo de Exibição",
                    color = colors.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ModeSegmentButton(
                        label = ClusterMode.OFF.label,
                        selected = state.mode == ClusterMode.OFF,
                        enabled = !state.transitioning,
                        onClick = { onSelectMode(ClusterMode.OFF) },
                        modifier = Modifier.weight(1f).testTag("cluster_mode_off"),
                    )
                    ModeSegmentButton(
                        label = ClusterMode.SPLIT_SCREEN.label,
                        selected = state.mode == ClusterMode.SPLIT_SCREEN,
                        enabled = !state.transitioning && state.supportsSplitScreen,
                        onClick = { onSelectMode(ClusterMode.SPLIT_SCREEN) },
                        modifier = Modifier.weight(1f).testTag("cluster_mode_split"),
                    )
                    ModeSegmentButton(
                        label = ClusterMode.FULL_SCREEN.label,
                        selected = state.mode == ClusterMode.FULL_SCREEN,
                        enabled = !state.transitioning,
                        onClick = { onSelectMode(ClusterMode.FULL_SCREEN) },
                        modifier = Modifier.weight(1f).testTag("cluster_mode_full"),
                    )
                }
                if (!state.supportsSplitScreen) {
                    Text(
                        text = "Meia Tela indisponível neste transporte (${state.transportLabel}).",
                        color = mutedColor,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        // 4. Switch simples de automação
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("cluster_autostart_card"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Iniciar automaticamente ao abrir o app / ligar o carro",
                        color = colors.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Recupera a projeção após ligar o veículo ou retornar do repouso.",
                        color = mutedColor,
                        fontSize = 12.sp,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = state.autoStartEnabled,
                    onCheckedChange = onToggleAutoStart,
                    modifier = Modifier.testTag("cluster_autostart_switch"),
                )
            }
        }

        // 5. Temas, Aparência & Layout (hot-swap ao vivo sem reiniciar a projeção)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("cluster_appearance_card"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Temas e Aparência",
                            color = colors.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Atualização imediata no painel sem interromper a projeção",
                            color = mutedColor,
                            fontSize = 12.sp,
                        )
                    }
                    if (!state.isActive()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CompactChip("Tela Cheia", effectivePreviewMode == ClusterDisplayMode.FULL_16) {
                                previewModeOverride = ClusterDisplayMode.FULL_16
                            }
                            CompactChip("Meia Tela", effectivePreviewMode == ClusterDisplayMode.HALF_17) {
                                previewModeOverride = ClusterDisplayMode.HALF_17
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(previewAspect)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, colors.onSurface.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                        .testTag("cluster_live_preview"),
                ) {
                    ClusterSkinHost(
                        telemetry = telemetry,
                        config = config,
                        activeDisplayMode = effectivePreviewMode,
                        kartState = kartState,
                        displayInfo = displayInfo,
                    )
                }

                // 4 Skins
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SkinPill(ClusterSkinId.MINIMAL, config.skinId == ClusterSkinId.MINIMAL, { onSelectSkin(ClusterSkinId.MINIMAL) }, Modifier.weight(1f))
                    SkinPill(ClusterSkinId.SPORT, config.skinId == ClusterSkinId.SPORT, { onSelectSkin(ClusterSkinId.SPORT) }, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SkinPill(ClusterSkinId.TELEMETRY, config.skinId == ClusterSkinId.TELEMETRY, { onSelectSkin(ClusterSkinId.TELEMETRY) }, Modifier.weight(1f))
                    SkinPill(ClusterSkinId.KART, config.skinId == ClusterSkinId.KART, { onSelectSkin(ClusterSkinId.KART) }, Modifier.weight(1f))
                }

                // Tema e Estilo de Cores
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClusterThemeMode.entries.forEach { m ->
                        OptionPill(m.label, config.themeMode == m, { onSelectTheme(m) }, Modifier.weight(1f))
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClusterColorStyle.entries.forEach { s ->
                        OptionPill(s.label, config.colorStyle == s, { onSelectColorStyle(s) }, Modifier.weight(1f))
                    }
                }

                // Widget Central + Auto-ciclo + Trip A/B + Volante
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onStepCenterPage(-1) },
                        modifier = Modifier.weight(1f).height(40.dp),
                        shape = DashboardShapes.ButtonShape,
                    ) { Text("← Anterior", color = colors.onSurface, fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = { onStepCenterPage(+1) },
                        modifier = Modifier.weight(1f).height(40.dp),
                        shape = DashboardShapes.ButtonShape,
                    ) { Text("Próxima →", color = colors.onSurface, fontSize = 12.sp) }
                }

                val pageRow1 = availablePages.take(3)
                val pageRow2 = availablePages.drop(3)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pageRow1.forEach { p ->
                        OptionPill(p.label, config.centerPage == p, { onSelectCenterPage(p) }, Modifier.weight(1f))
                    }
                }
                if (pageRow2.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pageRow2.forEach { p ->
                            OptionPill(p.label, config.centerPage == p, { onSelectCenterPage(p) }, Modifier.weight(1f))
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClusterAppearanceConfig.ALLOWED_AUTO_CYCLE_SEC.forEach { sec ->
                        OptionPill(if (sec == 0) "Ciclo Off" else "Ciclo ${sec}s", config.centerAutoCycleSec == sec, { onSelectAutoCycleSec(sec) }, Modifier.weight(1f))
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onResetTripA, modifier = Modifier.weight(1f).height(38.dp), shape = DashboardShapes.ButtonShape) {
                        Text("Zerar Trip A", color = colors.onSurface, fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = onResetTripB, modifier = Modifier.weight(1f).height(38.dp), shape = DashboardShapes.ButtonShape) {
                        Text("Zerar Trip B", color = colors.onSurface, fontSize = 12.sp)
                    }
                }

                InlineToggleRow(
                    title = "Trocar Tela Central pelo Volante (Prev/Next)",
                    subtitle = "Usa botões Anterior/Próxima (88/87) com debounce 250 ms",
                    checked = config.wheelPageControlEnabled,
                    onCheckedChange = onToggleWheelPageControl,
                    tag = "cluster_wheel_page_control_switch",
                )

                InlineToggleRow(
                    title = "Ocultar barras duplicadas (BYD Max)",
                    subtitle = "Evita duplicar relógio/marcha e bateria/combustível sobre o painel",
                    checked = config.hideNativeDuplicateBars,
                    onCheckedChange = onToggleHideDuplicateBars,
                    tag = "cluster_hide_duplicate_bars_switch",
                )

                if (config.skinId == ClusterSkinId.KART) {
                    Text(
                        text = "Cronômetro Modo Kart · ${kartState.formatLapTime()} (${kartState.phase.label})",
                        color = colors.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onKartToggleLap,
                            modifier = Modifier.weight(1f).height(40.dp),
                            shape = DashboardShapes.ButtonShape,
                            colors = ButtonDefaults.buttonColors(colors.primary, colors.onPrimary),
                        ) { Text(if (kartState.lapRunning) "Pausar" else "Iniciar", fontSize = 12.sp) }
                        OutlinedButton(onClick = onKartRecordLap, modifier = Modifier.weight(1f).height(40.dp), shape = DashboardShapes.ButtonShape) {
                            Text("Volta", color = colors.onSurface, fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = onKartReset, modifier = Modifier.weight(1f).height(40.dp), shape = DashboardShapes.ButtonShape) {
                            Text("Zerar", color = colors.onSurface, fontSize = 12.sp)
                        }
                    }
                }

                // Ajuste fino de margem / grade recolhível dentro da Aparência
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { calibrationExpanded = !calibrationExpanded }
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Margens e Grade (${config.safeAreaInsetsDp.compactLabel()})",
                        color = colors.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (calibrationExpanded) "Ocultar ▲" else "Ajustar ▼",
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                AnimatedVisibility(visible = calibrationExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CalibrationGridMode.entries.forEach { m ->
                                OptionPill(m.label, config.calibrationGridMode == m, { onSelectCalibrationGrid(m) }, Modifier.weight(1f))
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onApplyDefaultBydSafeArea,
                                modifier = Modifier.weight(1f).height(40.dp),
                                shape = DashboardShapes.ButtonShape,
                            ) {
                                Text("Song Pro (60/70/0/0)", color = colors.onSurface, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = onResetSafeArea,
                                modifier = Modifier.weight(1f).height(40.dp),
                                shape = DashboardShapes.ButtonShape,
                            ) {
                                Text("Margem zero", color = colors.onSurface, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        val safe = config.safeAreaInsetsDp
                        SafeSlider("Topo", safe.top, SafeAreaInsetsDp.MAX_VERTICAL_DP) { onUpdateSafeArea(safe.copy(top = it)) }
                        SafeSlider("Base", safe.bottom, SafeAreaInsetsDp.MAX_VERTICAL_DP) { onUpdateSafeArea(safe.copy(bottom = it)) }
                        SafeSlider("Esquerda", safe.left, SafeAreaInsetsDp.MAX_HORIZONTAL_DP) { onUpdateSafeArea(safe.copy(left = it)) }
                        SafeSlider("Direita", safe.right, SafeAreaInsetsDp.MAX_HORIZONTAL_DP) { onUpdateSafeArea(safe.copy(right = it)) }
                    }
                }
            }
        }

        // 6. Seção recolhível "Diagnóstico e Emergência" (fechada por padrão)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("cluster_diagnostics_card"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { diagExpanded = !diagExpanded }
                        .padding(20.dp)
                        .testTag("cluster_diagnostics_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Diagnóstico e Emergência",
                        color = colors.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (diagExpanded) "Ocultar ▲" else "Mostrar ▼",
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                AnimatedVisibility(visible = diagExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StatusInfoRow("Transporte ativo", "${state.transportLabel} (${state.transportId})", mutedColor)
                        if (state.transportReason.isNotBlank()) {
                            Text(
                                text = "Motivo seleção: ${state.transportReason}",
                                color = mutedColor,
                                fontSize = 11.sp,
                            )
                        }
                        StatusInfoRow("displayId", if (state.displayId > 0) state.displayId.toString() else "Nenhum", mutedColor)
                        StatusInfoRow("Última transição", state.lastTransitionLabel, mutedColor)
                        StatusInfoRow(
                            "Disjuntor / quedas",
                            if (state.circuitBreakerUntilMs > 0L) "Aberto (quedas=${state.crashCount})"
                            else "Fechado (quedas=${state.crashCount})",
                            mutedColor,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Button(
                            onClick = onRestoreOriginalEmergency,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("cluster_emergency_restore_button"),
                            shape = DashboardShapes.ButtonShape,
                            colors = ButtonDefaults.buttonColors(
                                backgroundColor = colors.secondary,
                                contentColor = colors.onSecondary,
                            ),
                        ) {
                            Text(
                                text = "Restaurar Painel Original (18 → 0)",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusInfoRow(
    label: String,
    value: String,
    mutedColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = mutedColor, fontSize = 13.sp)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            color = MaterialTheme.colors.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ModeSegmentButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colors
    val alpha = if (enabled) 1f else 0.42f
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(
                if (selected) colors.primary
                else colors.background.copy(alpha = 0.7f),
            )
            .border(
                width = 1.dp,
                color = if (selected) colors.primary else colors.onSurface.copy(alpha = 0.18f),
                shape = RoundedCornerShape(13.dp),
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = (if (selected) colors.onPrimary else colors.onSurface).copy(alpha = alpha),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun InlineToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String,
) {
    val colors = MaterialTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = colors.onSurface.copy(alpha = 0.70f), fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun SkinPill(skinId: ClusterSkinId, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colors
    Surface(
        modifier = modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.primary.copy(alpha = 0.16f) else colors.background.copy(alpha = 0.55f),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.onSurface.copy(alpha = 0.18f)),
        elevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(skinId.label, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (selected) Text("ATIVA", color = colors.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun OptionPill(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colors
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(DashboardShapes.ButtonShape)
            .background(if (selected) colors.primary else colors.background.copy(alpha = 0.65f))
            .border(1.dp, if (selected) colors.primary else colors.onSurface.copy(alpha = 0.18f), DashboardShapes.ButtonShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) colors.onPrimary else colors.onSurface,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CompactChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.primary else Color.Transparent)
            .border(1.dp, if (selected) colors.primary else colors.onSurface.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(label, color = if (selected) colors.onPrimary else colors.onSurface, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SafeSlider(label: String, valueDp: Int, maxDp: Int, onValueChange: (Int) -> Unit) {
    val colors = MaterialTheme.colors
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text("$valueDp dp", color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = valueDp.toFloat(),
            onValueChange = { onValueChange(it.roundToInt()) },
            valueRange = 0f..maxDp.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = colors.primary,
                activeTrackColor = colors.primary,
                inactiveTrackColor = colors.onSurface.copy(alpha = 0.18f),
            ),
        )
    }
}
