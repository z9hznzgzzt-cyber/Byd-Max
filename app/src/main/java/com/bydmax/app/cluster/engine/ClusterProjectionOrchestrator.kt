package com.bydmax.app.cluster.engine

import com.bydmax.app.cluster.ClusterDiagnosticLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Orquestrador único de projeção no cluster:
 * - Um único lock global (`ReentrantLock`) serializando `start`, `switchMode`, `stop` e `onClusterClosed`.
 * - Janelas anti-corrida: `expectedTransitionUntilMs` (10 s) e `intentionalStopUntilMs` (15 s).
 * - Classificador de fechamento em 3 estados (`0=EXPECTED_TRANSITION`, `1=INTENTIONAL_STOP`, `2=UNEXPECTED_CLOSE`).
 * - Backoff exponencial (`1500 -> 4000 -> 10000 ms`) + disjuntor de `60000 ms` na 4ª queda em `<= 30 s`
 *   (reset do contador se passou `> 30 s` desde o último start estável).
 * - Invalidação por `ACC_OFF` (`reqTs <= lastAccOffElapsedMs`) + *sleep residency* (manual `interactive = true` fura).
 * - Ordem obrigatória de parada manual: (1) `clusterEnabled = false`, (2) `stopWatchdogService()`, (3) `stop("user-stopped")`.
 */
