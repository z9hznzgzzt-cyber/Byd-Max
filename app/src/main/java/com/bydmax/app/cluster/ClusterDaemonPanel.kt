package com.bydmax.app.cluster

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Surface
import androidx.compose.material.Switch
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.ui.theme.DashboardShapes

/**
 * Painel em Kotlin + Jetpack Compose para gestão do Daemon Privilegiado (`app_process64`)
 * e testes idempotentes dos modos AutoContainer (16 / 17 / 18), respeitando o `SafetyGate`.
 *
 * Reutiliza `ui/theme/` (`MaterialTheme`, `DashboardShapes`) e é acoplado ao fluxo de ADB/Cluster
 * sem inflar `MainActivity.java`.
 */
@Composable
fun ClusterDaemonPanel(
    snapshot: ClusterDaemonSnapshot,
    onStartDaemon: () -> Unit,
    onStopDaemon: () -> Unit,
    onSelectMode: (ClusterMode) -> Unit,
    onToggleStep35: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colors
    val mutedColor = colors.onSurface.copy(alpha = 0.72f)
    val isActive = snapshot.status == ClusterDaemonStatus.ACTIVE
    val isStarting = snapshot.status == ClusterDaemonStatus.STARTING
    val startBlocked = isActive || isStarting || snapshot.blockedByMotion || snapshot.blockedBySimulation
    val modes16And17Enabled = isActive && !snapshot.blockedByMotion && !snapshot.blockedBySimulation
    // SafetyGate: restauração para modo 18 (Original BYD) NUNCA é bloqueada por velocidade/simulação.
    val restore18Enabled = isActive

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cluster_daemon_panel"),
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
                        text = "Daemon de Cluster (AutoContainer)",
                        color = colors.onSurface,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "app_process64 · IPC 127.0.0.1:${snapshot.port} · Watchdog 3 s",
                        color = mutedColor,
                        fontSize = 12.sp,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                DaemonStatusBadge(
                    status = snapshot.status,
                    primary = colors.primary,
                    secondary = colors.secondary,
                    muted = mutedColor,
                )
            }

            DaemonInfoRow(
                label = "Modo atual",
                value = snapshot.currentMode.label,
                tag = "cluster_current_mode",
                mutedColor = mutedColor,
            )
            DaemonInfoRow(
                label = "AutoContainer",
                value = if (!isActive) "Aguardando daemon"
                else if (snapshot.autoContainerAvailable) "Disponível" else "Indisponível neste aparelho",
                tag = "cluster_autocontainer_status",
                mutedColor = mutedColor,
            )
            DaemonInfoRow(
                label = "Display secundário",
                value = snapshot.displayInfo.summary(),
                tag = "cluster_display_info",
                mutedColor = mutedColor,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Passo opcional 35 no modo 16",
                        color = colors.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Criação sob demanda do VirtualDisplay no DiLink 3.0",
                        color = mutedColor,
                        fontSize = 11.sp,
                    )
                }
                Switch(
                    checked = snapshot.step35Enabled,
                    onCheckedChange = onToggleStep35,
                    modifier = Modifier.testTag("cluster_step35_switch"),
                )
            }

            if (!snapshot.lastError.isNullOrBlank()) {
                Text(
                    text = "Detalhe: ${snapshot.lastError}",
                    color = colors.secondary,
                    fontSize = 13.sp,
                    modifier = Modifier.testTag("cluster_last_error"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onStartDaemon,
                    enabled = !startBlocked,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("cluster_start_daemon_button"),
                    shape = DashboardShapes.ButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = colors.primary,
                        contentColor = colors.onPrimary,
                    ),
                ) {
                    Text(
                        text = if (isStarting) "Iniciando…" else "Iniciar Daemon",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                OutlinedButton(
                    onClick = onStopDaemon,
                    enabled = isActive || isStarting,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("cluster_stop_daemon_button"),
                    shape = DashboardShapes.ButtonShape,
                    border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
                ) {
                    Text(
                        text = "Parar Daemon",
                        color = colors.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Text(
                text = "Modos do painel (SafetyGate: 16 e 17 exigem 0 km/h; 18 sempre liberado)",
                color = mutedColor,
                fontSize = 12.sp,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onSelectMode(ClusterMode.FULLSCREEN) },
                    enabled = modes16And17Enabled,
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .testTag("cluster_mode_16_button"),
                    shape = DashboardShapes.ButtonShape,
                    border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.45f)),
                ) {
                    Text("Modo 16", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                OutlinedButton(
                    onClick = { onSelectMode(ClusterMode.SPLIT_SCREEN) },
                    enabled = modes16And17Enabled,
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .testTag("cluster_mode_17_button"),
                    shape = DashboardShapes.ButtonShape,
                    border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.45f)),
                ) {
                    Text("Modo 17", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                Button(
                    onClick = { onSelectMode(ClusterMode.ORIGINAL_BYD) },
                    enabled = restore18Enabled,
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .testTag("cluster_mode_18_button"),
                    shape = DashboardShapes.ButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = Color(0xFF2E7D32),
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Original 18", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun DaemonStatusBadge(
    status: ClusterDaemonStatus,
    primary: Color,
    secondary: Color,
    muted: Color,
) {
    val color = when (status) {
        ClusterDaemonStatus.ACTIVE -> Color(0xFF2ECC71)
        ClusterDaemonStatus.STARTING -> primary
        ClusterDaemonStatus.ERROR -> secondary
        ClusterDaemonStatus.STOPPED -> muted
    }
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.18f), DashboardShapes.ButtonShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = status.label,
            color = color,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.testTag("cluster_status_badge"),
        )
    }
}

@Composable
private fun DaemonInfoRow(
    label: String,
    value: String,
    tag: String,
    mutedColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = mutedColor, fontSize = 13.sp)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            color = MaterialTheme.colors.onSurface,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.testTag(tag),
        )
    }
}
