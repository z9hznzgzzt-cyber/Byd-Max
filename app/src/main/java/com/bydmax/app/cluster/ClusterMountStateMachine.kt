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
    STEP_03_WAKE_SEQUENCE("03 · Enviando abertura"),
    STEP_04_WAIT_VIRTUAL_DISPLAY("04 · Aguardando display virtual"),
    STEP_05_SETTLE_DISPLAY("05 · Estabilizando surface"),
    STEP_06_LAUNCH_HOST_ACTIVITY("06 · Abrindo tela no cluster"),
    STEP_07_VERIFY_FULLSCREEN("07 · Confirmando tela cheia"),
    CLUSTER_ACTIVE("Ativo"),
    STEP_80_CLOSE_SEQUENCE("80 · Encerrando projeção"),
    STEP_90_FALLBACK_RESTORE("90 · Restaurando painel BYD (18→0)"),
    STEP_99_ABORTED_ERROR("99 · Abortado com erro"),
}

/** Constantes centralizadas de timing e watchdog anti-tela-preta. */
object ClusterTimingConfig {
    const val WAKE_SEND_COUNT = 3
    const val WAKE_SEND_INTERVAL_MS = 1_080L
    const val CLOSE_SEND_COUNT = 2
    const val CLOSE_SEND_INTERVAL_MS = 1_080L
    const val DISPLAY_POLL_INTERVAL_MS = 250L
    const val DISPLAY_WAIT_TIMEOUT_MS = 6_000L
    const val ACTIVITY_LAUNCH_DELAY_MS = 250L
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
 * Máquina de estados determinística com trava de execução única (mutex), logging estruturado
 * (`elapsedMs`, `dtMs`, `displayId`, `res`, `rc`) e fallback automático `18 → 0` somente quando
 * algum comando foi efetivamente enviado na sessão.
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

    fun current(): ClusterMountState = _state.value

    fun isBusy(): Boolean = executionMutex.get()

