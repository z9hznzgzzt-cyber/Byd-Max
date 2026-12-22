package com.bydmax.app.cluster.lab

import com.bydmax.app.cluster.AutoContainerCallResult
import com.bydmax.app.cluster.AutoContainerController
import com.bydmax.app.cluster.ClusterDiagnosticLog
import com.bydmax.app.cluster.lab.LabJson.bool
import com.bydmax.app.cluster.lab.LabJson.int
import com.bydmax.app.cluster.lab.LabJson.long
import com.bydmax.app.cluster.lab.LabJson.str
import com.bydmax.app.cluster.lab.LabJson.strOrEmpty
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

enum class ClusterJournalState {
    CLEAN,
    DIRTY,
    RECOVERY_NEEDED;

    companion object {
        fun fromName(raw: String?): ClusterJournalState = when {
            raw.equals("DIRTY", ignoreCase = true) -> DIRTY
            raw.equals("RECOVERY_NEEDED", ignoreCase = true) -> RECOVERY_NEEDED
            else -> CLEAN
        }
    }
}

data class ClusterJournalRecord(
    val state: ClusterJournalState = ClusterJournalState.CLEAN,
    val updatedAtMs: Long = 0L,
    val updatedAtIso: String = "",
    val reason: String = "initialized",
    val lastCommand: String = "",
    val restoreBlocked: Boolean = false,
    val lastRestoreRc: Int? = null,
    val lastRestoreDetail: String = "",
    val recoveryCount: Int = 0,
    val deadManEnabled: Boolean = true,
    val deadManTimeoutMs: Long = ClusterLabJournalManager.DEFAULT_DEADMAN_TIMEOUT_MS,
    val previousNaviType: Int? = null,
    val activeRccPath: String? = null,
    val stage: String = "",
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "state" to state.name,
        "updatedAtMs" to updatedAtMs,
        "updatedAtIso" to updatedAtIso,
        "reason" to reason,
        "lastCommand" to lastCommand,
        "restoreBlocked" to restoreBlocked,
        "lastRestoreRc" to lastRestoreRc,
        "lastRestoreDetail" to lastRestoreDetail,
        "recoveryCount" to recoveryCount,
        "deadManEnabled" to deadManEnabled,
        "deadManTimeoutMs" to deadManTimeoutMs,
        "previousNaviType" to previousNaviType,
        "activeRccPath" to activeRccPath,
        "stage" to stage,
    )

    fun toJson(): String = LabJson.encodePretty(toMap())

    companion object {
        fun fromMap(map: Map<String, Any?>): ClusterJournalRecord = ClusterJournalRecord(
            state = ClusterJournalState.fromName(map.str("state")),
            updatedAtMs = map.long("updatedAtMs") ?: 0L,
            updatedAtIso = map.strOrEmpty("updatedAtIso"),
            reason = map.strOrEmpty("reason"),
            lastCommand = map.strOrEmpty("lastCommand"),
            restoreBlocked = map.bool("restoreBlocked") ?: false,
            lastRestoreRc = map.int("lastRestoreRc"),
            lastRestoreDetail = map.strOrEmpty("lastRestoreDetail"),
            recoveryCount = map.int("recoveryCount") ?: 0,
            deadManEnabled = map.bool("deadManEnabled") ?: true,
            deadManTimeoutMs = map.long("deadManTimeoutMs") ?: ClusterLabJournalManager.DEFAULT_DEADMAN_TIMEOUT_MS,
            previousNaviType = map.int("previousNaviType"),
            activeRccPath = map.str("activeRccPath"),
            stage = map.strOrEmpty("stage"),
        )

        fun fromJson(json: String): ClusterJournalRecord? = LabJson.parseObject(json)?.let(::fromMap)
    }
}

data class SafeReturnExecutionResult(
    val ok: Boolean,
    val returnCode: Int,
    val sentCommands: List<Int>,
    val detail: String,
    val journal: ClusterJournalRecord,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "ok" to ok,
        "returnCode" to returnCode,
        "sentCommands" to sentCommands,
        "detail" to detail,
        "journal" to journal.toMap(),
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): SafeReturnExecutionResult {
            val sent = (map["sentCommands"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() } ?: emptyList()
            val journalMap = (map["journal"] as? Map<String, Any?>)
            return SafeReturnExecutionResult(
                ok = map.bool("ok") ?: false,
                returnCode = map.int("returnCode") ?: -1,
                sentCommands = sent,
                detail = map.strOrEmpty("detail"),
                journal = journalMap?.let(ClusterJournalRecord::fromMap) ?: ClusterJournalRecord(),
            )
        }
    }
}

