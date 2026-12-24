package com.bydmax.app.cluster.engine

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
import com.bydmax.app.cluster.ClusterDiagnosticLog
import com.bydmax.app.cluster.ClusterDisplayResolver
import com.bydmax.app.cluster.SecondaryDisplayInfo
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Rastreador global de displays secundários registrado em `Application.onCreate()`:
 * - Rastreia apenas displays `displayId > 0`, ignorando `VirtualDisplay` criados pelo próprio app.
 * - Barreira de estabilização pós-perda: espera até **75 s** se todos os displays secundários sumiram recentemente.
 * - Settle obrigatório de **8 s** após `onDisplayAdded` antes de enviar comandos ao cluster.
 */
class ClusterDisplayTracker(
    private val elapsedClockMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val sleeper: (Long) -> Unit = { ms -> Thread.sleep(ms) },
    private val logSink: (String) -> Unit = { line -> ClusterDiagnosticLog.shared.append(line) },
) {
    private val lock = Any()
    private val registered = AtomicBoolean(false)
    private val ownVirtualDisplayIds = CopyOnWriteArraySet<Int>()
    private val knownSecondaryDisplayIds = CopyOnWriteArraySet<Int>()

    @Volatile
    private var displayManager: DisplayManager? = null

    @Volatile
    private var lastDisplayAddedElapsedMs: Long = -1L

    @Volatile
    private var lastAllDisplaysLostElapsedMs: Long = -1L

    @Volatile
    var onSecondaryDisplayAdded: ((displayId: Int) -> Unit)? = null

    @Volatile
    var onSecondaryDisplayRemoved: ((displayId: Int) -> Unit)? = null

    private val listener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            if (isTrackedSecondaryDisplay(displayId)) {
                handleDisplayAdded(displayId)
            }
        }

        override fun onDisplayRemoved(displayId: Int) {
            if (displayId <= Display.DEFAULT_DISPLAY || ownVirtualDisplayIds.contains(displayId)) return
            handleDisplayRemoved(displayId)
        }

        override fun onDisplayChanged(displayId: Int) = Unit
    }

    fun register(context: Context) {
        if (!registered.compareAndSet(false, true)) return
        val dm = context.applicationContext.getSystemService(DisplayManager::class.java) ?: return
        displayManager = dm
        synchronized(lock) {
            knownSecondaryDisplayIds.clear()
            for (d in dm.displays) {
                if (isTrackedSecondaryDisplay(d.displayId)) {
                    knownSecondaryDisplayIds.add(d.displayId)
                }
            }
        }
        dm.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        logSink("[DISPLAY-TRACKER] Registrado globalmente (${knownSecondaryDisplayIds.size} secundário(s) ativo(s))")
    }

    fun registerOwnVirtualDisplay(displayId: Int) {
        if (displayId > Display.DEFAULT_DISPLAY) {
            ownVirtualDisplayIds.add(displayId)
            knownSecondaryDisplayIds.remove(displayId)
        }
    }

    fun unregisterOwnVirtualDisplay(displayId: Int) {
        ownVirtualDisplayIds.remove(displayId)
    }

    fun isOwnVirtualDisplay(displayId: Int): Boolean = ownVirtualDisplayIds.contains(displayId)

    fun isTrackedSecondaryDisplay(displayId: Int): Boolean =
        displayId > Display.DEFAULT_DISPLAY && !ownVirtualDisplayIds.contains(displayId)

    fun currentExternalDisplays(): List<SecondaryDisplayInfo> {
        val dm = displayManager ?: return emptyList()
        return dm.displays
            .filter { isTrackedSecondaryDisplay(it.displayId) }
            .map { d ->
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                d.getRealMetrics(metrics)
                SecondaryDisplayInfo(
                    available = true,
                    displayId = d.displayId,
                    name = d.name,
                    width = metrics.widthPixels,
                    height = metrics.heightPixels,
                    dpi = metrics.densityDpi,
                )
            }
    }

    fun resolveBestExternalDisplay(): Pair<Display, SecondaryDisplayInfo>? {
        val dm = displayManager ?: return null
        val candidates = dm.displays.filter { isTrackedSecondaryDisplay(it.displayId) }
        if (candidates.isEmpty()) return null
        val mapped = candidates.map { d ->
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            d.getRealMetrics(metrics)
            d to ClusterDisplayResolver.DisplayCandidate(
                displayId = d.displayId,
                name = d.name,
                flags = d.flags,
                width = metrics.widthPixels,
                height = metrics.heightPixels,
                dpi = metrics.densityDpi,
            )
        }
        val selected = ClusterDisplayResolver.selectCandidate(mapped.map { it.second }) ?: return null
        val pair = mapped.first { it.second.displayId == selected.displayId }
        return pair.first to SecondaryDisplayInfo(
            available = true,
            displayId = selected.displayId,
            name = selected.name,
            width = selected.width,
            height = selected.height,
            dpi = selected.dpi,
        )
    }

    internal fun handleDisplayAdded(displayId: Int) {
        val now = elapsedClockMs()
        synchronized(lock) {
            knownSecondaryDisplayIds.add(displayId)
            lastDisplayAddedElapsedMs = now
        }
        logSink("[DISPLAY-TRACKER] onDisplayAdded id=$displayId (settle ${DISPLAY_ADDED_SETTLE_MS} ms)")
        onSecondaryDisplayAdded?.invoke(displayId)
    }

    internal fun handleDisplayRemoved(displayId: Int) {
        val now = elapsedClockMs()
        synchronized(lock) {
            knownSecondaryDisplayIds.remove(displayId)
            if (knownSecondaryDisplayIds.isEmpty()) {
                lastAllDisplaysLostElapsedMs = now
                logSink("[DISPLAY-TRACKER] Todos os displays secundários removidos (barreira ${ALL_DISPLAYS_LOST_WAIT_MS} ms)")
            }
        }
        onSecondaryDisplayRemoved?.invoke(displayId)
    }

    /** Calcula quanto tempo ainda precisa esperar (settle pós-add ou barreira pós-perda) sem bloquear. */
    fun remainingStabilizationMs(
        hasActiveSecondaryDisplay: Boolean,
        nowElapsedMs: Long = elapsedClockMs(),
    ): Long = synchronized(lock) {
        if (!hasActiveSecondaryDisplay && lastAllDisplaysLostElapsedMs > 0L) {
            val sinceLost = (nowElapsedMs - lastAllDisplaysLostElapsedMs).coerceAtLeast(0L)
            if (sinceLost < ALL_DISPLAYS_LOST_WAIT_MS) {
                return (ALL_DISPLAYS_LOST_WAIT_MS - sinceLost)
            }
        }
        if (lastDisplayAddedElapsedMs > 0L) {
            val sinceAdd = (nowElapsedMs - lastDisplayAddedElapsedMs).coerceAtLeast(0L)
            if (sinceAdd < DISPLAY_ADDED_SETTLE_MS) {
                return (DISPLAY_ADDED_SETTLE_MS - sinceAdd)
            }
        }
        0L
    }

    /**
     * Barreira de estabilização usada no cold start antes de enviar comandos ao cluster:
     * - Se todos os displays secundários sumiram recentemente, aguarda até 75 s pelo retorno.
     * - Após `onDisplayAdded`, aguarda 8 s de settle antes de prosseguir.
     */
    fun awaitStabilizationBarrier(shouldAbort: () -> Boolean = { false }): Boolean {
        val start = elapsedClockMs()
        val maxDeadline = start + ALL_DISPLAYS_LOST_WAIT_MS + DISPLAY_ADDED_SETTLE_MS
        while (elapsedClockMs() < maxDeadline) {
            if (shouldAbort()) return false
            val hasExternal = knownSecondaryDisplayIds.isNotEmpty()
            val now = elapsedClockMs()
            val lostWait = if (!hasExternal && lastAllDisplaysLostElapsedMs > 0L) {
                (ALL_DISPLAYS_LOST_WAIT_MS - (now - lastAllDisplaysLostElapsedMs).coerceAtLeast(0L)).coerceAtLeast(0L)
            } else {
                0L
            }
            if (lostWait > 0L) {
                sleeper(lostWait.coerceAtMost(POLL_INTERVAL_MS))
                continue
            }
            val settleWait = if (lastDisplayAddedElapsedMs > 0L) {
                (DISPLAY_ADDED_SETTLE_MS - (now - lastDisplayAddedElapsedMs).coerceAtLeast(0L)).coerceAtLeast(0L)
            } else {
                0L
            }
            if (settleWait > 0L) {
                sleeper(settleWait.coerceAtMost(POLL_INTERVAL_MS))
                continue
            }
            return true
        }
        return true
    }

    companion object {
        const val ALL_DISPLAYS_LOST_WAIT_MS = 75_000L
        const val DISPLAY_ADDED_SETTLE_MS = 8_000L
        private const val POLL_INTERVAL_MS = 250L

        val shared: ClusterDisplayTracker = ClusterDisplayTracker()
    }
}
