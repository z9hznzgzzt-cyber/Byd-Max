package com.bydmax.app.cluster.lab

import com.bydmax.app.cluster.AutoContainerCallResult
import com.bydmax.app.cluster.AutoContainerController
import com.bydmax.app.cluster.ClusterDiagnosticLog
import com.bydmax.app.cluster.IntercomFlatBufferCodec
import com.bydmax.app.cluster.lab.LabJson.arr
import com.bydmax.app.cluster.lab.LabJson.bool
import com.bydmax.app.cluster.lab.LabJson.int
import com.bydmax.app.cluster.lab.LabJson.long
import com.bydmax.app.cluster.lab.LabJson.obj
import com.bydmax.app.cluster.lab.LabJson.str
import com.bydmax.app.cluster.lab.LabJson.strOrEmpty
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

/** Estado atual do slot `translate` retornado por `CMDID_1_QUERY (subId=4)` -> `1001/4`. */
data class TranslateQueryState(
    val available: Boolean = false,
    val uiVersion: String = "",
    val activeRccPath: String = "",
    val statusCode: Int? = null,
    val latencyMs: Long = 0L,
    val detail: String = "Não consultado",
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "available" to available,
        "uiVersion" to uiVersion,
        "activeRccPath" to activeRccPath,
        "statusCode" to statusCode,
        "latencyMs" to latencyMs,
        "detail" to detail,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): TranslateQueryState = TranslateQueryState(
            available = map.bool("available") ?: false,
            uiVersion = map.strOrEmpty("uiVersion"),
            activeRccPath = map.strOrEmpty("activeRccPath"),
            statusCode = map.int("statusCode"),
            latencyMs = map.long("latencyMs") ?: 0L,
            detail = map.strOrEmpty("detail"),
        )
    }
}

/** Candidato `.rcc` encontrado na pasta clean-room do usuário `/sdcard/BYDMax/cluster_rcc/`. */
data class RccCandidateInfo(
    val fileName: String,
    val fullPath: String,
    val sizeBytes: Long,
    val headerHex: String? = null,
    val headerAscii: String? = null,
    val isQresValid: Boolean = false,
    val matchesUiVersion: Boolean = false,
    val sha256: String? = null,
    val validationMessage: String = "",
) {
    val eligible: Boolean get() = sizeBytes > 0L && isQresValid && matchesUiVersion

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "fileName" to fileName,
        "fullPath" to fullPath,
        "sizeBytes" to sizeBytes,
        "headerHex" to headerHex,
        "headerAscii" to headerAscii,
        "isQresValid" to isQresValid,
        "matchesUiVersion" to matchesUiVersion,
        "sha256" to sha256,
        "eligible" to eligible,
        "validationMessage" to validationMessage,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): RccCandidateInfo = RccCandidateInfo(
            fileName = map.strOrEmpty("fileName"),
            fullPath = map.strOrEmpty("fullPath"),
            sizeBytes = map.long("sizeBytes") ?: 0L,
            headerHex = map.str("headerHex"),
            headerAscii = map.str("headerAscii"),
            isQresValid = map.bool("isQresValid") ?: false,
            matchesUiVersion = map.bool("matchesUiVersion") ?: false,
            sha256 = map.str("sha256"),
            validationMessage = map.strOrEmpty("validationMessage"),
        )
    }
}

data class Phase2StatusSnapshot(
    val translateState: TranslateQueryState = TranslateQueryState(),
    val naviType: InstrumentNaviTypeInfo = InstrumentNaviTypeInfo.unavailable("Não consultado"),
    val inswver: String = "",
    val rccCandidates: List<RccCandidateInfo> = emptyList(),
    val journal: ClusterJournalRecord = ClusterJournalRecord(),
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "translateState" to translateState.toMap(),
        "naviType" to naviType.toMap(),
        "inswver" to inswver,
        "rccCandidates" to rccCandidates.map { it.toMap() },
        "journal" to journal.toMap(),
    )

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromMap(map: Map<String, Any?>): Phase2StatusSnapshot = Phase2StatusSnapshot(
            translateState = map.obj("translateState")?.let(TranslateQueryState::fromMap) ?: TranslateQueryState(),
            naviType = map.obj("naviType")?.let(InstrumentNaviTypeInfo::fromMap)
                ?: InstrumentNaviTypeInfo.unavailable("Ausente"),
            inswver = map.strOrEmpty("inswver"),
            rccCandidates = map.arr("rccCandidates")
                ?.mapNotNull { (it as? Map<String, Any?>)?.let(RccCandidateInfo::fromMap) }
                ?: emptyList(),
            journal = map.obj("journal")?.let(ClusterJournalRecord::fromMap) ?: ClusterJournalRecord(),
        )
    }
}