class ClusterProjectionOrchestrator(
    private val prefs: ClusterEnginePrefs,
    private val transportProvider: () -> ClusterTransportStrategy,
    private val sendCloseBroadcast: (reason: String) -> Unit = {},
    private val stopWatchdogService: () -> Unit = {},
    private val scheduleRecovery: (delayMs: Long, reason: String, reqTs: Long) -> Unit = { _, _, _ -> },
    private val cancelPendingRecoveries: () -> Unit = {},
    private val setOverlayTrigger: (enabled: Boolean, reason: String) -> Unit = { _, _ -> },
    private val dismissPresentationOnly: (reason: String) -> Unit = {},
    private val elapsedClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val logSink: (String) -> Unit = { line -> ClusterDiagnosticLog.shared.append(line) },
) {
    private val lock = ReentrantLock()
    private val _state = MutableStateFlow(
        ClusterEngineState(
            mode = when {
                prefs.projectionActive -> prefs.selectedMode
                prefs.selectedMode == ClusterMode.APPLE_CARPLAY -> ClusterMode.APPLE_CARPLAY
                else -> ClusterMode.OFF
            },
            displayId = prefs.activeDisplayId,
            clusterEnabled = prefs.clusterEnabled,
            autoStartEnabled = prefs.autoStartEnabled,
            sleepResident = prefs.sleepResident,
        ),
    )
    val state: StateFlow<ClusterEngineState> = _state.asStateFlow()

    @Volatile
    private var expectedTransitionUntilMs: Long = 0L

    @Volatile
    private var intentionalStopUntilMs: Long = 0L

    @Volatile
    private var crashCount: Int = 0

    @Volatile
    private var firstCrashElapsedMs: Long = 0L

    @Volatile
    private var lastStableStartElapsedMs: Long = 0L

    @Volatile
    private var circuitBreakerUntilMs: Long = 0L

    fun currentState(): ClusterEngineState = _state.value

    fun refreshMetadata(
        transport: ClusterTransportStrategy = transportProvider(),
        displaySummary: String? = null,
        daemonStatus: com.bydmax.app.cluster.ClusterDaemonStatus? = null,
    ) {
        updateState { cur ->
            cur.copy(
                transportId = transport.id,
                transportLabel = transport.label,
                transportReason = transport.selectionReason(),
                supportsSplitScreen = transport.supportsSplitScreen,
                displaySummary = displaySummary ?: cur.displaySummary,
                daemonStatus = daemonStatus ?: cur.daemonStatus,
                clusterEnabled = prefs.clusterEnabled,
                autoStartEnabled = prefs.autoStartEnabled,
                sleepResident = prefs.sleepResident,
                crashCount = crashCount,
                circuitBreakerUntilMs = circuitBreakerUntilMs,
            )
        }
    }

    /** Inicia a projeção no modo desejado respeitando sleep residency, `ACC_OFF` e disjuntor. */
    fun start(
        mode: ClusterMode,
        interactive: Boolean,
        reason: String,
        reqTs: Long = elapsedClockMs(),
    ): TransportResult = lock.withLock {
        if (mode == ClusterMode.OFF) {
            return@withLock stopLocked(reason)
        }
        if (mode == ClusterMode.APPLE_CARPLAY) {
            return@withLock yieldForExternalClusterLocked(reason)
        }

        val now = elapsedClockMs()
        if (!interactive) {
            if (reqTs <= prefs.lastAccOffElapsedMs) {
                val msg = "Cancelado: tentativa obsoleta pré-ACC_OFF (reqTs=$reqTs <= ${prefs.lastAccOffElapsedMs})"
                logSink("[ORCHESTRATOR] $msg")
                return@withLock TransportResult(ok = false, terminalError = "stale_acc_off", detail = msg)
            }
            if (prefs.sleepResident) {
                val msg = "Bloqueado: multimídia em sleep residency (aguardando ACC_ON/wake)"
                logSink("[ORCHESTRATOR] $msg")
                return@withLock TransportResult(ok = false, terminalError = "sleep_resident", detail = msg)
            }
            if (now < circuitBreakerUntilMs) {
                val rem = circuitBreakerUntilMs - now
                val msg = "Disjuntor ativo (${rem} ms restantes)"
                logSink("[ORCHESTRATOR] $msg")
                return@withLock TransportResult(ok = false, terminalError = "circuit_breaker", detail = msg)
            }
        } else {
            // Acionamento manual fura explicitamente cooldown/disjuntor/sleep residency
            prefs.sleepResident = false
            circuitBreakerUntilMs = 0L
        }

        val transport = transportProvider()
        val effectiveMode = if (mode == ClusterMode.SPLIT_SCREEN && !transport.supportsSplitScreen) {
            ClusterMode.FULL_SCREEN
        } else {
            mode
        }

        expectedTransitionUntilMs = now + EXPECTED_TRANSITION_WINDOW_MS
        prefs.clusterEnabled = true
        prefs.selectedMode = effectiveMode
        updateState {
            it.copy(
                transitioning = true,
                transportId = transport.id,
                transportLabel = transport.label,
                supportsSplitScreen = transport.supportsSplitScreen,
                clusterEnabled = true,
                sleepResident = prefs.sleepResident,
                circuitBreakerUntilMs = circuitBreakerUntilMs,
                lastTransitionLabel = "Iniciando ${effectiveMode.label} ($reason)",
                lastError = null,
            )
        }

        val res = transport.start(effectiveMode)
        if (res.ok) {
            val wantOverlay = effectiveMode == ClusterMode.FULL_SCREEN
            safeSetOverlayTrigger(wantOverlay, "start_${effectiveMode.name}")
            prefs.projectionActive = true
            prefs.activeDisplayId = res.displayId
            lastStableStartElapsedMs = elapsedClockMs()
            updateState {
                it.copy(
                    mode = effectiveMode,
                    transitioning = false,
                    displayId = res.displayId,
                    overlayTriggerActive = wantOverlay,
                    lastTransitionLabel = "Ativo · ${effectiveMode.label} ($reason)",
                    lastError = null,
                )
            }
            logSink("[ORCHESTRATOR] start ok mode=${effectiveMode.name} displayId=${res.displayId} transport=${transport.id}")
        } else {
            safeSetOverlayTrigger(false, "start_failed")
            val realDetail = res.detail.ifBlank { res.terminalError ?: "Falha desconhecida" }
            prefs.projectionActive = false
            updateState {
                it.copy(
                    mode = ClusterMode.OFF,
                    transitioning = false,
                    overlayTriggerActive = false,
                    lastTransitionLabel = "Falha ao iniciar ($reason): $realDetail",
                    lastError = realDetail,
                )
            }
            logSink("[ORCHESTRATOR] start falhou ($reason): $realDetail terminal=${res.terminalError}")
            try { android.util.Log.w("ClusterEngine", "start falhou ($reason): $realDetail") } catch (_: Throwable) {}
        }
        res
    }

    /** Troca entre `OFF`, `SPLIT_SCREEN` e `FULL_SCREEN` abrindo janela esperada de 10 s. */
    fun switchMode(
        mode: ClusterMode,
        interactive: Boolean = true,
        reason: String = "switch_mode",
    ): TransportResult = lock.withLock {
        if (mode == ClusterMode.OFF) {
            return@withLock stopManualLocked(reason)
        }
        if (mode == ClusterMode.APPLE_CARPLAY) {
            return@withLock yieldForExternalClusterLocked(reason)
        }
        val current = _state.value.mode
        if (current == ClusterMode.OFF || current == ClusterMode.APPLE_CARPLAY) {
            return@withLock start(mode, interactive = interactive, reason = reason)
        }
        val transport = transportProvider()
        if (mode == ClusterMode.SPLIT_SCREEN && !transport.supportsSplitScreen) {
            return@withLock TransportResult(
                ok = false,
                terminalError = "split_not_supported",
                detail = "Transporte ${transport.label} não suporta Meia Tela",
            )
        }

        val now = elapsedClockMs()
        expectedTransitionUntilMs = now + EXPECTED_TRANSITION_WINDOW_MS
        prefs.selectedMode = mode
        updateState {
            it.copy(
                transitioning = true,
                lastTransitionLabel = "Trocando para ${mode.label}",
                lastError = null,
            )
        }

        val res = transport.switchMode(mode)
        if (res.ok) {
            val wantOverlay = mode == ClusterMode.FULL_SCREEN
            safeSetOverlayTrigger(wantOverlay, "switch_${mode.name}")
            prefs.projectionActive = true
            prefs.activeDisplayId = res.displayId
            lastStableStartElapsedMs = elapsedClockMs()
            updateState {
                it.copy(
                    mode = mode,
                    transitioning = false,
                    displayId = res.displayId,
                    overlayTriggerActive = wantOverlay,
                    lastTransitionLabel = "Ativo · ${mode.label}",
                    lastError = null,
                )
            }
        } else {
            updateState {
                it.copy(
                    transitioning = false,
                    lastTransitionLabel = "Falha ao trocar para ${mode.label}",
                    lastError = res.detail,
                )
            }
        }
        res
    }

    /** Ordem obrigatória de parada manual: (1) `clusterEnabled=false`, (2) `stopService`, (3) `stop("user-stopped")`. */
    fun stopManual(reason: String = "user-stopped"): TransportResult = lock.withLock {
        stopManualLocked(reason)
    }

    /**
     * Cede o controle do cluster ao app externo DiPlay (`APPLE_CARPLAY`):
     * libera `Presentation` e desliga watchdog/retries SEM enviar `18 -> 0` no `AutoContainer`,
     * evitando disputa por `mDisplayId=1` enquanto o DiPlay assume.
     */
    fun yieldForExternalCluster(reason: String = "apple_carplay_handoff"): TransportResult = lock.withLock {
        yieldForExternalClusterLocked(reason)
    }

    private fun yieldForExternalClusterLocked(reason: String): TransportResult {
        val now = elapsedClockMs()
        expectedTransitionUntilMs = 0L
        intentionalStopUntilMs = now + INTENTIONAL_STOP_WINDOW_MS
        prefs.clusterEnabled = false
        prefs.selectedMode = ClusterMode.APPLE_CARPLAY
        prefs.projectionActive = false
        prefs.activeDisplayId = -1
        stopWatchdogService()
        cancelPendingRecoveries()
        safeSetOverlayTrigger(false, reason)
        dismissPresentationOnly(reason)
        sendCloseBroadcast(reason)
        crashCount = 0
        firstCrashElapsedMs = 0L

        updateState {
            it.copy(
                mode = ClusterMode.APPLE_CARPLAY,
                transitioning = false,
                displayId = -1,
                crashCount = 0,
                clusterEnabled = false,
                overlayTriggerActive = false,
                lastTransitionLabel = "Cedido ao Apple CarPlay / DiPlay ($reason)",
                lastError = null,
            )
        }
        logSink("[ORCHESTRATOR] yieldForExternalCluster reason=$reason (sem 18->0)")
        return TransportResult(
            ok = true,
            displayId = -1,
            detail = "Projeção do BYD Max liberada para Apple CarPlay (DiPlay) sem enviar 18 -> 0.",
        )
    }

    private fun stopManualLocked(reason: String): TransportResult {
        prefs.clusterEnabled = false
        stopWatchdogService()
        return stopLocked(reason)
    }

    /** Executa parada limpa abrindo janela intencional de 15 s e restaurando `18 -> 1100 ms -> 0` + `1007`. */
    fun stop(reason: String = "stop"): TransportResult = lock.withLock {
        stopLocked(reason)
    }

    private fun stopLocked(reason: String): TransportResult {
        val now = elapsedClockMs()
        intentionalStopUntilMs = now + INTENTIONAL_STOP_WINDOW_MS
        safeSetOverlayTrigger(false, "stop_$reason")
        cancelPendingRecoveries()
        sendCloseBroadcast(reason)

        updateState {
            it.copy(
                transitioning = true,
                clusterEnabled = prefs.clusterEnabled,
                overlayTriggerActive = false,
                lastTransitionLabel = "Parando ($reason)…",
            )
        }

        val transport = transportProvider()
        val res = transport.stop(reason)
        prefs.projectionActive = false
        prefs.activeDisplayId = -1
        crashCount = 0
        firstCrashElapsedMs = 0L

        updateState {
            it.copy(
                mode = ClusterMode.OFF,
                transitioning = false,
                displayId = -1,
                crashCount = 0,
                clusterEnabled = prefs.clusterEnabled,
                overlayTriggerActive = false,
                lastTransitionLabel = "Desligado ($reason)",
                lastError = if (res.ok) null else res.detail,
            )
        }
        logSink("[ORCHESTRATOR] stop reason=$reason ok=${res.ok}")
        return res
    }

    /** Classifica `ACTION_CLUSTER_CLOSED` em 3 estados e agenda backoff/disjuntor apenas em queda inesperada. */
    fun onClusterClosed(nowMs: Long = elapsedClockMs()): CloseClassification = lock.withLock {
        if (nowMs < expectedTransitionUntilMs) {
            logSink("[ORCHESTRATOR] ACTION_CLUSTER_CLOSED -> 0 (EXPECTED_TRANSITION)")
            return@withLock CloseClassification.EXPECTED_TRANSITION
        }
        if (nowMs < intentionalStopUntilMs) {
            safeSetOverlayTrigger(false, "intentional_close")
            prefs.projectionActive = false
            prefs.activeDisplayId = -1
            crashCount = 0
            firstCrashElapsedMs = 0L
            updateState {
                it.copy(
                    mode = if (it.mode == ClusterMode.APPLE_CARPLAY) ClusterMode.APPLE_CARPLAY else ClusterMode.OFF,
                    displayId = -1,
                    crashCount = 0,
                    overlayTriggerActive = false,
                    lastTransitionLabel = if (it.mode == ClusterMode.APPLE_CARPLAY) {
                        "Cluster liberado para Apple CarPlay / DiPlay"
                    } else {
                        "Fechamento intencional confirmado"
                    },
                )
            }
            logSink("[ORCHESTRATOR] ACTION_CLUSTER_CLOSED -> 1 (INTENTIONAL_STOP)")
            return@withLock CloseClassification.INTENTIONAL_STOP
        }

        // 2 = UNEXPECTED_CLOSE
        safeSetOverlayTrigger(false, "unexpected_close")
        prefs.projectionActive = false
        prefs.activeDisplayId = -1

        // Reseta contador se ficou estável por > 30 s desde o último start válido
        if (lastStableStartElapsedMs > 0L && nowMs - lastStableStartElapsedMs > CRASH_WINDOW_MS) {
            crashCount = 0
            firstCrashElapsedMs = 0L
        }
        if (crashCount == 0 || nowMs - firstCrashElapsedMs > CRASH_WINDOW_MS) {
            crashCount = 1
            firstCrashElapsedMs = nowMs
        } else {
            crashCount += 1
        }

        if (crashCount >= CIRCUIT_BREAKER_CRASH_THRESHOLD) {
            circuitBreakerUntilMs = nowMs + CIRCUIT_BREAKER_DURATION_MS
            updateState {
                it.copy(
                    mode = ClusterMode.OFF,
                    displayId = -1,
                    crashCount = crashCount,
                    circuitBreakerUntilMs = circuitBreakerUntilMs,
                    lastTransitionLabel = "Disjuntor aberto (60 s) após $crashCount quedas",
                    lastError = "Painel fechou $crashCount vezes em menos de 30 s. Nova tentativa pausada por 60 s.",
                )
            }
            logSink("[ORCHESTRATOR] UNEXPECTED_CLOSE #$crashCount -> disjuntor ${CIRCUIT_BREAKER_DURATION_MS} ms")
        } else {
            val delayMs = CRASH_BACKOFF_MS.getOrElse(crashCount - 1) { CRASH_BACKOFF_MS.last() }
            updateState {
                it.copy(
                    mode = ClusterMode.OFF,
                    displayId = -1,
                    crashCount = crashCount,
                    lastTransitionLabel = "Queda inesperada #$crashCount (retry em ${delayMs} ms)",
                )
            }
            logSink("[ORCHESTRATOR] UNEXPECTED_CLOSE #$crashCount -> agendando retry em ${delayMs} ms")
            if (prefs.clusterEnabled && !prefs.sleepResident) {
                scheduleRecovery(delayMs, "unexpected_close_$crashCount", nowMs)
            }
        }
        CloseClassification.UNEXPECTED_CLOSE
    }

    /** Registra `ACC_OFF` / `SHUTDOWN`, ativa *sleep residency*, desliga gatilho overlay e invalida tentativas em voo. */
    fun onAccOff(elapsedMs: Long = elapsedClockMs()) = lock.withLock {
        prefs.lastAccOffElapsedMs = elapsedMs
        prefs.sleepResident = true
        safeSetOverlayTrigger(false, "acc_off")
        cancelPendingRecoveries()
        updateState {
            it.copy(
                sleepResident = true,
                overlayTriggerActive = false,
                lastTransitionLabel = "ACC_OFF (sleep residency ativa)",
            )
        }
        logSink("[ORCHESTRATOR] ACC_OFF elapsedMs=$elapsedMs -> sleep residency ON")
    }

    /** Limpa *sleep residency* ao acordar (`ACC_ON` / `BOOT_COMPLETED` / `SCREEN_ON` / `USER_PRESENT`). */
    fun onWakeUp(reason: String) = lock.withLock {
        prefs.sleepResident = false
        updateState { it.copy(sleepResident = false) }
        logSink("[ORCHESTRATOR] Wake ($reason) -> sleep residency OFF")
    }

    fun onWatchdogTick() {
        val transport = transportProvider()
        transport.onWatchdogTick()
    }

    fun setAutoStartEnabled(enabled: Boolean) {
        prefs.autoStartEnabled = enabled
        updateState { it.copy(autoStartEnabled = enabled) }
    }

    fun circuitBreakerRemainingMs(nowMs: Long = elapsedClockMs()): Long =
        (circuitBreakerUntilMs - nowMs).coerceAtLeast(0L)

    fun updateRccStatus(
        text: String,
        busy: Boolean = false,
        candidates: List<String>? = null,
        triggerActive: Boolean? = null,
    ) {
        updateState {
            it.copy(
                rccStatusText = text,
                rccBusy = busy,
                rccCandidates = candidates ?: it.rccCandidates,
                overlayTriggerActive = triggerActive ?: it.overlayTriggerActive,
            )
        }
    }

    private fun safeSetOverlayTrigger(enabled: Boolean, reason: String) {
        try {
            setOverlayTrigger(enabled, reason)
        } catch (t: Throwable) {
            logSink("[ORCHESTRATOR] setOverlayTrigger($enabled, $reason) erro: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun updateState(transform: (ClusterEngineState) -> ClusterEngineState) {
        _state.value = transform(_state.value)
    }

    companion object {
        const val EXPECTED_TRANSITION_WINDOW_MS = 10_000L
        const val INTENTIONAL_STOP_WINDOW_MS = 15_000L
        const val CRASH_WINDOW_MS = 30_000L
        const val CIRCUIT_BREAKER_CRASH_THRESHOLD = 4
        const val CIRCUIT_BREAKER_DURATION_MS = 60_000L
        val CRASH_BACKOFF_MS: List<Long> = listOf(1_500L, 4_000L, 10_000L)
        val RETRY_BACKOFF_MS: List<Long> = listOf(2_500L, 8_000L, 20_000L)
    }
}

/** Motor determinístico de retry com backoff `2500 -> 8000 -> 20000 ms` (máx. 3 tentativas). */
class ClusterRetryEngine(
    private val backoffsMs: List<Long> = ClusterProjectionOrchestrator.RETRY_BACKOFF_MS,
    private val sleeper: (Long) -> Unit = { ms -> Thread.sleep(ms) },
) {
    fun runWithRetry(
        reqTs: Long,
        lastAccOffProvider: () -> Long,
        attemptAction: (attempt: Int) -> TransportResult,
    ): TransportResult {
        var lastResult = TransportResult(ok = false, detail = "Nenhuma tentativa executada")
        for (attempt in 1..backoffsMs.size) {
            if (reqTs <= lastAccOffProvider()) {
                return TransportResult(
                    ok = false,
                    terminalError = "stale_acc_off",
                    detail = "Retry abortado: ACC_OFF ocorreu após reqTs=$reqTs",
                )
            }
            lastResult = attemptAction(attempt)
            if (lastResult.ok) return lastResult
            if (lastResult.terminalError == TERMINAL_NO_CLUSTER_DISPLAY ||
                lastResult.terminalError == "stale_acc_off"
            ) {
                return lastResult
            }
            if (attempt < backoffsMs.size) {
                sleeper(backoffsMs[attempt - 1])
            }
        }
        return lastResult
    }

    companion object {
        const val TERMINAL_NO_CLUSTER_DISPLAY = "no-cluster-display"
    }
}
