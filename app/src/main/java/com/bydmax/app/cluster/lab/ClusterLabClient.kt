package com.bydmax.app.cluster.lab

import android.content.Context
import com.bydmax.app.cluster.ClusterDaemonControllerClient
import com.bydmax.app.cluster.ClusterDaemonManager
import com.bydmax.app.cluster.lab.LabJson.arr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

data class ClusterLabUiState(
    val busy: Boolean = false,
    val busyMessage: String = "",
    val statusBanner: String = "Pronto · Fase 1 (100% somente-leitura no Canal 8)",
    val errorBanner: String? = null,
    val lastProbeSnapshot: ClusterLabSnapshot? = null,
    val passiveEvents: List<PassiveChannel8Event> = emptyList(),
    val savedSnapshots: List<ClusterLabSnapshot> = emptyList(),
    val selectedSnapshotAId: String? = null,
    val selectedSnapshotBId: String? = null,
    val diffReport: SnapshotDiffReport? = null,
    val lastExportedDiffPath: String? = null,
    val recorderStatus: RecorderStatusSnapshot = RecorderStatusSnapshot(),
    val backups: List<BackupManifest> = emptyList(),
    val lastVerifyResult: BackupVerifyResult? = null,
    val lastRestoreResult: BackupRestoreResult? = null,
    val journalRecord: ClusterJournalRecord = ClusterJournalRecord(),
    val lastSafeReturnResult: SafeReturnExecutionResult? = null,
)

/**
 * Cliente de estado da UI do Laboratório 0.7.4.
 * Executa todas as chamadas IPC ao daemon `uid 2000` em executor dedicado (sem bloquear heartbeats)
 * e também carrega/compara snapshots persistidos em `/sdcard/Android/data/com.bydmax.app/files/cluster_lab/`.
 */