/**
 * Journal `DIRTY/CLEAN` (*write-before-send*) persistido em `/data/local/tmp/bydmax_cluster_journal.json`
 * + Dead-man switch configurável + recuperação automática no boot/reinício do daemon (`uid 2000`):
 * - Sempre grava `DIRTY` em disco ANTES de enviar qualquer sequência de projeção (`16 -> 1100 ms -> 35` / `16` / `17`).
 * - Se a restauração (`18 -> 1100 ms -> 0`) falhar (`rc != 0`), mantém `DIRTY` com `restoreBlocked=true` e
 *   bloqueia novas ativações até que uma restauração confirme `rc=0`.
 * - Recuperação automática (startup ou dead-man switch) executa EXCLUSIVAMENTE a sequência validada
 *   `18 -> 1100 ms -> 0` com intervalo >= 1100 ms.
 */
class ClusterLabJournalManager(
    private val journalFile: File = File(ClusterLabPaths.JOURNAL_FILE_PATH),
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val sleeper: (Long) -> Unit = { ms -> Thread.sleep(ms) },
    private val logSink: (String) -> Unit = { line -> ClusterDiagnosticLog.shared.append(line) },
) {
    private val lock = Any()
    private val monitorRunning = AtomicBoolean(false)

    @Volatile
    private var monitorThread: Thread? = null

    @Volatile
    private var lastActivityMs: Long = clockMs()

    @Volatile
    private var currentRecord: ClusterJournalRecord = loadFromDisk()

    fun current(): ClusterJournalRecord = synchronized(lock) { currentRecord }

    fun reloadFromDisk(): ClusterJournalRecord = synchronized(lock) {
        currentRecord = loadFromDisk()
        currentRecord
    }

    /** Verifica se novas ativações de projeção (`16`/`17`/`35`) estão liberadas pelo journal. */
    fun canActivateProjection(): Pair<Boolean, String?> = synchronized(lock) {
        if (currentRecord.restoreBlocked) {
            false to "Novas ativações bloqueadas: restauração anterior falhou (rc=${currentRecord.lastRestoreRc ?: "?"}). Execute retorno seguro (18→0) até confirmar rc=0."
        } else {
            true to null
        }
    }

    /**
     * Regra *write-before-send*: persiste `DIRTY` em disco ANTES de transmitir qualquer comando de projeção.
     * Falha se o journal estiver bloqueado por erro prévio de restauração.
     */
    fun markDirtyBeforeSend(commandLabel: String, reason: String): Pair<Boolean, String?> = synchronized(lock) {
        val (allowed, blockReason) = canActivateProjection()
        if (!allowed) {
            return false to blockReason
        }
        val now = clockMs()
        lastActivityMs = now
        val next = currentRecord.copy(
            state = ClusterJournalState.DIRTY,
            updatedAtMs = now,
            updatedAtIso = ClusterLabPaths.formatIsoTimestamp(now),
            reason = reason,
            lastCommand = commandLabel,
        )
        persistLocked(next)
        logSink("[LAB-JOURNAL] WRITE-BEFORE-SEND -> DIRTY (cmd=$commandLabel, reason=$reason)")
        true to null
    }

    /** Grava journal `DIRTY` (*write-before-send*) com metadados completos da Fase 2. */
    fun markDirtyForPhase2(
        stage: String,
        commandLabel: String,
        reason: String,
        previousNaviType: Int? = null,
        activeRccPath: String? = null,
    ): Pair<Boolean, String?> = synchronized(lock) {
        val (allowed, blockReason) = canActivateProjection()
        if (!allowed) {
            return false to blockReason
        }
        val now = clockMs()
        lastActivityMs = now
        val next = currentRecord.copy(
            state = ClusterJournalState.DIRTY,
            updatedAtMs = now,
            updatedAtIso = ClusterLabPaths.formatIsoTimestamp(now),
            reason = reason,
            lastCommand = commandLabel,
            previousNaviType = previousNaviType ?: currentRecord.previousNaviType,
            activeRccPath = activeRccPath ?: currentRecord.activeRccPath,
            stage = stage,
        )
        persistLocked(next)
        logSink("[LAB-JOURNAL] PHASE2 WRITE-BEFORE-SEND -> DIRTY (stage=$stage, cmd=$commandLabel, prevNavi=$previousNaviType)")
        true to null
    }

    /** Marca `RECOVERY_NEEDED` quando o Dead-Man Switch falha ao restaurar em 2 etapas. */
    fun markRecoveryNeeded(detail: String, rc: Int): ClusterJournalRecord = synchronized(lock) {
        val now = clockMs()
        lastActivityMs = now
        val next = currentRecord.copy(
            state = ClusterJournalState.RECOVERY_NEEDED,
            updatedAtMs = now,
            updatedAtIso = ClusterLabPaths.formatIsoTimestamp(now),
            reason = "deadman_recovery_failed",
            restoreBlocked = true,
            lastRestoreRc = rc,
            lastRestoreDetail = detail,
            recoveryCount = currentRecord.recoveryCount + 1,
            stage = "RECOVERY_NEEDED",
        )
        persistLocked(next)
        logSink("[LAB-JOURNAL] RECOVERY_NEEDED rc=$rc detail=$detail")
        next
    }

    /**
     * Marca `CLEAN` especificamente após instalação bem-sucedida de `.rcc` via `CMDID_5_SET_TRANSLATE`:
     * preserva `previousNaviType` e registra o comando `CMDID_5_SET_TRANSLATE` com nome do arquivo e SHA-256.
     */
    fun markTranslateInstallClean(
        fileName: String,
        sha256: String,
        activeRccPath: String,
        detail: String,
    ): ClusterJournalRecord = synchronized(lock) {
        val now = clockMs()
        lastActivityMs = now
        val next = currentRecord.copy(
            state = ClusterJournalState.CLEAN,
            updatedAtMs = now,
            updatedAtIso = ClusterLabPaths.formatIsoTimestamp(now),
            reason = "translate_rcc_installed",
            lastCommand = "CMDID_5_SET_TRANSLATE:$fileName sha256=$sha256",
            restoreBlocked = false,
            lastRestoreRc = 0,
            lastRestoreDetail = detail,
            previousNaviType = currentRecord.previousNaviType,
            activeRccPath = activeRccPath,
            stage = "RCC_INSTALLED",
        )
        persistLocked(next)
        logSink("[LAB-JOURNAL] RCC_INSTALLED CLEAN (file=$fileName, sha256=${sha256.take(12)}, prevNavi=${next.previousNaviType})")
        next
    }

    /** Marca `CLEAN` após restauração em 2 etapas bem-sucedida. */
    fun markCleanPhase2(
        detail: String,
        stage: String = "RESTORED",
        isAutoRecovery: Boolean = false,
        activeRccPath: String? = currentRecord.activeRccPath,
    ): ClusterJournalRecord = synchronized(lock) {
        val now = clockMs()
        lastActivityMs = now
        val next = currentRecord.copy(
            state = ClusterJournalState.CLEAN,
            updatedAtMs = now,
            updatedAtIso = ClusterLabPaths.formatIsoTimestamp(now),
            reason = if (isAutoRecovery) "deadman_two_stage_clean" else "two_stage_restore_clean",
            lastCommand = "18->1100ms->0+1007",
            restoreBlocked = false,
            lastRestoreRc = 0,
            lastRestoreDetail = detail,
            recoveryCount = if (isAutoRecovery) currentRecord.recoveryCount + 1 else currentRecord.recoveryCount,
            previousNaviType = null,
            activeRccPath = activeRccPath,
            stage = stage,
        )
        persistLocked(next)
        logSink("[LAB-JOURNAL] CLEAN (stage=$stage, auto=$isAutoRecovery, detail=$detail)")
        next
    }

    /**
     * Registra o resultado de uma sequência de restauração `18 -> 1100 ms -> 0`.
     * - Apenas `ok == true && returnCode == 0` limpa o journal para `CLEAN` e desbloqueia novas ativações.
     * - Qualquer falha mantém `DIRTY` e ativa `restoreBlocked = true`.
     */
    fun recordRestoreOutcome(
        ok: Boolean,
        returnCode: Int,
        detail: String,
        isAutoRecovery: Boolean = false,
    ): ClusterJournalRecord = synchronized(lock) {
        val now = clockMs()
        lastActivityMs = now
        val confirmedClean = ok && returnCode == 0
        val next = if (confirmedClean) {
            currentRecord.copy(
                state = ClusterJournalState.CLEAN,
                updatedAtMs = now,
                updatedAtIso = ClusterLabPaths.formatIsoTimestamp(now),
                reason = if (isAutoRecovery) "auto_recovery_clean" else "restore_confirmed_rc0",
                lastCommand = "18->1100ms->0",
                restoreBlocked = false,
                lastRestoreRc = 0,
                lastRestoreDetail = detail,
                recoveryCount = if (isAutoRecovery) currentRecord.recoveryCount + 1 else currentRecord.recoveryCount,
            )
        } else {
            currentRecord.copy(
                state = ClusterJournalState.DIRTY,
                updatedAtMs = now,
                updatedAtIso = ClusterLabPaths.formatIsoTimestamp(now),
                reason = if (isAutoRecovery) "auto_recovery_failed" else "restore_failed_blocked",
                lastCommand = "18->1100ms->0",
                restoreBlocked = true,
                lastRestoreRc = returnCode,
                lastRestoreDetail = detail,
                recoveryCount = if (isAutoRecovery) currentRecord.recoveryCount + 1 else currentRecord.recoveryCount,
            )
        }
        persistLocked(next)
        logSink(
            "[LAB-JOURNAL] RESTORE outcome=${next.state} rc=$returnCode blocked=${next.restoreBlocked} auto=$isAutoRecovery detail=$detail",
        )
        next
    }

    fun configureDeadMan(enabled: Boolean, timeoutMs: Long): ClusterJournalRecord = synchronized(lock) {
        val safeTimeout = timeoutMs.coerceIn(MIN_DEADMAN_TIMEOUT_MS, MAX_DEADMAN_TIMEOUT_MS)
        val now = clockMs()
        lastActivityMs = now
        val next = currentRecord.copy(
            deadManEnabled = enabled,
            deadManTimeoutMs = safeTimeout,
            updatedAtMs = now,
            updatedAtIso = ClusterLabPaths.formatIsoTimestamp(now),
        )
        persistLocked(next)
        next
    }

    fun touchActivity() {
        lastActivityMs = clockMs()
    }

    /**
     * Executa exclusivamente a sequência segura validada `18 -> 1100 ms -> 0` respeitando
     * whitelist `{0, 16, 17, 18, 35}` e intervalo mínimo `>= 1100 ms`, atualizando o journal.
     */
    fun executeValidatedSafeReturn(
        sendCommand: (Int) -> AutoContainerCallResult,
        reason: String,
        isAutoRecovery: Boolean = false,
    ): SafeReturnExecutionResult = synchronized(lock) {
        val sent = mutableListOf<Int>()

        val err18 = AutoContainerController.validateCommand(AutoContainerController.CMD_ORIGINAL_BYD)
        val err0 = AutoContainerController.validateCommand(AutoContainerController.CMD_QT_REFRESH)
        if (err18 != null || err0 != null) {
            val detail = err18 ?: err0 ?: "Comando inválido"
            val rec = recordRestoreOutcome(false, -1, detail, isAutoRecovery)
            return SafeReturnExecutionResult(false, -1, sent, detail, rec)
        }

        val r18 = sendCommand(AutoContainerController.CMD_ORIGINAL_BYD)
        val rc18 = r18.returnCode ?: if (r18.success) 0 else -1
        if (!r18.success || rc18 != 0) {
            val detail = "Falha em cmd=18 (rc=$rc18, reason=$reason): ${r18.detail.orEmpty()}"
            val rec = recordRestoreOutcome(false, rc18, detail, isAutoRecovery)
            return SafeReturnExecutionResult(false, rc18, sent, detail, rec)
        }
        sent.add(AutoContainerController.CMD_ORIGINAL_BYD)

        sleeper(ClusterLabPaths.MIN_TYPE1000_INTERVAL_MS)

        val r0 = sendCommand(AutoContainerController.CMD_QT_REFRESH)
        val rc0 = r0.returnCode ?: if (r0.success) 0 else -1
        if (!r0.success || rc0 != 0) {
            val detail = "Falha em cmd=0 após 18 (rc=$rc0, reason=$reason): ${r0.detail.orEmpty()}"
            val rec = recordRestoreOutcome(false, rc0, detail, isAutoRecovery)
            return SafeReturnExecutionResult(false, rc0, sent, detail, rec)
        }
        sent.add(AutoContainerController.CMD_QT_REFRESH)

        val detail = "Retorno seguro 18 -> 1100 ms -> 0 confirmado (rc=0, reason=$reason)"
        val rec = recordRestoreOutcome(true, 0, detail, isAutoRecovery)
        SafeReturnExecutionResult(true, 0, sent, detail, rec)
    }

    /**
     * Recuperação automática no boot/reinício do daemon:
     * se o arquivo de journal em `/data/local/tmp/bydmax_cluster_journal.json` estiver `DIRTY`,
     * dispara automaticamente `18 -> 1100 ms -> 0` (apenas se o serviço `AutoContainer` estiver disponível).
     */
    fun recoverIfDirtyOnStartup(
        serviceAvailable: () -> Boolean,
        sendCommand: (Int) -> AutoContainerCallResult,
    ): SafeReturnExecutionResult? = synchronized(lock) {
        val loaded = reloadFromDisk()
        if (loaded.state != ClusterJournalState.DIRTY) return null
        if (!serviceAvailable()) {
            logSink("[LAB-JOURNAL] Startup encontrou DIRTY, mas AutoContainer indisponível — mantendo DIRTY")
            return null
        }
        logSink("[LAB-JOURNAL] Startup detectou journal DIRTY pendente -> executando retorno seguro 18->0")
        executeValidatedSafeReturn(
            sendCommand = sendCommand,
            reason = "daemon_startup_dirty_recovery",
            isAutoRecovery = true,
        )
    }

    /**
     * Verifica de forma determinística (para testes e thread monitor) se o dead-man switch expirou
     * enquanto o journal está `DIRTY`.
     */
    fun checkDeadManAndRecover(
        serviceAvailable: () -> Boolean,
        sendCommand: (Int) -> AutoContainerCallResult,
    ): SafeReturnExecutionResult? = synchronized(lock) {
        val rec = currentRecord
        if (!rec.deadManEnabled || rec.state != ClusterJournalState.DIRTY) return null
        val elapsed = (clockMs() - lastActivityMs).coerceAtLeast(0L)
        if (elapsed < rec.deadManTimeoutMs) return null
        if (!serviceAvailable()) return null
        logSink("[LAB-JOURNAL] Dead-man switch disparado (${elapsed}ms >= ${rec.deadManTimeoutMs}ms) -> executando 18->0")
        executeValidatedSafeReturn(
            sendCommand = sendCommand,
            reason = "deadman_switch_timeout",
            isAutoRecovery = true,
        )
    }

    fun startDeadManMonitor(
        serviceAvailable: () -> Boolean,
        sendCommand: (Int) -> AutoContainerCallResult,
        pollIntervalMs: Long = 1_000L,
    ) {
        if (!monitorRunning.compareAndSet(false, true)) return
        val t = Thread({
            while (monitorRunning.get()) {
                try {
                    checkDeadManAndRecover(serviceAvailable, sendCommand)
                    Thread.sleep(pollIntervalMs.coerceAtLeast(200L))
                } catch (_: InterruptedException) {
                    break
                } catch (_: Throwable) {
                }
            }
        }, "bydmax-lab-deadman").apply { isDaemon = true }
        monitorThread = t
        t.start()
    }

    fun stopDeadManMonitor() {
        monitorRunning.set(false)
        monitorThread?.interrupt()
        monitorThread = null
    }

    private fun loadFromDisk(): ClusterJournalRecord {
        return try {
            if (!journalFile.exists()) {
                return ClusterJournalRecord(
                    state = ClusterJournalState.CLEAN,
                    updatedAtMs = clockMs(),
                    updatedAtIso = ClusterLabPaths.formatIsoTimestamp(clockMs()),
                    reason = "clean_initial",
                )
            }
            val raw = journalFile.readText(StandardCharsets.UTF_8)
            ClusterJournalRecord.fromJson(raw) ?: ClusterJournalRecord(
                state = ClusterJournalState.DIRTY,
                updatedAtMs = clockMs(),
                updatedAtIso = ClusterLabPaths.formatIsoTimestamp(clockMs()),
                reason = "corrupted_journal_treated_as_dirty",
            )
        } catch (_: Throwable) {
            ClusterJournalRecord(
                state = ClusterJournalState.CLEAN,
                updatedAtMs = clockMs(),
                updatedAtIso = ClusterLabPaths.formatIsoTimestamp(clockMs()),
                reason = "read_fallback_clean",
            )
        }
    }

    private fun persistLocked(record: ClusterJournalRecord) {
        currentRecord = record
        try {
            journalFile.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }
            val bytes = record.toJson().toByteArray(StandardCharsets.UTF_8)
            val tmp = File(journalFile.parentFile, "${journalFile.name}.tmp")
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (!tmp.renameTo(journalFile)) {
                FileOutputStream(journalFile).use { out ->
                    out.write(bytes)
                    out.fd.sync()
                }
                tmp.delete()
            }
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val DEFAULT_DEADMAN_TIMEOUT_MS = 30_000L
        const val MIN_DEADMAN_TIMEOUT_MS = 5_000L
        const val MAX_DEADMAN_TIMEOUT_MS = 300_000L
    }
}
