package com.bydmax.app.cluster.lab

import com.bydmax.app.cluster.AndroidAutoContainerTransport
import com.bydmax.app.cluster.AutoContainerController
import com.bydmax.app.cluster.ClusterDiagnosticLog
import com.bydmax.app.cluster.ClusterWatchdog
import com.bydmax.app.cluster.lab.LabJson.bool
import com.bydmax.app.cluster.lab.LabJson.long
import com.bydmax.app.cluster.lab.LabJson.str
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Fachada única executada no daemon privilegiado (`uid 2000`) para todas as ações da Fase 1
 * do Laboratório 0.7.4 (`com.bydmax.app.cluster.lab.*`).
 *
 * Isola toda lógica de sondas, snapshots, gravador de sessão, backup SHA-256 e journal `DIRTY/CLEAN`
 * para que a remoção na Fase 3 exija apagar apenas este pacote e os ganchos `// [CLUSTER-LAB-0.7.4]`.
 */
class ClusterLabDaemonBridge(
    private val controller: AutoContainerController,
    private val transport: AndroidAutoContainerTransport? = null,
    private val watchdog: ClusterWatchdog? = null,
    private val storageDir: File = File(ClusterLabPaths.LAB_STORAGE_DIR),
    val passiveBuffer: PassiveChannel8RingBuffer = PassiveChannel8RingBuffer(),
    val probes: ClusterLabProbes = ClusterLabProbes(),
    val backupManager: ClusterLabBackupManager = ClusterLabBackupManager(),
    val journalManager: ClusterLabJournalManager = ClusterLabJournalManager(),
    private val clockMs: () -> Long = System::currentTimeMillis,
    val phase2Controller: ClusterPhase2Controller = ClusterPhase2Controller(
        controller = controller,
        passiveBuffer = passiveBuffer,
        backupManager = backupManager,
        journalManager = journalManager,
        clockMs = clockMs,
    ),
) {
    val recorder: ClusterLabSessionRecorder = ClusterLabSessionRecorder(
        probes = probes,
        passiveBuffer = passiveBuffer,
        storageDir = storageDir,
        clockMs = clockMs,
    )

    /** Conecta callback passivo do Canal 8, ganchos de journal e executa recuperação de boot/reinício se `DIRTY`. */
    fun attachToDaemon() {
        transport?.onCallbackPacket = { channel, methodName, intArg, strArg, payload ->
            passiveBuffer.record(
                channel = channel,
                methodName = methodName,
                intArg = intArg,
                strArg = strArg,
                payload = payload,
            )
            ClusterDiagnosticLog.shared.append(
                "[LAB-CB] ch=$channel method=$methodName int=$intArg len=${payload?.size ?: 0}",
            )
        }

        controller.beforeProjectionSend = { cmdLabel ->
            val (ok, err) = journalManager.markDirtyBeforeSend(
                commandLabel = cmdLabel,
                reason = "projection_send_write_before_send",
            )
            if (ok) null else (err ?: "Bloqueado pelo journal DIRTY")
        }

        controller.onRestoreOutcome = { ok, rc, detail ->
            journalManager.recordRestoreOutcome(
                ok = ok,
                returnCode = rc,
                detail = detail,
                isAutoRecovery = false,
            )
        }

        // Dead-Man Switch no boot/reinício do daemon: se journal DIRTY, restaura 2 etapas (18->0 + Txn 6), sem cmdId=5
        phase2Controller.runDeadManSwitchIfDirty()

        // Inicia dead-man switch em background para sessões DIRTY abandonadas
        journalManager.startDeadManMonitor(
            serviceAvailable = { controller.isServiceAvailable() },
            sendCommand = { cmd -> controller.sendRawCommand(cmd) },
        )
    }

    fun detachFromDaemon() {
        try {
            if (recorder.status().running) {
                recorder.stop("daemon_shutdown")
            }
        } catch (_: Throwable) {
        }
        try {
            journalManager.stopDeadManMonitor()
        } catch (_: Throwable) {
        }
        transport?.onCallbackPacket = null
    }

    /** Despacha requisições IPC `cmd="lab"` e retorna `(ok, detail, jsonData)`. */
    fun handleAction(action: String?, argJson: String?): Triple<Boolean, String, String> {
        watchdog?.touch()
        journalManager.touchActivity()
        val args = argJson?.takeIf { it.isNotBlank() }?.let(LabJson::parseObject).orEmpty()

        return when (action) {
            ACTION_PROBE_ALL -> {
                val snap = captureSnapshotInternal(
                    label = args.str("label") ?: "Sonda",
                    runChannel8Queries = true,
                    saveToDisk = false,
                )
                Triple(true, "Sonda completa concluída", snap.toJson(pretty = false))
            }

            ACTION_PROBE_ENV_FS -> {
                val snap = captureSnapshotInternal(
                    label = args.str("label") ?: "Ambiente",
                    runChannel8Queries = false,
                    saveToDisk = false,
                )
                Triple(true, "Sonda ambiente/filesystem concluída", snap.toJson(pretty = false))
            }

            ACTION_QUERY_CHANNEL8 -> {
                val timeoutMs = (args.long("timeoutMs") ?: ClusterLabProbes.DEFAULT_QUERY_TIMEOUT_MS)
                    .coerceIn(300L, 5_000L)
                val queries = probes.queryChannel8AllReadOnly(
                    controller = controller,
                    passiveBuffer = passiveBuffer,
                    perQueryTimeoutMs = timeoutMs,
                    onHeartbeatKeepAlive = { watchdog?.touch() },
                )
                val payload = linkedMapOf<String, Any?>(
                    "channel8Queries" to queries.map { it.toMap() },
                    "passiveEvents" to passiveBuffer.snapshot().map { it.toMap() },
                )
                Triple(true, "Consulta 1001/0..4 concluída", LabJson.encode(payload))
            }

            ACTION_PASSIVE_EVENTS -> {
                val clear = args.bool("clear") ?: false
                if (clear) passiveBuffer.clear()
                val events = passiveBuffer.snapshot()
                val payload = linkedMapOf<String, Any?>(
                    "count" to events.size,
                    "latestSeq" to passiveBuffer.latestSeq(),
                    "events" to events.map { it.toMap() },
                )
                Triple(true, "Buffer passivo: ${events.size} evento(s)", LabJson.encode(payload))
            }

            ACTION_CAPTURE_SNAPSHOT -> {
                val label = args.str("label")?.trim()?.take(60).takeUnless { it.isNullOrBlank() } ?: "Snapshot"
                val runCh8 = args.bool("queryChannel8") ?: true
                val snap = captureSnapshotInternal(
                    label = label,
                    runChannel8Queries = runCh8,
                    saveToDisk = true,
                )
                Triple(true, "Snapshot '$label' salvo em ${snap.savedPath ?: "memória"}", snap.toJson(pretty = false))
            }

            ACTION_RECORDER_START -> {
                val label = args.str("label") ?: "sessao"
                val status = recorder.start(label)
                Triple(true, "Gravador iniciado (${status.sessionId})", LabJson.encode(status.toMap()))
            }

            ACTION_RECORDER_STOP -> {
                val status = recorder.stop("manual")
                Triple(true, "Gravador encerrado (${status.savedJsonPath ?: "sem arquivo"})", LabJson.encode(status.toMap()))
            }

            ACTION_RECORDER_STATUS -> {
                val status = recorder.status()
                Triple(true, if (status.running) "Gravando" else "Parado", LabJson.encode(status.toMap()))
            }

            ACTION_RECORDER_MANUAL_SAMPLE -> {
                val status = recorder.captureManualSample()
                Triple(true, "Amostra manual capturada", LabJson.encode(status.toMap()))
            }

            ACTION_BACKUP_CREATE -> {
                val (ok, manifest) = backupManager.createOneClickBackup(
                    onProgress = { watchdog?.touch() },
                )
                if (manifest == null) {
                    Triple(false, "Falha ao criar diretório de backup em ${ClusterLabPaths.BACKUP_ROOT_DIR}", "{}")
                } else {
                    Triple(ok, manifest.notes, manifest.toJson(pretty = false))
                }
            }

            ACTION_BACKUP_LIST -> {
                val list = backupManager.listBackups()
                val payload = linkedMapOf<String, Any?>(
                    "backups" to list.map { it.toMap() },
                )
                Triple(true, "${list.size} backup(s) encontrado(s)", LabJson.encode(payload))
            }

            ACTION_BACKUP_VERIFY -> {
                val backupId = args.str("backupId").orEmpty()
                val result = backupManager.verifyBackup(backupId)
                Triple(result.ok, result.detail, LabJson.encode(result.toMap()))
            }

            ACTION_BACKUP_RESTORE -> {
                val backupId = args.str("backupId").orEmpty()
                val confirmed = args.bool("confirmed") ?: false
                if (!confirmed) {
                    Triple(false, "Restauração exige confirmação explícita (confirmed=true)", "{}")
                } else {
                    val result = backupManager.restoreBackup(
                        backupId = backupId,
                        onProgress = { watchdog?.touch() },
                    )
                    Triple(result.ok, result.detail, LabJson.encode(result.toMap()))
                }
            }

            ACTION_JOURNAL_STATUS -> {
                val rec = journalManager.reloadFromDisk()
                Triple(true, "Journal=${rec.state} blocked=${rec.restoreBlocked}", LabJson.encode(rec.toMap()))
            }

            ACTION_JOURNAL_TEST_SAFE_RETURN -> {
                if (!controller.isServiceAvailable()) {
                    val rec = journalManager.current()
                    val res = SafeReturnExecutionResult(
                        ok = false,
                        returnCode = -1,
                        sentCommands = emptyList(),
                        detail = "Serviço AutoContainer indisponível neste dispositivo",
                        journal = rec,
                    )
                    Triple(false, res.detail, LabJson.encode(res.toMap()))
                } else {
                    val res = journalManager.executeValidatedSafeReturn(
                        sendCommand = { cmd ->
                            watchdog?.touch()
                            controller.sendRawCommand(cmd)
                        },
                        reason = "lab_ui_manual_safe_return_test",
                        isAutoRecovery = false,
                    )
                    Triple(res.ok, res.detail, LabJson.encode(res.toMap()))
                }
            }

            ACTION_JOURNAL_CONFIG_DEADMAN -> {
                val enabled = args.bool("enabled") ?: true
                val timeoutMs = args.long("timeoutMs") ?: ClusterLabJournalManager.DEFAULT_DEADMAN_TIMEOUT_MS
                val rec = journalManager.configureDeadMan(enabled, timeoutMs)
                Triple(true, "Dead-man switch atualizado (enabled=$enabled, timeout=${rec.deadManTimeoutMs}ms)", LabJson.encode(rec.toMap()))
            }

            ACTION_PHASE2_STATUS -> {
                val snap = phase2Controller.buildStatusSnapshot()
                Triple(true, "Fase 2 atualizada (1001/4=${if (snap.translateState.available) "ok" else "n/d"})", LabJson.encode(snap.toMap()))
            }

            ACTION_PHASE2_START_PROJECTION -> {
                val res = phase2Controller.startControlledProjection()
                Triple(res.ok, res.detail, LabJson.encode(res.toMap()))
            }

            ACTION_PHASE2_RESTORE_TWO_STAGE -> {
                val res = phase2Controller.stopAndRestoreTwoStage(isAutoRecovery = false)
                Triple(res.ok, res.detail, LabJson.encode(res.toMap()))
            }

            ACTION_PHASE2_INSTALL_RCC -> {
                val fileName = args.str("fileName").orEmpty()
                val isParkConfirmed = args.bool("isParkConfirmed") ?: false
                val parkDetail = args.str("parkDetail").orEmpty()
                val confirmed = args.bool("confirmed") ?: false
                val inswver = args.str("inswver")?.takeIf { it.isNotBlank() }
                    ?: probes.readSystemEnv().inswver
                val res = phase2Controller.installTranslateRcc(
                    fileName = fileName,
                    inswver = inswver,
                    isParkConfirmed = isParkConfirmed,
                    parkDetail = parkDetail,
                    manualConfirmed = confirmed,
                )
                Triple(res.ok, res.detail, LabJson.encode(res.toMap()))
            }

            else -> Triple(false, "Ação Lab desconhecida: ${action ?: "null"}", "{}")
        }
    }

    private fun captureSnapshotInternal(
        label: String,
        runChannel8Queries: Boolean,
        saveToDisk: Boolean,
    ): ClusterLabSnapshot {
        val now = clockMs()
        val id = "snap_${ClusterLabPaths.formatTimestampFolder(now)}"
        watchdog?.touch()
        val env = probes.readSystemEnv()
        val navi = probes.readInstrumentNaviType()
        val detectedDisplay = controller.inspectDisplay()
        val (displays, windows) = probes.inspectDisplaysAndWindows()
        watchdog?.touch()
        val inventories = probes.scanAllClusterRoots()
        watchdog?.touch()
        val ch8 = if (runChannel8Queries) {
            probes.queryChannel8AllReadOnly(
                controller = controller,
                passiveBuffer = passiveBuffer,
                onHeartbeatKeepAlive = { watchdog?.touch() },
            )
        } else {
            emptyList()
        }
        val passive = passiveBuffer.snapshot()

        var snapshot = ClusterLabSnapshot(
            id = id,
            label = label,
            capturedAtMs = now,
            capturedAtIso = ClusterLabPaths.formatIsoTimestamp(now),
            env = env,
            detectedClusterDisplay = detectedDisplay,
            instrumentNaviType = navi,
            displays = displays,
            clusterWindows = windows,
            inventories = inventories,
            channel8Queries = ch8,
            passiveEvents = passive,
        )

        if (saveToDisk) {
            try {
                if (!storageDir.exists()) storageDir.mkdirs()
                val safeSlug = label.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24)
                val fileName = if (safeSlug.isNotEmpty()) "${id}_$safeSlug.json" else "$id.json"
                val file = File(storageDir, fileName)
                snapshot = snapshot.copy(savedPath = file.absolutePath)
                file.writeText(snapshot.toJson(pretty = true), StandardCharsets.UTF_8)
            } catch (_: Throwable) {
            }
        }
        return snapshot
    }

    companion object {
        const val ACTION_PROBE_ALL = "probe_all"
        const val ACTION_PROBE_ENV_FS = "probe_env_fs"
        const val ACTION_QUERY_CHANNEL8 = "query_channel8"
        const val ACTION_PASSIVE_EVENTS = "passive_events"
        const val ACTION_CAPTURE_SNAPSHOT = "capture_snapshot"
        const val ACTION_RECORDER_START = "recorder_start"
        const val ACTION_RECORDER_STOP = "recorder_stop"
        const val ACTION_RECORDER_STATUS = "recorder_status"
        const val ACTION_RECORDER_MANUAL_SAMPLE = "recorder_manual_sample"
        const val ACTION_BACKUP_CREATE = "backup_create"
        const val ACTION_BACKUP_LIST = "backup_list"
        const val ACTION_BACKUP_VERIFY = "backup_verify"
        const val ACTION_BACKUP_RESTORE = "backup_restore"
        const val ACTION_JOURNAL_STATUS = "journal_status"
        const val ACTION_JOURNAL_TEST_SAFE_RETURN = "journal_test_safe_return"
        const val ACTION_JOURNAL_CONFIG_DEADMAN = "journal_config_deadman"
        const val ACTION_PHASE2_STATUS = "phase2_status"
        const val ACTION_PHASE2_START_PROJECTION = "phase2_start_projection"
        const val ACTION_PHASE2_RESTORE_TWO_STAGE = "phase2_restore_two_stage"
        const val ACTION_PHASE2_INSTALL_RCC = "phase2_install_rcc"
    }
}
