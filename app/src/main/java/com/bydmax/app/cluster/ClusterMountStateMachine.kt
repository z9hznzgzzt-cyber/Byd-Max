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
    val failedStepId: ClusterMountStep? = null,
    val errorMessage: String? = null,
    val lastBinderReturnCode: Int? = null,
    val elapsedMs: Long = 0L,
    val lastDeltaMs: Long = 0L,
)

/** Operações injetáveis (permitem 100% de cobertura determinística em testes unitários JVM). */
interface ClusterMountActions {
    fun checkCapability(): Pair<Boolean, String>
    fun dumpInterfaceSignatures(): List<String> = emptyList()
    fun registerCallback(): AutoContainerCallResult
    fun queryProjectionDisplayInfo(): AutoContainerCallResult =
        AutoContainerCallResult(success = true, detail = "projectionInfo noop", returnCode = 0)
    fun sendWhitelistedCommand(cmd: Int): AutoContainerCallResult
    fun pollVirtualDisplay(): SecondaryDisplayInfo
    fun launchHostOnDisplay(displayId: Int, displayInfo: SecondaryDisplayInfo): Pair<Boolean, String>
    fun verifyFullscreenAttached(displayId: Int): Pair<Boolean, SecondaryDisplayInfo>
    fun closeLocalHost()
}

/**
 * Máquina de estados limpa e determinística para abertura, verificação e restauração do cluster:
 * - Display ausente (Modo 16): `16 -> 1100 ms -> 35`.
 * - Display já existente (Modo 16): apenas `16` (evita recriação desnecessária).
 * - Modo 17 (Meia-tela): garante display criado (`16 -> 35` se ausente) e envia `17` após `1000 ms`.
 * - Fechamento / Fallback (`STEP_80` / `STEP_90`): idempotente, remove janela e envia exatamente uma
 *   sequência `18 -> 1100 ms -> 0`.
 * - Mutex `AtomicBoolean` anti-concorrência; jamais envia `18 -> 0` em veículo sem `AutoContainer`.
 */