class ClusterLabClient(
    private val context: Context,
    private val daemonClient: ClusterDaemonControllerClient = ClusterDaemonManager.controller(context),
) {
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "bydmax-cluster-lab-io").apply { isDaemon = true }
    }

    private val _state = MutableStateFlow(ClusterLabUiState())
    val state: StateFlow<ClusterLabUiState> = _state.asStateFlow()

    fun storageDir(): File {
        val ext = context.getExternalFilesDir(null)
        val dir = if (ext != null) File(ext, "cluster_lab") else File(ClusterLabPaths.LAB_STORAGE_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun refreshLocalSnapshots() {
        ioExecutor.execute {
            val loaded = loadSnapshotsFromDisk()
            updateState { cur ->
                val selA = cur.selectedSnapshotAId?.takeIf { id -> loaded.any { it.id == id } }
                    ?: loaded.getOrNull(1)?.id
                    ?: loaded.firstOrNull()?.id
                val selB = cur.selectedSnapshotBId?.takeIf { id -> loaded.any { it.id == id } }
                    ?: loaded.firstOrNull()?.id
                val diff = computeDiffIfSelected(loaded, selA, selB)
                cur.copy(
                    savedSnapshots = loaded,
                    selectedSnapshotAId = selA,
                    selectedSnapshotBId = selB,
                    diffReport = diff,
                )
            }
        }
    }

    fun runFullProbe() {
        runLabTask("Executando sonda completa (ambiente, FS, Canal 8 1001/0..4)…") {
            val resp = daemonClient.sendLabActionBlocking(ClusterLabDaemonBridge.ACTION_PROBE_ALL)
            if (!resp.ok || resp.labData.isNullOrBlank()) {
                failTask(resp.detail ?: resp.error ?: "Falha na sonda completa")
                return@runLabTask
            }
            val snap = ClusterLabSnapshot.fromJson(resp.labData)
            if (snap == null) {
                failTask("Resposta JSON inválida da sonda")
                return@runLabTask
            }
            updateState {
                it.copy(
                    busy = false,
                    busyMessage = "",
                    statusBanner = "Sonda concluída · ${snap.env.expectedClusterPath} · ${snap.channel8Queries.count { q -> q.responded }}/5 respostas 1001",
                    errorBanner = null,
                    lastProbeSnapshot = snap,
                    passiveEvents = snap.passiveEvents,
                )
            }
        }
    }

    fun queryChannel8Only() {
        runLabTask("Consultando Canal 8 (CMDID_1_QUERY subId=0..4, somente-leitura)…") {
            val resp = daemonClient.sendLabActionBlocking(ClusterLabDaemonBridge.ACTION_QUERY_CHANNEL8)
            if (!resp.ok || resp.labData.isNullOrBlank()) {
                failTask(resp.detail ?: resp.error ?: "Falha na consulta Canal 8")
                return@runLabTask
            }
            val obj = LabJson.parseObject(resp.labData)
            @Suppress("UNCHECKED_CAST")
            val queries = obj?.arr("channel8Queries")
                ?.mapNotNull { (it as? Map<String, Any?>)?.let(Channel8QueryResult::fromMap) }
                ?: emptyList()
            @Suppress("UNCHECKED_CAST")
            val passive = obj?.arr("passiveEvents")
                ?.mapNotNull { (it as? Map<String, Any?>)?.let(PassiveChannel8Event::fromMap) }
                ?: emptyList()
            updateState { cur ->
                val baseSnap = cur.lastProbeSnapshot ?: ClusterLabSnapshot(
                    id = "probe_live",
                    label = "Sonda Canal 8",
                    capturedAtMs = System.currentTimeMillis(),
                    capturedAtIso = ClusterLabPaths.formatIsoTimestamp(),
                )
                cur.copy(
                    busy = false,
                    busyMessage = "",
                    statusBanner = "Canal 8: ${queries.count { it.responded }}/5 respostas reais · ${passive.size} eventos passivos",
                    errorBanner = null,
                    lastProbeSnapshot = baseSnap.copy(channel8Queries = queries, passiveEvents = passive),
                    passiveEvents = passive,
                )
            }
        }
    }

    fun refreshPassiveBuffer(clear: Boolean = false) {
        runLabTask(if (clear) "Limpando buffer passivo Canal 8…" else "Atualizando buffer passivo Canal 8…") {
            val arg = LabJson.encode(mapOf("clear" to clear))
            val resp = daemonClient.sendLabActionBlocking(ClusterLabDaemonBridge.ACTION_PASSIVE_EVENTS, arg)
            if (!resp.ok || resp.labData.isNullOrBlank()) {
                failTask(resp.detail ?: resp.error ?: "Falha ao ler buffer passivo")
                return@runLabTask
            }
            val obj = LabJson.parseObject(resp.labData)
            @Suppress("UNCHECKED_CAST")
            val events = obj?.arr("events")
                ?.mapNotNull { (it as? Map<String, Any?>)?.let(PassiveChannel8Event::fromMap) }
                ?: emptyList()
            updateState {
                it.copy(
                    busy = false,
                    busyMessage = "",
                    statusBanner = if (clear) "Buffer passivo limpo" else "Buffer passivo atualizado (${events.size} eventos)",
                    errorBanner = null,
                    passiveEvents = events,
                )
            }
        }
    }

    fun captureSnapshot(label: String, queryChannel8: Boolean = true) {
        val cleanLabel = label.trim().ifEmpty { "Snapshot" }
        runLabTask("Capturando snapshot '$cleanLabel'…") {
            val arg = LabJson.encode(mapOf("label" to cleanLabel, "queryChannel8" to queryChannel8))
            val resp = daemonClient.sendLabActionBlocking(ClusterLabDaemonBridge.ACTION_CAPTURE_SNAPSHOT, arg)
            if (!resp.ok || resp.labData.isNullOrBlank()) {
                failTask(resp.detail ?: resp.error ?: "Falha ao capturar snapshot")
                return@runLabTask
            }
            val snap = ClusterLabSnapshot.fromJson(resp.labData)
            if (snap == null) {
                failTask("JSON de snapshot inválido")
                return@runLabTask
            }
            // Garante cópia no storageDir do app caso o daemon não tenha conseguido escrever diretamente
            val persistedSnap = ensureSnapshotSavedLocally(snap)
            val all = loadSnapshotsFromDisk().let { disk ->
                if (disk.any { it.id == persistedSnap.id }) disk else listOf(persistedSnap) + disk
            }
            updateState { cur ->
                val newA = if (cur.selectedSnapshotAId == null || all.size == 1) persistedSnap.id
                else cur.selectedSnapshotBId ?: cur.selectedSnapshotAId
                val newB = persistedSnap.id
                val diff = computeDiffIfSelected(all, newA, newB)
                cur.copy(
                    busy = false,
                    busyMessage = "",
                    statusBanner = "Snapshot '$cleanLabel' salvo (${persistedSnap.savedPath ?: "local"})",
                    errorBanner = null,
                    lastProbeSnapshot = persistedSnap,
                    passiveEvents = persistedSnap.passiveEvents,
                    savedSnapshots = all,
                    selectedSnapshotAId = newA,
                    selectedSnapshotBId = newB,
                    diffReport = diff,
                )
            }
        }
    }

    fun selectSnapshotA(id: String) {
        updateState { cur ->
            cur.copy(
                selectedSnapshotAId = id,
                diffReport = computeDiffIfSelected(cur.savedSnapshots, id, cur.selectedSnapshotBId),
            )
        }
    }

    fun selectSnapshotB(id: String) {
        updateState { cur ->
            cur.copy(
                selectedSnapshotBId = id,
                diffReport = computeDiffIfSelected(cur.savedSnapshots, cur.selectedSnapshotAId, id),
            )
        }
    }

    fun exportCurrentDiff() {
        val report = _state.value.diffReport ?: return
        ioExecutor.execute {
            try {
                val out = ClusterLabDiffEngine.exportDiffToDir(report, storageDir())
                updateState {
                    it.copy(
                        lastExportedDiffPath = out.absolutePath,
                        statusBanner = "Diff exportado em ${out.name}",
                        errorBanner = null,
                    )
                }
            } catch (t: Throwable) {
                updateState { it.copy(errorBanner = "Erro ao exportar diff: ${t.message}") }
            }
        }
    }

    fun startRecording(label: String = "dasharc_sessao") {
        runLabTask("Iniciando Gravador de Sessão (máx 5 min / 10 MB)…") {
            val arg = LabJson.encode(mapOf("label" to label))
            val resp = daemonClient.sendLabActionBlocking(ClusterLabDaemonBridge.ACTION_RECORDER_START, arg)
            if (!resp.ok || resp.labData.isNullOrBlank()) {
                failTask(resp.detail ?: resp.error ?: "Falha ao iniciar gravador")
                return@runLabTask
            }
            val rec = LabJson.parseObject(resp.labData)?.let(RecorderStatusSnapshot::fromMap)
                ?: RecorderStatusSnapshot(running = true)
            updateState {
                it.copy(
                    busy = false,
                    busyMessage = "",
                    statusBanner = "Gravador ativo: ${rec.sessionId}",
                    errorBanner = null,
                    recorderStatus = rec,
                )
            }
        }
    }

    fun stopRecording() {
        runLabTask("Encerrando gravação e salvando pacote da sessão…") {
            val resp = daemonClient.sendLabActionBlocking(ClusterLabDaemonBridge.ACTION_RECORDER_STOP)
            if (!resp.ok || resp.labData.isNullOrBlank()) {
                failTask(resp.detail ?: resp.error ?: "Falha ao parar gravador")
                return@runLabTask
            }
            val rec = LabJson.parseObject(resp.labData)?.let(RecorderStatusSnapshot::fromMap)
                ?: RecorderStatusSnapshot(running = false)
            updateState {
                it.copy(
                    busy = false,
                    busyMessage = "",
                    statusBanner = "Sessão salva em ${rec.savedJsonPath ?: "cluster_lab/"}",
                    errorBanner = null,
                    recorderStatus = rec,
                )
            }
        }
    }

    fun captureRecorderManualSample() {
        ioExecutor.execute {
            val resp = daemonClient.sendLabActionBlocking(ClusterLabDaemonBridge.ACTION_RECORDER_MANUAL_SAMPLE)
            val rec = resp.labData?.let(LabJson::parseObject)?.let(RecorderStatusSnapshot::fromMap)
            if (resp.ok && rec != null) {
                updateState {
                    it.copy(
                        statusBanner = "Amostra manual adicionada (#${rec.periodicSamplesCount})",
                        errorBanner = null,
                        recorderStatus = rec,
                    )
                }
            }
        }
    }

    fun pollRecorderStatusSilent() {
        ioExecutor.execute {
            val resp = daemonClient.sendLabActionBlocking(
                ClusterLabDaemonBridge.ACTION_RECORDER_STATUS,
                readTimeoutMs = 4_000,
            )
            val rec = resp.labData?.let(LabJson::parseObject)?.let(RecorderStatusSnapshot::fromMap)
            if (resp.ok && rec != null) {
                updateState { it.copy(recorderStatus = rec) }
            }
        }
    }

    fun createOneClickBackup() {
        runLabTask("Criando backup 1-clique com verificação SHA-256…") {
            val resp = daemonClient.sendLabActionBlocking(
                ClusterLabDaemonBridge.ACTION_BACKUP_CREATE,
                readTimeoutMs = 60_000,
            )
            val manifest = resp.labData?.let(BackupManifest::fromJson)
            if (!resp.ok || manifest == null) {
                failTask(resp.detail ?: resp.error ?: "Falha ao criar backup")
                return@runLabTask
            }
            refreshBackupsInternal(
                banner = "Backup ${manifest.backupId} verificado (${manifest.totalFiles} arquivos, ${manifest.totalBytes} B)",
            )
        }
    }

    fun refreshBackupsAndJournal() {
        ioExecutor.execute {
            refreshBackupsInternal(banner = null)
            refreshJournalInternal(banner = null)
        }
    }

    fun verifyBackup(backupId: String) {
        runLabTask("Verificando SHA-256 do backup $backupId…") {
            val arg = LabJson.encode(mapOf("backupId" to backupId))
            val resp = daemonClient.sendLabActionBlocking(ClusterLabDaemonBridge.ACTION_BACKUP_VERIFY, arg)
            val res = resp.labData?.let(LabJson::parseObject)?.let(BackupVerifyResult::fromMap)
            if (res == null) {
                failTask(resp.detail ?: "Falha ao verificar backup")
                return@runLabTask
            }
            updateState {
                it.copy(
                    busy = false,
                    busyMessage = "",
                    statusBanner = res.detail,
                    errorBanner = if (res.ok) null else res.detail,
                    lastVerifyResult = res,
                )
            }
        }
    }

    fun restoreBackupConfirmed(backupId: String) {
        runLabTask("Restaurando backup $backupId (validação SHA-256 pré e pós-cópia)…") {
            val arg = LabJson.encode(mapOf("backupId" to backupId, "confirmed" to true))
            val resp = daemonClient.sendLabActionBlocking(
                ClusterLabDaemonBridge.ACTION_BACKUP_RESTORE,
                arg,
                readTimeoutMs = 60_000,
            )
            val res = resp.labData?.let(LabJson::parseObject)?.let(BackupRestoreResult::fromMap)
            if (res == null) {
                failTask(resp.detail ?: "Falha ao restaurar backup")
                return@runLabTask
            }
            updateState {
                it.copy(
                    busy = false,
                    busyMessage = "",
                    statusBanner = res.detail,
                    errorBanner = if (res.ok) null else res.detail,
                    lastRestoreResult = res,
                )
            }
        }
    }

    fun testSafeReturn18To0() {
        runLabTask("Executando retorno seguro 18 → 1100 ms → 0…") {
            val resp = daemonClient.sendLabActionBlocking(
                ClusterLabDaemonBridge.ACTION_JOURNAL_TEST_SAFE_RETURN,
                readTimeoutMs = 15_000,
            )
            val res = resp.labData?.let(LabJson::parseObject)?.let(SafeReturnExecutionResult::fromMap)
            if (res == null) {
                failTask(resp.detail ?: resp.error ?: "Falha ao executar retorno seguro")
                return@runLabTask
            }
            updateState {
                it.copy(
                    busy = false,
                    busyMessage = "",
                    statusBanner = res.detail,
                    errorBanner = if (res.ok) null else res.detail,
                    journalRecord = res.journal,
                    lastSafeReturnResult = res,
                )
            }
        }
    }

    fun configureDeadMan(enabled: Boolean, timeoutMs: Long) {
        runLabTask("Atualizando Dead-man switch…") {
            val arg = LabJson.encode(mapOf("enabled" to enabled, "timeoutMs" to timeoutMs))
            val resp = daemonClient.sendLabActionBlocking(ClusterLabDaemonBridge.ACTION_JOURNAL_CONFIG_DEADMAN, arg)
            val rec = resp.labData?.let(LabJson::parseObject)?.let(ClusterJournalRecord::fromMap)
            if (!resp.ok || rec == null) {
                failTask(resp.detail ?: "Falha ao configurar Dead-man switch")
                return@runLabTask
            }
            updateState {
                it.copy(
                    busy = false,
                    busyMessage = "",
                    statusBanner = resp.detail ?: "Dead-man switch atualizado",
                    errorBanner = null,
                    journalRecord = rec,
                )
            }
        }
    }

    private fun refreshBackupsInternal(banner: String?) {
        val resp = daemonClient.sendLabActionBlocking(ClusterLabDaemonBridge.ACTION_BACKUP_LIST)
        if (!resp.ok || resp.labData.isNullOrBlank()) {
            if (banner != null) failTask(resp.detail ?: "Falha ao listar backups")
            return
        }
        val obj = LabJson.parseObject(resp.labData)
        @Suppress("UNCHECKED_CAST")
        val list = obj?.arr("backups")
            ?.mapNotNull { (it as? Map<String, Any?>)?.let(BackupManifest::fromMap) }
            ?: emptyList()
        updateState {
            it.copy(
                busy = false,
                busyMessage = "",
                statusBanner = banner ?: it.statusBanner,
                errorBanner = if (banner != null) null else it.errorBanner,
                backups = list,
            )
        }
    }

    private fun refreshJournalInternal(banner: String?) {
        val resp = daemonClient.sendLabActionBlocking(ClusterLabDaemonBridge.ACTION_JOURNAL_STATUS)
        val rec = resp.labData?.let(LabJson::parseObject)?.let(ClusterJournalRecord::fromMap) ?: return
        updateState {
            it.copy(
                journalRecord = rec,
                statusBanner = banner ?: it.statusBanner,
            )
        }
    }

    private fun ensureSnapshotSavedLocally(snap: ClusterLabSnapshot): ClusterLabSnapshot {
        val existingPath = snap.savedPath
        if (!existingPath.isNullOrBlank() && File(existingPath).exists()) return snap
        return try {
            val dir = storageDir()
            val slug = snap.label.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24)
            val name = if (slug.isNotEmpty()) "${snap.id}_$slug.json" else "${snap.id}.json"
            val file = File(dir, name)
            val updated = snap.copy(savedPath = file.absolutePath)
            file.writeText(updated.toJson(pretty = true), StandardCharsets.UTF_8)
            updated
        } catch (_: Throwable) {
            snap
        }
    }

    private fun loadSnapshotsFromDisk(): List<ClusterLabSnapshot> {
        val dir = storageDir()
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("snap_") && it.name.endsWith(".json") }
            ?.mapNotNull { f ->
                runCatching {
                    ClusterLabSnapshot.fromJson(f.readText(StandardCharsets.UTF_8))?.let { s ->
                        if (s.savedPath.isNullOrBlank()) s.copy(savedPath = f.absolutePath) else s
                    }
                }.getOrNull()
            }
            ?.sortedByDescending { it.capturedAtMs }
            ?: emptyList()
    }

    private fun computeDiffIfSelected(
        snapshots: List<ClusterLabSnapshot>,
        idA: String?,
        idB: String?,
    ): SnapshotDiffReport? {
        if (idA.isNullOrBlank() || idB.isNullOrBlank() || idA == idB) return null
        val a = snapshots.firstOrNull { it.id == idA } ?: return null
        val b = snapshots.firstOrNull { it.id == idB } ?: return null
        return ClusterLabDiffEngine.diff(a, b)
    }

    private fun runLabTask(message: String, block: () -> Unit) {
        updateState { it.copy(busy = true, busyMessage = message, errorBanner = null) }
        ioExecutor.execute {
            try {
                block()
            } catch (t: Throwable) {
                failTask("${t.javaClass.simpleName}: ${t.message}")
            }
        }
    }

    private fun failTask(error: String) {
        updateState {
            it.copy(
                busy = false,
                busyMessage = "",
                errorBanner = error,
            )
        }
    }

    private fun updateState(transform: (ClusterLabUiState) -> ClusterLabUiState) {
        _state.value = transform(_state.value)
    }
}
