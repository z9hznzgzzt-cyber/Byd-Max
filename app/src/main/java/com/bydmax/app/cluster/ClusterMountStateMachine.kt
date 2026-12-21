package com.bydmax.app.cluster

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/** Identificadores oficiais de ordem da máquina de estados de montagem do display secundário. */
enum class ClusterMountStep(val label: String) {
    CLUSTER_IDLE("Inativo"),
    STEP_01_CHECK_CAPABILITY("01 · Verificando AutoContainer"),
    STEP_02_REGISTER_CALLBACK("02 · Registrando callback Binder"),
    STEP_03_WAKE_SEQUENCE("03 · Criando/ativando display virtual"),
    STEP_04_WAIT_VIRTUAL_DISPLAY("04 · Aguardando display virtual"),
    STEP_05_SETTLE_DISPLAY("05 · Estabilizando surface"),
    STEP_06_LAUNCH_HOST_ACTIVITY("06 · Anexando tela no cluster"),
    STEP_07_VERIFY_FULLSCREEN("07 · Confirmando tela cheia"),
    CLUSTER_ACTIVE("Ativo"),
    STEP_80_CLOSE_SEQUENCE("80 · Encerrando projeção"),
    STEP_90_FALLBACK_RESTORE("90 · Restaurando painel BYD (18→0)"),
    STEP_99_ABORTED_ERROR("99 · Abortado com erro"),
}

/** Constantes centralizadas de timing validadas fisicamente no Song Pro DM-i 2025 (DiLink 3.0). */
object ClusterTimingConfig {
    const val REAL_FULLSCREEN_DELAY_MS = 450L
    const val WAKE_SEND_INTERVAL_MS = 1_100L
    const val MODE_17_DELAY_MS = 1_000L
    const val CLOSE_SEND_INTERVAL_MS = 1_100L
    const val DISPLAY_POLL_INTERVAL_MS = 250L
    const val DISPLAY_WAIT_TIMEOUT_MS = 6_000L
    const val SETTLE_DISPLAY_DELAY_MS = 300L
    const val VERIFY_FULLSCREEN_TIMEOUT_MS = 3_000L
}

/** Snapshot imutável da máquina de estados observado pela UI Compose. */
data class ClusterMountState(
    val step: ClusterMountStep = ClusterMountStep.CLUSTER_IDLE,
    val displayInfo: SecondaryDisplayInfo = SecondaryDisplayInfo.unavailable(),
    val capabilitySupported: Boolean? = null,
    val dualOsSupported: Boolean = true,
    val realFullscreenActive: Boolean = false,
    val failedStepId: ClusterMountStep? = null,
    val errorMessage: String? = null,
    val lastBinderReturnCode: Int? = null,
    val elapsedMs: Long = 0L,
    val lastDeltaMs: Long = 0L,
)

/** Operações injetáveis (permitem 100% de cobertura determinística em testes unitários JVM). */
interface ClusterMountActions {
    fun checkCapability(): Pair<Boolean, String>
    fun isDualOs(): Boolean = DualOsDetector.isDualOs()
    fun dumpInterfaceSignatures(): List<String> = emptyList()
    fun registerCallback(): AutoContainerCallResult
    fun queryProjectionDisplayInfo(): AutoContainerCallResult =
        AutoContainerCallResult(success = true, detail = "projectionInfo noop", returnCode = 0)
    fun sendInfo2(channel: Int, payload: ByteArray): AutoContainerCallResult =
        AutoContainerCallResult(success = false, detail = "sendInfo2 não suportado", returnCode = -1)
    fun sendWhitelistedCommand(cmd: Int): AutoContainerCallResult
    fun pollVirtualDisplay(): SecondaryDisplayInfo
    fun launchHostOnDisplay(displayId: Int, displayInfo: SecondaryDisplayInfo): Pair<Boolean, String>
    fun verifyFullscreenAttached(displayId: Int): Pair<Boolean, SecondaryDisplayInfo>
    fun closeLocalHost()
}

/**
 * Máquina de estados limpa e determinística para abertura, verificação e restauração do cluster:
 * - Display ausente (Modo 16): `16 -> 1100 ms -> 35` (ou `29 -> 1100 ms -> 16 -> 1100 ms -> 35`).
 * - Display já existente (Modo 16): apenas `16` (evita recriação desnecessária).
 * - Modo 17 (Meia-tela): garante display criado (`16 -> 35` se ausente) e envia `17` após `1000 ms`.
 * - Fechamento / Fallback (`STEP_80` / `STEP_90`): remove janela e envia `18 -> 1100 ms -> 0`.
 * - Mutex `AtomicBoolean` anti-concorrência; jamais envia `18 -> 0` em veículo sem `AutoContainer`.
 */
