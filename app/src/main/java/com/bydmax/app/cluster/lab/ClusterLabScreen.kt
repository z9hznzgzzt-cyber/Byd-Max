package com.bydmax.app.cluster.lab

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
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Surface
import androidx.compose.material.Switch
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.TextFieldDefaults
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bydmax.app.cluster.ClusterDaemonSnapshot
import com.bydmax.app.cluster.ClusterDaemonStatus
import com.bydmax.app.ui.theme.DashboardShapes
import kotlinx.coroutines.delay

enum class ClusterLabTab(val label: String) {
    PROBE("1. Sonda & Canal 8"),
    SNAPSHOTS("2. Snapshots & Diff"),
    RECORDER("3. Gravador de Sessão"),
    BACKUP_SAFETY("4. Backup & Segurança"),
    PHASE2("5. Fase 2"),
}

/**
 * Interface Jetpack Compose do Laboratório de Engenharia do Cluster (Versão 0.7.4 · Fase 2).
 * Projetada para alta legibilidade no painel 12,8" (1920×1080), reutilizando `DashboardTheme` (`ui/theme/`).
 */
@Composable
fun ClusterLabScreen(
    daemonSnapshot: ClusterDaemonSnapshot,
    uiState: ClusterLabUiState,
    onBack: () -> Unit,
    onStartDaemon: () -> Unit,
    onRunFullProbe: () -> Unit,
    onQueryChannel8Only: () -> Unit,
    onRefreshPassiveBuffer: () -> Unit,
    onClearPassiveBuffer: () -> Unit,
    onCaptureSnapshot: (String) -> Unit,
    onRefreshSnapshots: () -> Unit,
    onSelectSnapshotA: (String) -> Unit,
    onSelectSnapshotB: (String) -> Unit,
    onExportDiff: () -> Unit,
    onStartRecording: (String) -> Unit,
    onStopRecording: () -> Unit,
    onCaptureManualSample: () -> Unit,
    onPollRecorderStatus: () -> Unit,
    onCreateBackup: () -> Unit,
    onRefreshBackupsAndJournal: () -> Unit,
    onVerifyBackup: (String) -> Unit,
    onRestoreBackupConfirmed: (String) -> Unit,
    onTestSafeReturn: () -> Unit,
    onConfigureDeadMan: (Boolean, Long) -> Unit,
    onRefreshPhase2: () -> Unit = {},
    onStartPhase2Projection: () -> Unit = {},
    onRestorePhase2TwoStage: () -> Unit = {},
    onSelectPhase2Rcc: (String) -> Unit = {},
    onInstallPhase2RccConfirmed: (String) -> Unit = {},
    onUpdatePhase2Checklist: ((Phase2ValidationChecklist) -> Phase2ValidationChecklist) -> Unit = {},
    presentationShowing: Boolean = false,
    presentationDisplaySummary: String = "display secundário ausente",
) {
    val colors = MaterialTheme.colors
    val muted = colors.onSurface.copy(alpha = 0.72f)
    var activeTab by remember { mutableStateOf(ClusterLabTab.PROBE) }
    var pendingRestoreBackup by remember { mutableStateOf<BackupManifest?>(null) }
    var pendingInstallRcc by remember { mutableStateOf<RccCandidateInfo?>(null) }

    val daemonActive = daemonSnapshot.status == ClusterDaemonStatus.ACTIVE

    // Atualiza contadores do gravador em tempo real enquanto estiver capturando
    LaunchedEffect(uiState.recorderStatus.running) {
        while (uiState.recorderStatus.running) {
            delay(1_200L)
            onPollRecorderStatus()
        }
    }

    // Diálogo explícito de confirmação para restauração manual de backup
    pendingRestoreBackup?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingRestoreBackup = null },
            backgroundColor = colors.surface,
            title = {
                Text(
                    "Confirmar Restauração Manual",
                    color = colors.onSurface,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    "Deseja restaurar o backup '${target.backupId}' (${target.totalFiles} arquivos, ${formatBytes(target.totalBytes)})?\n\n" +
                        "Todos os arquivos passarão por pré-validação SHA-256 antes da cópia e validação pós-cópia após a restauração.",
                    color = colors.onSurface,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val id = target.backupId
                        pendingRestoreBackup = null
                        onRestoreBackupConfirmed(id)
                    },
                    colors = ButtonDefaults.buttonColors(Color(0xFFD32F2F), Color.White),
                ) {
                    Text("Confirmar Restauração")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreBackup = null }) {
                    Text("Cancelar", color = colors.onSurface)
                }
            },
        )
    }

    // Diálogo explícito de confirmação para instalação CMDID_5_SET_TRANSLATE em marcha P
    pendingInstallRcc?.let { rcc ->
        AlertDialog(
            onDismissRequest = { pendingInstallRcc = null },
            backgroundColor = colors.surface,
            title = {
                Text(
                    "Confirmar Instalação .rcc (Marcha P)",
                    color = colors.onSurface,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    "Instalar '${rcc.fileName}' (${formatBytes(rcc.sizeBytes)}) via CMDID_5_SET_TRANSLATE?\n\n" +
                        "Travas ativas:\n• Marcha P: ${uiState.parkStatusDetail}\n" +
                        "• Header 'qres': ${if (rcc.isQresValid) "OK" else "INVÁLIDO"}\n" +
                        "• Compatibilidade uiVersion: ${if (rcc.matchesUiVersion) "OK" else "INVÁLIDO"}\n" +
                        "• Backup automático SHA-256 de /sdcard/.cluster/translate\n" +
                        "• Journal DIRTY write-before-send antes da cópia e envio",
                    color = colors.onSurface,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = rcc.fileName
                        pendingInstallRcc = null
                        onInstallPhase2RccConfirmed(name)
                    },
                    enabled = uiState.isParkConfirmed && rcc.eligible,
                    colors = ButtonDefaults.buttonColors(Color(0xFFE67E22), Color.White),
                ) {
                    Text("Instalar em Marcha P")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingInstallRcc = null }) {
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
            .padding(20.dp)
            .testTag("cluster_lab_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Cabeçalho global
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Lab Engenharia Cluster · 0.7.4 (Fase 2)",
                    color = colors.onBackground,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Canal 8 controlado (cmdId=2..4 bloqueados) · Whitelist type=1000 {0,16,17,18,35} ≥ 1100 ms",
                    color = muted,
                    fontSize = 12.sp,
                )
            }
            Spacer(Modifier.width(12.dp))
            StatusChip(
                text = "Daemon: ${daemonSnapshot.status.label}",
                color = if (daemonActive) Color(0xFF2ECC71) else colors.secondary,
            )
            Spacer(Modifier.width(8.dp))
            val journalColor = when (uiState.journalRecord.state) {
                ClusterJournalState.CLEAN -> Color(0xFF2ECC71)
                ClusterJournalState.DIRTY -> Color(0xFFE67E22)
                ClusterJournalState.RECOVERY_NEEDED -> Color(0xFFE74C3C)
            }
            StatusChip(
                text = "Journal: ${uiState.journalRecord.state.name}",
                color = journalColor,
            )
            Spacer(Modifier.width(10.dp))
            if (!daemonActive) {
                Button(
                    onClick = onStartDaemon,
                    shape = DashboardShapes.ButtonShape,
                    colors = ButtonDefaults.buttonColors(colors.primary, colors.onPrimary),
                ) {
                    Text("Iniciar Daemon", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(8.dp))
            }
            OutlinedButton(
                onClick = onBack,
                shape = DashboardShapes.ButtonShape,
                border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.25f)),
            ) {
                Text("Voltar", color = colors.onSurface)
            }
        }

        // Banner de status / erro / progresso
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = if (uiState.errorBanner != null) Color(0xFF5D1F1A) else colors.surface,
            elevation = 0.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = when {
                        uiState.busy -> "⏳ ${uiState.busyMessage}"
                        uiState.errorBanner != null -> "⚠ ${uiState.errorBanner}"
                        else -> uiState.statusBanner
                    },
                    color = if (uiState.errorBanner != null) Color.White else colors.onSurface,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (uiState.recorderStatus.running) {
                    Spacer(Modifier.width(10.dp))
                    StatusChip(text = "● REC ${uiState.recorderStatus.elapsedMs / 1000}s", color = Color(0xFFE74C3C))
                }
            }
        }

        // Barra de 4 abas
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ClusterLabTab.entries.forEach { tab ->
                val selected = tab == activeTab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(DashboardShapes.ButtonShape)
                        .background(if (selected) colors.primary else colors.surface)
                        .border(
                            1.dp,
                            if (selected) colors.primary else colors.onSurface.copy(alpha = 0.18f),
                            DashboardShapes.ButtonShape,
                        )
                        .clickable {
                            activeTab = tab
                            if (tab == ClusterLabTab.SNAPSHOTS) onRefreshSnapshots()
                            if (tab == ClusterLabTab.BACKUP_SAFETY) onRefreshBackupsAndJournal()
                            if (tab == ClusterLabTab.PHASE2) onRefreshPhase2()
                        }
                        .testTag("lab_tab_${tab.name}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tab.label,
                        color = if (selected) colors.onPrimary else colors.onSurface,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Conteúdo rolável da aba ativa
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (activeTab) {
                ClusterLabTab.PROBE -> ProbeAndChannel8Tab(
                    daemonActive = daemonActive,
                    uiState = uiState,
                    onRunFullProbe = onRunFullProbe,
                    onQueryChannel8Only = onQueryChannel8Only,
                    onRefreshPassiveBuffer = onRefreshPassiveBuffer,
                    onClearPassiveBuffer = onClearPassiveBuffer,
                )

                ClusterLabTab.SNAPSHOTS -> SnapshotsAndDiffTab(
                    daemonActive = daemonActive,
                    uiState = uiState,
                    onCaptureSnapshot = onCaptureSnapshot,
                    onRefreshSnapshots = onRefreshSnapshots,
                    onSelectSnapshotA = onSelectSnapshotA,
                    onSelectSnapshotB = onSelectSnapshotB,
                    onExportDiff = onExportDiff,
                )

                ClusterLabTab.RECORDER -> SessionRecorderTab(
                    daemonActive = daemonActive,
                    uiState = uiState,
                    onStartRecording = onStartRecording,
                    onStopRecording = onStopRecording,
                    onCaptureManualSample = onCaptureManualSample,
                    onPollRecorderStatus = onPollRecorderStatus,
                )

                ClusterLabTab.BACKUP_SAFETY -> BackupAndSafetyTab(
                    daemonActive = daemonActive,
                    uiState = uiState,
                    onCreateBackup = onCreateBackup,
                    onRefreshBackupsAndJournal = onRefreshBackupsAndJournal,
                    onVerifyBackup = onVerifyBackup,
                    onRequestRestoreBackup = { pendingRestoreBackup = it },
                    onTestSafeReturn = onTestSafeReturn,
                    onConfigureDeadMan = onConfigureDeadMan,
                )

                ClusterLabTab.PHASE2 -> Phase2Tab(
                    daemonActive = daemonActive,
                    uiState = uiState,
                    presentationShowing = presentationShowing,
                    presentationDisplaySummary = presentationDisplaySummary,
                    onRefreshPhase2 = onRefreshPhase2,
                    onStartProjection = onStartPhase2Projection,
                    onRestoreTwoStage = onRestorePhase2TwoStage,
                    onSelectRcc = onSelectPhase2Rcc,
                    onRequestInstallRcc = { pendingInstallRcc = it },
                    onUpdateChecklist = onUpdatePhase2Checklist,
                )
            }
        }
    }
}