class ClusterMountStateMachine(
    private val actions: ClusterMountActions,
    private val log: ClusterDiagnosticLog = ClusterDiagnosticLog.shared,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val sleeper: (Long) -> Unit = { ms -> Thread.sleep(ms) },
) {
    private val executionMutex = AtomicBoolean(false)
    private val closeMutex = AtomicBoolean(false)
    private val _state = MutableStateFlow(ClusterMountState())
    val state: StateFlow<ClusterMountState> = _state.asStateFlow()

    @Volatile
    private var anyCommandSentInSession = false

    fun current(): ClusterMountState = _state.value

    fun isBusy(): Boolean = executionMutex.get()

    fun isClosing(): Boolean = closeMutex.get()

    /**
     * Executa o ciclo completo `STEP_01 -> STEP_07 -> CLUSTER_ACTIVE` para o modo alvo (`16` ou `17`).
     */
    fun mount(mode: ClusterMode = ClusterMode.FULLSCREEN): Boolean {
        if (!executionMutex.compareAndSet(false, true)) {
            log.append("[MUTEX] Ciclo de montagem ignorado: já existe execução em andamento")
            return false
        }
        val sessionStartMs = clockMs()
        var lastMarkMs = sessionStartMs
        anyCommandSentInSession = false

        fun transition(
            step: ClusterMountStep,
            displayInfo: SecondaryDisplayInfo = _state.value.displayInfo,
            rc: Int? = _state.value.lastBinderReturnCode,
            msg: String = "",
            capabilitySupported: Boolean? = _state.value.capabilitySupported,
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
            if (anyCommandSentInSession && closeMutex.compareAndSet(false, true)) {
                try {
                    transition(
                        step = ClusterMountStep.STEP_90_FALLBACK_RESTORE,
                        rc = rc,
                        msg = "Restaurando 18→0 após falha em ${failedStep.name}: $reason",
                    )
                    actions.closeLocalHost()
                    runRestore18Then0()
                    anyCommandSentInSession = false
                } finally {
                    closeMutex.set(false)
                }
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

            // STEP_03_WAKE_SEQUENCE — constrói sequência determinística baseada na existência do display
            val existingBeforeWake = actions.pollVirtualDisplay()
            val displayAlreadyExists = existingBeforeWake.available && existingBeforeWake.displayId != null
            val wakePlan = buildWakePlan(
                mode = mode,
                displayAlreadyExists = displayAlreadyExists,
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
                msg = "Display existente=$displayAlreadyExists · enviando $planText",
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

    /**
     * Fechamento ordenado idempotente: remove a Presentation e envia exatamente uma sequência
     * `18 -> 1100 ms -> 0` (nunca duplica `cmd=18` mesmo sob cliques repetidos ou perda simultânea do display).
     */
    fun closeOrdered(): Boolean {
        if (!closeMutex.compareAndSet(false, true)) {
            log.append("[MUTEX] Fechamento ignorado: restauração 18→0 já em andamento")
            return false
        }
        return try {
            val currentStep = _state.value.step
            if (currentStep != ClusterMountStep.CLUSTER_ACTIVE && !anyCommandSentInSession) {
                return false
            }
            val startMs = clockMs()
            _state.value = _state.value.copy(step = ClusterMountStep.STEP_80_CLOSE_SEQUENCE)
            log.appendStep(
                stepId = ClusterMountStep.STEP_80_CLOSE_SEQUENCE.name,
                elapsedMs = 0L,
                dtMs = 0L,
                displayInfo = _state.value.displayInfo,
                msg = "Fechamento ordenado (18 → 1100 ms → 0)",
            )
            actions.closeLocalHost()
            runRestore18Then0()
            anyCommandSentInSession = false
            val total = (clockMs() - startMs).coerceAtLeast(0L)
            _state.value = ClusterMountState(
                step = ClusterMountStep.CLUSTER_IDLE,
                displayInfo = _state.value.displayInfo,
                capabilitySupported = _state.value.capabilitySupported,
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
            true
        } finally {
            closeMutex.set(false)
        }
    }

    /** Watchdog anti-tela-preta idempotente: se o display virtual cair durante `CLUSTER_ACTIVE`, restaura `18 -> 0` uma única vez. */
    fun onVirtualDisplayLost(): Boolean {
        if (_state.value.step != ClusterMountStep.CLUSTER_ACTIVE) return false
        if (!closeMutex.compareAndSet(false, true)) return false
        return try {
            if (_state.value.step != ClusterMountStep.CLUSTER_ACTIVE) return false
            val startMs = clockMs()
            _state.value = _state.value.copy(step = ClusterMountStep.STEP_90_FALLBACK_RESTORE)
            log.appendStep(
                stepId = ClusterMountStep.STEP_90_FALLBACK_RESTORE.name,
                elapsedMs = 0L,
                dtMs = 0L,
                displayInfo = _state.value.displayInfo,
                msg = "Display virtual caiu durante CLUSTER_ACTIVE; restaurando painel BYD (18→0)",
            )
            actions.closeLocalHost()
            runRestore18Then0()
            anyCommandSentInSession = false
            val total = (clockMs() - startMs).coerceAtLeast(0L)
            _state.value = _state.value.copy(
                step = ClusterMountStep.CLUSTER_IDLE,
                displayInfo = SecondaryDisplayInfo.unavailable("Display virtual desconectado"),
                elapsedMs = total,
                lastDeltaMs = total,
            )
            log.appendStep(
                stepId = ClusterMountStep.CLUSTER_IDLE.name,
                elapsedMs = total,
                dtMs = total,
                msg = "Fallback automático concluído após queda do display virtual",
            )
            true
        } finally {
            closeMutex.set(false)
        }
    }

    /** Sincroniza estado para `CLUSTER_IDLE` quando o daemon já restaurou `18 -> 0` externamente (ex.: `stopDaemon`). */
    fun resetToIdleExternally() {
        if (_state.value.step == ClusterMountStep.CLUSTER_ACTIVE) {
            anyCommandSentInSession = false
            _state.value = _state.value.copy(step = ClusterMountStep.CLUSTER_IDLE)
        }
    }

    private fun runRestore18Then0() {
        actions.sendWhitelistedCommand(AutoContainerController.CMD_ORIGINAL_BYD)
        sleeper(ClusterTimingConfig.CLOSE_SEND_INTERVAL_MS)
        actions.sendWhitelistedCommand(AutoContainerController.CMD_QT_REFRESH)
    }

    companion object {
        /** Monta a lista determinística `(comando, esperaAposMs)` conforme existência prévia do display e modo alvo. */
        fun buildWakePlan(
            mode: ClusterMode,
            displayAlreadyExists: Boolean,
        ): List<Pair<Int, Long>> = buildList {
            if (!displayAlreadyExists) {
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