class ClusterMountStateMachine(
    private val actions: ClusterMountActions,
    private val log: ClusterDiagnosticLog = ClusterDiagnosticLog.shared,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val sleeper: (Long) -> Unit = { ms -> Thread.sleep(ms) },
) {
    private val executionMutex = AtomicBoolean(false)
    private val _state = MutableStateFlow(ClusterMountState())
    val state: StateFlow<ClusterMountState> = _state.asStateFlow()

    @Volatile
    private var anyCommandSentInSession = false

    @Volatile
    private var realFullscreenSentInSession = false

    fun current(): ClusterMountState = _state.value

    fun isBusy(): Boolean = executionMutex.get()

    /**
     * Executa o ciclo completo `STEP_01 -> STEP_07 -> CLUSTER_ACTIVE` para o modo alvo (`16` ou `17`).
     * Quando `realFullscreenHideBydBars == true` em veículo Dual-OS, envia `sendInfo2(8, cmd1001_sub4)`
     * (~450 ms) antes de `16 -> 1100 ms -> 35`; em Single-OS ou falha (`rc != 0`), faz fallback
     * transparente para `16 -> 35` mantendo a Safe Area `60/70/0/0`.
     */
    fun mount(
        mode: ClusterMode = ClusterMode.FULLSCREEN,
        enableProfile29: Boolean = false,
        realFullscreenHideBydBars: Boolean = false,
    ): Boolean {
        if (!executionMutex.compareAndSet(false, true)) {
            log.append("[MUTEX] Ciclo de montagem ignorado: já existe execução em andamento")
            return false
        }
        val sessionStartMs = clockMs()
        var lastMarkMs = sessionStartMs
        anyCommandSentInSession = false
        realFullscreenSentInSession = false
        val dualOs = actions.isDualOs()

        fun transition(
            step: ClusterMountStep,
            displayInfo: SecondaryDisplayInfo = _state.value.displayInfo,
            rc: Int? = _state.value.lastBinderReturnCode,
            msg: String = "",
            capabilitySupported: Boolean? = _state.value.capabilitySupported,
            realFullscreenActive: Boolean = _state.value.realFullscreenActive,
            failedStepId: ClusterMountStep? = _state.value.failedStepId,
            errorMessage: String? = _state.value.errorMessage,
        ) {
            val now = clockMs()
            val elapsed = (now - sessionStartMs).coerceAtLeast(0L)
            val dt = (now - lastMarkMs).coerceAtLeast(0L)
            lastMarkMs = now
            _state.value = ClusterMountState(
                step = step,
                displayInfo = displayInfo,
                capabilitySupported = capabilitySupported,
                dualOsSupported = dualOs,
                realFullscreenActive = realFullscreenActive,
                failedStepId = failedStepId,
                errorMessage = errorMessage,
                lastBinderReturnCode = rc,
                elapsedMs = elapsed,
                lastDeltaMs = dt,
            )
            log.appendStep(
                stepId = step.name,
                elapsedMs = elapsed,
                dtMs = dt,
                displayInfo = displayInfo,
                rc = rc,
                msg = msg,
            )
        }

        fun abortWithFallback(failedStep: ClusterMountStep, reason: String, rc: Int? = null): Boolean {
            if (anyCommandSentInSession) {
                transition(
                    step = ClusterMountStep.STEP_90_FALLBACK_RESTORE,
                    rc = rc,
                    msg = "Restaurando 18→0 após falha em ${failedStep.name}: $reason",
                )
                actions.closeLocalHost()
                runRestore18Then0()
                anyCommandSentInSession = false
            }
            transition(
                step = ClusterMountStep.STEP_99_ABORTED_ERROR,
                rc = rc,
                msg = "Abortado em ${failedStep.name}: $reason",
                failedStepId = failedStep,
                errorMessage = reason,
            )
            return false
        }

        return try {
            // STEP_01_CHECK_CAPABILITY
            transition(
                step = ClusterMountStep.STEP_01_CHECK_CAPABILITY,
                msg = "Validando disponibilidade de AutoContainer e DisplayManager",
                failedStepId = null,
                errorMessage = null,
            )
            val (capable, capMsg) = actions.checkCapability()
            if (!capable) {
                transition(
                    step = ClusterMountStep.STEP_01_CHECK_CAPABILITY,
                    capabilitySupported = false,
                    msg = capMsg,
                )
                return abortWithFallback(ClusterMountStep.STEP_01_CHECK_CAPABILITY, capMsg, rc = -1)
            }
            actions.dumpInterfaceSignatures()
            transition(
                step = ClusterMountStep.STEP_01_CHECK_CAPABILITY,
                capabilitySupported = true,
                msg = capMsg,
            )

            // STEP_02_REGISTER_CALLBACK (não bloqueia se já registrado)
            transition(
                step = ClusterMountStep.STEP_02_REGISTER_CALLBACK,
                msg = "Registrando callback Binder IContainerCallback",
            )
            val cbRes = actions.registerCallback()
            if (!cbRes.success) {
                return abortWithFallback(
                    ClusterMountStep.STEP_02_REGISTER_CALLBACK,
                    cbRes.detail ?: "Falha ao registrar callback Binder",
                    rc = cbRes.returnCode,
                )
            }

            // Diagnóstico opcional informativo (0x0 antes da criação não é erro)
            val projRes = actions.queryProjectionDisplayInfo()
            if (!projRes.detail.isNullOrBlank() && projRes.detail != "projectionInfo noop") {
                log.append("[INFO] ${projRes.detail}")
            }

            // Tela cheia real (ocultar barras BYD via Intercom canal 8: cmdId=1001, subId=4)
            var realFullscreenConfirmed = false
            if (realFullscreenHideBydBars) {
                if (!dualOs) {
                    log.append("[INFO] Veículo Single-OS (fission_single_os=1): fallback automático para 16→35 + Safe Area 60/70/0/0")
                } else {
                    val payload = IntercomFlatBufferCodec.encodeFullscreenHideBars()
                    val info2Res = actions.sendInfo2(IntercomFlatBufferCodec.CHANNEL_INTERCOM, payload)
                    if (info2Res.success && (info2Res.returnCode == null || info2Res.returnCode == 0)) {
                        realFullscreenConfirmed = true
                        realFullscreenSentInSession = true
                        anyCommandSentInSession = true
                        log.append(
                            "[INFO] Tela cheia real confirmada: sendInfo2(ch=8, cmdId=1001, subId=4, hex=${IntercomFlatBufferCodec.toHex(payload)}) rc=0; aguardando ${ClusterTimingConfig.REAL_FULLSCREEN_DELAY_MS} ms",
                        )
                        sleeper(ClusterTimingConfig.REAL_FULLSCREEN_DELAY_MS)
                    } else {
                        log.append(
                            "[WARN] sendInfo2(ch=8, cmdId=1001, subId=4) falhou (rc=${info2Res.returnCode}): fallback transparente para 16→35 + Safe Area 60/70/0/0",
                        )
                    }
                }
            }

            // STEP_03_WAKE_SEQUENCE — constrói sequência determinística baseada na existência do display
            val existingBeforeWake = actions.pollVirtualDisplay()
            val displayAlreadyExists = existingBeforeWake.available && existingBeforeWake.displayId != null
            val wakePlan = buildWakePlan(
                mode = mode,
                displayAlreadyExists = displayAlreadyExists,
                enableProfile29 = enableProfile29,
            )
            for ((cmd, _) in wakePlan) {
                val rejection = AutoContainerController.validateCommand(cmd)
                if (rejection != null) {
                    return abortWithFallback(ClusterMountStep.STEP_03_WAKE_SEQUENCE, rejection, rc = -1)
                }
            }
            val planText = wakePlan.joinToString(" → ") { it.first.toString() }
            transition(
                step = ClusterMountStep.STEP_03_WAKE_SEQUENCE,
                displayInfo = if (displayAlreadyExists) existingBeforeWake else _state.value.displayInfo,
                rc = cbRes.returnCode,
                realFullscreenActive = realFullscreenConfirmed,
                msg = "Display existente=$displayAlreadyExists · realFullscreen=$realFullscreenConfirmed · enviando $planText",
            )
            for ((cmd, delayAfterMs) in wakePlan) {
                val sendRes = actions.sendWhitelistedCommand(cmd)
                anyCommandSentInSession = true
                if (!sendRes.success) {
                    return abortWithFallback(
                        ClusterMountStep.STEP_03_WAKE_SEQUENCE,
                        sendRes.detail ?: "Falha ao enviar cmd=$cmd",
                        rc = sendRes.returnCode,
                    )
                }
                if (delayAfterMs > 0L) {
                    sleeper(delayAfterMs)
                }
            }

            // STEP_04_WAIT_VIRTUAL_DISPLAY (polling 250 ms, timeout 6000 ms)
            transition(
                step = ClusterMountStep.STEP_04_WAIT_VIRTUAL_DISPLAY,
                msg = "Aguardando display virtual fission_* (timeout=${ClusterTimingConfig.DISPLAY_WAIT_TIMEOUT_MS}ms)",
            )
            val waitStart = clockMs()
            var detected = actions.pollVirtualDisplay()
            while (!detected.available || detected.displayId == null) {
                if (clockMs() - waitStart >= ClusterTimingConfig.DISPLAY_WAIT_TIMEOUT_MS) {
                    return abortWithFallback(
                        ClusterMountStep.STEP_04_WAIT_VIRTUAL_DISPLAY,
                        "Timeout (${ClusterTimingConfig.DISPLAY_WAIT_TIMEOUT_MS} ms) aguardando display virtual",
                    )
                }
                sleeper(ClusterTimingConfig.DISPLAY_POLL_INTERVAL_MS)
                detected = actions.pollVirtualDisplay()
            }

            // STEP_05_SETTLE_DISPLAY (300 ms)
            transition(
                step = ClusterMountStep.STEP_05_SETTLE_DISPLAY,
                displayInfo = detected,
                msg = "Display detectado (${detected.summary()}); estabilizando ${ClusterTimingConfig.SETTLE_DISPLAY_DELAY_MS} ms",
            )
            sleeper(ClusterTimingConfig.SETTLE_DISPLAY_DELAY_MS)

            // STEP_06_LAUNCH_HOST_ACTIVITY / Presentation
            val targetId = detected.displayId
            transition(
                step = ClusterMountStep.STEP_06_LAUNCH_HOST_ACTIVITY,
                displayInfo = detected,
                msg = "Anexando superfície no displayId=$targetId",
            )
            val (launched, launchMsg) = actions.launchHostOnDisplay(targetId, detected)
            if (!launched) {
                return abortWithFallback(ClusterMountStep.STEP_06_LAUNCH_HOST_ACTIVITY, launchMsg)
            }

            // STEP_07_VERIFY_FULLSCREEN (timeout 3000 ms)
            transition(
                step = ClusterMountStep.STEP_07_VERIFY_FULLSCREEN,
                displayInfo = detected,
                msg = "Confirmando tela cheia no displayId=$targetId (timeout=${ClusterTimingConfig.VERIFY_FULLSCREEN_TIMEOUT_MS}ms)",
            )
            val verifyStart = clockMs()
            var (verified, verifiedInfo) = actions.verifyFullscreenAttached(targetId)
            while (!verified) {
                if (clockMs() - verifyStart >= ClusterTimingConfig.VERIFY_FULLSCREEN_TIMEOUT_MS) {
                    return abortWithFallback(
                        ClusterMountStep.STEP_07_VERIFY_FULLSCREEN,
                        "Timeout (${ClusterTimingConfig.VERIFY_FULLSCREEN_TIMEOUT_MS} ms) confirmando tela cheia no displayId=$targetId",
                    )
                }
                sleeper(ClusterTimingConfig.DISPLAY_POLL_INTERVAL_MS)
                val next = actions.verifyFullscreenAttached(targetId)
                verified = next.first
                verifiedInfo = next.second
            }

            // CLUSTER_ACTIVE
            val finalInfo = if (verifiedInfo.available) verifiedInfo else detected
            transition(
                step = ClusterMountStep.CLUSTER_ACTIVE,
                displayInfo = finalInfo,
                rc = 0,
                msg = "Cluster ativo em ${finalInfo.summary()}",
            )
            true
        } finally {
            executionMutex.set(false)
        }
    }

    /** Fechamento ordenado: remove janela/Activity e envia `18 -> 1100 ms -> 0`. */
    fun closeOrdered() {
        val startMs = clockMs()
        actions.closeLocalHost()
        log.appendStep(
            stepId = ClusterMountStep.STEP_80_CLOSE_SEQUENCE.name,
            elapsedMs = 0L,
            dtMs = 0L,
            displayInfo = _state.value.displayInfo,
            msg = "Fechamento ordenado (18 → 1100 ms → 0)",
        )
        _state.value = _state.value.copy(step = ClusterMountStep.STEP_80_CLOSE_SEQUENCE)
        runRestore18Then0()
        anyCommandSentInSession = false
        realFullscreenSentInSession = false
        val total = (clockMs() - startMs).coerceAtLeast(0L)
        _state.value = ClusterMountState(
            step = ClusterMountStep.CLUSTER_IDLE,
            displayInfo = _state.value.displayInfo,
            capabilitySupported = _state.value.capabilitySupported,
            dualOsSupported = _state.value.dualOsSupported,
            realFullscreenActive = false,
            elapsedMs = total,
            lastDeltaMs = total,
        )
        log.appendStep(
            stepId = ClusterMountStep.CLUSTER_IDLE.name,
            elapsedMs = total,
            dtMs = total,
            displayInfo = _state.value.displayInfo,
            rc = 0,
            msg = "Painel BYD restaurado (18→0)",
        )
    }

    /** Watchdog anti-tela-preta: se o display virtual cair durante `CLUSTER_ACTIVE`, restaura `18 -> 0` automaticamente. */
    fun onVirtualDisplayLost() {
        if (_state.value.step != ClusterMountStep.CLUSTER_ACTIVE) return
        val startMs = clockMs()
        log.appendStep(
            stepId = ClusterMountStep.STEP_90_FALLBACK_RESTORE.name,
            elapsedMs = 0L,
            dtMs = 0L,
            displayInfo = _state.value.displayInfo,
            msg = "Display virtual caiu durante CLUSTER_ACTIVE; restaurando painel BYD (18→0)",
        )
        _state.value = _state.value.copy(step = ClusterMountStep.STEP_90_FALLBACK_RESTORE)
        actions.closeLocalHost()
        runRestore18Then0()
        anyCommandSentInSession = false
        realFullscreenSentInSession = false
        val total = (clockMs() - startMs).coerceAtLeast(0L)
        _state.value = _state.value.copy(
            step = ClusterMountStep.CLUSTER_IDLE,
            displayInfo = SecondaryDisplayInfo.unavailable("Display virtual desconectado"),
            realFullscreenActive = false,
            elapsedMs = total,
            lastDeltaMs = total,
        )
        log.appendStep(
            stepId = ClusterMountStep.CLUSTER_IDLE.name,
            elapsedMs = total,
            dtMs = total,
            msg = "Fallback automático concluído após queda do display virtual",
        )
    }

    private fun runRestore18Then0() {
        if (realFullscreenSentInSession) {
            val restorePayload = IntercomFlatBufferCodec.encodeRestoreLayout()
            actions.sendInfo2(IntercomFlatBufferCodec.CHANNEL_INTERCOM, restorePayload)
            realFullscreenSentInSession = false
        }
        actions.sendWhitelistedCommand(AutoContainerController.CMD_ORIGINAL_BYD)
        sleeper(ClusterTimingConfig.CLOSE_SEND_INTERVAL_MS)
        actions.sendWhitelistedCommand(AutoContainerController.CMD_QT_REFRESH)
    }

    companion object {
        /** Monta a lista determinística `(comando, esperaAposMs)` conforme existência prévia do display e modo alvo. */
        fun buildWakePlan(
            mode: ClusterMode,
            displayAlreadyExists: Boolean,
            enableProfile29: Boolean,
        ): List<Pair<Int, Long>> = buildList {
            if (!displayAlreadyExists) {
                if (enableProfile29) {
                    add(AutoContainerController.CMD_PROFILE_8_8 to ClusterTimingConfig.WAKE_SEND_INTERVAL_MS)
                }
                add(AutoContainerController.CMD_FULLSCREEN to ClusterTimingConfig.WAKE_SEND_INTERVAL_MS)
                if (mode == ClusterMode.SPLIT_SCREEN) {
                    add(AutoContainerController.CMD_CREATE_VIRTUAL_DISPLAY to ClusterTimingConfig.MODE_17_DELAY_MS)
                    add(AutoContainerController.CMD_SPLIT_SCREEN to 0L)
                } else {
                    add(AutoContainerController.CMD_CREATE_VIRTUAL_DISPLAY to 0L)
                }
            } else {
                if (mode == ClusterMode.SPLIT_SCREEN) {
                    add(AutoContainerController.CMD_FULLSCREEN to ClusterTimingConfig.MODE_17_DELAY_MS)
                    add(AutoContainerController.CMD_SPLIT_SCREEN to 0L)
                } else {
                    add(AutoContainerController.CMD_FULLSCREEN to 0L)
                }
            }
        }
    }
}
