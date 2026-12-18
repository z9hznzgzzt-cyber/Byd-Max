package com.bydmax.app.cluster

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Watchdog de segurança do daemon de cluster.
 *
 * O cliente no app envia heartbeat autenticado a cada ~1 s.
 * Se o daemon ficar ~3 s sem heartbeat (app fechado, travado ou morto), o watchdog dispara
 * `onTimeout` (que restaura automaticamente Original BYD `18 + 0` e encerra o processo).
 */
class ClusterWatchdog(
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val onTimeout: () -> Unit,
) {
    private val lastHeartbeatMs = AtomicLong(clockMs())
    private val running = AtomicBoolean(false)
    private val triggered = AtomicBoolean(false)

    @Volatile
    private var monitorThread: Thread? = null

    fun touch() {
        lastHeartbeatMs.set(clockMs())
    }

    fun isTriggered(): Boolean = triggered.get()

    fun remainingMs(): Long {
        val elapsed = (clockMs() - lastHeartbeatMs.get()).coerceAtLeast(0L)
        return (timeoutMs - elapsed).coerceAtLeast(0L)
    }

    /** Verifica de forma determinística se o timeout foi atingido (ideal para testes e polling). */
    fun checkExpired(): Boolean {
        if (triggered.get()) return true
        val elapsed = clockMs() - lastHeartbeatMs.get()
        if (elapsed >= timeoutMs && triggered.compareAndSet(false, true)) {
            running.set(false)
            onTimeout()
            return true
        }
        return false
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        touch()
        val thread = Thread({
            while (running.get() && !triggered.get()) {
                if (checkExpired()) break
                try {
                    Thread.sleep(pollIntervalMs.coerceAtLeast(50L))
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "bydmax-cluster-watchdog").apply {
            isDaemon = true
        }
        monitorThread = thread
        thread.start()
    }

    fun stop() {
        running.set(false)
        monitorThread?.interrupt()
        monitorThread = null
    }

    companion object {
        const val HEARTBEAT_INTERVAL_MS = 1_000L
        const val DEFAULT_TIMEOUT_MS = 3_000L
        const val DEFAULT_POLL_INTERVAL_MS = 100L
    }
}
