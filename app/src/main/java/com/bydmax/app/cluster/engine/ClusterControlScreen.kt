package com.bydmax.app.cluster.engine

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
import androidx.compose.material.Surface
import androidx.compose.material.Switch
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.ui.theme.DashboardShapes

/**
 * Interface única e simplificada do Cluster de Produção (Kotlin + Jetpack Compose).
 * Reutiliza exclusivamente os tokens visuais de `ui/theme/` (`MaterialTheme.colors` e `DashboardShapes`).
 */
@Composable
fun ClusterControlScreen(
    state: ClusterEngineState,
    onBack: () -> Unit,
    onPrimaryAction: () -> Unit,
    onSelectMode: (ClusterMode) -> Unit,
    onToggleAutoStart: (Boolean) -> Unit,
    onRestoreOriginalEmergency: () -> Unit,
) {
    val colors = MaterialTheme.colors
    val mutedColor = colors.onSurface.copy(alpha = 0.72f)
    var diagExpanded by remember { mutableStateOf(false) }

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

        // 5. Seção recolhível "Diagnóstico e Emergência" (fechada por padrão)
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
    mutedColor: androidx.compose.ui.graphics.Color,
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
