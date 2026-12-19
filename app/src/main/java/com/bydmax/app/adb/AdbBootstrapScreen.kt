package com.bydmax.app.adb

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.cluster.ClusterDaemonPanel
import com.bydmax.app.cluster.ClusterDaemonSnapshot
import com.bydmax.app.cluster.ClusterMode
import com.bydmax.app.ui.theme.DashboardShapes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdbBootstrapScreen(
    snapshot: AdbBootstrapSnapshot,
    onTestReconnect: () -> Unit,
    onBack: () -> Unit,
    clusterSnapshot: ClusterDaemonSnapshot? = null,
    onStartClusterDaemon: () -> Unit = {},
    onStopClusterDaemon: () -> Unit = {},
    onSelectClusterMode: (ClusterMode) -> Unit = {},
    onRestorePanelByd: () -> Unit = { onSelectClusterMode(ClusterMode.ORIGINAL_BYD) },
    clusterSkinsSection: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colors
    val mutedColor = colors.onSurface.copy(alpha = 0.72f)
    val actionBlocked = snapshot.blockedByMotion || snapshot.blockedBySimulation ||
        snapshot.state == AdbBootstrapState.PROBING_PORT

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "ADB Bootstrap Local",
                    color = colors.onBackground,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${snapshot.host}:${snapshot.port} · Loopback IPv4 offline",
                    color = mutedColor,
                    fontSize = 14.sp,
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

        if (snapshot.blockedByMotion) {
            AlertCard(
                title = "Bloqueado em movimento (SafetyGate)",
                body = "Pare o veículo (0 km/h) para testar, parear ou reconfigurar o ADB local.",
                accent = colors.secondary,
            )
        } else if (snapshot.blockedBySimulation) {
            AlertCard(
                title = "Modo Simular ativo",
                body = "Desative o modo Simular para testar a conexão real com 127.0.0.1:5555.",
                accent = colors.secondary,
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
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
                    Text(
                        text = "Estado da conexão",
                        color = mutedColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    StatusBadge(
                        text = stateLabel(snapshot.state),
                        color = stateColor(snapshot.state, colors.primary, colors.secondary, mutedColor),
                    )
                }

                StatusRow(
                    label = "Porta ${snapshot.host}:${snapshot.port}",
                    value = portStatusText(snapshot),
                    valueTag = "adb_port_status",
                    mutedColor = mutedColor,
                )
                StatusRow(
                    label = "Autorização RSA",
                    value = rsaStatusText(snapshot),
                    valueTag = "adb_rsa_status",
                    mutedColor = mutedColor,
                )
                if (!snapshot.rsaKeyFingerprint.isNullOrBlank()) {
                    StatusRow(
                        label = "Impressão digital RSA",
                        value = snapshot.rsaKeyFingerprint,
                        valueTag = "adb_rsa_fingerprint",
                        mutedColor = mutedColor,
                    )
                }
                StatusRow(
                    label = "Último teste (shell echo ok)",
                    value = echoResultText(snapshot),
                    valueTag = "adb_echo_result",
                    mutedColor = mutedColor,
                )

                if (snapshot.nextRetryDelayMs > 0L) {
                    Text(
                        text = "Recuperação automática: tentativa ${snapshot.retryAttempt + 1} agendada em ${snapshot.nextRetryDelayMs / 1000L} s.",
                        color = mutedColor,
                        fontSize = 13.sp,
                    )
                } else if (snapshot.recoveryExhausted) {
                    Text(
                        text = "Recuperação automática pausada após atingir o limite de tentativas. Use o botão abaixo quando a porta estiver aberta.",
                        color = colors.secondary,
                        fontSize = 13.sp,
                    )
                }

                if (!snapshot.lastError.isNullOrBlank() && snapshot.state != AdbBootstrapState.CONNECTED) {
                    Text(
                        text = "Detalhe: ${snapshot.lastError}",
                        color = colors.secondary,
                        fontSize = 13.sp,
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = onTestReconnect,
                    enabled = !actionBlocked,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("adb_test_reconnect_button"),
                    shape = DashboardShapes.ButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = colors.primary,
                        contentColor = colors.onPrimary,
                    ),
                ) {
                    Text(
                        text = when (snapshot.state) {
                            AdbBootstrapState.PROBING_PORT -> "Testando 127.0.0.1:5555…"
                            AdbBootstrapState.CONNECTED -> "Testar novamente (shell echo ok)"
                            else -> "Testar / Reconectar"
                        },
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        val highlightGuide = snapshot.state == AdbBootstrapState.NEEDS_MANUAL_ENABLE ||
            snapshot.state == AdbBootstrapState.AWAITING_AUTH ||
            !snapshot.portOpen

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("adb_manual_guide"),
            shape = DashboardShapes.CardShape,
            color = colors.surface,
            border = if (highlightGuide) BorderStroke(1.dp, colors.primary.copy(alpha = 0.45f)) else null,
            elevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (snapshot.state == AdbBootstrapState.AWAITING_AUTH) {
                        "Confirme a autorização RSA na central"
                    } else {
                        "Guia de ativação inicial (porta 5555 fechada)"
                    },
                    color = colors.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                GuideStep(
                    number = "1",
                    text = "Com o veículo estacionado (0 km/h), habilite a Depuração USB / ADB TCP na central DiLink (ou execute `adb tcpip 5555` na ativação inicial).",
                    mutedColor = mutedColor,
                )
                GuideStep(
                    number = "2",
                    text = "Toque em \"Testar / Reconectar\" para abrir o handshake local em 127.0.0.1:5555 com a chave RSA privada do BYD Max.",
                    mutedColor = mutedColor,
                )
                GuideStep(
                    number = "3",
                    text = "Quando surgir o diálogo \"Permitir depuração USB?\", marque \"Sempre permitir\" e confirme. O BYD Max reconectará automaticamente após reboot ou sleep.",
                    mutedColor = mutedColor,
                )
            }
        }

        if (clusterSnapshot != null) {
            ClusterDaemonPanel(
                snapshot = clusterSnapshot,
                onStartDaemon = onStartClusterDaemon,
                onStopDaemon = onStopClusterDaemon,
                onSelectMode = onSelectClusterMode,
                onRestorePanelByd = onRestorePanelByd,
            )
        }

        clusterSkinsSection?.invoke()
    }
}

@Composable
private fun AlertCard(
    title: String,
    body: String,
    accent: Color,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = DashboardShapes.CardShape,
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
        elevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = title, color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(text = body, color = MaterialTheme.colors.onSurface, fontSize = 13.sp)
        }
    }
}