    /**
     * Executa o ciclo completo `STEP_01 -> STEP_07 -> CLUSTER_ACTIVE`.
     * Retorna `false` imediatamente se já houver outro ciclo concorrente em andamento.
     */
    fun mount(wakeCommands: List<Int>): Boolean {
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

            // STEP_02_REGISTER_CALLBACK
            transition(
                step = ClusterMountStep.STEP_02_REGISTER_CALLBACK,
                msg = "Registrando callback Binder em android.os.IAutoContainer",
            )
            val cbRes = actions.registerCallback()
            if (!cbRes.success) {
                return abortWithFallback(
                    ClusterMountStep.STEP_02_REGISTER_CALLBACK,
                    cbRes.detail ?: "Falha ao registrar callback Binder",
                    rc = cbRes.returnCode,
                )
            }

            // Leitura diagnóstica de getProjectionDisplayInfo antes de STEP_03_WAKE_SEQUENCE (não bloqueante)
            val projRes = actions.queryProjectionDisplayInfo()
            if (!projRes.detail.isNullOrBlank() && projRes.detail != "projectionInfo noop") {
                log.append("[IAutoContainer] ${projRes.detail}")
            }

            // STEP_03_WAKE_SEQUENCE (valida whitelist estrita antes de qualquer envio)
            val sanitizedWake = wakeCommands.ifEmpty {
                List(ClusterTimingConfig.WAKE_SEND_COUNT) { AutoContainerController.CMD_FULLSCREEN }
            }
            for (cmd in sanitizedWake) {
                val rejection = AutoContainerController.validateCommand(cmd)
                if (rejection != null) {
                    return abortWithFallback(ClusterMountStep.STEP_03_WAKE_SEQUENCE, rejection, rc = -1)
                }
            }
            val seqText = sanitizedWake.joinToString(" → ")
            transition(
                step = ClusterMountStep.STEP_03_WAKE_SEQUENCE,
                rc = cbRes.returnCode,
                msg = "Sequência de abertura selecionada: $seqText (${sanitizedWake.size} envios)",
            )
            sanitizedWake.forEachIndexed { idx, cmd ->
                val sendRes = actions.sendWhitelistedCommand(cmd)
                anyCommandSentInSession = true
                if (!sendRes.success) {
                    return abortWithFallback(
                        ClusterMountStep.STEP_03_WAKE_SEQUENCE,
                        sendRes.detail ?: "Falha ao enviar cmd=$cmd",
                        rc = sendRes.returnCode,
                    )
                }
                if (idx + 1 < sanitizedWake.size) {
                    sleeper(ClusterTimingConfig.WAKE_SEND_INTERVAL_MS)
                }
            }

            // STEP_04_WAIT_VIRTUAL_DISPLAY (polling 250 ms, timeout 6000 ms)
            transition(
                step = ClusterMountStep.STEP_04_WAIT_VIRTUAL_DISPLAY,
                msg = "Aguardando display virtual (timeout=${ClusterTimingConfig.DISPLAY_WAIT_TIMEOUT_MS}ms)",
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

            // STEP_05_SETTLE_DISPLAY (250 ms)
            transition(
                step = ClusterMountStep.STEP_05_SETTLE_DISPLAY,
                displayInfo = detected,
                msg = "Display detectado (${detected.summary()}); estabilizando ${ClusterTimingConfig.ACTIVITY_LAUNCH_DELAY_MS} ms",
            )
            sleeper(ClusterTimingConfig.ACTIVITY_LAUNCH_DELAY_MS)

            // STEP_06_LAUNCH_HOST_ACTIVITY
            val targetId = detected.displayId
            transition(
                step = ClusterMountStep.STEP_06_LAUNCH_HOST_ACTIVITY,
                displayInfo = detected,
                msg = "Iniciando projeção no displayId=$targetId",
            )
            val (launched, launchMsg) = actions.launchHostOnDisplay(targetId, detected)
            if (!launched) {
                return abortWithFallback(ClusterMountStep.STEP_06_LAUNCH_HOST_ACTIVITY, launchMsg)
            }

            // STEP_07_VERIFY_FULLSCREEN (timeout 3000 ms)
            transition(
                step = ClusterMountStep.STEP_07_VERIFY_FULLSCREEN,
                displayInfo = detected,
                msg = "Confirmando janela anexada e fullscreen (timeout=${ClusterTimingConfig.VERIFY_FULLSCREEN_TIMEOUT_MS}ms)",
            )
            val verifyStart = clockMs()
            var (verified, verifiedInfo) = actions.verifyFullscreenAttached(targetId)
            while (!verified) {
                if (clockMs() - verifyStart >= ClusterTimingConfig.VERIFY_FULLSCREEN_TIMEOUT_MS) {
                    return abortWithFallback(
                        ClusterMountStep.STEP_07_VERIFY_FULLSCREEN,
                        "Timeout (${ClusterTimingConfig.VERIFY_FULLSCREEN_TIMEOUT_MS} ms) confirmando janela fullscreen no displayId=$targetId",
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

    /** Fechamento ordenado: `STEP_80_CLOSE_SEQUENCE` (2 envios espaçados em 1080 ms: `18 -> 0`) -> `CLUSTER_IDLE`. */
    fun closeOrdered() {
        val startMs = clockMs()
        actions.closeLocalHost()
        log.appendStep(
            stepId = ClusterMountStep.STEP_80_CLOSE_SEQUENCE.name,
            elapsedMs = 0L,
            dtMs = 0L,
            displayInfo = _state.value.displayInfo,
            msg = "Fechamento ordenado (${ClusterTimingConfig.CLOSE_SEND_COUNT} envios: 18→0)",
        )
        _state.value = _state.value.copy(step = ClusterMountStep.STEP_80_CLOSE_SEQUENCE)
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
    }

    private fun runRestore18Then0() {
        val cmds = listOf(AutoContainerController.CMD_ORIGINAL_BYD, AutoContainerController.CMD_QT_REFRESH)
        cmds.forEachIndexed { idx, cmd ->
            actions.sendWhitelistedCommand(cmd)
            if (idx + 1 < cmds.size) {
                sleeper(ClusterTimingConfig.CLOSE_SEND_INTERVAL_MS)
            }
        }
    }
}
