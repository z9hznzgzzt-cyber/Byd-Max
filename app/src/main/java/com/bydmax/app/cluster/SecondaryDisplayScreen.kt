package com.bydmax.app.cluster

import android.os.SystemClock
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.cluster.ui.ClusterSkinHost
import com.bydmax.app.ui.theme.DashboardShapes
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Tela dedicada "Display Secundário" em Kotlin + Jetpack Compose (reutilizando `ui/theme/`),
 * organizada em 4 cards limpos:
 * 1. Status & Ações (ClusterMountStep, resolução/DPI, daemon, montar e Restaurar painel BYD 18 → 0)
 * 2. Aparência & Skins (prévia responsiva, 4 skins, tema, cores, Tela Central, Trip A/B, Kart e volante)
 * 3. Projeção & Calibração (Perfil 8.8" (29), ClusterHostActivity, barras duplicadas, grade, Safe Area, sonda)
 * 4. Log ao Vivo (`ClusterDiagnosticLog` com Copiar e Limpar)
 */
@Composable
fun SecondaryDisplayScreen(
    daemonSnapshot: ClusterDaemonSnapshot,
    mountState: ClusterMountState,
    config: ClusterAppearanceConfig,
    telemetry: ClusterTelemetryState,
    kartState: ClusterKartState,
    displayInfo: SecondaryDisplayInfo,
    presentationShowing: Boolean,
    steeringEvents: List<SteeringProbeEvent>,
    diagnosticLogs: List<String>,
    onBack: () -> Unit,
    onStartDaemon: () -> Unit,
    onStopDaemon: () -> Unit,
    onSelectWakeSequence: (ClusterWakeSequence) -> Unit = {},
    onMountCluster: (ClusterMode) -> Unit,
    onRestorePanelByd: () -> Unit,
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
    onSelectCalibrationGrid: (CalibrationGridMode) -> Unit,
    onUpdateSafeArea: (SafeAreaInsetsDp) -> Unit,
    onResetSafeArea: () -> Unit,
    onApplyDefaultBydSafeArea: () -> Unit,
    onToggleHideDuplicateBars: (Boolean) -> Unit,
    onToggleProfile29: (Boolean) -> Unit,
    onToggleActivityHost: (Boolean) -> Unit,
    onToggleWheelPageControl: (Boolean) -> Unit,
    onToggleSteeringProbe: (Boolean) -> Unit,
    onClearSteeringEvents: () -> Unit,
    onCopyCalibrationSummary: (String) -> Unit,
    onCopyDiagnosticLog: (String) -> Unit,
    onClearDiagnosticLog: () -> Unit,
) {
    val colors = MaterialTheme.colors
    val context = LocalContext.current
    val mutedColor = colors.onSurface.copy(alpha = 0.72f)
    val availablePages = telemetry.availableCenterPages()
    var previewModeOverride by remember { mutableStateOf<ClusterDisplayMode?>(null) }
    var copiedSummary by remember { mutableStateOf(false) }
    var copiedLog by remember { mutableStateOf(false) }

    val activeDisplayMode = ClusterDisplayMode.fromClusterMode(daemonSnapshot.currentMode)
    val effectivePreviewMode = if (presentationShowing) activeDisplayMode else (previewModeOverride ?: activeDisplayMode)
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

    val needsBroadcastListener = config.steeringProbeEnabled || config.wheelPageControlEnabled
    DisposableEffect(context, needsBroadcastListener, config.steeringProbeEnabled, config.wheelPageControlEnabled) {
        SteeringProbeManager.setBroadcastListening(context, needsBroadcastListener)
        onDispose {
            if (!config.wheelPageControlEnabled) {
                SteeringProbeManager.setBroadcastListening(context, false)
            }
        }
    }

    val isDaemonActive = daemonSnapshot.status == ClusterDaemonStatus.ACTIVE
    val isDaemonStarting = daemonSnapshot.status == ClusterDaemonStatus.STARTING
    val startDaemonBlocked = isDaemonActive || isDaemonStarting ||
        daemonSnapshot.blockedByMotion || daemonSnapshot.blockedBySimulation
    val mountAllowed = isDaemonActive && !daemonSnapshot.blockedByMotion && !daemonSnapshot.blockedBySimulation

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
            .testTag("secondary_display_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Cabeçalho da tela
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Display Secundário",
                    color = colors.onBackground,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (displayInfo.available) displayInfo.summary() else "Cluster · Skins · Calibração · Diagnóstico",
                    color = mutedColor,
                    fontSize = 13.sp,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            OutlinedButton(
                onClick = onBack,
                shape = DashboardShapes.ButtonShape,
                border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
            ) {
                Text("Voltar", color = colors.onSurface)
            }
        }

        // ─────────────────────────────────────────────────────────────────────
        // CARD 1 — Status & Ações
        // ─────────────────────────────────────────────────────────────────────
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("secondary_display_card_status"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "1. Status & Ações",
                            color = colors.onSurface,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Daemon uid 2000 · ${daemonSnapshot.status.label} · Watchdog 3 s",
                            color = mutedColor,
                            fontSize = 12.sp,
                        )
                    }
                    StepBadge(mountState.step, colors.primary, colors.secondary, mutedColor)
                }

                InfoLine("Estado da montagem", "${mountState.step.label} (${mountState.elapsedMs} ms)", mutedColor)
                InfoLine("Display detectado", displayInfo.summary(), mutedColor)
                InfoLine(
                    "AutoContainer",
                    when {
                        !isDaemonActive -> "Inicie o daemon para verificar"
                        daemonSnapshot.autoContainerAvailable -> "Disponível"
                        else -> "Indisponível neste veículo (modo somente diagnóstico)"
                    },
                    mutedColor,
                )

                if (isDaemonActive && !daemonSnapshot.autoContainerAvailable) {
                    Text(
                        text = "Este veículo não expõe o serviço AutoContainer. Nenhuma alteração de display será aplicada.",
                        color = colors.secondary,
                        fontSize = 12.sp,
                    )
                }
                if (mountState.step == ClusterMountStep.STEP_99_ABORTED_ERROR && !mountState.errorMessage.isNullOrBlank()) {
                    Text(
                        text = "Falha em ${mountState.failedStepId?.name ?: "?"} (rc=${mountState.lastBinderReturnCode ?: "—"}): ${mountState.errorMessage}",
                        color = colors.secondary,
                        fontSize = 12.sp,
                    )
                }
                if (!daemonSnapshot.lastError.isNullOrBlank()) {
                    Text(text = "Daemon: ${daemonSnapshot.lastError}", color = colors.secondary, fontSize = 12.sp)
                }

                // Controles do Daemon (Iniciar / Parar)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onStartDaemon,
                        enabled = !startDaemonBlocked,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("cluster_start_daemon_button"),
                        shape = DashboardShapes.ButtonShape,
                        colors = ButtonDefaults.buttonColors(
                            backgroundColor = colors.primary,
                            contentColor = colors.onPrimary,
                        ),
                    ) {
                        Text(if (isDaemonStarting) "Iniciando…" else "Iniciar Daemon", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onStopDaemon,
                        enabled = isDaemonActive || isDaemonStarting,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("cluster_stop_daemon_button"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
                    ) {
                        Text("Parar Daemon", color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Seletor compacto de sequência de abertura (whitelist {16, 17, 18, 0, 29})
                Text(
                    text = "Sequência de abertura (STEP_03)",
                    color = mutedColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                val wakeRow1 = ClusterWakeSequence.entries.take(2)
                val wakeRow2 = ClusterWakeSequence.entries.drop(2)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    wakeRow1.forEach { seq ->
                        OptionPill(
                            label = seq.label,
                            selected = config.wakeSequence == seq,
                            onClick = { onSelectWakeSequence(seq) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    wakeRow2.forEach { seq ->
                        OptionPill(
                            label = seq.label,
                            selected = config.wakeSequence == seq,
                            onClick = { onSelectWakeSequence(seq) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Botões de montagem (Modo 16 / Modo 17)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { onMountCluster(ClusterMode.FULLSCREEN) },
                        enabled = mountAllowed,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("cluster_mode_16_button"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.5f)),
                    ) {
                        Text("Montar Tela Cheia (16)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { onMountCluster(ClusterMode.SPLIT_SCREEN) },
                        enabled = mountAllowed,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("cluster_mode_17_button"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.5f)),
                    ) {
                        Text("Montar Meia Tela (17)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Botão de segurança SEMPRE visível e clicável
                Button(
                    onClick = onRestorePanelByd,
                    enabled = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("cluster_always_restore_byd_button"),
                    shape = DashboardShapes.ButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = Color(0xFF2E7D32),
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Restaurar painel BYD (18 → 0)", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // ─────────────────────────────────────────────────────────────────────
        // CARD 2 — Aparência & Skins (hot-swap ao vivo)
        // ─────────────────────────────────────────────────────────────────────
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("secondary_display_card_appearance"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("2. Aparência & Skins", color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text("Hot-swap ao vivo sem reiniciar o daemon", color = mutedColor, fontSize = 12.sp)
                    }
                    if (!presentationShowing) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CompactChip("Modo 16", effectivePreviewMode == ClusterDisplayMode.FULL_16) {
                                previewModeOverride = ClusterDisplayMode.FULL_16
                            }
                            CompactChip("Modo 17", effectivePreviewMode == ClusterDisplayMode.HALF_17) {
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

                // Tela Central + Auto-ciclo + Trip A/B + Volante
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

                ToggleRow(
                    title = "Trocar Tela Central pelo Volante (Prev/Next)",
                    subtitle = "Usa botões Anterior/Próxima (88/87) com debounce 250 ms",
                    checked = config.wheelPageControlEnabled,
                    onCheckedChange = onToggleWheelPageControl,
                    tag = "cluster_wheel_page_control_switch",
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
            }
        }

        // ─────────────────────────────────────────────────────────────────────
        // CARD 3 — Projeção & Calibração
        // ─────────────────────────────────────────────────────────────────────
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("secondary_display_card_calibration"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("3. Projeção & Calibração", color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Bold)

                ToggleRow(
                    title = "Ocultar barras duplicadas (BYD Max)",
                    subtitle = "Evita duplicar relógio/marcha e bateria/combustível sobre o overlay da BYD",
                    checked = config.hideNativeDuplicateBars,
                    onCheckedChange = onToggleHideDuplicateBars,
                    tag = "cluster_hide_duplicate_bars_switch",
                )
                ToggleRow(
                    title = "Perfil 8.8\" (29)",
                    subtitle = "Opt-in: envia 29 → ~1,08 s → 16 (ou 29 → 16 → 17); restaura com 18 → 0",
                    checked = config.enableProfile29,
                    onCheckedChange = onToggleProfile29,
                    tag = "cluster_profile_29_switch",
                )
                ToggleRow(
                    title = "ClusterHostActivity no display do cluster",
                    subtitle = "Opt-in: lança Activity dedicada (0x18008000) direto no displayId resolvido",
                    checked = config.activityHostEnabled,
                    onCheckedChange = onToggleActivityHost,
                    tag = "cluster_activity_host_switch",
                )

                Text("Grade de Calibração (${config.safeAreaInsetsDp.compactLabel()})", color = mutedColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CalibrationGridMode.entries.forEach { m ->
                        OptionPill(m.label, config.calibrationGridMode == m, { onSelectCalibrationGrid(m) }, Modifier.weight(1f))
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onApplyDefaultBydSafeArea, modifier = Modifier.weight(1f).height(38.dp), shape = DashboardShapes.ButtonShape) {
                        Text("Barras BYD (60/70)", color = colors.onSurface, fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = onResetSafeArea, modifier = Modifier.weight(1f).height(38.dp), shape = DashboardShapes.ButtonShape) {
                        Text("Fullscreen (0 dp)", color = colors.onSurface, fontSize = 12.sp)
                    }
                }

                val safe = config.safeAreaInsetsDp
                SafeSlider("Topo", safe.top, SafeAreaInsetsDp.MAX_VERTICAL_DP) { onUpdateSafeArea(safe.copy(top = it)) }
                SafeSlider("Base", safe.bottom, SafeAreaInsetsDp.MAX_VERTICAL_DP) { onUpdateSafeArea(safe.copy(bottom = it)) }
                SafeSlider("Esquerda", safe.left, SafeAreaInsetsDp.MAX_HORIZONTAL_DP) { onUpdateSafeArea(safe.copy(left = it)) }
                SafeSlider("Direita", safe.right, SafeAreaInsetsDp.MAX_HORIZONTAL_DP) { onUpdateSafeArea(safe.copy(right = it)) }

                ToggleRow(
                    title = "Sonda de Botões do Volante (opt-in)",
                    subtitle = "Registra KeyEvents e broadcasts recebidos pelo Android",
                    checked = config.steeringProbeEnabled,
                    onCheckedChange = onToggleSteeringProbe,
                    tag = "cluster_steering_probe_switch",
                )

                if (config.steeringProbeEnabled) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = colors.background.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.12f)),
                        elevation = 0.dp,
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Eventos (${steeringEvents.size})", color = mutedColor, fontSize = 12.sp)
                                Text("Limpar", color = colors.primary, fontSize = 12.sp, modifier = Modifier.clickable { onClearSteeringEvents() })
                            }
                            if (steeringEvents.isEmpty()) {
                                Text("Aguardando botões do volante…", color = mutedColor, fontSize = 11.sp)
                            } else {
                                steeringEvents.take(5).forEach { ev ->
                                    Text("${ev.timestampLabel} [${ev.source}] ${ev.detail}", color = colors.onSurface, fontSize = 11.sp, maxLines = 2)
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        onCopyCalibrationSummary(config.formatCalibrationSummary(effectivePreviewMode, displayInfo))
                        copiedSummary = true
                    },
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = DashboardShapes.ButtonShape,
                    colors = ButtonDefaults.buttonColors(colors.primary, colors.onPrimary),
                ) {
                    Text(if (copiedSummary) "Resumo copiado" else "Copiar resumo de calibração", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // ─────────────────────────────────────────────────────────────────────
        // CARD 4 — Log ao Vivo (`ClusterDiagnosticLog`)
        // ─────────────────────────────────────────────────────────────────────
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("secondary_display_card_log"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("4. Log ao Vivo (ClusterDiagnosticLog)", color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text("Tag Logcat: ${ClusterDiagnosticLog.LOG_TAG} · ${diagnosticLogs.size} entradas", color = mutedColor, fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                onCopyDiagnosticLog(diagnosticLogs.joinToString("\n"))
                                copiedLog = true
                            },
                            shape = DashboardShapes.ButtonShape,
                        ) { Text(if (copiedLog) "Copiado" else "Copiar", color = colors.onSurface, fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = {
                                onClearDiagnosticLog()
                                copiedLog = false
                            },
                            shape = DashboardShapes.ButtonShape,
                        ) { Text("Limpar", color = colors.onSurface, fontSize = 12.sp) }
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = colors.background.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.14f)),
                    elevation = 0.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (diagnosticLogs.isEmpty()) {
                            Text(
                                text = "Nenhum passo registrado ainda. Inicie o daemon ou execute uma montagem para acompanhar [STEP_XX], dtMs e retornos Binder.",
                                color = mutedColor,
                                fontSize = 12.sp,
                            )
                        } else {
                            diagnosticLogs.takeLast(20).reversed().forEach { line ->
                                Text(
                                    text = line,
                                    color = colors.onSurface,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepBadge(step: ClusterMountStep, primary: Color, secondary: Color, muted: Color) {
    val color = when (step) {
        ClusterMountStep.CLUSTER_ACTIVE -> Color(0xFF2ECC71)
        ClusterMountStep.STEP_99_ABORTED_ERROR -> secondary
        ClusterMountStep.CLUSTER_IDLE -> muted
        else -> primary
    }
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.18f), DashboardShapes.ButtonShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(text = step.label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun InfoLine(label: String, value: String, mutedColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = mutedColor, fontSize = 13.sp)
        Spacer(modifier = Modifier.width(12.dp))
        Text(value, color = MaterialTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ToggleRow(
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
