package com.bydmax.app.adb

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/** Resultado da verificação de segurança (SafetyGate) antes de sondar/parear ADB. */
data class AdbSafetyStatus(
    val moving: Boolean,
    val simulation: Boolean,
)

/**
 * Repositório e máquina de estados do ADB Bootstrap Local (`127.0.0.1:5555`).
 *
 * Responsabilidades:
 * - Executar sondagem de porta + handshake RSA + `shell echo ok` via [LocalAdbTransport].
 * - Respeitar [AdbSafetyStatus] (SafetyGate: bloqueia ações quando `speed > 0` ou modo Simular).
 * - Gerenciar recuperação automática pós-reboot/sleep com [AdbBackoffPolicy] limitado (sem loop infinito).
 */
class AdbBootstrapRepository(
    private val transport: LocalAdbTransport,
    private val safetyProvider: () -> AdbSafetyStatus,
    private val scheduler: AdbRecoveryScheduler,
    private val backoffPolicy: AdbBackoffPolicy = AdbBackoffPolicy(),
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val probeTimeoutMs: Int = DEFAULT_PROBE_TIMEOUT_MS,
    private val echoTimeoutMs: Int = DEFAULT_ECHO_TIMEOUT_MS,
) {
    private val lock = Any()
    private val probing = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(AdbBootstrapSnapshot) -> Unit>()
    private var pendingRetry: AdbRecoveryScheduler.Cancellable? = null

    @Volatile
    private var currentSnapshot: AdbBootstrapSnapshot = AdbBootstrapSnapshot()

    fun snapshot(): AdbBootstrapSnapshot = currentSnapshot

    fun addListener(listener: (AdbBootstrapSnapshot) -> Unit) {
        listeners.add(listener)
        listener(currentSnapshot)
    }

    fun removeListener(listener: (AdbBootstrapSnapshot) -> Unit) {
        listeners.remove(listener)
    }

    /** Inicializa/inspeciona o par de chaves RSA sem disparar conexão TCP. */
    fun refreshKeyStatus() {
        scheduler.execute {
            val keyInfo = runCatching { transport.ensureKeyPair() }
                .getOrElse { AdbKeyInfo(ready = false, fingerprint = null) }
            val safety = safetyProvider()
            update {
                copy(
                    rsaKeyReady = keyInfo.ready,
                    rsaKeyFingerprint = keyInfo.fingerprint,
                    blockedByMotion = safety.moving,
                    blockedBySimulation = safety.simulation,
                )
            }
        }
    }

    /** Atualiza os sinalizadores de SafetyGate (ex.: veículo começou a se mover). */
    fun refreshSafetyStatus() {
        val safety = safetyProvider()
        if (safety.moving || safety.simulation) {
            cancelPendingRetry()
        }
        update {
            copy(
                blockedByMotion = safety.moving,
                blockedBySimulation = safety.simulation,
                nextRetryDelayMs = if (safety.moving || safety.simulation) 0L else nextRetryDelayMs,
            )
        }
    }

    /** Acionado manualmente pelo usuário na tela ADB Bootstrap. */
    fun testOrReconnectManual() {
        triggerProbe(AdbBootstrapTrigger.MANUAL)
    }

    /** Acionado automaticamente em `BOOT_COMPLETED`, wake de tela ou retorno ao app. */
    fun requestAutoRecovery(trigger: AdbBootstrapTrigger) {
        require(trigger != AdbBootstrapTrigger.MANUAL) { "Use testOrReconnectManual para ação manual" }
        val snap = currentSnapshot
        if (snap.state == AdbBootstrapState.CONNECTED) {
            return
        }
        triggerProbe(trigger)
    }

    fun reset() {
        cancelPendingRetry()
        val safety = safetyProvider()
        update {
            AdbBootstrapSnapshot(
                state = AdbBootstrapState.IDLE,
                rsaKeyReady = rsaKeyReady,
                rsaKeyFingerprint = rsaKeyFingerprint,
                blockedByMotion = safety.moving,
                blockedBySimulation = safety.simulation,
            )
        }
    }

    internal fun triggerProbe(trigger: AdbBootstrapTrigger) {
        val safety = safetyProvider()
        if (safety.moving || safety.simulation) {
            cancelPendingRetry()
            update {
                copy(
                    blockedByMotion = safety.moving,
                    blockedBySimulation = safety.simulation,
                    nextRetryDelayMs = 0L,
                    lastTrigger = trigger,
                )
            }
            return
        }

        if (!probing.compareAndSet(false, true)) {
            return
        }

        if (trigger != AdbBootstrapTrigger.RETRY) {
            cancelPendingRetry()
        }

        val nextAttempt = if (trigger == AdbBootstrapTrigger.RETRY) {
            currentSnapshot.retryAttempt + 1
        } else {
            0
        }

        scheduler.execute {
            try {
                runProbeSync(trigger, nextAttempt)
            } finally {
                probing.set(false)
            }
        }
    }

    private fun runProbeSync(trigger: AdbBootstrapTrigger, attemptCount: Int) {
        val now = clockMs()
        val safety = safetyProvider()
        if (safety.moving || safety.simulation) {
            cancelPendingRetry()
            update {
                copy(
                    blockedByMotion = safety.moving,
                    blockedBySimulation = safety.simulation,
                    nextRetryDelayMs = 0L,
                    lastTrigger = trigger,
                )
            }
            return
        }

        val keyInfo = runCatching { transport.ensureKeyPair() }
            .getOrElse {
                update {
                    copy(
                        state = AdbBootstrapState.ERROR,
                        rsaKeyReady = false,
                        rsaAuthorized = false,
                        lastProbeAtMs = now,
                        lastError = "Falha ao preparar chave RSA local: ${it.message ?: it.javaClass.simpleName}",
                        lastTrigger = trigger,
                        blockedByMotion = false,
                        blockedBySimulation = false,
                    )
                }
                return
            }

        update {
            copy(
                state = AdbBootstrapState.PROBING_PORT,
                rsaKeyReady = keyInfo.ready,
                rsaKeyFingerprint = keyInfo.fingerprint,
                lastProbeAtMs = now,
                lastError = null,
                blockedByMotion = false,
                blockedBySimulation = false,
                recoveryExhausted = false,
                nextRetryDelayMs = 0L,
                retryAttempt = attemptCount,
                lastTrigger = trigger,
            )
        }

        val host = AdbBootstrapSnapshot.LOCAL_HOST
        val port = AdbBootstrapSnapshot.LOCAL_PORT
        val portOpen = runCatching { transport.probePort(host, port, probeTimeoutMs) }
            .getOrElse { false }

        if (!portOpen) {
            handleNonConnected(
                targetState = AdbBootstrapState.NEEDS_MANUAL_ENABLE,
                portOpen = false,
                error = null,
                trigger = trigger,
                attemptCount = attemptCount,
                now = now,
                keyInfo = keyInfo,
            )
            return
        }

        when (val result = transport.connectAndEcho(host, port, echoTimeoutMs)) {
            is AdbEchoResult.Success -> {
                cancelPendingRetry()
                update {
                    copy(
                        state = AdbBootstrapState.CONNECTED,
                        portOpen = true,
                        rsaKeyReady = keyInfo.ready,
                        rsaKeyFingerprint = keyInfo.fingerprint,
                        rsaAuthorized = true,
                        lastEchoOutput = result.output,
                        lastProbeAtMs = now,
                        lastSuccessAtMs = now,
                        lastError = null,
                        retryAttempt = 0,
                        nextRetryDelayMs = 0L,
                        recoveryExhausted = false,
                        blockedByMotion = false,
                        blockedBySimulation = false,
                        lastTrigger = trigger,
                    )
                }
            }

            is AdbEchoResult.AwaitingAuth -> {
                handleNonConnected(
                    targetState = AdbBootstrapState.AWAITING_AUTH,
                    portOpen = true,
                    error = result.detail,
                    trigger = trigger,
                    attemptCount = attemptCount,
                    now = now,
                    keyInfo = keyInfo,
                    allowRetryOnManual = true,
                )
            }

            is AdbEchoResult.PortClosed -> {
                handleNonConnected(
                    targetState = AdbBootstrapState.NEEDS_MANUAL_ENABLE,
                    portOpen = false,
                    error = result.detail,
                    trigger = trigger,
                    attemptCount = attemptCount,
                    now = now,
                    keyInfo = keyInfo,
                )
            }

            is AdbEchoResult.Failure -> {
                handleNonConnected(
                    targetState = AdbBootstrapState.ERROR,
                    portOpen = true,
                    error = result.detail,
                    trigger = trigger,
                    attemptCount = attemptCount,
                    now = now,
                    keyInfo = keyInfo,
                )
            }
        }
    }

    private fun handleNonConnected(
        targetState: AdbBootstrapState,
        portOpen: Boolean,
        error: String?,
        trigger: AdbBootstrapTrigger,
        attemptCount: Int,
        now: Long,
        keyInfo: AdbKeyInfo,
        allowRetryOnManual: Boolean = false,
    ) {
        val shouldAutoRetry = (trigger != AdbBootstrapTrigger.MANUAL) || allowRetryOnManual
        val nextScheduledAttempt = attemptCount + 1
        val nextDelay = if (shouldAutoRetry) backoffPolicy.delayForAttempt(nextScheduledAttempt) else null
        val exhausted = shouldAutoRetry && nextDelay == null

        update {
            copy(
                state = targetState,
                portOpen = portOpen,
                rsaKeyReady = keyInfo.ready,
                rsaKeyFingerprint = keyInfo.fingerprint,
                rsaAuthorized = false,
                lastProbeAtMs = now,
                lastError = error,
                retryAttempt = attemptCount,
                nextRetryDelayMs = nextDelay ?: 0L,
                recoveryExhausted = exhausted,
                blockedByMotion = false,
                blockedBySimulation = false,
                lastTrigger = trigger,
            )
        }

        if (nextDelay != null) {
            scheduleRetry(nextDelay)
        } else {
            cancelPendingRetry()
        }
    }

    private fun scheduleRetry(delayMs: Long) {
        synchronized(lock) {
            pendingRetry?.cancel()
            pendingRetry = scheduler.schedule(delayMs) {
                triggerProbe(AdbBootstrapTrigger.RETRY)
            }
        }
    }

    private fun cancelPendingRetry() {
        synchronized(lock) {
            pendingRetry?.cancel()
            pendingRetry = null
        }
    }

    private fun update(transform: AdbBootstrapSnapshot.() -> AdbBootstrapSnapshot) {
        val next: AdbBootstrapSnapshot
        synchronized(lock) {
            next = currentSnapshot.transform()
            currentSnapshot = next
        }
        for (listener in listeners) {
            listener(next)
        }
    }

    companion object {
        const val DEFAULT_PROBE_TIMEOUT_MS = 1_500
        const val DEFAULT_ECHO_TIMEOUT_MS = 4_000
    }
}
