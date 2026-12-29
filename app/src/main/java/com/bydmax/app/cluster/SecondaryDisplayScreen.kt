package com.bydmax.app.cluster

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bydmax.app.cluster.engine.ClusterEngineState
import com.bydmax.app.cluster.engine.ClusterMode as EngineClusterMode
import com.bydmax.app.cluster.engine.ClusterRccInstaller
import com.bydmax.app.cluster.ui.ClusterSemanticColors
import com.bydmax.app.ui.theme.BydCentralPreviews
import com.bydmax.app.ui.theme.DashboardTheme

/** Mostradores exibidos na UI (`Clássico Digital` removido do seletor). */
val VISIBLE_CLUSTER_SKINS: List<ClusterSkinId> = listOf(
    ClusterSkinId.MINIMAL,
    ClusterSkinId.DUAL,
    ClusterSkinId.CARPLAY_FULL,
    ClusterSkinId.CARPLAY_HYBRID,
)

/**
 * Ordena os temas do Cluster garantindo que o tema ativo apareça sempre em primeiro lugar,
 * preservando a ordem relativa dos demais temas.
 */
fun orderClusterSkinsWithActiveFirst(
    activeSkin: ClusterSkinId,
    allSkins: List<ClusterSkinId> = VISIBLE_CLUSTER_SKINS,
): List<ClusterSkinId> {
    if (activeSkin !in allSkins) return allSkins
    return listOf(activeSkin) + allSkins.filter { it != activeSkin }
}

private const val MODE_EXPLANATION_TEXT =
    "Mantenha a interface BYD no modo Meia Tela, o modo Tela Cheia substitui totalmente pela interface personalizada."

/**
 * Tela principal simplificada de controle do Cluster (`UI_SPEC.md`):
 * 1. Ações principais: Iniciar Cluster (primário) + Parar Cluster (secundário) lado a lado (`>= 56 dp`).
 * 2. Modo de exibição: Segmented Control exclusivo (Tela Cheia | Meia Tela) + texto explicativo curto.
 * 3. Temas: cartões quadrados horizontais com prévia visual, tema ativo sempre primeiro com borda e check verde.
 * 4. Seção recolhida `Avançado` (fechada por padrão) contendo controles técnicos, calibração, safe area, `.rcc` e diagnóstico.
 */