data class Phase2InstallResult(
    val ok: Boolean,
    val blockedReason: String? = null,
    val backupId: String? = null,
    val copiedPath: String? = null,
    val sentPayloadHex: String? = null,
    val response: SetTranslateResponse? = null,
    val journal: ClusterJournalRecord = ClusterJournalRecord(),
    val detail: String = "",
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "ok" to ok,
        "blockedReason" to blockedReason,
        "backupId" to backupId,
        "copiedPath" to copiedPath,
        "sentPayloadHex" to sentPayloadHex,
        "response" to response?.toMap(),
        "journal" to journal.toMap(),
        "detail" to detail,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): Phase2InstallResult = Phase2InstallResult(
            ok = map.bool("ok") ?: false,
            blockedReason = map.str("blockedReason"),
            backupId = map.str("backupId"),
            copiedPath = map.str("copiedPath"),
            sentPayloadHex = map.str("sentPayloadHex"),
            response = map.obj("response")?.let(SetTranslateResponse::fromMap),
            journal = map.obj("journal")?.let(ClusterJournalRecord::fromMap) ?: ClusterJournalRecord(),
            detail = map.strOrEmpty("detail"),
        )
    }
}

data class Phase2TransitionResult(
    val ok: Boolean,
    val sentCommands: List<Int> = emptyList(),
    val previousNaviType: Int? = null,
    val naviRestored: Boolean = false,
    val naviRestoreDetail: String = "",
    val journal: ClusterJournalRecord = ClusterJournalRecord(),
    val detail: String = "",
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "ok" to ok,
        "sentCommands" to sentCommands,
        "previousNaviType" to previousNaviType,
        "naviRestored" to naviRestored,
        "naviRestoreDetail" to naviRestoreDetail,
        "journal" to journal.toMap(),
        "detail" to detail,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): Phase2TransitionResult = Phase2TransitionResult(
            ok = map.bool("ok") ?: false,
            sentCommands = map.arr("sentCommands")?.mapNotNull { (it as? Number)?.toInt() } ?: emptyList(),
            previousNaviType = map.int("previousNaviType"),
            naviRestored = map.bool("naviRestored") ?: false,
            naviRestoreDetail = map.strOrEmpty("naviRestoreDetail"),
            journal = map.obj("journal")?.let(ClusterJournalRecord::fromMap) ?: ClusterJournalRecord(),
            detail = map.strOrEmpty("detail"),
        )
    }
}

/**
 * Controlador da **Fase 2** do Laboratório de Engenharia do Cluster (`com.bydmax.app.cluster.lab.*`).
 *
 * Responsabilidades:
 * 1. Motor controlado `CMDID_5_SET_TRANSLATE` (`cmdId=5`) com travas *fail-closed* obrigatórias:
 *    - Acionamento exclusivamente manual (nunca em `onCreate`/boot).
 *    - Marcha P confirmada.
 *    - Arquivo `.rcc` lido somente de `/sdcard/BYDMax/cluster_rcc/` (`size > 0`, header `"qres"`,
 *      nome começando com o `uiVersion` de `1001/4`).
 *    - Backup automático SHA-256 de `/sdcard/.cluster/translate` antes da cópia.
 *    - Journal `DIRTY` (*write-before-send*) gravado antes da cópia e do envio de `cmdId=5`.
 *    - `cmdId=2, 3, 4` estritamente bloqueados.
 * 2. Fluxo diário controlado `startControlledProjection()` (`1001/4` -> `INSTRUMENT_NAVI_TYPE` -> journal `DIRTY` -> `16 -> >=1100ms -> 35`).
 * 3. Restauração em 2 etapas `stopAndRestoreTwoStage()` (`18 -> >=1100ms -> 0` -> restaura `previousNaviType` Txn 6 -> journal `CLEAN`).
 * 4. Dead-Man Switch automático em inicialização caso o journal esteja `DIRTY` (nunca dispara `cmdId=5`).
 */