@Composable
private fun StatusBadge(text: String, color: Color) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.18f), DashboardShapes.ButtonShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.testTag("adb_state_badge"),
        )
    }
}

@Composable
private fun StatusRow(
    label: String,
    value: String,
    valueTag: String,
    mutedColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = mutedColor, fontSize = 14.sp)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            color = MaterialTheme.colors.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.testTag(valueTag),
        )
    }
}

@Composable
private fun GuideStep(
    number: String,
    text: String,
    mutedColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = "$number.",
            color = MaterialTheme.colors.primary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = text,
            color = mutedColor,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
    }
}

private fun stateLabel(state: AdbBootstrapState): String = when (state) {
    AdbBootstrapState.IDLE -> "Inativo"
    AdbBootstrapState.PROBING_PORT -> "Sondando porta…"
    AdbBootstrapState.AWAITING_AUTH -> "Aguardando autorização RSA"
    AdbBootstrapState.CONNECTED -> "Conectado"
    AdbBootstrapState.NEEDS_MANUAL_ENABLE -> "Ativação manual necessária"
    AdbBootstrapState.ERROR -> "Erro"
}

private fun stateColor(
    state: AdbBootstrapState,
    primary: Color,
    secondary: Color,
    muted: Color,
): Color = when (state) {
    AdbBootstrapState.CONNECTED -> Color(0xFF2ECC71)
    AdbBootstrapState.PROBING_PORT -> primary
    AdbBootstrapState.AWAITING_AUTH, AdbBootstrapState.NEEDS_MANUAL_ENABLE, AdbBootstrapState.ERROR -> secondary
    AdbBootstrapState.IDLE -> muted
}

private fun portStatusText(snapshot: AdbBootstrapSnapshot): String = when {
    snapshot.state == AdbBootstrapState.PROBING_PORT -> "Sondando…"
    snapshot.portOpen -> "Aberta"
    snapshot.lastProbeAtMs == 0L -> "Não verificada"
    else -> "Fechada"
}

private fun rsaStatusText(snapshot: AdbBootstrapSnapshot): String = when {
    snapshot.rsaAuthorized -> "Autorizada"
    snapshot.state == AdbBootstrapState.AWAITING_AUTH -> "Aguardando aceite na central"
    snapshot.rsaKeyReady -> "Chave RSA local pronta (pendente)"
    else -> "Não gerada"
}

private fun echoResultText(snapshot: AdbBootstrapSnapshot): String {
    val out = snapshot.lastEchoOutput
    if (!out.isNullOrBlank()) {
        val time = if (snapshot.lastSuccessAtMs > 0L) {
            " · " + SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date(snapshot.lastSuccessAtMs))
        } else {
            ""
        }
        return "$out$time"
    }
    return when (snapshot.state) {
        AdbBootstrapState.PROBING_PORT -> "Executando…"
        AdbBootstrapState.AWAITING_AUTH -> "Aguardando RSA"
        AdbBootstrapState.NEEDS_MANUAL_ENABLE -> "Porta fechada"
        AdbBootstrapState.ERROR -> "Falhou"
        else -> "—"
    }
}