@Composable
fun SecondaryDisplayScreen(
    state: ClusterEngineState,
    selectedMode: EngineClusterMode,
    appearanceConfig: ClusterAppearanceConfig,
    effectiveThemeMode: ClusterThemeMode = appearanceConfig.themeMode,
    onBack: () -> Unit,
    onStartCluster: () -> Unit,
    onStopCluster: () -> Unit,
    onSelectMode: (EngineClusterMode) -> Unit,
    onSelectSkin: (ClusterSkinId) -> Unit,
    onSelectThemeMode: (ClusterThemeMode) -> Unit = {},
    onSelectColorStyle: (ClusterColorStyle) -> Unit = {},
    onSetMinimalHideBottomBar: (Boolean) -> Unit = {},
    onToggleHybridEnabledPage: (HybridCardPage) -> Unit = {},
    onToggleDualEnabledPage: (DualCardPage) -> Unit = {},
    onSetDualCompactMode: (Boolean) -> Unit = {},
    onSelectHybridGraphMetric: (HybridGraphMetric) -> Unit = {},
    onToggleHybridCustomMetric: (HybridCustomMetric) -> Unit = {},
    onSetWheelPageControlEnabled: (Boolean) -> Unit = {},
    onSelectCenterPage: (ClusterCenterPage) -> Unit = {},
    onSelectAutoCycleSec: (Int) -> Unit = {},
    onSelectCalibrationGrid: (CalibrationGridMode) -> Unit = {},
    onUpdateSafeArea: (SafeAreaInsetsDp) -> Unit = {},
    onRestoreOriginal: () -> Unit = {},
    onQueryRccStatus: () -> Unit = {},
    onInstallRcc: (fileName: String) -> Unit = {},
    onRollbackRccOem: (installOemRccIfPresent: Boolean) -> Unit = {},
    initialAdvancedExpanded: Boolean = false,
) {
    val isDark = !MaterialTheme.colors.isLight
    val canvasBg = if (isDark) ClusterSemanticColors.DarkBackground else Color(0xFFF2F4F7)
    val cardBg = if (isDark) Color(0xFF12161C) else ClusterSemanticColors.LightBackground
    val subtleBg = if (isDark) Color(0xFF1E232B) else Color(0xFFD8DEE6)
    val textPrimary = if (isDark) Color(0xFFF3F4F6) else ClusterSemanticColors.LightTextPrimary
    val textSecondary = if (isDark) ClusterSemanticColors.DarkTextSecondary else ClusterSemanticColors.LightTextSecondary
    val dividerColor = if (isDark) ClusterSemanticColors.DarkDivider else ClusterSemanticColors.LightDivider

    var advancedExpanded by remember { mutableStateOf(initialAdvancedExpanded) }
    var showRestoreConfirm by remember { mutableStateOf(false) }
    var showInstallConfirm by remember { mutableStateOf(false) }
    var showRollbackConfirm by remember { mutableStateOf(false) }
    var selectedRccFile by remember { mutableStateOf<String?>(null) }
    var customizingSkin by remember { mutableStateOf<ClusterSkinId?>(null) }

    val availableRccFiles = state.rccCandidates
    val effectiveRccFile = when {
        selectedRccFile != null && (availableRccFiles.isEmpty() || selectedRccFile in availableRccFiles) -> selectedRccFile!!
        availableRccFiles.isNotEmpty() -> availableRccFiles.firstOrNull { it.contains("BYDMax07", ignoreCase = true) }
            ?: availableRccFiles.firstOrNull { it.contains("BYDMax", ignoreCase = true) }
            ?: availableRccFiles.first()
        else -> ClusterRccInstaller.DEFAULT_BYDMAX_RCC_NAME
    }
    val effectiveRccShortLabel = effectiveRccFile.substringAfterLast("_Translate_", effectiveRccFile)

    val orderedSkins = remember(appearanceConfig.skinId) {
        orderClusterSkinsWithActiveFirst(appearanceConfig.skinId)
    }

    customizingSkin?.let { skinToEdit ->
        Dialog(
            onDismissRequest = { customizingSkin = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .widthIn(min = 360.dp, max = 760.dp)
                    .heightIn(max = 620.dp)
                    .testTag("cluster_customize_dialog"),
                shape = RoundedCornerShape(24.dp),
                color = cardBg,
                border = BorderStroke(1.dp, dividerColor),
                elevation = 16.dp,
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Cabeçalho fixo
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Personalizar ${skinToEdit.label}",
                            color = textPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Fechar",
                            color = textSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { customizingSkin = null }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(dividerColor))

                    // Conteúdo rolável independente (evita bug de medição/scroll do AlertDialog Material 2)
                    val dialogScrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(dialogScrollState)
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                    Text(
                        text = "Aparência do mostrador",
                        color = textSecondary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    ClusterSegmentedControl(
                        options = listOf(
                            ClusterThemeMode.AUTO to "Auto",
                            ClusterThemeMode.DARK to "Escuro",
                            ClusterThemeMode.LIGHT to "Claro",
                        ),
                        selected = effectiveThemeMode,
                        enabled = true,
                        containerColor = subtleBg,
                        activeColor = ClusterSemanticColors.PositiveGreen,
                        inactiveTextColor = textPrimary,
                        testTagPrefix = "cluster_customize_theme_mode",
                        onSelect = onSelectThemeMode,
                    )
                    Text(
                        text = "Estilo de cores",
                        color = textSecondary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    ClusterSegmentedControl(
                        options = ClusterColorStyle.entries.map { it to it.label },
                        selected = appearanceConfig.colorStyle,
                        enabled = true,
                        containerColor = subtleBg,
                        activeColor = Color(0xFF2B82F6),
                        inactiveTextColor = textPrimary,
                        testTagPrefix = "cluster_customize_color_style",
                        onSelect = onSelectColorStyle,
                    )
                    if (skinToEdit == ClusterSkinId.MINIMAL) {
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(dividerColor))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(subtleBg)
                                .clickable { onSetMinimalHideBottomBar(!appearanceConfig.minimalHideBottomBar) }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("cluster_minimal_hide_bottom_bar_toggle"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Ocultar Barra Inferior",
                                    color = textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Move bateria, gasolina e autonomia para a barra superior",
                                    color = textSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (appearanceConfig.minimalHideBottomBar) "Ativo" else "Desligado",
                                color = if (appearanceConfig.minimalHideBottomBar) ClusterSemanticColors.PositiveGreen else textSecondary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    if (skinToEdit == ClusterSkinId.DUAL) {
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(dividerColor))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(subtleBg)
                                .clickable { onSetDualCompactMode(!appearanceConfig.dualCompactMode) }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("cluster_dual_compact_mode_toggle"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Modo Compacto",
                                    color = textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Círculos laterais menores e cards/mapa em tela cheia",
                                    color = textSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (appearanceConfig.dualCompactMode) "Ativo" else "Desligado",
                                color = if (appearanceConfig.dualCompactMode) ClusterSemanticColors.PositiveGreen else textSecondary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        Text(
                            text = "Cartões ativos (mínimo 1)",
                            color = textSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            DualCardPage.entries.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    pair.forEach { page ->
                                        val selected = page in appearanceConfig.dualEnabledPages
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 44.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    if (selected) ClusterSemanticColors.PositiveGreen else subtleBg,
                                                )
                                                .clickable { onToggleDualEnabledPage(page) }
                                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                                .testTag("cluster_dual_page_${page.id}"),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = page.label,
                                                color = if (selected) Color.White else textPrimary,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    if (skinToEdit == ClusterSkinId.CARPLAY_HYBRID) {
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(dividerColor))
                        Text(
                            text = "Cartões ativos (mínimo 1)",
                            color = textSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            HybridCardPage.entries.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    pair.forEach { page ->
                                        val selected = page in appearanceConfig.hybridEnabledPages
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 44.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    if (selected) ClusterSemanticColors.PositiveGreen else subtleBg,
                                                )
                                                .clickable { onToggleHybridEnabledPage(page) }
                                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                                .testTag("cluster_hybrid_page_${page.id}"),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = page.label,
                                                color = if (selected) Color.White else textPrimary,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    if (skinToEdit == ClusterSkinId.CARPLAY_HYBRID || skinToEdit == ClusterSkinId.DUAL) {
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(dividerColor))
                        Text(
                            text = "Gráfico dos últimos 50 km",
                            color = textSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        ClusterSegmentedControl(
                            options = listOf(
                                HybridGraphMetric.ELECTRIC to "Energia",
                                HybridGraphMetric.FUEL to "Gasolina",
                            ),
                            selected = appearanceConfig.hybridGraphMetric,
                            enabled = true,
                            containerColor = subtleBg,
                            activeColor = ClusterSemanticColors.PositiveGreen,
                            inactiveTextColor = textPrimary,
                            testTagPrefix = "cluster_hybrid_graph_metric",
                            onSelect = onSelectHybridGraphMetric,
                        )
                        Text(
                            text = "Tela de Informações (até 4 itens)",
                            color = textSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            HybridCustomMetric.entries.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    pair.forEach { metric ->
                                        val selected = metric in appearanceConfig.hybridCustomMetrics
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 44.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    if (selected) Color(0xFF2B82F6) else subtleBg,
                                                )
                                                .clickable { onToggleHybridCustomMetric(metric) }
                                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                                .testTag("cluster_hybrid_metric_${metric.id}"),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = metric.label,
                                                color = if (selected) Color.White else textPrimary,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(subtleBg)
                                .clickable { onSetWheelPageControlEnabled(!appearanceConfig.tripComputerWheelControlEnabled) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Usar botões do volante para trocar cards",
                                color = textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (appearanceConfig.tripComputerWheelControlEnabled) "Ativo" else "Desligado",
                                color = if (appearanceConfig.tripComputerWheelControlEnabled) ClusterSemanticColors.PositiveGreen else textSecondary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    }

                    // Rodapé fixo
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(dividerColor))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Button(
                            onClick = {
                                onSelectSkin(skinToEdit)
                                customizingSkin = null
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .widthIn(min = 160.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                backgroundColor = ClusterSemanticColors.PositiveGreen,
                                contentColor = Color.White,
                            ),
                        ) {
                            Text("Concluir", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    if (showRestoreConfirm) {
        AlertDialog(
            onDismissRequest = { showRestoreConfirm = false },
            title = { Text("Desativar Mostrador Personalizado?", fontWeight = FontWeight.SemiBold) },
            text = {
                Text("A projeção atual será encerrada e o painel original do veículo será restaurado imediatamente.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRestoreConfirm = false
                        onRestoreOriginal()
                    },
                ) {
                    Text("Desativar", color = ClusterSemanticColors.NegativeRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreConfirm = false }) {
                    Text("Cancelar")
                }
            },
        )
    }

    if (showInstallConfirm) {
        AlertDialog(
            onDismissRequest = { showInstallConfirm = false },
            title = { Text("Instalar $effectiveRccShortLabel?") },
            text = {
                Text(
                    "Mantenha o veículo em Marcha P. O pacote $effectiveRccFile será validado com backup SHA-256 " +
                        "em /sdcard/.cluster/translate e aplicado via cmdId=5.\n\n" +
                        "Após instalar, execute ciclo OFF → ON (ou reinício do painel) para ativar no boot frio.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showInstallConfirm = false
                        onInstallRcc(effectiveRccFile)
                    },
                ) {
                    Text("Confirmar (Marcha P)", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showInstallConfirm = false }) {
                    Text("Cancelar")
                }
            },
        )
    }

    if (showRollbackConfirm) {
        AlertDialog(
            onDismissRequest = { showRollbackConfirm = false },
            title = { Text("Restaurar Painel OEM (RCC)?") },
            text = {
                Text(
                    "O gatilho bydmax_mode.png será mudado imediatamente para 1×1 (OFF). " +
                        "Se OEMRestore01.rcc estiver em /sdcard/BYDMax/cluster_rcc/ e o carro estiver em Marcha P, " +
                        "você pode reinstalá-lo agora.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRollbackConfirm = false
                        onRollbackRccOem(true)
                    },
                ) {
                    Text("OFF + OEMRestore", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showRollbackConfirm = false
                        onRollbackRccOem(false)
                    },
                ) {
                    Text("Apenas Gatilho OFF")
                }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBg)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
            .testTag("secondary_display_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Cabeçalho unificado (UI_SPEC.md §7.7)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier
                    .height(56.dp)
                    .widthIn(min = 104.dp)
                    .testTag("cluster_back_button"),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, dividerColor),
                colors = ButtonDefaults.outlinedButtonColors(
                    backgroundColor = cardBg,
                    contentColor = textPrimary,
                ),
            ) {
                BackChevronIcon(color = textPrimary, size = 18.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Voltar",
                    fontFamily = FontFamily.SansSerif,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Text(
                text = "Painel do Cluster",
                color = textPrimary,
                fontFamily = FontFamily.SansSerif,
                fontSize = 26.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            val statusText = when {
                state.transitioning -> "Aguarde…"
                state.isActive() -> "Ativo"
                else -> "Desligado"
            }
            val statusColor = when {
                state.isActive() -> ClusterSemanticColors.PositiveGreen
                else -> textSecondary
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    text = statusText,
                    color = statusColor,
                    fontFamily = FontFamily.SansSerif,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // BLOCO 1: Ações principais (Iniciar Cluster + Parar Cluster lado a lado, >= 56 dp)
        ClusterSectionCard(
            backgroundColor = cardBg,
            borderColor = dividerColor,
            modifier = Modifier.testTag("cluster_actions_card"),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Button(
                    onClick = onStartCluster,
                    enabled = !state.transitioning,
                    modifier = Modifier
                        .weight(1f)
                        .height(60.dp)
                        .testTag("cluster_start_button"),
                    shape = RoundedCornerShape(16.dp),
                    elevation = ButtonDefaults.elevation(0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = ClusterSemanticColors.PositiveGreen,
                        contentColor = Color.White,
                        disabledBackgroundColor = ClusterSemanticColors.PositiveGreen.copy(alpha = 0.35f),
                        disabledContentColor = Color.White.copy(alpha = 0.7f),
                    ),
                ) {
                    Text(
                        text = if (state.transitioning) "Aguarde…" else "Iniciar Cluster",
                        fontFamily = FontFamily.SansSerif,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                OutlinedButton(
                    onClick = onStopCluster,
                    enabled = !state.transitioning,
                    modifier = Modifier
                        .weight(1f)
                        .height(60.dp)
                        .testTag("cluster_stop_button"),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, dividerColor),
                    colors = ButtonDefaults.outlinedButtonColors(
                        backgroundColor = subtleBg,
                        contentColor = textPrimary,
                        disabledContentColor = textSecondary,
                    ),
                ) {
                    Text(
                        text = "Parar Cluster",
                        fontFamily = FontFamily.SansSerif,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (!state.isActive() && !state.lastError.isNullOrBlank()) {
                Text(
                    text = "Não foi possível iniciar o painel agora. Veja os detalhes em Avançado.",
                    color = ClusterSemanticColors.NegativeRed,
                    fontFamily = FontFamily.SansSerif,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // BLOCO 2: Modo de exibição (Segmented Control exclusivo: Tela Cheia | Meia Tela)
        ClusterSectionCard(
            backgroundColor = cardBg,
            borderColor = dividerColor,
            modifier = Modifier.testTag("cluster_mode_card"),
        ) {
            Text(
                text = "Modo de exibição",
                color = textPrimary,
                fontFamily = FontFamily.SansSerif,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )

            val activeModeOption = if (selectedMode == EngineClusterMode.SPLIT_SCREEN) {
                EngineClusterMode.SPLIT_SCREEN
            } else {
                EngineClusterMode.FULL_SCREEN
            }

            ClusterSegmentedControl(
                options = listOf(
                    EngineClusterMode.FULL_SCREEN to "Tela Cheia",
                    EngineClusterMode.SPLIT_SCREEN to "Meia Tela",
                ),
                selected = activeModeOption,
                enabled = !state.transitioning,
                containerColor = subtleBg,
                activeColor = ClusterSemanticColors.PositiveGreen,
                inactiveTextColor = textPrimary,
                testTagPrefix = "cluster_mode",
                onSelect = onSelectMode,
            )

            Text(
                text = MODE_EXPLANATION_TEXT,
                color = textSecondary,
                fontFamily = FontFamily.SansSerif,
                fontSize = 15.sp,
                lineHeight = 22.sp,
            )
        }

        // BLOCO 3: Temas (cartões quadrados horizontais; ativo sempre em 1º com borda + check verde)
        ClusterSectionCard(
            backgroundColor = cardBg,
            borderColor = dividerColor,
            modifier = Modifier.testTag("cluster_themes_card"),
        ) {
            Text(
                text = "Temas",
                color = textPrimary,
                fontFamily = FontFamily.SansSerif,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )

            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cluster_themes_row"),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                items(orderedSkins, key = { it.id }, contentType = { "theme_card" }) { skin ->
                    val isActive = skin == appearanceConfig.skinId
                    ClusterThemeSquareCard(
                        skin = skin,
                        isActive = isActive,
                        isDarkApp = isDark,
                        cardSurface = subtleBg,
                        textPrimary = textPrimary,
                        dividerColor = dividerColor,
                        onClick = { onSelectSkin(skin) },
                        onCustomize = { customizingSkin = skin },
                    )
                }
            }
        }

        // BLOCO 4: Aparência do Mostrador (Automático / Escuro / Claro)
        ClusterSectionCard(
            backgroundColor = cardBg,
            borderColor = dividerColor,
            modifier = Modifier.testTag("cluster_appearance_card"),
        ) {
            Text(
                text = "Aparência do mostrador",
                color = textPrimary,
                fontFamily = FontFamily.SansSerif,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
            ClusterSegmentedControl(
                options = listOf(
                    ClusterThemeMode.AUTO to "Automático",
                    ClusterThemeMode.DARK to "Escuro",
                    ClusterThemeMode.LIGHT to "Claro",
                ),
                selected = effectiveThemeMode,
                enabled = true,
                containerColor = subtleBg,
                activeColor = ClusterSemanticColors.PositiveGreen,
                inactiveTextColor = textPrimary,
                testTagPrefix = "cluster_theme_mode",
                onSelect = onSelectThemeMode,
            )
        }

        // SEÇÃO RECOLHIDA: Avançado (fechada por padrão)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("cluster_advanced_section"),
            shape = RoundedCornerShape(24.dp),
            color = cardBg,
            border = BorderStroke(1.dp, dividerColor),
            elevation = 0.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clickable { advancedExpanded = !advancedExpanded }
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                        .testTag("cluster_advanced_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Avançado",
                        color = textPrimary,
                        fontFamily = FontFamily.SansSerif,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    ExpandChevronIcon(
                        expanded = advancedExpanded,
                        color = textSecondary,
                        size = 20.dp,
                    )
                }

                AnimatedVisibility(
                    visible = advancedExpanded,
                    enter = expandVertically(tween(200)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(180)) + fadeOut(tween(150)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(dividerColor),
                        )

                        // 1. Desativar Mostrador Personalizado
                        OutlinedButton(
                            onClick = { showRestoreConfirm = true },
                            enabled = !state.transitioning,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("cluster_restore_button"),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, ClusterSemanticColors.NegativeRed.copy(alpha = 0.5f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                backgroundColor = ClusterSemanticColors.NegativeRed.copy(alpha = 0.14f),
                                contentColor = ClusterSemanticColors.NegativeRed,
                            ),
                        ) {
                            Text(
                                text = "Desativar Mostrador Personalizado",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        // 2. Pacotes .rcc (Tela Cheia Sem Barras) — preservado integralmente
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(dividerColor))
                        AdvancedSubsectionTitle("Pacotes .rcc (Tela Cheia Sem Barras)", textPrimary)
                        DiagnosticRow(
                            label = "Gatilho bydmax_mode.png",
                            value = if (state.overlayTriggerActive) "ON (2×1)" else "OFF (1×1)",
                            textPrimary = textPrimary,
                            textSecondary = textSecondary,
                        )
                        Text(
                            text = state.rccStatusText,
                            color = textSecondary,
                            fontSize = 14.sp,
                        )
                        if (availableRccFiles.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                availableRccFiles.forEach { fileName ->
                                    val isSelected = fileName == effectiveRccFile
                                    val shortLabel = fileName.substringAfterLast("_Translate_", fileName)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 56.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                if (isSelected) ClusterSemanticColors.PositiveGreen.copy(alpha = 0.16f)
                                                else subtleBg,
                                            )
                                            .border(
                                                width = if (isSelected) 1.5.dp else 1.dp,
                                                color = if (isSelected) ClusterSemanticColors.PositiveGreen else dividerColor,
                                                shape = RoundedCornerShape(12.dp),
                                            )
                                            .clickable(enabled = !state.rccBusy && !state.transitioning) {
                                                selectedRccFile = fileName
                                            }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        Text(
                                            text = if (isSelected) "● $shortLabel ($fileName)" else "○ $shortLabel",
                                            color = if (isSelected) ClusterSemanticColors.PositiveGreen else textPrimary,
                                            fontSize = 14.sp,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedButton(
                                onClick = onQueryRccStatus,
                                enabled = !state.rccBusy && !state.transitioning,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp)
                                    .testTag("cluster_rcc_query_button"),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, dividerColor),
                            ) {
                                Text("Consultar / Listar", color = textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = { showInstallConfirm = true },
                                enabled = !state.rccBusy && !state.transitioning,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp)
                                    .testTag("cluster_rcc_install_button"),
                                shape = RoundedCornerShape(14.dp),
                                elevation = ButtonDefaults.elevation(0.dp, 0.dp, 0.dp),
                                colors = ButtonDefaults.buttonColors(
                                    backgroundColor = Color(0xFF2B82F6),
                                    contentColor = Color.White,
                                ),
                            ) {
                                Text(
                                    text = "Instalar $effectiveRccShortLabel",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { showRollbackConfirm = true },
                            enabled = !state.rccBusy && !state.transitioning,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("cluster_rcc_rollback_button"),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, ClusterSemanticColors.NegativeRed.copy(alpha = 0.5f)),
                        ) {
                            Text(
                                text = "Desativar Barras Ocultas / Rollback OEM",
                                color = ClusterSemanticColors.NegativeRed,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        // 6. Diagnóstico Técnico
                        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(dividerColor))
                        AdvancedSubsectionTitle("Diagnóstico Técnico", textPrimary)
                        DiagnosticRow("Estado", state.statusLabel(), textPrimary, textSecondary)
                        DiagnosticRow("Daemon (uid 2000)", state.daemonStatus.label, textPrimary, textSecondary)
                        DiagnosticRow("Transporte", "${state.transportLabel} (${state.transportId})", textPrimary, textSecondary)
                        if (state.transportReason.isNotBlank()) {
                            Text(state.transportReason, color = textSecondary, fontSize = 14.sp)
                        }
                        DiagnosticRow("Display", state.displaySummary, textPrimary, textSecondary)
                        DiagnosticRow(
                            "displayId",
                            if (state.displayId > 0) state.displayId.toString() else "Nenhum",
                            textPrimary,
                            textSecondary,
                        )
                        DiagnosticRow("Última transição", state.lastTransitionLabel, textPrimary, textSecondary)
                        if (!state.lastError.isNullOrBlank()) {
                            Text(
                                text = "Erro real: ${state.lastError}",
                                color = ClusterSemanticColors.NegativeRed,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClusterSectionCard(
    backgroundColor: Color,
    borderColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor),
        elevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun <T> ClusterSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    containerColor: Color,
    activeColor: Color,
    inactiveTextColor: Color,
    testTagPrefix: String,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(containerColor)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (option, label) ->
            val isSelected = option == selected
            val bgColor by animateColorAsState(
                targetValue = if (isSelected) activeColor else Color.Transparent,
                animationSpec = tween(durationMillis = 180),
                label = "seg_bg_$label",
            )
            val txtColor by animateColorAsState(
                targetValue = if (isSelected) Color.White else inactiveTextColor,
                animationSpec = tween(durationMillis = 180),
                label = "seg_txt_$label",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(bgColor)
                    .clickable(enabled = enabled) { onSelect(option) }
                    .testTag("${testTagPrefix}_${option.toString().lowercase()}"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = txtColor.copy(alpha = if (enabled) 1f else 0.45f),
                    fontFamily = FontFamily.SansSerif,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ClusterThemeSquareCard(
    skin: ClusterSkinId,
    isActive: Boolean,
    isDarkApp: Boolean,
    cardSurface: Color,
    textPrimary: Color,
    dividerColor: Color,
    onClick: () -> Unit,
    onCustomize: () -> Unit = {},
) {
    val borderColor by animateColorAsState(
        targetValue = if (isActive) ClusterSemanticColors.PositiveGreen else dividerColor,
        animationSpec = tween(durationMillis = 180),
        label = "theme_border_${skin.id}",
    )
    val borderWidth = if (isActive) 2.5.dp else 1.dp

    Box(
        modifier = Modifier
            .size(164.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(cardSurface)
            .border(borderWidth, borderColor, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("cluster_theme_card_${skin.id}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Prévia visual do mostrador
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isDarkApp) Color(0xFF000000) else Color(0xFFFFFFFF))
                    .border(
                        1.dp,
                        if (isDarkApp) Color(0xFF262C36) else Color(0xFFE5E7EB),
                        RoundedCornerShape(12.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                ThemeMiniaturePreview(skin = skin, isDark = isDarkApp)
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = skin.label,
                color = textPrimary,
                fontFamily = FontFamily.SansSerif,
                fontSize = 15.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Ícone de lápis no canto superior esquerdo para personalizar o tema
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .size(28.dp)
                .clip(CircleShape)
                .background(if (isDarkApp) Color(0xD91A1F28) else Color(0xE8FFFFFF))
                .border(
                    1.dp,
                    if (isDarkApp) Color(0x40FFFFFF) else Color(0x33111827),
                    CircleShape,
                )
                .clickable(onClick = onCustomize)
                .testTag("cluster_theme_edit_${skin.id}"),
            contentAlignment = Alignment.Center,
        ) {
            EditPencilIcon(
                color = if (isDarkApp) Color(0xFFF3F4F6) else ClusterSemanticColors.LightTextPrimary,
                size = 14.dp,
            )
        }

        // Pequeno ícone de check verde no canto superior direito quando ativo
        if (isActive) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(ClusterSemanticColors.PositiveGreen)
                    .testTag("cluster_theme_check_${skin.id}"),
                contentAlignment = Alignment.Center,
            ) {
                CheckMarkIcon(color = Color.White, size = 14.dp)
            }
        }
    }
}

@Composable
fun ThemeMiniaturePreview(
    skin: ClusterSkinId,
    isDark: Boolean,
) {
    val fg = if (isDark) Color.White else ClusterSemanticColors.LightTextPrimary
    val muted = if (isDark) Color(0xFF9CA3AF) else Color(0xFF4B5563)
    val track = if (isDark) Color(0xFF1E232B) else Color(0xFFD8DEE6)

    when (skin) {
        ClusterSkinId.MINIMAL -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Mini barra superior (hora · D · Eco · EV)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(6.dp, 4.dp).background(ClusterSemanticColors.PositiveGreen, CircleShape))
                    Text(
                        text = "14:32 · D · Eco · EV",
                        style = TextStyle(
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 7.5.sp,
                            color = muted,
                            fontFeatureSettings = "tnum",
                        ),
                    )
                    Box(Modifier.size(6.dp, 4.dp).background(track, CircleShape))
                }
                // Mini velocidade com km/h ao lado + barra de energia com marcador zero
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "88",
                            style = TextStyle(
                                fontFamily = FontFamily.SansSerif,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = fg,
                                fontFeatureSettings = "tnum",
                            ),
                        )
                        Text(
                            text = "km/h",
                            style = TextStyle(
                                fontFamily = FontFamily.SansSerif,
                                fontSize = 7.5.sp,
                                color = muted,
                            ),
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Canvas(modifier = Modifier.fillMaxWidth(0.76f).height(6.dp)) {
                        val barY = 1.dp.toPx()
                        val barH = (size.height - 2.dp.toPx()).coerceAtLeast(2f)
                        drawRoundRect(track, Offset(0f, barY), Size(size.width, barH), CornerRadius(barH / 2f))
                        drawRoundRect(
                            ClusterSemanticColors.NegativeRed,
                            Offset(size.width * 0.5f, barY),
                            Size(size.width * 0.34f, barH),
                            CornerRadius(barH / 2f),
                        )
                        drawLine(
                            color = fg.copy(alpha = 0.85f),
                            start = Offset(size.width * 0.5f, 0f),
                            end = Offset(size.width * 0.5f, size.height),
                            strokeWidth = 1.2.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }
                // Mini card vítreo inferior
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isDark) Color(0xFF1A1F28) else Color(0xFFF2F4F7))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "⚡74%  ·  608 km",
                        style = TextStyle(
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = fg,
                            fontFeatureSettings = "tnum",
                        ),
                    )
                }
            }
        }
        ClusterSkinId.CLASSIC_ARC -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(64.dp)) {
                    val strokePx = 4.dp.toPx()
                    val inset = strokePx / 2f
                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                    drawArc(
                        color = track,
                        startAngle = 140f,
                        sweepAngle = 260f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = ClusterSemanticColors.PositiveGreen,
                        startAngle = 140f,
                        sweepAngle = 120f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "88",
                        style = TextStyle(
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = fg,
                            fontFeatureSettings = "tnum",
                        ),
                    )
                    Text(
                        text = "km/h",
                        style = TextStyle(
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 7.sp,
                            color = muted,
                        ),
                    )
                }
            }
        }
        ClusterSkinId.DUAL -> {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Mini círculo velocidade (azul)
                Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val s = 3.dp.toPx()
                        val sz = Size(size.width - s, size.height - s)
                        drawArc(track, 150f, 240f, false, Offset(s / 2, s / 2), sz, style = Stroke(s, cap = StrokeCap.Round))
                        drawArc(Color(0xFF2B82F6), 150f, 115f, false, Offset(s / 2, s / 2), sz, style = Stroke(s, cap = StrokeCap.Round))
                    }
                    Text("84", style = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = fg))
                }
                // Mini card central (mapa/computador)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .padding(horizontal = 4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isDark) Color(0xFF101826) else Color(0xFFE8EEF7))
                        .border(0.75.dp, track, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
                        drawLine(Color(0xFF2B82F6), Offset(size.width * 0.45f, size.height), Offset(size.width * 0.55f, size.height * 0.25f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                    }
                }
                // Mini círculo consumo (verde/amarelo/vermelho)
                Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val s = 3.dp.toPx()
                        val sz = Size(size.width - s, size.height - s)
                        drawArc(ClusterSemanticColors.PositiveGreen.copy(alpha = 0.5f), 150f, 60f, false, Offset(s / 2, s / 2), sz, style = Stroke(s, cap = StrokeCap.Round))
                        drawArc(ClusterSemanticColors.WarningAmber, 210f, 75f, false, Offset(s / 2, s / 2), sz, style = Stroke(s, cap = StrokeCap.Round))
                        drawArc(ClusterSemanticColors.NegativeRed.copy(alpha = 0.5f), 285f, 105f, false, Offset(s / 2, s / 2), sz, style = Stroke(s, cap = StrokeCap.Round))
                    }
                    Text("26", style = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = ClusterSemanticColors.WarningAmber))
                }
            }
        }
        ClusterSkinId.CARPLAY_HYBRID -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF101826))
                    .padding(6.dp),
            ) {
                // Mini rota azul à direita
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawLine(
                        color = Color(0xFF2B82F6),
                        start = Offset(size.width * 0.68f, size.height),
                        end = Offset(size.width * 0.72f, size.height * 0.30f),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = Color(0xFF2B82F6),
                        start = Offset(size.width * 0.72f, size.height * 0.30f),
                        end = Offset(size.width * 0.92f, size.height * 0.30f),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                // Mini balão esquerdo com velocidade
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xD40B0F17))
                        .border(1.dp, Color(0x38FFFFFF), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            text = "84",
                            style = TextStyle(
                                fontFamily = FontFamily.SansSerif,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                fontFeatureSettings = "tnum",
                            ),
                        )
                        Text(
                            text = "⚡74%",
                            style = TextStyle(
                                fontFamily = FontFamily.SansSerif,
                                fontSize = 7.sp,
                                color = ClusterSemanticColors.PositiveGreen,
                                fontFeatureSettings = "tnum",
                            ),
                        )
                    }
                }
            }
        }
        ClusterSkinId.CARPLAY_FULL -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF101826))
                    .padding(6.dp),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawLine(
                        color = Color(0xFF2B82F6),
                        start = Offset(size.width * 0.50f, size.height),
                        end = Offset(size.width * 0.54f, size.height * 0.32f),
                        strokeWidth = 3.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = Color(0xFF2B82F6),
                        start = Offset(size.width * 0.54f, size.height * 0.32f),
                        end = Offset(size.width * 0.84f, size.height * 0.32f),
                        strokeWidth = 3.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xD40B0F17))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "84 · D",
                        style = TextStyle(
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            fontFeatureSettings = "tnum",
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun SafeAreaStepper(
    label: String,
    valueDp: Int,
    onDelta: (Int) -> Unit,
    bgColor: Color,
    textPrimary: Color,
    textSecondary: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable { onDelta(-5) },
            contentAlignment = Alignment.Center,
        ) {
            Text("−", color = textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = textSecondary, fontSize = 14.sp)
            Text(
                text = "${valueDp} dp",
                style = TextStyle(
                    fontFamily = FontFamily.SansSerif,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = textPrimary,
                    fontFeatureSettings = "tnum",
                ),
            )
        }
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable { onDelta(+5) },
            contentAlignment = Alignment.Center,
        ) {
            Text("+", color = textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AdvancedSubsectionTitle(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String,
    textPrimary: Color,
    textSecondary: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = textSecondary, fontSize = 14.sp)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            color = textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CheckMarkIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.16f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.78f)
            lineTo(w * 0.84f, h * 0.24f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun BackChevronIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.65f, h * 0.18f)
            lineTo(w * 0.30f, h * 0.50f)
            lineTo(w * 0.65f, h * 0.82f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun ExpandChevronIcon(expanded: Boolean, color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            if (expanded) {
                moveTo(w * 0.20f, h * 0.64f)
                lineTo(w * 0.50f, h * 0.34f)
                lineTo(w * 0.80f, h * 0.64f)
            } else {
                moveTo(w * 0.20f, h * 0.36f)
                lineTo(w * 0.50f, h * 0.66f)
                lineTo(w * 0.80f, h * 0.36f)
            }
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
private fun EditPencilIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = (w * 0.13f).coerceAtLeast(1.5f)
        val body = Path().apply {
            moveTo(w * 0.16f, h * 0.84f)
            lineTo(w * 0.24f, h * 0.56f)
            lineTo(w * 0.68f, h * 0.12f)
            lineTo(w * 0.88f, h * 0.32f)
            lineTo(w * 0.44f, h * 0.76f)
            close()
        }
        drawPath(
            path = body,
            color = color,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawLine(
            color = color,
            start = Offset(w * 0.56f, h * 0.24f),
            end = Offset(w * 0.76f, h * 0.44f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// @Preview — SecondaryDisplayScreen
// ─────────────────────────────────────────────────────────────────────────────

@BydCentralPreviews
@Composable
fun SecondaryDisplayScreenCentralPreviews() {
    DashboardTheme {
        SecondaryDisplayScreen(
            state = ClusterEngineState(
                mode = EngineClusterMode.FULL_SCREEN,
                supportsSplitScreen = true,
            ),
            selectedMode = EngineClusterMode.FULL_SCREEN,
            appearanceConfig = ClusterAppearanceConfig(skinId = ClusterSkinId.MINIMAL),
            effectiveThemeMode = ClusterThemeMode.AUTO,
            onBack = {},
            onStartCluster = {},
            onStopCluster = {},
            onSelectMode = {},
            onSelectSkin = {},
        )
    }
}

@Preview(
    name = "SecondaryDisplayScreen (Escuro 1280x720)",
    widthDp = 1280,
    heightDp = 720,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Composable
fun PreviewSecondaryDisplayScreenDark() {
    DashboardTheme {
        SecondaryDisplayScreen(
            state = ClusterEngineState(
                mode = EngineClusterMode.FULL_SCREEN,
                supportsSplitScreen = true,
            ),
            selectedMode = EngineClusterMode.FULL_SCREEN,
            appearanceConfig = ClusterAppearanceConfig(skinId = ClusterSkinId.MINIMAL),
            effectiveThemeMode = ClusterThemeMode.AUTO,
            onBack = {},
            onStartCluster = {},
            onStopCluster = {},
            onSelectMode = {},
            onSelectSkin = {},
        )
    }
}

@Preview(
    name = "SecondaryDisplayScreen Avançado Expandido (Escuro)",
    widthDp = 1280,
    heightDp = 1780,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    backgroundColor = 0xFF000000,
)
@Preview(
    name = "SecondaryDisplayScreen Avançado Expandido (Claro)",
    widthDp = 1280,
    heightDp = 1780,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
    showBackground = true,
    backgroundColor = 0xFFF2F4F7,
)
@Composable
fun PreviewSecondaryDisplayAdvancedExpanded() {
    DashboardTheme {
        SecondaryDisplayScreen(
            state = ClusterEngineState(
                mode = EngineClusterMode.FULL_SCREEN,
                supportsSplitScreen = true,
                overlayTriggerActive = true,
                rccCandidates = listOf(
                    "DiLink100FZK_Translate_BYDMax07.rcc",
                    "DiLink100FZK_Translate_OEMRestore01.rcc",
                ),
                rccStatusText = "Canal 8 pronto · Marcha P validada · Backup SHA-256 ativo",
            ),
            selectedMode = EngineClusterMode.FULL_SCREEN,
            appearanceConfig = ClusterAppearanceConfig(skinId = ClusterSkinId.MINIMAL),
            effectiveThemeMode = ClusterThemeMode.AUTO,
            onBack = {},
            onStartCluster = {},
            onStopCluster = {},
            onSelectMode = {},
            onSelectSkin = {},
            initialAdvancedExpanded = true,
        )
    }
}

@Preview(
    name = "SecondaryDisplayScreen (Claro 1280x720)",
    widthDp = 1280,
    heightDp = 720,
    uiMode = Configuration.UI_MODE_NIGHT_NO,
    showBackground = true,
    backgroundColor = 0xFFF2F4F7,
)
@Composable
fun PreviewSecondaryDisplayScreenLight() {
    DashboardTheme {
        SecondaryDisplayScreen(
            state = ClusterEngineState(
                mode = EngineClusterMode.OFF,
                supportsSplitScreen = true,
            ),
            selectedMode = EngineClusterMode.SPLIT_SCREEN,
            appearanceConfig = ClusterAppearanceConfig(skinId = ClusterSkinId.MINIMAL),
            effectiveThemeMode = ClusterThemeMode.LIGHT,
            onBack = {},
            onStartCluster = {},
            onStopCluster = {},
            onSelectMode = {},
            onSelectSkin = {},
        )
    }
}
