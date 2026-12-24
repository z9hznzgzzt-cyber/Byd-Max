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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Surface
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.ui.theme.DashboardShapes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ChecklistGreen = Color(0xFF2ECC71)
private val ChecklistRed = Color(0xFFE74C3C)

@Composable
fun AdbBootstrapScreen(
    snapshot: AdbBootstrapSnapshot,
    onRunFullChecklist: () -> Unit,
    onTestReconnect: () -> Unit,
    onOpenDevTools: () -> Unit,
    onOpenAutoStart: () -> Unit,
    onRegenerateKey: () -> Unit,
    onToggleByd100fSuspended: (Boolean) -> Unit,
    onBack: () -> Unit,
    launchFeedback: String? = null,
) {
    val colors = MaterialTheme.colors
    val mutedColor = colors.onSurface.copy(alpha = 0.72f)
    val actionBlocked = snapshot.blockedByMotion || snapshot.blockedBySimulation ||
        snapshot.state == AdbBootstrapState.PROBING_PORT || snapshot.setupRunning
    var confirmRegenerate by remember { mutableStateOf(false) }

    if (confirmRegenerate) {
        AlertDialog(
            onDismissRequest = { confirmRegenerate = false },
            backgroundColor = colors.surface,
            contentColor = colors.onSurface,
            title = {
                Text("Regenerar chave RSA?", fontWeight = FontWeight.Bold, color = colors.onSurface)
            },
            text = {
                Text(
                    "Isso apaga o par atual em noBackupFilesDir/adb_lab_key e gera uma nova identidade. Você precisará aceitar novamente o aviso de depuração USB na central.",
                    color = mutedColor,
                    fontSize = 14.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmRegenerate = false
                        onRegenerateKey()
                    },
                    shape = DashboardShapes.ButtonShape,
                    colors = ButtonDefaults.buttonColors(backgroundColor = ChecklistRed, contentColor = Color.White),
                ) {
                    Text("Regenerar")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRegenerate = false }) {
                    Text("Cancelar", color = colors.onSurface)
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
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Cabeçalho (ADB puro — zero controles de Cluster)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Configuração ADB Local",
                    color = colors.onBackground,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${snapshot.host}:${snapshot.port} · Loopback IPv4 offline (dadb)",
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
                body = "Pare o veículo (0 km/h) para testar, reativar o adbd ou alterar a configuração ADB.",
                accent = colors.secondary,
            )
        } else if (snapshot.blockedBySimulation) {
            AlertCard(
                title = "Modo Simular ativo",
                body = "Desative o modo Simular para conectar em ${snapshot.host}:${snapshot.port}.",
                accent = colors.secondary,
            )
        }

        if (!launchFeedback.isNullOrBlank()) {
            AlertCard(
                title = "Painel do sistema BYD",
                body = launchFeedback,
                accent = colors.primary,
            )
        }

        // Cartão de status e ações principais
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
                        text = stateLabel(snapshot.state, snapshot.setupRunning),
                        color = stateColor(snapshot.state, snapshot.setupRunning, colors.primary, colors.secondary, mutedColor),
                        tag = "adb_state_badge",
                    )
                }

                StatusRow(
                    label = "Endpoint ${snapshot.host}:${snapshot.port}",
                    value = portStatusText(snapshot),
                    valueTag = "adb_port_status",
                    mutedColor = mutedColor,
                )
                StatusRow(
                    label = "Serviço init.svc.adbd",
                    value = snapshot.adbdServiceState ?: "desconhecido",
                    valueTag = "adb_adbd_state",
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
                        label = "Fingerprint RSA (noBackupFilesDir)",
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
                StatusRow(
                    label = "Plataforma BYD100F",
                    value = if (snapshot.byd100fDetected) {
                        if (snapshot.byd100fSuspended) "Detectada · suspensa" else "Detectada · ativa"
                    } else {
                        "Não aplicável"
                    },
                    valueTag = "adb_byd100f_status",
                    mutedColor = mutedColor,
                )

                if (snapshot.byd100fDetected) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Recuperação automática BYD100F",
                                color = colors.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "Reaplica adb_enabled e flags wiress no boot com readback.",
                                color = mutedColor,
                                fontSize = 12.sp,
                            )
                        }
                        Switch(
                            checked = !snapshot.byd100fSuspended,
                            onCheckedChange = { enabled -> onToggleByd100fSuspended(!enabled) },
                            colors = SwitchDefaults.colors(checkedThumbColor = ChecklistGreen),
                        )
                    }
                }

                if (snapshot.nextRetryDelayMs > 0L) {
                    Text(
                        text = "Recuperação automática: tentativa ${snapshot.retryAttempt + 1} agendada em ${snapshot.nextRetryDelayMs / 1000L} s.",
                        color = mutedColor,
                        fontSize = 13.sp,
                    )
                } else if (snapshot.recoveryExhausted) {
                    Text(
                        text = "Recuperação automática pausada após atingir o limite de tentativas. Use o checklist abaixo para diagnosticar.",
                        color = ChecklistRed,
                        fontSize = 13.sp,
                    )
                }

                if (!snapshot.lastError.isNullOrBlank() && snapshot.state != AdbBootstrapState.CONNECTED) {
                    Text(
                        text = "Detalhe: ${snapshot.lastError}",
                        color = ChecklistRed,
                        fontSize = 13.sp,
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = onRunFullChecklist,
                    enabled = !actionBlocked,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("adb_run_checklist_button"),
                    shape = DashboardShapes.ButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = colors.primary,
                        contentColor = colors.onPrimary,
                    ),
                ) {
                    Text(
                        text = if (snapshot.setupRunning) "Executando checklist…" else "Executar checklist completo",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onTestReconnect,
                        enabled = !actionBlocked,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("adb_test_reconnect_button"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.55f)),
                    ) {
                        Text(
                            text = if (snapshot.state == AdbBootstrapState.PROBING_PORT) "Sondando…" else "Testar conexão",
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenDevTools,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("adb_open_devtools_button"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.30f)),
                    ) {
                        Text(
                            text = "Abrir BYD DevTools",
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (snapshot.appStartMgmtAvailable) {
                        OutlinedButton(
                            onClick = onOpenAutoStart,
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .testTag("adb_open_autostart_button"),
                            shape = DashboardShapes.ButtonShape,
                            border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
                        ) {
                            Text("Autostart BYD", color = colors.onSurface, fontSize = 13.sp)
                        }
                    }
                    OutlinedButton(
                        onClick = { confirmRegenerate = true },
                        enabled = !actionBlocked,
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .testTag("adb_regen_key_button"),
                        shape = DashboardShapes.ButtonShape,
                        border = BorderStroke(1.dp, ChecklistRed.copy(alpha = 0.45f)),
                    ) {
                        Text("Regenerar chave RSA", color = ChecklistRed, fontSize = 13.sp)
                    }
                }
            }
        }

        // CHECKLIST VISUAL VERDE / VERMELHO
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("adb_checklist_card"),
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
                    Text(
                        text = "Checklist de ativação ADB",
                        color = colors.onSurface,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    val summaryColor = when {
                        snapshot.failedStepsCount > 0 -> ChecklistRed
                        snapshot.requiredStepsCount > 0 && snapshot.requiredPassedCount == snapshot.requiredStepsCount -> ChecklistGreen
                        else -> mutedColor
                    }
                    StatusBadge(
                        text = "${snapshot.passedStepsCount} ok · ${snapshot.failedStepsCount} falha${if (snapshot.failedStepsCount == 1) "" else "s"}",
                        color = summaryColor,
                        tag = "adb_checklist_summary",
                    )
                }

                snapshot.checklist.forEach { item ->
                    ChecklistRow(item = item, mutedColor = mutedColor)
                }
            }
        }

        // Guia rápido de ativação inicial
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
                        "Instruções de ativação inicial"
                    },
                    color = colors.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                GuideStep(
                    number = "1",
                    text = "Com o veículo parado (0 km/h), toque em \"Abrir BYD DevTools\" e habilite as duas opções:\n• Wireless adb debug switch\n• Debug mode when USB is connected",
                    mutedColor = mutedColor,
                )
                GuideStep(
                    number = "2",
                    text = "Volte ao BYD Max e toque em \"Executar checklist completo\" para descobrir a porta, validar a chave RSA e aplicar permissões.",
                    mutedColor = mutedColor,
                )
                GuideStep(
                    number = "3",
                    text = "Quando surgir \"Permitir depuração USB?\", marque \"Sempre permitir\" e confirme. Qualquer etapa que falhar ficará destacada em vermelho acima com o motivo exato.",
                    mutedColor = mutedColor,
                )
            }
        }
    }
}