@Composable
private fun ProbeAndChannel8Tab(
    daemonActive: Boolean,
    uiState: ClusterLabUiState,
    onRunFullProbe: () -> Unit,
    onQueryChannel8Only: () -> Unit,
    onRefreshPassiveBuffer: () -> Unit,
    onClearPassiveBuffer: () -> Unit,
) {
    val colors = MaterialTheme.colors
    val muted = colors.onSurface.copy(alpha = 0.72f)
    val snap = uiState.lastProbeSnapshot

    LabCard("Ações da Sonda (100% Somente-Leitura · uid 2000)") {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onRunFullProbe,
                enabled = daemonActive && !uiState.busy,
                modifier = Modifier.weight(1f).height(46.dp).testTag("lab_run_full_probe_btn"),
                shape = DashboardShapes.ButtonShape,
                colors = ButtonDefaults.buttonColors(colors.primary, colors.onPrimary),
            ) {
                Text("Executar Sonda Completa", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = onQueryChannel8Only,
                enabled = daemonActive && !uiState.busy,
                modifier = Modifier.weight(1f).height(46.dp).testTag("lab_query_ch8_btn"),
                shape = DashboardShapes.ButtonShape,
            ) {
                Text("Consultar Canal 8 (1001/0..4)", color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (!daemonActive) {
            Text("Inicie o daemon uid 2000 acima para ler props, autoservice, /cluster e Canal 8.", color = colors.secondary, fontSize = 12.sp)
        }
    }

    LabCard("Ambiente, Props & INSTRUMENT_NAVI_TYPE") {
        if (snap == null) {
            Text("Nenhuma sonda executada ainda.", color = muted, fontSize = 13.sp)
        } else {
            LabKvRow("apps.setting.product.inswver", snap.env.inswver.ifBlank { "(vazio)" })
            LabKvRow("ro.build.system.fission_single_os", snap.env.fissionSingleOs.ifBlank { "(vazio)" })
            LabKvRow("Caminho esperado do cluster", snap.env.expectedClusterPath)
            Text(snap.env.expectedPathReason, color = muted, fontSize = 11.sp)
            LabKvRow("Display cluster detectado", snap.detectedClusterDisplay.summary())
            LabKvRow(
                "INSTRUMENT_NAVI_TYPE (1007 / 0x40C03032)",
                "${snap.instrumentNaviType.label} [${snap.instrumentNaviType.methodUsed}]",
            )
            if (snap.instrumentNaviType.detail.isNotBlank()) {
                Text(snap.instrumentNaviType.detail, color = muted, fontSize = 11.sp)
            }
            snap.env.serviceChecks.forEach { (k, v) ->
                LabKvRow(k, v)
            }
            if (snap.env.autoContainerMarkers.isNotEmpty()) {
                LabKvRow("Marcadores AutoContainerNative", snap.env.autoContainerMarkers.joinToString(", "))
            }
        }
    }

    LabCard("Inventário Recursivo (/sdcard/.cluster/ e /cluster/)") {
        if (snap == null || snap.inventories.isEmpty()) {
            Text("Execute a sonda para inventariar ambos os caminhos com SHA-256.", color = muted, fontSize = 13.sp)
        } else {
            snap.inventories.forEach { inv ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(inv.rootPath, color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    StatusChip(inv.rootStatus.name, dirStatusColor(inv.rootStatus))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    inv.subfolders.forEach { sub ->
                        StatusChip(
                            text = "${sub.name}: ${sub.status.name} (${sub.fileCount})",
                            color = dirStatusColor(sub.status),
                        )
                    }
                }
                if (inv.files.isNotEmpty()) {
                    MonoBox {
                        inv.files.take(25).forEach { f ->
                            val shaShort = f.sha256?.take(12) ?: f.sha256Status
                            Text(
                                text = "${f.relativePath}  (${formatBytes(f.sizeBytes)})  sha256=$shaShort",
                                color = colors.onSurface,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        if (inv.files.size > 25) {
                            Text("… +${inv.files.size - 25} arquivos (todos salvos no Snapshot JSON)", color = muted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }

    LabCard("Respostas Canal 8 · ClusterToPadRes (1001/0..4)") {
        val queries = snap?.channel8Queries.orEmpty()
        if (queries.isEmpty()) {
            Text("Nenhuma consulta CMDID_1_QUERY executada ainda.", color = muted, fontSize = 13.sp)
        } else {
            queries.forEach { q ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = colors.background.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.14f)),
                    elevation = 0.dp,
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "1001/${q.subId} · ${q.subIdName}",
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            StatusChip(
                                text = when {
                                    q.responded -> "OK ${q.latencyMs}ms"
                                    q.timedOut -> "TIMEOUT ${q.latencyMs}ms"
                                    else -> "RC=${q.sendReturnCode ?: "?"}"
                                },
                                color = if (q.responded) Color(0xFF2ECC71) else Color(0xFFE67E22),
                            )
                        }
                        Text(q.statusSummary, color = muted, fontSize = 11.sp)
                        q.response?.let { res ->
                            Text(
                                text = res.formatCompact(),
                                color = colors.onSurface,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
            }
        }
    }

    LabCard("Buffer Circular Passivo IContainerCallback (últimos 200 eventos)") {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onRefreshPassiveBuffer,
                enabled = daemonActive && !uiState.busy,
                shape = DashboardShapes.ButtonShape,
            ) { Text("Atualizar (${uiState.passiveEvents.size})", color = colors.onSurface, fontSize = 12.sp) }
            OutlinedButton(
                onClick = onClearPassiveBuffer,
                enabled = daemonActive && !uiState.busy,
                shape = DashboardShapes.ButtonShape,
            ) { Text("Limpar Buffer", color = colors.onSurface, fontSize = 12.sp) }
        }
        MonoBox {
            if (uiState.passiveEvents.isEmpty()) {
                Text("Nenhum pacote capturado no IContainerCallback ainda.", color = muted, fontSize = 11.sp)
            } else {
                uiState.passiveEvents.takeLast(20).reversed().forEach { ev ->
                    val detail = ev.decoded?.formatCompact() ?: "int=${ev.intArg} str=${ev.strArg} len=${ev.payloadSize} hex=${ev.payloadHex?.take(24)}"
                    Text(
                        text = "#${ev.seq} [${ev.timestampMs}] ch=${ev.channel} ${ev.methodName}: $detail",
                        color = colors.onSurface,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SnapshotsAndDiffTab(
    daemonActive: Boolean,
    uiState: ClusterLabUiState,
    onCaptureSnapshot: (String) -> Unit,
    onRefreshSnapshots: () -> Unit,
    onSelectSnapshotA: (String) -> Unit,
    onSelectSnapshotB: (String) -> Unit,
    onExportDiff: () -> Unit,
) {
    val colors = MaterialTheme.colors
    val muted = colors.onSurface.copy(alpha = 0.72f)
    var labelInput by remember { mutableStateOf("Antes DashArc") }

    LabCard("Capturar Snapshot Completo (salvo em files/cluster_lab/)") {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Antes DashArc", "Durante DashArc", "Depois DashArc").forEach { preset ->
                OutlinedButton(
                    onClick = { labelInput = preset },
                    modifier = Modifier.weight(1f).height(38.dp),
                    shape = DashboardShapes.ButtonShape,
                ) {
                    Text(preset, color = colors.onSurface, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = labelInput,
                onValueChange = { labelInput = it },
                label = { Text("Rótulo do Snapshot", color = muted) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = TextFieldDefaults.outlinedTextFieldColors(
                    textColor = colors.onSurface,
                    focusedBorderColor = colors.primary,
                    unfocusedBorderColor = colors.onSurface.copy(alpha = 0.25f),
                ),
            )
            Button(
                onClick = { onCaptureSnapshot(labelInput) },
                enabled = daemonActive && !uiState.busy,
                modifier = Modifier.height(52.dp).testTag("lab_capture_snapshot_btn"),
                shape = DashboardShapes.ButtonShape,
                colors = ButtonDefaults.buttonColors(colors.primary, colors.onPrimary),
            ) {
                Text("Capturar Snapshot", fontWeight = FontWeight.Bold)
            }
        }
    }

    LabCard("Snapshots Salvos (${uiState.savedSnapshots.size}) — Selecione A e B") {
        OutlinedButton(onClick = onRefreshSnapshots, shape = DashboardShapes.ButtonShape) {
            Text("Recarregar de cluster_lab/", color = colors.onSurface, fontSize = 12.sp)
        }
        if (uiState.savedSnapshots.isEmpty()) {
            Text("Nenhum snapshot salvo em /sdcard/Android/data/com.bydmax.app/files/cluster_lab/.", color = muted, fontSize = 12.sp)
        } else {
            uiState.savedSnapshots.forEach { snap ->
                val isA = snap.id == uiState.selectedSnapshotAId
                val isB = snap.id == uiState.selectedSnapshotBId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.background.copy(alpha = 0.6f))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${snap.label} (${snap.id})", color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "Navi=${snap.instrumentNaviType.label} · Arquivos=${snap.inventories.sumOf { it.files.size }} · Displays=${snap.displays.size}",
                            color = muted,
                            fontSize = 11.sp,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SelectableMiniChip("A", isA) { onSelectSnapshotA(snap.id) }
                        SelectableMiniChip("B", isB) { onSelectSnapshotB(snap.id) }
                    }
                }
            }
        }
    }

    LabCard("Comparador Automático · Snapshot A vs. Snapshot B") {
        val diff = uiState.diffReport
        if (diff == null) {
            Text("Selecione dois snapshots distintos (A e B) acima para gerar o diff automático.", color = muted, fontSize = 13.sp)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "A: ${diff.snapshotALabel}  →  B: ${diff.snapshotBLabel}",
                    color = colors.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
                Button(
                    onClick = onExportDiff,
                    shape = DashboardShapes.ButtonShape,
                    colors = ButtonDefaults.buttonColors(colors.primary, colors.onPrimary),
                ) {
                    Text("Exportar Diff JSON", fontSize = 12.sp)
                }
            }
            Text(diff.summaryLine, color = colors.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            uiState.lastExportedDiffPath?.let { path ->
                Text("Último diff exportado: $path", color = muted, fontSize = 11.sp)
            }

            MonoBox {
                if (!diff.hasAnyDifference) {
                    Text("Zero diferenças entre Snapshot A e Snapshot B.", color = Color(0xFF2ECC71), fontSize = 12.sp)
                } else {
                    if (diff.fileDiffs.isNotEmpty()) {
                        Text("── ARQUIVOS (${diff.fileDiffs.size}) ──", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        diff.fileDiffs.forEach { fd ->
                            val sym = when (fd.changeType) {
                                FileChangeType.ADDED -> "+"
                                FileChangeType.REMOVED -> "-"
                                FileChangeType.MODIFIED -> "~"
                            }
                            Text(
                                text = "$sym ${fd.rootPath}/${fd.relativePath} | size: ${fd.sizeA ?: "-"} -> ${fd.sizeB ?: "-"} | sha: ${fd.sha256A?.take(8) ?: "-"} -> ${fd.sha256B?.take(8) ?: "-"}",
                                color = colors.onSurface,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                    if (diff.naviTypeDiff != null || diff.propDiffs.isNotEmpty()) {
                        Text("── PROPS & INSTRUMENT_NAVI_TYPE ──", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        diff.naviTypeDiff?.let { nd ->
                            Text("${nd.field}: ${nd.valueA} -> ${nd.valueB}", color = colors.onSurface, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                        diff.propDiffs.forEach { pd ->
                            Text("${pd.field}: ${pd.valueA} -> ${pd.valueB}", color = colors.onSurface, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                    if (diff.channel8Diffs.isNotEmpty()) {
                        Text("── CANAL 8 (1001/0..4) ──", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        diff.channel8Diffs.forEach { cd ->
                            Text("1001/${cd.subId}(${cd.subIdName}).${cd.field}: ${cd.valueA} -> ${cd.valueB}", color = colors.onSurface, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                    if (diff.displayDiffs.isNotEmpty() || diff.windowDiffs.isNotEmpty()) {
                        Text("── DISPLAYS & JANELAS ──", color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        diff.displayDiffs.forEach { d -> Text(d, color = colors.onSurface, fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
                        diff.windowDiffs.forEach { w -> Text(w, color = colors.onSurface, fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionRecorderTab(
    daemonActive: Boolean,
    uiState: ClusterLabUiState,
    onStartRecording: (String) -> Unit,
    onStopRecording: () -> Unit,
    onCaptureManualSample: () -> Unit,
    onPollRecorderStatus: () -> Unit,
) {
    val colors = MaterialTheme.colors
    val muted = colors.onSurface.copy(alpha = 0.72f)
    val rec = uiState.recorderStatus
    var sessionLabel by remember { mutableStateOf("dasharc_capture") }

    LabCard("Gravador de Sessão ao Vivo (Somente-Leitura · máx 5 min / 10 MB)") {
        Text(
            "Grava simultaneamente: logcat filtrado (11 tags de cluster), file watcher (~300 ms) em /sdcard/.cluster e /cluster, " +
                "dumpsys display/window/activity/SurfaceFlinger (~1,5 s) e buffer passivo IContainerCallback.",
            color = muted,
            fontSize = 12.sp,
        )
        OutlinedTextField(
            value = sessionLabel,
            onValueChange = { sessionLabel = it },
            label = { Text("Nome da sessão", color = muted) },
            singleLine = true,
            enabled = !rec.running,
            modifier = Modifier.fillMaxWidth(),
            colors = TextFieldDefaults.outlinedTextFieldColors(
                textColor = colors.onSurface,
                focusedBorderColor = colors.primary,
                unfocusedBorderColor = colors.onSurface.copy(alpha = 0.25f),
            ),
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { if (rec.running) onStopRecording() else onStartRecording(sessionLabel) },
                enabled = daemonActive && !uiState.busy,
                modifier = Modifier.weight(1f).height(48.dp).testTag("lab_recorder_toggle_btn"),
                shape = DashboardShapes.ButtonShape,
                colors = ButtonDefaults.buttonColors(
                    backgroundColor = if (rec.running) Color(0xFFD32F2F) else colors.primary,
                    contentColor = Color.White,
                ),
            ) {
                Text(if (rec.running) "Parar Captura e Salvar" else "Iniciar Captura", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = onCaptureManualSample,
                enabled = daemonActive && rec.running,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = DashboardShapes.ButtonShape,
            ) {
                Text("Capturar Amostra Manual", color = colors.onSurface, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onPollRecorderStatus,
                enabled = daemonActive,
                modifier = Modifier.height(48.dp),
                shape = DashboardShapes.ButtonShape,
            ) {
                Text("Atualizar", color = colors.onSurface)
            }
        }
    }

    LabCard("Contadores em Tempo Real") {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricTile("Tempo", "${rec.elapsedMs / 1000}s / ${rec.maxDurationMs / 1000}s", Modifier.weight(1f))
            MetricTile("Tamanho Est.", "${formatBytes(rec.estimatedBytes)} / 10 MB", Modifier.weight(1f))
            MetricTile("Logcat", "${rec.logcatLines} linhas", Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricTile("File Watcher", "${rec.fileEventsCount} eventos", Modifier.weight(1f))
            MetricTile("Amostras Dumpsys", "${rec.periodicSamplesCount}", Modifier.weight(1f))
            MetricTile("Canal 8 Passivo", "${rec.channel8EventsCount}", Modifier.weight(1f))
        }
        rec.savedJsonPath?.let { LabKvRow("Pacote JSON", it) }
        rec.savedLogcatPath?.let { LabKvRow("Logcat Filtrado", it) }
        if (rec.stopReason.isNotBlank()) LabKvRow("Motivo encerramento", rec.stopReason)
    }

    LabCard("Eventos Recentes da Sessão") {
        MonoBox {
            if (rec.recentHighlights.isEmpty() && rec.recentFileEvents.isEmpty()) {
                Text("Inicie uma captura para acompanhar eventos em tempo real.", color = muted, fontSize = 11.sp)
            } else {
                rec.recentHighlights.reversed().forEach { line ->
                    Text(line, color = colors.onSurface, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
private fun BackupAndSafetyTab(
    daemonActive: Boolean,
    uiState: ClusterLabUiState,
    onCreateBackup: () -> Unit,
    onRefreshBackupsAndJournal: () -> Unit,
    onVerifyBackup: (String) -> Unit,
    onRequestRestoreBackup: (BackupManifest) -> Unit,
    onTestSafeReturn: () -> Unit,
    onConfigureDeadMan: (Boolean, Long) -> Unit,
) {
    val colors = MaterialTheme.colors
    val muted = colors.onSurface.copy(alpha = 0.72f)
    val journal = uiState.journalRecord

    LabCard("Backup 1-Clique (/sdcard/BYDMax/cluster_backup/)") {
        Text(
            "Copia /sdcard/.cluster/ e /cluster/ sob uid 2000 com manifesto SHA-256 verificado pós-cópia (sobrevive a adb uninstall e nunca altera a origem).",
            color = muted,
            fontSize = 12.sp,
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onCreateBackup,
                enabled = daemonActive && !uiState.busy,
                modifier = Modifier.weight(1f).height(46.dp).testTag("lab_create_backup_btn"),
                shape = DashboardShapes.ButtonShape,
                colors = ButtonDefaults.buttonColors(colors.primary, colors.onPrimary),
            ) {
                Text("Backup 1-Clique (SHA-256)", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = onRefreshBackupsAndJournal,
                enabled = daemonActive && !uiState.busy,
                modifier = Modifier.height(46.dp),
                shape = DashboardShapes.ButtonShape,
            ) {
                Text("Atualizar Lista", color = colors.onSurface)
            }
        }

        uiState.lastVerifyResult?.let { vr ->
            Text("Verificação (${vr.backupId}): ${vr.detail}", color = if (vr.ok) Color(0xFF2ECC71) else colors.secondary, fontSize = 12.sp)
        }
        uiState.lastRestoreResult?.let { rr ->
            Text("Restauração (${rr.backupId}): ${rr.detail}", color = if (rr.ok) Color(0xFF2ECC71) else colors.secondary, fontSize = 12.sp)
        }

        if (uiState.backups.isEmpty()) {
            Text("Nenhum backup listado ainda.", color = muted, fontSize = 12.sp)
        } else {
            uiState.backups.forEach { b ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.background.copy(alpha = 0.6f))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(b.backupId, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "${b.totalFiles} arquivos · ${formatBytes(b.totalBytes)} · SHA-256 ${if (b.verifiedAfterCopy) "OK" else "FALHA"}",
                            color = muted,
                            fontSize = 11.sp,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onVerifyBackup(b.backupId) },
                            enabled = daemonActive && !uiState.busy,
                            shape = DashboardShapes.ButtonShape,
                        ) { Text("Verificar", color = colors.onSurface, fontSize = 12.sp) }
                        Button(
                            onClick = { onRequestRestoreBackup(b) },
                            enabled = daemonActive && !uiState.busy,
                            shape = DashboardShapes.ButtonShape,
                            colors = ButtonDefaults.buttonColors(Color(0xFFE67E22), Color.White),
                        ) { Text("Restaurar", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }

    LabCard("Journal DIRTY/CLEAN & Dead-Man Switch (/data/local/tmp/bydmax_cluster_journal.json)") {
        LabKvRow("Estado atual", "${journal.state.name}${if (journal.restoreBlocked) " · BLOQUEADO ATÉ RC=0" else ""}")
        LabKvRow("Último comando", journal.lastCommand.ifBlank { "(nenhum)" })
        LabKvRow("Motivo", journal.reason.ifBlank { "-" })
        LabKvRow("Último retorno 18→0", "rc=${journal.lastRestoreRc ?: "-"} · ${journal.lastRestoreDetail.ifBlank { "-" }}")
        LabKvRow("Recuperações automáticas", journal.recoveryCount.toString())

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Dead-Man Switch Automático", color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("Restaura 18 → 1100 ms → 0 se sessão DIRTY ficar abandonada", color = muted, fontSize = 11.sp)
            }
            Switch(
                checked = journal.deadManEnabled,
                enabled = daemonActive && !uiState.busy,
                onCheckedChange = { onConfigureDeadMan(it, journal.deadManTimeoutMs) },
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(15_000L, 30_000L, 60_000L, 120_000L).forEach { ms ->
                val selected = journal.deadManTimeoutMs == ms
                SelectableMiniChip("${ms / 1000}s", selected) {
                    if (daemonActive && !uiState.busy) onConfigureDeadMan(journal.deadManEnabled, ms)
                }
            }
        }

        Button(
            onClick = onTestSafeReturn,
            enabled = daemonActive && !uiState.busy,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("lab_test_safe_return_btn"),
            shape = DashboardShapes.ButtonShape,
            colors = ButtonDefaults.buttonColors(Color(0xFF2E7D32), Color.White),
        ) {
            Text("Testar Retorno Seguro (18 → 1100 ms → 0)", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }

        uiState.lastSafeReturnResult?.let { sr ->
            Text(
                text = "Último teste: ok=${sr.ok} rc=${sr.returnCode} cmds=${sr.sentCommands} · ${sr.detail}",
                color = if (sr.ok) Color(0xFF2ECC71) else colors.secondary,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun LabCard(title: String, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = DashboardShapes.CardShape,
        color = colors.surface,
        elevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun MonoBox(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = colors.background.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.14f)),
        elevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun LabKvRow(label: String, value: String) {
    val colors = MaterialTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = colors.onSurface.copy(alpha = 0.72f), fontSize = 12.sp)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            color = colors.onSurface,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.background.copy(alpha = 0.7f))
            .padding(10.dp),
    ) {
        Text(label, color = colors.onSurface.copy(alpha = 0.7f), fontSize = 11.sp)
        Text(value, color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StatusChip(text: String, color: Color) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun SelectableMiniChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.primary else Color.Transparent)
            .border(1.dp, if (selected) colors.primary else colors.onSurface.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, color = if (selected) colors.onPrimary else colors.onSurface, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

private fun dirStatusColor(status: LabDirStatus): Color = when (status) {
    LabDirStatus.EXISTS_FILES -> Color(0xFF2ECC71)
    LabDirStatus.EXISTS_EMPTY -> Color(0xFF3498DB)
    LabDirStatus.MISSING -> Color(0xFF95A5A6)
    LabDirStatus.PERMISSION_DENIED -> Color(0xFFE74C3C)
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format("%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

@Composable
private fun Phase2Tab(
    daemonActive: Boolean,
    uiState: ClusterLabUiState,
    presentationShowing: Boolean,
    presentationDisplaySummary: String,
    onRefreshPhase2: () -> Unit,
    onStartProjection: () -> Unit,
    onRestoreTwoStage: () -> Unit,
    onSelectRcc: (String) -> Unit,
    onRequestInstallRcc: (RccCandidateInfo) -> Unit,
    onUpdateChecklist: ((Phase2ValidationChecklist) -> Phase2ValidationChecklist) -> Unit,
) {
    val colors = MaterialTheme.colors
    val muted = colors.onSurface.copy(alpha = 0.72f)
    val p2 = uiState.phase2Status
    val selectedCandidate = p2.rccCandidates.firstOrNull { it.fileName == uiState.phase2SelectedRcc }

    LabCard("Estado Atual · 1001/4, Marcha P, INSTRUMENT_NAVI_TYPE e Journal") {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusChip(
                text = if (uiState.isParkConfirmed) "MARCHA P OK" else "MARCHA P NÃO CONFIRMADA",
                color = if (uiState.isParkConfirmed) Color(0xFF2ECC71) else Color(0xFFE74C3C),
            )
            StatusChip(
                text = if (presentationShowing) "PRESENTATION ATIVA" else "PRESENTATION FECHADA",
                color = if (presentationShowing) Color(0xFF2ECC71) else Color(0xFF95A5A6),
            )
            StatusChip(
                text = "Journal: ${p2.journal.state.name}",
                color = when (p2.journal.state) {
                    ClusterJournalState.CLEAN -> Color(0xFF2ECC71)
                    ClusterJournalState.DIRTY -> Color(0xFFE67E22)
                    ClusterJournalState.RECOVERY_NEEDED -> Color(0xFFE74C3C)
                },
            )
            OutlinedButton(
                onClick = onRefreshPhase2,
                enabled = daemonActive && !uiState.busy,
                shape = DashboardShapes.ButtonShape,
            ) {
                Text("Atualizar", color = colors.onSurface, fontSize = 12.sp)
            }
        }
        LabKvRow("1001/4 uiVersion", p2.translateState.uiVersion.ifBlank { "(indisponível)" })
        LabKvRow("1001/4 .rcc ativo", p2.translateState.activeRccPath.ifBlank { "(vazio)" })
        LabKvRow("Marcha real", uiState.parkStatusDetail)
        LabKvRow(
            "Fonte marcha / raw",
            "${uiState.parkSource.ifBlank { "(n/d)" }} · raw=${uiState.parkRawValue?.toString() ?: "null"}",
        )
        LabKvRow("Presentation (displayId=1)", if (presentationShowing) "ATIVA · $presentationDisplaySummary" else "FECHADA · $presentationDisplaySummary")
        LabKvRow("INSTRUMENT_NAVI_TYPE (1007)", "${p2.naviType.label} [${p2.naviType.methodUsed}]")
        LabKvRow("previousNaviType salvo", p2.journal.previousNaviType?.toString() ?: "(nenhum)")
        if (p2.journal.stage.isNotBlank()) LabKvRow("Etapa journal", p2.journal.stage)
    }

    LabCard("Fluxo Diário Controlado (type=1000 {0,16,17,18,35} ≥ 1100 ms)") {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onStartProjection,
                enabled = daemonActive && !uiState.busy,
                modifier = Modifier.weight(1f).height(48.dp).testTag("lab_phase2_start_projection_btn"),
                shape = DashboardShapes.ButtonShape,
                colors = ButtonDefaults.buttonColors(colors.primary, colors.onPrimary),
            ) {
                Text(
                    if (presentationShowing) "Reabrir Projeção (16→35 · ATIVA)" else "Iniciar Projeção (16→35)",
                    fontWeight = FontWeight.Bold,
                )
            }
            Button(
                onClick = onRestoreTwoStage,
                enabled = daemonActive && !uiState.busy,
                modifier = Modifier.weight(1f).height(48.dp).testTag("lab_phase2_restore_two_stage_btn"),
                shape = DashboardShapes.ButtonShape,
                colors = ButtonDefaults.buttonColors(Color(0xFF2E7D32), Color.White),
            ) {
                Text("Parar e Restaurar (18→0 + 1007)", fontWeight = FontWeight.Bold)
            }
        }
        uiState.phase2LastTransitionResult?.let { tr ->
            Text(
                text = "Última transição: ok=${tr.ok} cmds=${tr.sentCommands} naviRestored=${tr.naviRestored} · ${tr.detail}",
                color = if (tr.ok) Color(0xFF2ECC71) else colors.secondary,
                fontSize = 12.sp,
            )
        }
    }

    LabCard("Instalar .rcc Próprio (/sdcard/BYDMax/cluster_rcc/ · Marcha P)") {
        Text(
            "Nenhum .rcc é embutido no app. Coloque seu arquivo em /sdcard/BYDMax/cluster_rcc/. " +
                "Travas fail-closed: Marcha P, magic 'qres', prefixo uiVersion de 1001/4, backup SHA-256 e journal DIRTY. cmdId=2..4 bloqueados.",
            color = muted,
            fontSize = 11.sp,
        )
        if (p2.rccCandidates.isEmpty()) {
            Text("Nenhum arquivo encontrado em /sdcard/BYDMax/cluster_rcc/.", color = muted, fontSize = 12.sp)
        } else {
            p2.rccCandidates.forEach { cand ->
                val selected = cand.fileName == uiState.phase2SelectedRcc
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) colors.primary.copy(alpha = 0.16f) else colors.background.copy(alpha = 0.6f))
                        .border(1.dp, if (selected) colors.primary else colors.onSurface.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                        .clickable { onSelectRcc(cand.fileName) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(cand.fileName, color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("${formatBytes(cand.sizeBytes)} · ${cand.validationMessage}", color = muted, fontSize = 11.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusChip(if (cand.isQresValid) "qres OK" else "SEM qres", if (cand.isQresValid) Color(0xFF2ECC71) else Color(0xFFE74C3C))
                        StatusChip(if (cand.matchesUiVersion) "VER OK" else "VER≠", if (cand.matchesUiVersion) Color(0xFF2ECC71) else Color(0xFFE67E22))
                    }
                }
            }
        }
        Button(
            onClick = { selectedCandidate?.let(onRequestInstallRcc) },
            enabled = daemonActive && !uiState.busy && uiState.isParkConfirmed && selectedCandidate?.eligible == true,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("lab_phase2_install_rcc_btn"),
            shape = DashboardShapes.ButtonShape,
            colors = ButtonDefaults.buttonColors(Color(0xFFE67E22), Color.White),
        ) {
            Text("Instalar .rcc (Marcha P)", fontWeight = FontWeight.Bold)
        }
        uiState.phase2LastInstallResult?.let { ir ->
            Text(
                text = "Última instalação: ok=${ir.ok} · ${ir.detail}",
                color = if (ir.ok) Color(0xFF2ECC71) else colors.secondary,
                fontSize = 12.sp,
            )
        }
    }

    LabCard("Checklist Persistente de Validação Física") {
        val c = uiState.phase2Checklist
        ChecklistRow("Tela cheia sem barras", c.fullscreenNoBars) { v -> onUpdateChecklist { it.copy(fullscreenNoBars = v) } }
        ChecklistRow("Alerta de porta aberta", c.doorOpenAlert) { v -> onUpdateChecklist { it.copy(doorOpenAlert = v) } }
        ChecklistRow("Alerta de cinto", c.seatbeltAlert) { v -> onUpdateChecklist { it.copy(seatbeltAlert = v) } }
        ChecklistRow("Retorno ao painel BYD", c.returnToBydPanel) { v -> onUpdateChecklist { it.copy(returnToBydPanel = v) } }
    }
}

@Composable
private fun ChecklistRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = MaterialTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
