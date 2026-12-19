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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.cluster.ui.ClusterSkinHost
import com.bydmax.app.ui.theme.DashboardShapes
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Painel completo em Kotlin + Jetpack Compose para seleção de skins do cluster, tema, estilo de cor,
 * controle da Tela Central, cronômetro Kart, Grade de Calibração, Safe Area e Sonda do Volante.
 *
 * Todas as alterações propagam em tempo real via `StateFlow` sem reiniciar o daemon `app_process64`.
 */
@Composable
fun ClusterSkinsControlPanel(
    config: ClusterAppearanceConfig,
    telemetry: ClusterTelemetryState,
    kartState: ClusterKartState,
    activeDisplayMode: ClusterDisplayMode,
    displayInfo: SecondaryDisplayInfo,
    presentationShowing: Boolean,
    steeringEvents: List<SteeringProbeEvent>,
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
    onApplyDefaultBydSafeArea: () -> Unit = { onUpdateSafeArea(SafeAreaInsetsDp.DEFAULT) },
    onRestorePanelByd: () -> Unit = {},
    onToggleSteeringProbe: (Boolean) -> Unit,
    onToggleHideDuplicateBars: (Boolean) -> Unit = {},
    onToggleProfile29: (Boolean) -> Unit = {},
    onToggleActivityHost: (Boolean) -> Unit = {},
    onToggleWheelPageControl: (Boolean) -> Unit = {},
    onClearSteeringEvents: () -> Unit,
    onCopyCalibrationSummary: (String) -> Unit,
) {
    val colors = MaterialTheme.colors
    val context = LocalContext.current
    val mutedColor = colors.onSurface.copy(alpha = 0.72f)
    val availablePages = telemetry.availableCenterPages()
    var previewModeOverride by remember { mutableStateOf<ClusterDisplayMode?>(null) }
    var copiedNotice by remember { mutableStateOf(false) }

    // Ticker reativo do cronômetro Modo Kart (~25 fps) enquanto estiver rodando
    LaunchedEffect(kartState.lapRunning) {
        while (kartState.lapRunning) {
            ClusterKartEngine.shared.tick(SystemClock.elapsedRealtime())
            delay(40L)
        }
    }

    // Mantém o receiver ativo enquanto a sonda ou o controle pelo volante estiverem ligados e garante cleanup.
    val needsBroadcastListener = config.steeringProbeEnabled || config.wheelPageControlEnabled
    DisposableEffect(context, needsBroadcastListener, config.steeringProbeEnabled, config.wheelPageControlEnabled) {
        SteeringProbeManager.setBroadcastListening(context, needsBroadcastListener)
        onDispose {
            if (!config.wheelPageControlEnabled) {
                SteeringProbeManager.setBroadcastListening(context, false)
            }
        }
    }

    val effectivePreviewMode = if (presentationShowing) activeDisplayMode else (previewModeOverride ?: activeDisplayMode)
    val previewAspect = if (displayInfo.width != null && displayInfo.height != null && displayInfo.height > 0) {
        (displayInfo.width.toFloat() / displayInfo.height.toFloat()).coerceIn(1.6f, 2.8f)
    } else {
        16f / 9f
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Botão de segurança SEMPRE visível e clicável: Restaurar painel BYD (18 → 0)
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
            Text(
                text = "Restaurar painel BYD (18 → 0)",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // 1. Card Principal: Prévia ao Vivo + Toggle Barras Duplicadas + Seletor Visual de Skins + Tema & Cores
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("cluster_skins_panel"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Skins do Cluster",
                            color = colors.onSurface,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (displayInfo.available) {
                                displayInfo.summary()
                            } else {
                                "Prévia responsiva (640×240 / 640×360 dp) · hot-swap sem reiniciar daemon"
                            },
                            color = mutedColor,
                            fontSize = 12.sp,
                        )
                    }
                    if (!presentationShowing) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniToggleChip(
                                label = "16",
                                selected = effectivePreviewMode == ClusterDisplayMode.FULL_16,
                                onClick = { previewModeOverride = ClusterDisplayMode.FULL_16 },
                            )
                            MiniToggleChip(
                                label = "17",
                                selected = effectivePreviewMode == ClusterDisplayMode.HALF_17,
                                onClick = { previewModeOverride = ClusterDisplayMode.HALF_17 },
                            )
                        }
                    }
                }

                // Prévia fiel do ClusterSkinHost (aspect dinâmico do display detectado)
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

                // Toggle visível e de acesso rápido: Ocultar barras duplicadas (BYD Max)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.background.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.28f)),
                    elevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Ocultar barras duplicadas (BYD Max)",
                                color = colors.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Oculta topo (relógio/marcha) e base (bateria/combustível) próprios quando o overlay BYD já está visível",
                                color = mutedColor,
                                fontSize = 11.sp,
                            )
                        }
                        Switch(
                            checked = config.hideNativeDuplicateBars,
                            onCheckedChange = onToggleHideDuplicateBars,
                            modifier = Modifier.testTag("cluster_hide_duplicate_bars_switch"),
                        )
                    }
                }

                // Seletor visual de 4 skins (2×2 com mini-prévia e estado ativo)
                Text(
                    text = "Skin ativa",
                    color = mutedColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SkinSelectorCard(
                            skinId = ClusterSkinId.MINIMAL,
                            subtitle = "Velocímetro topo · barra potência",
                            selected = config.skinId == ClusterSkinId.MINIMAL,
                            onClick = { onSelectSkin(ClusterSkinId.MINIMAL) },
                            modifier = Modifier.weight(1f),
                        )
                        SkinSelectorCard(
                            skinId = ClusterSkinId.SPORT,
                            subtitle = "Dois arcos · RPM ICE",
                            selected = config.skinId == ClusterSkinId.SPORT,
                            onClick = { onSelectSkin(ClusterSkinId.SPORT) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SkinSelectorCard(
                            skinId = ClusterSkinId.TELEMETRY,
                            subtitle = "3 blocos · lista de Sistema",
                            selected = config.skinId == ClusterSkinId.TELEMETRY,
                            onClick = { onSelectSkin(ClusterSkinId.TELEMETRY) },
                            modifier = Modifier.weight(1f),
                        )
                        SkinSelectorCard(
                            skinId = ClusterSkinId.KART,
                            subtitle = "Shift-lights · Força G · 0–100",
                            selected = config.skinId == ClusterSkinId.KART,
                            onClick = { onSelectSkin(ClusterSkinId.KART) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Seletor de Tema
                Text("Tema do cluster", color = mutedColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ClusterThemeMode.entries.forEach { mode ->
                        SelectablePill(
                            label = mode.label,
                            selected = config.themeMode == mode,
                            onClick = { onSelectTheme(mode) },
                            tag = "cluster_theme_${mode.id}",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Seletor de Estilo de Cores
                Text("Estilo de cores", color = mutedColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ClusterColorStyle.entries.forEach { style ->
                        SelectablePill(
                            label = style.label,
                            selected = config.colorStyle == style,
                            onClick = { onSelectColorStyle(style) },
                            tag = "cluster_color_${style.id}",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // 2. Card Controle da Tela Central + Trip A/B + Cronômetro Kart
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("cluster_center_control_panel"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Tela Central & Viagem",
                    color = colors.onSurface,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )

                // Botões Anterior / Próxima
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { onStepCenterPage(-1) },
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("cluster_center_prev"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
                    ) {
                        Text("← Anterior", color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { onStepCenterPage(+1) },
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("cluster_center_next"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
                    ) {
                        Text("Próxima →", color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Chips diretos das páginas disponíveis (TPMS omitido automaticamente quando ausente)
                val firstRow = availablePages.take(3)
                val secondRow = availablePages.drop(3)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    firstRow.forEach { page ->
                        SelectablePill(
                            label = page.label,
                            selected = config.centerPage == page,
                            onClick = { onSelectCenterPage(page) },
                            tag = "cluster_page_${page.id}",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (secondRow.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        secondRow.forEach { page ->
                            SelectablePill(
                                label = page.label,
                                selected = config.centerPage == page,
                                onClick = { onSelectCenterPage(page) },
                                tag = "cluster_page_${page.id}",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // Rotação automática (Off / 8s / 15s)
                Text("Rotação automática", color = mutedColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ClusterAppearanceConfig.ALLOWED_AUTO_CYCLE_SEC.forEach { sec ->
                        SelectablePill(
                            label = if (sec == 0) "Off" else "${sec}s",
                            selected = config.centerAutoCycleSec == sec,
                            onClick = { onSelectAutoCycleSec(sec) },
                            tag = "cluster_cycle_$sec",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Reset Trip A / Trip B
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onResetTripA,
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .testTag("cluster_reset_trip_a"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.22f)),
                    ) {
                        Text("Zerar Trip A", color = colors.onSurface, fontSize = 13.sp)
                    }
                    OutlinedButton(
                        onClick = onResetTripB,
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .testTag("cluster_reset_trip_b"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.22f)),
                    ) {
                        Text("Zerar Trip B", color = colors.onSurface, fontSize = 13.sp)
                    }
                }

                // Toggle Trocar Tela Central pelo Volante (Prev/Next)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Trocar Tela Central pelo Volante (Prev/Next)",
                            color = colors.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Usa os botões Anterior/Próxima do volante (KEYCODE_MEDIA_PREVIOUS/NEXT) com debounce 250 ms",
                            color = mutedColor,
                            fontSize = 11.sp,
                        )
                    }
                    Switch(
                        checked = config.wheelPageControlEnabled,
                        onCheckedChange = onToggleWheelPageControl,
                        modifier = Modifier.testTag("cluster_wheel_page_control_switch"),
                    )
                }

                // Controles do cronômetro Kart quando KART estiver ativo
                if (config.skinId == ClusterSkinId.KART) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Cronômetro Modo Kart · ${kartState.formatLapTime()} (${kartState.phase.label})",
                        color = colors.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onKartToggleLap,
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .testTag("cluster_kart_start_pause"),
                            shape = DashboardShapes.ButtonShape,
                            colors = ButtonDefaults.buttonColors(
                                backgroundColor = colors.primary,
                                contentColor = colors.onPrimary,
                            ),
                        ) {
                            Text(if (kartState.lapRunning) "Pausar" else "Iniciar", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = onKartRecordLap,
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .testTag("cluster_kart_lap"),
                            shape = DashboardShapes.ButtonShape,
                            border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.45f)),
                        ) {
                            Text("Volta", color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = onKartReset,
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .testTag("cluster_kart_reset"),
                            shape = DashboardShapes.ButtonShape,
                            border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
                        ) {
                            Text("Zerar", color = colors.onSurface, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        // 3. Card Calibração: Grade, Safe Area, Sonda de Botões do Volante e Copiar Resumo
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("cluster_calibration_panel"),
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
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Calibração & Safe Area",
                            color = colors.onSurface,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Malha 20/40 dp · A1..H4 · Safe Area (${config.safeAreaInsetsDp.compactLabel()})",
                            color = mutedColor,
                            fontSize = 12.sp,
                        )
                    }
                }

                // Presets rápidos de Safe Area: Barras BYD (60/70) vs Fullscreen (0 dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onApplyDefaultBydSafeArea,
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .testTag("cluster_safe_area_byd_preset"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.45f)),
                    ) {
                        Text("Barras BYD (60/70)", color = colors.onSurface, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = onResetSafeArea,
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .testTag("cluster_safe_area_reset"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
                    ) {
                        Text("Fullscreen (0 dp)", color = colors.onSurface, fontSize = 12.sp)
                    }
                }

                // Seletor da Grade
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CalibrationGridMode.entries.forEach { mode ->
                        SelectablePill(
                            label = mode.label,
                            selected = config.calibrationGridMode == mode,
                            onClick = { onSelectCalibrationGrid(mode) },
                            tag = "cluster_grid_${mode.id}",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Sliders de Safe Area (Topo, Base, Esquerda, Direita)
                val safe = config.safeAreaInsetsDp
                SafeAreaSliderRow(
                    label = "Topo",
                    valueDp = safe.top,
                    maxDp = SafeAreaInsetsDp.MAX_VERTICAL_DP,
                    onValueChange = { onUpdateSafeArea(safe.copy(top = it)) },
                )
                SafeAreaSliderRow(
                    label = "Base",
                    valueDp = safe.bottom,
                    maxDp = SafeAreaInsetsDp.MAX_VERTICAL_DP,
                    onValueChange = { onUpdateSafeArea(safe.copy(bottom = it)) },
                )
                SafeAreaSliderRow(
                    label = "Esquerda",
                    valueDp = safe.left,
                    maxDp = SafeAreaInsetsDp.MAX_HORIZONTAL_DP,
                    onValueChange = { onUpdateSafeArea(safe.copy(left = it)) },
                )
                SafeAreaSliderRow(
                    label = "Direita",
                    valueDp = safe.right,
                    maxDp = SafeAreaInsetsDp.MAX_HORIZONTAL_DP,
                    onValueChange = { onUpdateSafeArea(safe.copy(right = it)) },
                )

                // Perfil experimental 8.8" (29)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Perfil 8.8\" (29)",
                            color = colors.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Experimental opt-in: envia 29 → ~1,08 s → 16 (ou 29 → 16 → 17) e restaura com 18 → 0",
                            color = mutedColor,
                            fontSize = 11.sp,
                        )
                    }
                    Switch(
                        checked = config.enableProfile29,
                        onCheckedChange = onToggleProfile29,
                        modifier = Modifier.testTag("cluster_profile_29_switch"),
                    )
                }

                // Modo experimental opt-in: Activity no display do cluster
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Activity no display do cluster",
                            color = colors.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Experimental opt-in: lança Activity dedicada (am start --display <id> -f 0x18008000) via uid 2000",
                            color = mutedColor,
                            fontSize = 11.sp,
                        )
                    }
                    Switch(
                        checked = config.activityHostEnabled,
                        onCheckedChange = onToggleActivityHost,
                        modifier = Modifier.testTag("cluster_activity_host_switch"),
                    )
                }

                // Sonda de Botões do Volante (opt-in)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Sonda de Botões do Volante (opt-in)",
                            color = colors.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Registra KeyEvents e broadcasts recebidos pelo Android para diagnóstico",
                            color = mutedColor,
                            fontSize = 11.sp,
                        )
                    }
                    Switch(
                        checked = config.steeringProbeEnabled,
                        onCheckedChange = onToggleSteeringProbe,
                        modifier = Modifier.testTag("cluster_steering_probe_switch"),
                    )
                }

                if (config.steeringProbeEnabled) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = colors.background.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.12f)),
                        elevation = 0.dp,
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Últimos eventos (${steeringEvents.size})",
                                    color = mutedColor,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Limpar",
                                    color = colors.primary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable { onClearSteeringEvents() },
                                )
                            }
                            if (steeringEvents.isEmpty()) {
                                Text(
                                    text = "Aguardando pressionamento de botões do volante…",
                                    color = mutedColor,
                                    fontSize = 12.sp,
                                )
                            } else {
                                steeringEvents.take(6).forEach { ev ->
                                    Text(
                                        text = "${ev.timestampLabel} [${ev.source}] ${ev.detail}",
                                        color = colors.onSurface,
                                        fontSize = 11.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                // Botão Copiar resumo de calibração
                Button(
                    onClick = {
                        val summary = config.formatCalibrationSummary(effectivePreviewMode, displayInfo)
                        onCopyCalibrationSummary(summary)
                        copiedNotice = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .testTag("cluster_copy_calibration_button"),
                    shape = DashboardShapes.ButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = colors.primary,
                        contentColor = colors.onPrimary,
                    ),
                ) {
                    Text(
                        text = if (copiedNotice) "Resumo copiado para a área de transferência" else "Copiar resumo de calibração",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun SkinSelectorCard(
    skinId: ClusterSkinId,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colors
    val borderColor = if (selected) colors.primary else colors.onSurface.copy(alpha = 0.16f)
    val bgColor = if (selected) colors.primary.copy(alpha = 0.14f) else colors.background.copy(alpha = 0.5f)
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("cluster_skin_card_${skinId.id}"),
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        elevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = skinId.label,
                    color = colors.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                if (selected) {
                    Text(
                        text = "ATIVA",
                        color = colors.primary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Text(
                text = subtitle,
                color = colors.onSurface.copy(alpha = 0.70f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SelectablePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colors
    val bg = if (selected) colors.primary else colors.background.copy(alpha = 0.65f)
    val fg = if (selected) colors.onPrimary else colors.onSurface
    val border = if (selected) colors.primary else colors.onSurface.copy(alpha = 0.18f)
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(DashboardShapes.ButtonShape)
            .background(bg)
            .border(1.dp, border, DashboardShapes.ButtonShape)
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MiniToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.primary else Color.Transparent)
            .border(1.dp, if (selected) colors.primary else colors.onSurface.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = "Modo $label",
            color = if (selected) colors.onPrimary else colors.onSurface,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun SafeAreaSliderRow(
    label: String,
    valueDp: Int,
    maxDp: Int,
    onValueChange: (Int) -> Unit,
) {
    val colors = MaterialTheme.colors
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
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