@Composable
private fun ChecklistRow(
    item: AdbChecklistItem,
    mutedColor: Color,
) {
    val colors = MaterialTheme.colors
    val accent = when (item.status) {
        AdbStepStatus.PASS -> ChecklistGreen
        AdbStepStatus.FAIL -> ChecklistRed
        AdbStepStatus.RUNNING -> colors.primary
        AdbStepStatus.PENDING, AdbStepStatus.SKIPPED -> mutedColor
    }
    val symbol = when (item.status) {
        AdbStepStatus.PASS -> "✓"
        AdbStepStatus.FAIL -> "✕"
        AdbStepStatus.RUNNING -> "…"
        AdbStepStatus.SKIPPED -> "—"
        AdbStepStatus.PENDING -> "○"
    }
    val borderColor = when (item.status) {
        AdbStepStatus.FAIL -> ChecklistRed.copy(alpha = 0.55f)
        AdbStepStatus.PASS -> ChecklistGreen.copy(alpha = 0.35f)
        AdbStepStatus.RUNNING -> colors.primary.copy(alpha = 0.45f)
        else -> colors.onSurface.copy(alpha = 0.10f)
    }
    val bgColor = when (item.status) {
        AdbStepStatus.FAIL -> ChecklistRed.copy(alpha = 0.08f)
        AdbStepStatus.PASS -> ChecklistGreen.copy(alpha = 0.06f)
        else -> colors.background.copy(alpha = 0.45f)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("adb_step_${item.id.name}"),
        shape = DashboardShapes.ButtonShape,
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        elevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .background(accent.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = symbol,
                    color = accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("adb_step_icon_${item.id.name}"),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${item.id.order}. ${item.id.title}",
                        color = colors.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = when (item.status) {
                            AdbStepStatus.PASS -> "OK"
                            AdbStepStatus.FAIL -> "FALHA"
                            AdbStepStatus.RUNNING -> "EXECUTANDO"
                            AdbStepStatus.SKIPPED -> "PULADO"
                            AdbStepStatus.PENDING -> "PENDENTE"
                        },
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = item.detail ?: item.id.description,
                    color = if (item.status == AdbStepStatus.FAIL) ChecklistRed else mutedColor,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
        }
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
private fun StatusBadge(text: String, color: Color, tag: String) {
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
            modifier = Modifier.testTag(tag),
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

private fun stateLabel(state: AdbBootstrapState, setupRunning: Boolean): String = when {
    setupRunning -> "Configurando…"
    state == AdbBootstrapState.IDLE -> "Inativo"
    state == AdbBootstrapState.PROBING_PORT -> "Sondando porta…"
    state == AdbBootstrapState.AWAITING_AUTH -> "Aguardando autorização RSA"
    state == AdbBootstrapState.CONNECTED -> "Conectado"
    state == AdbBootstrapState.NEEDS_MANUAL_ENABLE -> "Ativação manual necessária"
    else -> "Erro"
}

private fun stateColor(
    state: AdbBootstrapState,
    setupRunning: Boolean,
    primary: Color,
    secondary: Color,
    muted: Color,
): Color = when {
    setupRunning || state == AdbBootstrapState.PROBING_PORT -> primary
    state == AdbBootstrapState.CONNECTED -> ChecklistGreen
    state == AdbBootstrapState.ERROR -> ChecklistRed
    state == AdbBootstrapState.AWAITING_AUTH || state == AdbBootstrapState.NEEDS_MANUAL_ENABLE -> secondary
    else -> muted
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
