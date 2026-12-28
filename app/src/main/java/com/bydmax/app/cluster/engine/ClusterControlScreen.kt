package com.bydmax.app.cluster.engine

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.ui.theme.DashboardShapes

/**
 * Tela mínima de validação do Cluster (base limpa 0.7.4):
 * - Iniciar / Parar
 * - Modo: Meia Tela ou Tela Cheia
 * - Status real do Daemon, displays e erro real
 */
@Composable
fun ClusterControlScreen(
    state: ClusterEngineState,
    selectedMode: ClusterMode,
    onBack: () -> Unit,
    onPrimaryAction: () -> Unit,
    onSelectMode: (ClusterMode) -> Unit,
    onRestoreOriginal: () -> Unit,
    onOpenCarPlayBridge: () -> Unit = {},
    onQueryRccStatus: () -> Unit = {},
    onInstallBydMaxRcc: () -> Unit = {},
    onInstallRcc: (fileName: String) -> Unit = { onInstallBydMaxRcc() },
    onRollbackRccOem: (installOemRccIfPresent: Boolean) -> Unit = {},
) {
    val colors = MaterialTheme.colors
    val mutedColor = colors.onSurface.copy(alpha = 0.72f)
    var showInstallConfirm by remember { mutableStateOf(false) }
    var showRollbackConfirm by remember { mutableStateOf(false) }
    var selectedRccFile by remember { mutableStateOf<String?>(null) }

    val availableRccFiles = state.rccCandidates
    val effectiveRccFile = when {
        selectedRccFile != null && (availableRccFiles.isEmpty() || selectedRccFile in availableRccFiles) -> selectedRccFile!!
        availableRccFiles.isNotEmpty() -> availableRccFiles.firstOrNull { it.contains("BYDMax07", ignoreCase = true) }
            ?: availableRccFiles.firstOrNull { it.contains("BYDMax", ignoreCase = true) }
            ?: availableRccFiles.first()
        else -> ClusterRccInstaller.DEFAULT_BYDMAX_RCC_NAME
    }
    val effectiveRccShortLabel = effectiveRccFile.substringAfterLast("_Translate_", effectiveRccFile)

    if (showInstallConfirm) {
        AlertDialog(
            onDismissRequest = { showInstallConfirm = false },
            title = { Text("Instalar $effectiveRccShortLabel?") },
            text = {
                Text(
                    "Mantenha o veículo em Marcha P. O daemon fará backup SHA-256 de /sdcard/.cluster/translate, " +
                        "copiará $effectiveRccFile de /sdcard/BYDMax/cluster_rcc/ (sem apagar a origem) e enviará cmdId=5.\n\n" +
                        "Após instalar, execute ciclo OFF → ON (ou fission_reboot) para ativar no boot frio.",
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
            .background(colors.background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
            .testTag("cluster_control_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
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
                    text = "Base limpa 0.7.4 · perfil 8.8\" (29 → 16 → 35)",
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

        // Status real do daemon, displays e erro real
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("cluster_status_card"),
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
                StatusLine("Daemon", state.daemonStatus.label, mutedColor)
                StatusLine("Transporte", "${state.transportLabel} (${state.transportId})", mutedColor)
                if (state.transportReason.isNotBlank()) {
                    Text(state.transportReason, color = mutedColor, fontSize = 11.sp)
                }
                StatusLine("Display", state.displaySummary, mutedColor)
                StatusLine("displayId", if (state.displayId > 0) state.displayId.toString() else "Nenhum", mutedColor)
                StatusLine("Última transição", state.lastTransitionLabel, mutedColor)
                if (!state.lastError.isNullOrBlank()) {
                    Text(
                        text = "Erro real: ${state.lastError}",
                        color = colors.secondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        // Modo: Meia Tela ou Tela Cheia
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("cluster_mode_selector_card"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Modo de Projeção", color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ModeButton(
                        label = ClusterMode.SPLIT_SCREEN.label,
                        selected = selectedMode == ClusterMode.SPLIT_SCREEN,
                        enabled = !state.transitioning && state.supportsSplitScreen,
                        onClick = { onSelectMode(ClusterMode.SPLIT_SCREEN) },
                        modifier = Modifier.weight(1f).testTag("cluster_mode_split"),
                    )
                    ModeButton(
                        label = ClusterMode.FULL_SCREEN.label,
                        selected = selectedMode == ClusterMode.FULL_SCREEN,
                        enabled = !state.transitioning,
                        onClick = { onSelectMode(ClusterMode.FULL_SCREEN) },
                        modifier = Modifier.weight(1f).testTag("cluster_mode_full"),
                    )
                    ModeButton(
                        label = ClusterMode.APPLE_CARPLAY.label,
                        selected = selectedMode == ClusterMode.APPLE_CARPLAY,
                        enabled = !state.transitioning,
                        onClick = { onSelectMode(ClusterMode.APPLE_CARPLAY) },
                        modifier = Modifier.weight(1f).testTag("cluster_mode_apple_carplay"),
                    )
                }
                Text(
                    text = "Apple CarPlay é opcional: o BYD Max funciona 100% sem CarPlay/DiPlay. Ao selecionar, o BYD Max libera a projeção própria e abre o painel da ponte.",
                    color = mutedColor,
                    fontSize = 12.sp,
                )
                OutlinedButton(
                    onClick = onOpenCarPlayBridge,
                    enabled = !state.transitioning,
                    modifier = Modifier.fillMaxWidth().height(44.dp).testTag("cluster_open_carplay_bridge_button"),
                    shape = DashboardShapes.ButtonShape,
                    border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.55f)),
                ) {
                    Text(
                        text = "Abrir Ponte Apple CarPlay (DiPlay)",
                        color = colors.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Botão principal: Iniciar / Parar
        Button(
            onClick = {
                if (selectedMode == ClusterMode.APPLE_CARPLAY && !state.isActive()) {
                    onOpenCarPlayBridge()
                } else {
                    onPrimaryAction()
                }
            },
            enabled = !state.transitioning,
            modifier = Modifier.fillMaxWidth().height(60.dp).testTag("cluster_primary_action_button"),
            shape = DashboardShapes.ButtonShape,
            colors = ButtonDefaults.buttonColors(
                backgroundColor = if (state.isActive()) colors.secondary else colors.primary,
                contentColor = if (state.isActive()) colors.onSecondary else colors.onPrimary,
            ),
        ) {
            Text(
                text = when {
                    state.transitioning -> "Aguarde…"
                    state.isActive() -> "Parar Projeção"
                    selectedMode == ClusterMode.APPLE_CARPLAY -> "Abrir Painel Apple CarPlay"
                    else -> "Iniciar Projeção (${selectedMode.label})"
                },
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // Restauração de segurança direta
        OutlinedButton(
            onClick = onRestoreOriginal,
            enabled = !state.transitioning,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("cluster_restore_button"),
            shape = DashboardShapes.ButtonShape,
            border = BorderStroke(1.dp, colors.secondary.copy(alpha = 0.6f)),
        ) {
            Text(
                text = "Restaurar Painel Original (18 → 0)",
                color = colors.secondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // Clean-room RCC v2 (remover barras OEM no Qt mantendo luzes de alerta z=100)
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("cluster_rcc_card"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Tela Cheia Sem Barras (RCC Clean-Room)",
                    color = colors.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                StatusLine(
                    "Gatilho bydmax_mode.png",
                    if (state.overlayTriggerActive) "ON (2×1)" else "OFF (1×1)",
                    mutedColor,
                )
                Text(
                    text = state.rccStatusText,
                    color = mutedColor,
                    fontSize = 12.sp,
                )
                if (availableRccFiles.isNotEmpty()) {
                    Text(
                        text = "Pacotes em /sdcard/BYDMax/cluster_rcc/ (selecione para instalar):",
                        color = mutedColor,
                        fontSize = 12.sp,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        availableRccFiles.forEach { fileName ->
                            val isSelected = fileName == effectiveRccFile
                            val shortLabel = fileName.substringAfterLast("_Translate_", fileName)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (isSelected) colors.primary.copy(alpha = 0.18f)
                                        else colors.background.copy(alpha = 0.6f),
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (isSelected) colors.primary else colors.onSurface.copy(alpha = 0.18f),
                                        shape = RoundedCornerShape(10.dp),
                                    )
                                    .clickable(enabled = !state.rccBusy && !state.transitioning) {
                                        selectedRccFile = fileName
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = if (isSelected) "● $shortLabel ($fileName)" else "○ $shortLabel",
                                    color = if (isSelected) colors.primary else colors.onSurface,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onQueryRccStatus,
                        enabled = !state.rccBusy && !state.transitioning,
                        modifier = Modifier.weight(1f).height(44.dp).testTag("cluster_rcc_query_button"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
                    ) {
                        Text("Consultar / Listar", color = colors.onSurface, fontSize = 12.sp)
                    }
                    Button(
                        onClick = { showInstallConfirm = true },
                        enabled = !state.rccBusy && !state.transitioning,
                        modifier = Modifier.weight(1f).height(44.dp).testTag("cluster_rcc_install_button"),
                        shape = DashboardShapes.ButtonShape,
                        colors = ButtonDefaults.buttonColors(
                            backgroundColor = colors.primary,
                            contentColor = colors.onPrimary,
                        ),
                    ) {
                        Text(
                            text = "Instalar $effectiveRccShortLabel",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                OutlinedButton(
                    onClick = { showRollbackConfirm = true },
                    enabled = !state.rccBusy && !state.transitioning,
                    modifier = Modifier.fillMaxWidth().height(42.dp).testTag("cluster_rcc_rollback_button"),
                    shape = DashboardShapes.ButtonShape,
                    border = BorderStroke(1.dp, colors.secondary.copy(alpha = 0.55f)),
                ) {
                    Text(
                        text = "Desativar Barras Ocultas / Rollback OEM",
                        color = colors.secondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusLine(label: String, value: String, mutedColor: Color) {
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
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ModeButton(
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
            .height(50.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(if (selected) colors.primary else colors.background.copy(alpha = 0.7f))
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
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}