class ClusterPhase2Controller(
    private val controller: AutoContainerController,
    private val passiveBuffer: PassiveChannel8RingBuffer,
    private val backupManager: ClusterLabBackupManager,
    private val journalManager: ClusterLabJournalManager,
    private val userRccDir: File = File(ClusterLabPaths.USER_RCC_DIR),
    private val translateDestDir: File = File(ClusterLabPaths.CLUSTER_TRANSLATE_SDCARD_DIR),
    private val naviTypeReader: () -> InstrumentNaviTypeInfo = { ClusterAutoServiceBinder.readInstrumentNaviType() },
    private val naviTypeWriter: (Int) -> AutoContainerCallResult = { v -> ClusterAutoServiceBinder.writeInstrumentNaviTypeForRestore(v) },
    private val propReader: (String) -> String = { key -> ClusterLabProbes.defaultReadSystemProp(key) },
    // [CLUSTER-LAB-0.7.4] Revalidação independente de marcha P no daemon (nunca confia apenas no boolean IPC)
    private val parkGearVerifier: () -> ClusterAutoServiceBinder.GearReadResult = { ClusterAutoServiceBinder.readGearIsParkDirect() },
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val sleeper: (Long) -> Unit = { ms -> Thread.sleep(ms) },
    private val logSink: (String) -> Unit = { line -> ClusterDiagnosticLog.shared.append(line) },
) {
    private val lock = Any()

    /** Consulta `CMDID_1_QUERY (subId=4)` no Canal 8 e extrai `uiVersion` (`strParam1`) e `.rcc` ativo (`strParam3`). */
    fun queryTranslateState(timeoutMs: Long = DEFAULT_QUERY_TIMEOUT_MS): TranslateQueryState {
        if (!controller.isServiceAvailable()) {
            return TranslateQueryState(available = false, detail = "AutoContainer indisponível")
        }
        controller.registerCallback()
        val payload = ClusterToPadResCodec.encodeReadOnlyQuery(IntercomFlatBufferCodec.SUBID_QUERY_TRANSLATE)
        val startMs = clockMs()
        var sendResult = AutoContainerCallResult(success = false, returnCode = -1, detail = "não enviado")
        val event = passiveBuffer.awaitQueryResponse(
            expectedSubId = IntercomFlatBufferCodec.SUBID_QUERY_TRANSLATE,
            timeoutMs = timeoutMs,
        ) {
            sendResult = controller.sendInfo2(IntercomFlatBufferCodec.CHANNEL_INTERCOM, payload)
        }
        val latency = (clockMs() - startMs).coerceAtLeast(0L)
        if (!sendResult.success) {
            return TranslateQueryState(
                available = false,
                statusCode = sendResult.returnCode,
                latencyMs = latency,
                detail = "Falha envio 1/4: ${sendResult.detail.orEmpty()}",
            )
        }
        val dec = event?.decoded
        if (dec == null) {
            return TranslateQueryState(
                available = false,
                latencyMs = latency,
                detail = "Timeout (${timeoutMs} ms) aguardando resposta 1001/4",
            )
        }
        val uiVer = dec.strParam1.orEmpty()
        val rccPath = dec.strParam3.orEmpty()
        return TranslateQueryState(
            available = true,
            uiVersion = uiVer,
            activeRccPath = rccPath,
            statusCode = dec.intParam1,
            latencyMs = latency,
            detail = "1001/4 ok (${latency} ms): uiVersion=\"$uiVer\"",
        )
    }

    /** Lista e valida arquivos `.rcc` colocados pelo usuário em `/sdcard/BYDMax/cluster_rcc/`. */
    fun listUserRccFiles(expectedUiVersion: String?): List<RccCandidateInfo> {
        if (!userRccDir.exists() || !userRccDir.isDirectory) return emptyList()
        val files = userRccDir.listFiles()?.filter { it.isFile }?.sortedBy { it.name } ?: return emptyList()
        return files.map { file -> inspectRccCandidate(file, expectedUiVersion) }
    }

    fun buildStatusSnapshot(): Phase2StatusSnapshot {
        val translate = queryTranslateState()
        val navi = runCatching { naviTypeReader() }
            .getOrElse { InstrumentNaviTypeInfo.unavailable("Erro: ${it.message}") }
        val inswver = propReader("apps.setting.product.inswver").trim()
        val candidates = listUserRccFiles(translate.uiVersion.takeIf { it.isNotBlank() })
        return Phase2StatusSnapshot(
            translateState = translate,
            naviType = navi,
            inswver = inswver,
            rccCandidates = candidates,
            journal = journalManager.reloadFromDisk(),
        )
    }

    /**
     * Instala um `.rcc` clean-room via `CMDID_5_SET_TRANSLATE` aplicando TODAS as travas *fail-closed*:
     * a) Acionamento manual confirmado (`manualConfirmed = true`).
     * b) Marcha P confirmada (`isParkConfirmed = true`).
     * c) Arquivo existe em `/sdcard/BYDMax/cluster_rcc/`, `size > 0`, primeiros 4 bytes == `"qres"` (`71 72 65 73`),
     *    e nome começa com o `uiVersion` atual retornado por `1001/4`.
     * d) Backup automático SHA-256 de `/sdcard/.cluster/translate` verificado antes da cópia.
     * e) Journal `DIRTY` (*write-before-send*) persistido antes da cópia e do envio de `cmdId=5`.
     */
    fun installTranslateRcc(
        fileName: String,
        inswver: String = propReader("apps.setting.product.inswver").trim(),
        isParkConfirmed: Boolean,
        parkDetail: String = "",
        manualConfirmed: Boolean,
        expectedUiVersionOverride: String? = null,
        responseTimeoutMs: Long = DEFAULT_SET_TRANSLATE_TIMEOUT_MS,
    ): Phase2InstallResult = synchronized(lock) {
        // Trava (a): exclusivamente manual
        if (!manualConfirmed) {
            return blockedInstall("Instalação CMDID_5_SET_TRANSLATE exige confirmação manual explícita.")
        }

        // Trava (b): marcha P verificada (fail-closed) — valida flag IPC E revalida no daemon antes de copiar/enviar
        if (!isParkConfirmed) {
            val suffix = if (parkDetail.isNotBlank()) " ($parkDetail)" else ""
            return blockedInstall("Bloqueado: instalação .rcc exige marcha P confirmada$suffix.")
        }
        val daemonGearCheck = runCatching { parkGearVerifier() }.getOrElse { t ->
            ClusterAutoServiceBinder.GearReadResult(
                isPark = false,
                rawValue = null,
                source = "daemon_recheck_exception",
                detail = "${t.javaClass.simpleName}: ${t.message}",
            )
        }
        if (!daemonGearCheck.isPark) {
            return blockedInstall(
                "Bloqueado na revalidação do daemon [${daemonGearCheck.source}]: ${daemonGearCheck.detail} (raw=${daemonGearCheck.rawValue ?: "null"}).",
            )
        }

        // Journal não pode estar bloqueado por falha prévia de restauração
        val (journalAllowed, journalBlock) = journalManager.canActivateProjection()
        if (!journalAllowed) {
            return blockedInstall(journalBlock ?: "Bloqueado pelo journal DIRTY/RECOVERY_NEEDED.")
        }

        // Trava (c1): impedir path traversal; ler SOMENTE de /sdcard/BYDMax/cluster_rcc/
        if (fileName.isBlank() || fileName.contains("..") || fileName.contains('/') || fileName.contains('\\')) {
            return blockedInstall("Nome de arquivo inválido: leia apenas de ${userRccDir.path}.")
        }
        val sourceFile = File(userRccDir, fileName)
        if (!sourceFile.exists() || !sourceFile.isFile) {
            return blockedInstall("Arquivo não encontrado em ${userRccDir.path}/$fileName.")
        }
        val sizeBytes = sourceFile.length()
        if (sizeBytes <= 0L) {
            return blockedInstall("Arquivo .rcc vazio (0 bytes): $fileName.")
        }

        // Trava (c2): magic header "qres" (71 72 65 73)
        val header = readFirst4Bytes(sourceFile)
        if (header == null || !header.contentEquals(ClusterLabPaths.RCC_MAGIC_QRES)) {
            val foundHex = header?.joinToString(" ") { "%02X".format(it) } ?: "ilegível"
            return blockedInstall("Header inválido em $fileName: esperado 'qres' (71 72 65 73), encontrado [$foundHex].")
        }

        // Trava (c3): uiVersion atual de 1001/4
        val uiVersion = expectedUiVersionOverride?.takeIf { it.isNotBlank() }
            ?: queryTranslateState().let { st ->
                if (!st.available || st.uiVersion.isBlank()) {
                    return blockedInstall("Bloqueado: não foi possível confirmar uiVersion em 1001/4 (${st.detail}).")
                }
                st.uiVersion
            }
        if (!fileName.startsWith(uiVersion)) {
            return blockedInstall(
                "Bloqueado: arquivo '$fileName' incompatível com uiVersion atual '$uiVersion' retornado por 1001/4.",
            )
        }

        // Trava (d): backup SHA-256 automático de /sdcard/.cluster/translate antes da cópia
        val (backupOk, manifest) = backupManager.createTranslateBackup()
        if (!backupOk || manifest == null || !manifest.verifiedAfterCopy) {
            return blockedInstall("Bloqueado: backup automático SHA-256 de /sdcard/.cluster/translate falhou.")
        }

        // Trava (e): journal DIRTY (write-before-send) ANTES da cópia e do envio de cmdId=5
        val normalized = ClusterToPadResCodec.normalizeTranslateFileName(fileName, inswver)
        val destFile = File(translateDestDir, fileName)
        val destExistedBefore = destFile.exists()
        val (dirtyOk, dirtyErr) = journalManager.markDirtyForPhase2(
            stage = "INSTALLING_RCC",
            commandLabel = "CMDID_5_SET_TRANSLATE:$normalized",
            reason = "phase2_install_rcc_write_before_send",
            activeRccPath = destFile.absolutePath,
        )
        if (!dirtyOk) {
            return blockedInstall(dirtyErr ?: "Falha ao gravar journal DIRTY antes do envio.")
        }

        // Cópia verificada SHA-256 para /sdcard/.cluster/translate/
        val copySha = copyFileWithSha256(sourceFile, destFile)
        if (copySha == null) {
            val cleanupNote = cleanupNewlyCopiedFile(destFile, destExistedBefore)
            return Phase2InstallResult(
                ok = false,
                backupId = manifest.backupId,
                journal = journalManager.current(),
                detail = "Falha ao copiar '$fileName' para ${translateDestDir.path} com verificação SHA-256 ($cleanupNote).",
            )
        }

        // Sempre garante callback Binder registrado antes de enviar cmdId=5 (mesmo com expectedUiVersionOverride)
        val cbRes = controller.registerCallback()
        if (!cbRes.success) {
            val cleanupNote = cleanupNewlyCopiedFile(destFile, destExistedBefore)
            return Phase2InstallResult(
                ok = false,
                backupId = manifest.backupId,
                journal = journalManager.current(),
                detail = "Falha ao registrar callback antes de cmdId=5 (rc=${cbRes.returnCode}): ${cbRes.detail.orEmpty()} ($cleanupNote).",
            )
        }

        // Codifica e envia CMDID_5_SET_TRANSLATE (cmdId=5) pela porta controlada (cmdId=2..4 bloqueados)
        val payload = ClusterToPadResCodec.encodeSetTranslateRequest(fileName, inswver)
        val payloadHex = IntercomFlatBufferCodec.toHex(payload)
        var sendResult = AutoContainerCallResult(success = false, returnCode = -1, detail = "não enviado")
        val replyEvent = passiveBuffer.awaitSetTranslateResponse(responseTimeoutMs) {
            sendResult = controller.sendPhase2SetTranslate(payload)
        }

        if (!sendResult.success) {
            val cleanupNote = cleanupNewlyCopiedFile(destFile, destExistedBefore)
            return Phase2InstallResult(
                ok = false,
                backupId = manifest.backupId,
                copiedPath = if (destExistedBefore) destFile.absolutePath else null,
                sentPayloadHex = payloadHex,
                journal = journalManager.current(),
                detail = "Falha ao enviar cmdId=5: ${sendResult.detail.orEmpty()} ($cleanupNote).",
            )
        }

        val decodedResp = replyEvent?.decoded?.let(ClusterToPadResCodec::decodeSetTranslateResponse)
        if (decodedResp == null) {
            val cleanupNote = cleanupNewlyCopiedFile(destFile, destExistedBefore)
            return Phase2InstallResult(
                ok = false,
                backupId = manifest.backupId,
                copiedPath = if (destExistedBefore) destFile.absolutePath else null,
                sentPayloadHex = payloadHex,
                journal = journalManager.current(),
                detail = "Timeout (${responseTimeoutMs} ms) aguardando resposta cmdId=1005 após envio de '$normalized' ($cleanupNote).",
            )
        }

        if (decodedResp.isSuccess) {
            val cleanJournal = journalManager.markTranslateInstallClean(
                fileName = fileName,
                sha256 = copySha,
                activeRccPath = destFile.absolutePath,
                detail = "cmdId=5 aplicado: ${decodedResp.rawMessage}",
            )
            logSink("[LAB-PHASE2] .rcc instalado com sucesso: ${decodedResp.rawMessage} sha256=${copySha.take(12)}")
            return Phase2InstallResult(
                ok = true,
                backupId = manifest.backupId,
                copiedPath = destFile.absolutePath,
                sentPayloadHex = payloadHex,
                response = decodedResp,
                journal = cleanJournal,
                detail = if (decodedResp.isIdempotentAlreadyActive) {
                    "Sucesso idempotente (9008: já ativo) · backup=${manifest.backupId}"
                } else {
                    "Instalado com sucesso: ${decodedResp.rawMessage} · backup=${manifest.backupId}"
                },
            )
        }

        val cleanupNote = cleanupNewlyCopiedFile(destFile, destExistedBefore)
        logSink("[LAB-PHASE2] cmdId=5 rejeitado: ${decodedResp.rawMessage} ($cleanupNote)")
        return Phase2InstallResult(
            ok = false,
            backupId = manifest.backupId,
            copiedPath = if (destExistedBefore) destFile.absolutePath else null,
            sentPayloadHex = payloadHex,
            response = decodedResp,
            journal = journalManager.current(),
            detail = "Cluster rejeitou cmdId=5: ${decodedResp.rawMessage} ($cleanupNote)",
        )
    }

    /**
     * Fluxo diário controlado:
     * consulta `1001/4` -> lê `INSTRUMENT_NAVI_TYPE` -> grava journal `DIRTY`
     * (com `previousNaviType`, `activeRccPath`, `stage="PROJECTING"`) -> envia `16` -> aguarda `>=1100ms` -> envia `35`.
     */
    fun startControlledProjection(): Phase2TransitionResult = synchronized(lock) {
        val (allowed, blockMsg) = journalManager.canActivateProjection()
        if (!allowed) {
            return Phase2TransitionResult(
                ok = false,
                journal = journalManager.current(),
                detail = blockMsg ?: "Projeção bloqueada pelo journal.",
            )
        }
        if (!controller.isServiceAvailable()) {
            return Phase2TransitionResult(
                ok = false,
                journal = journalManager.current(),
                detail = "AutoContainer indisponível neste dispositivo.",
            )
        }

        val translate = queryTranslateState()
        val navi = runCatching { naviTypeReader() }
            .getOrElse { InstrumentNaviTypeInfo.unavailable("Erro: ${it.message}") }
        val prevNavi = navi.rawValue?.takeIf { navi.available && it in 1..4 }
        val activeRcc = translate.activeRccPath.takeIf { it.isNotBlank() }

        val (dirtyOk, dirtyErr) = journalManager.markDirtyForPhase2(
            stage = "PROJECTING",
            commandLabel = "16->1100ms->35",
            reason = "phase2_controlled_projection",
            previousNaviType = prevNavi,
            activeRccPath = activeRcc,
        )
        if (!dirtyOk) {
            return Phase2TransitionResult(
                ok = false,
                previousNaviType = prevNavi,
                journal = journalManager.current(),
                detail = dirtyErr ?: "Falha ao gravar journal DIRTY.",
            )
        }

        val sent = mutableListOf<Int>()
        val r16 = controller.sendRawCommand(AutoContainerController.CMD_FULLSCREEN)
        if (!r16.success) {
            return Phase2TransitionResult(
                ok = false,
                sentCommands = sent,
                previousNaviType = prevNavi,
                journal = journalManager.current(),
                detail = "Falha em cmd=16: ${r16.detail.orEmpty()}",
            )
        }
        sent.add(AutoContainerController.CMD_FULLSCREEN)

        sleeper(ClusterLabPaths.MIN_TYPE1000_INTERVAL_MS)

        val r35 = controller.sendRawCommand(AutoContainerController.CMD_CREATE_VIRTUAL_DISPLAY)
        if (!r35.success) {
            return Phase2TransitionResult(
                ok = false,
                sentCommands = sent,
                previousNaviType = prevNavi,
                journal = journalManager.current(),
                detail = "Falha em cmd=35 após 16: ${r35.detail.orEmpty()}",
            )
        }
        sent.add(AutoContainerController.CMD_CREATE_VIRTUAL_DISPLAY)

        logSink("[LAB-PHASE2] Projeção controlada ativa (16->35, prevNavi=$prevNavi, rcc=$activeRcc)")
        Phase2TransitionResult(
            ok = true,
            sentCommands = sent,
            previousNaviType = prevNavi,
            journal = journalManager.current(),
            detail = "Projeção iniciada (16 → 35) · prevNavi=${prevNavi ?: "n/d"}",
        )
    }

    /**
     * Restauração em 2 etapas:
     * envia `18` -> aguarda `>= 1100 ms` -> envia `0` -> restaura `previousNaviType` via `autoservice` Txn 6
     * (se salvo anteriormente) -> marca journal `CLEAN` (ou `RECOVERY_NEEDED` se falhar no Dead-Man Switch).
     */
    fun stopAndRestoreTwoStage(isAutoRecovery: Boolean = false): Phase2TransitionResult = synchronized(lock) {
        val currentJournal = journalManager.reloadFromDisk()
        val prevNavi = currentJournal.previousNaviType
        val sent = mutableListOf<Int>()

        if (!controller.isServiceAvailable()) {
            val detail = "AutoContainer indisponível para restauração 18→0"
            val updated = if (isAutoRecovery) {
                journalManager.markRecoveryNeeded(detail, -1)
            } else {
                journalManager.recordRestoreOutcome(false, -1, detail, isAutoRecovery = false)
            }
            return Phase2TransitionResult(
                ok = false,
                sentCommands = sent,
                previousNaviType = prevNavi,
                journal = updated,
                detail = detail,
            )
        }

        val r18 = controller.sendRawCommand(AutoContainerController.CMD_ORIGINAL_BYD)
        val rc18 = r18.returnCode ?: if (r18.success) 0 else -1
        if (!r18.success || rc18 != 0) {
            val detail = "Falha em cmd=18 (rc=$rc18): ${r18.detail.orEmpty()}"
            val updated = if (isAutoRecovery) {
                journalManager.markRecoveryNeeded(detail, rc18)
            } else {
                journalManager.recordRestoreOutcome(false, rc18, detail, isAutoRecovery = false)
            }
            return Phase2TransitionResult(
                ok = false,
                sentCommands = sent,
                previousNaviType = prevNavi,
                journal = updated,
                detail = detail,
            )
        }
        sent.add(AutoContainerController.CMD_ORIGINAL_BYD)

        sleeper(ClusterLabPaths.MIN_TYPE1000_INTERVAL_MS)

        val r0 = controller.sendRawCommand(AutoContainerController.CMD_QT_REFRESH)
        val rc0 = r0.returnCode ?: if (r0.success) 0 else -1
        if (!r0.success || rc0 != 0) {
            val detail = "Falha em cmd=0 após 18 (rc=$rc0): ${r0.detail.orEmpty()}"
            val updated = if (isAutoRecovery) {
                journalManager.markRecoveryNeeded(detail, rc0)
            } else {
                journalManager.recordRestoreOutcome(false, rc0, detail, isAutoRecovery = false)
            }
            return Phase2TransitionResult(
                ok = false,
                sentCommands = sent,
                previousNaviType = prevNavi,
                journal = updated,
                detail = detail,
            )
        }
        sent.add(AutoContainerController.CMD_QT_REFRESH)

        // Etapa 2: restaurar INSTRUMENT_NAVI_TYPE salvo anteriormente via autoservice Txn 6
        var naviRestored = false
        val naviDetail = if (prevNavi != null && prevNavi in 1..4) {
            val writeRes = runCatching { naviTypeWriter(prevNavi) }
                .getOrElse { AutoContainerCallResult(false, detail = "Exceção Txn 6 (${it.javaClass.simpleName}): ${it.message}", returnCode = -1) }
            val rcNavi = writeRes.returnCode ?: if (writeRes.success) 0 else -1
            if (!writeRes.success || rcNavi < 0) {
                val errDetail = "18→0 ok, mas falha ao restaurar INSTRUMENT_NAVI_TYPE ($prevNavi) via Txn 6 (rc=$rcNavi): ${writeRes.detail.orEmpty()}"
                val dirtyJournal = journalManager.recordRestoreOutcome(
                    ok = false,
                    returnCode = rcNavi,
                    detail = errDetail,
                    isAutoRecovery = isAutoRecovery,
                )
                logSink("[LAB-PHASE2] $errDetail (journal mantido DIRTY)")
                return Phase2TransitionResult(
                    ok = false,
                    sentCommands = sent,
                    previousNaviType = prevNavi,
                    naviRestored = false,
                    naviRestoreDetail = errDetail,
                    journal = dirtyJournal,
                    detail = errDetail,
                )
            }
            naviRestored = true
            writeRes.detail ?: "INSTRUMENT_NAVI_TYPE restaurado para $prevNavi"
        } else {
            "Nenhum previousNaviType salvo para restaurar"
        }

        val summary = "Restauração 2 etapas ok (18→0 · $naviDetail)"
        val cleanJournal = journalManager.markCleanPhase2(
            detail = summary,
            stage = "RESTORED",
            isAutoRecovery = isAutoRecovery,
        )
        logSink("[LAB-PHASE2] $summary (auto=$isAutoRecovery)")
        Phase2TransitionResult(
            ok = true,
            sentCommands = sent,
            previousNaviType = prevNavi,
            naviRestored = naviRestored,
            naviRestoreDetail = naviDetail,
            journal = cleanJournal,
            detail = summary,
        )
    }

    /**
     * Dead-Man Switch no startup do daemon/app:
     * se o journal estiver `DIRTY`, dispara automaticamente `stopAndRestoreTwoStage()` (sem `cmdId=5`),
     * grava log do evento e marca `CLEAN` (ou `RECOVERY_NEEDED` se falhar).
     */
    fun runDeadManSwitchIfDirty(): Phase2TransitionResult? = synchronized(lock) {
        val loaded = journalManager.reloadFromDisk()
        if (loaded.state != ClusterJournalState.DIRTY) return null
        logSink("[LAB-PHASE2] Dead-Man Switch detectou journal DIRTY (stage=${loaded.stage}) -> executando restauração 2 etapas (sem cmdId=5)")
        stopAndRestoreTwoStage(isAutoRecovery = true)
    }

    private fun inspectRccCandidate(file: File, expectedUiVersion: String?): RccCandidateInfo {
        val size = runCatching { file.length() }.getOrDefault(0L)
        val (hdrHex, hdrAscii) = ClusterLabSessionRecorder.readFileHeader(file)
        val magic = readFirst4Bytes(file)
        val isQres = magic != null && magic.contentEquals(ClusterLabPaths.RCC_MAGIC_QRES)
        val matchesVer = !expectedUiVersion.isNullOrBlank() && file.name.startsWith(expectedUiVersion)
        val sha = if (size > 0L) ClusterLabPaths.computeSha256(file).sha256 else null
        val msg = when {
            size <= 0L -> "Arquivo vazio (0 B)"
            !isQres -> "Magic inválido (esperado 'qres')"
            expectedUiVersion.isNullOrBlank() -> "Aguardando uiVersion de 1001/4"
            !matchesVer -> "Nome não começa com '$expectedUiVersion'"
            else -> "Válido para instalação (Marcha P)"
        }
        return RccCandidateInfo(
            fileName = file.name,
            fullPath = file.absolutePath,
            sizeBytes = size,
            headerHex = hdrHex,
            headerAscii = hdrAscii,
            isQresValid = isQres,
            matchesUiVersion = matchesVer,
            sha256 = sha,
            validationMessage = msg,
        )
    }

    /**
     * Remove apenas um arquivo recém-copiado pelo fluxo `installTranslateRcc` em caso de falha/timeout.
     * Nunca apaga arquivos pré-existentes nem backups SHA-256.
     */
    private fun cleanupNewlyCopiedFile(destFile: File, existedBefore: Boolean): String {
        if (existedBefore) {
            return "arquivo pré-existente preservado"
        }
        return try {
            if (!destFile.exists()) {
                "nada para remover"
            } else if (destFile.delete()) {
                logSink("[LAB-PHASE2] Cleanup: removido arquivo recém-copiado ${destFile.name}")
                "arquivo recém-copiado removido"
            } else {
                logSink("[LAB-PHASE2] Cleanup FALHA ao remover ${destFile.name}")
                "falha ao remover arquivo recém-copiado"
            }
        } catch (t: Throwable) {
            "erro no cleanup: ${t.message}"
        }
    }

    private fun blockedInstall(reason: String): Phase2InstallResult {
        logSink("[LAB-PHASE2] INSTALAÇÃO BLOQUEADA: $reason")
        return Phase2InstallResult(
            ok = false,
            blockedReason = reason,
            journal = journalManager.current(),
            detail = reason,
        )
    }

    private fun readFirst4Bytes(file: File): ByteArray? = try {
        val buf = ByteArray(4)
        val read = FileInputStream(file).use { it.read(buf) }
        if (read == 4) buf else null
    } catch (_: Throwable) {
        null
    }

    private fun copyFileWithSha256(src: File, dest: File): String? = try {
        dest.parentFile?.let { p -> if (!p.exists() && !p.mkdirs()) return null }
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        FileInputStream(src).use { input ->
            FileOutputStream(dest).use { output ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    digest.update(buf, 0, n)
                    output.write(buf, 0, n)
                }
                output.fd.sync()
            }
        }
        val expected = digest.digest().joinToString("") { "%02x".format(it) }
        val actual = ClusterLabPaths.computeSha256(dest, Long.MAX_VALUE).sha256
        if (actual != null && actual.equals(expected, ignoreCase = true)) expected else null
    } catch (_: Throwable) {
        null
    }

    companion object {
        const val DEFAULT_QUERY_TIMEOUT_MS = 1_500L
        const val DEFAULT_SET_TRANSLATE_TIMEOUT_MS = 4_000L
    }
}
