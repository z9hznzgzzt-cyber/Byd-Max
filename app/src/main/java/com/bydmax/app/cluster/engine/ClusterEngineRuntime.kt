package com.bydmax.app.cluster.engine

import android.content.Context
import android.content.Intent
import android.os.Build
import com.bydmax.app.cluster.ClusterDaemonManager
import com.bydmax.app.cluster.ClusterDiagnosticLog
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Runtime singleton conectando todas as 6 camadas do motor unificado de projeção do cluster.
 */
class ClusterEngineRuntime private constructor(context: Context) {
    private val appContext = context.applicationContext
    val prefs = SharedPreferencesClusterEnginePrefs(appContext)
    val displayTracker: ClusterDisplayTracker = ClusterDisplayTracker.shared
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "bydmax-cluster-engine").apply { isDaemon = true }
    }

    val host: ClusterPresentationHost = ClusterPresentationHost(appContext) { _, _ ->
        orchestrator.onClusterClosed()
    }

    private val qtTransport = QtFissionTransport(appContext, displayTracker, host, prefs)
    private val nativeTransport = NativePresentationTransport(appContext, displayTracker, host, prefs)
    private val freeformTransport = FreeformDirectTransport(appContext, displayTracker, prefs)
    private val virtualTransport = VirtualDisplayTransport(appContext, displayTracker, host)

    val selector = ClusterTransportSelector(
        listOf(qtTransport, nativeTransport, freeformTransport, virtualTransport),
    )

    val orchestrator: ClusterProjectionOrchestrator = ClusterProjectionOrchestrator(
        prefs = prefs,
        transportProvider = { selector.select() },
        sendCloseBroadcast = { reason ->
            val intent = Intent(ClusterEngineIntents.ACTION_CLOSE_CLUSTER)
                .setPackage(appContext.packageName)
                .putExtra(ClusterEngineIntents.EXTRA_REASON, reason)
            try {
                appContext.sendBroadcast(intent)
            } catch (t: Throwable) {
                ClusterDiagnosticLog.shared.append("[RUNTIME] sendCloseBroadcast falhou: ${t.javaClass.simpleName}: ${t.message}")
                try { android.util.Log.w("ClusterEngine", "sendCloseBroadcast falhou", t) } catch (_: Throwable) {}
            }
        },
        stopWatchdogService = {
            try {
                appContext.stopService(Intent(appContext, ClusterWatchdogService::class.java))
            } catch (t: Throwable) {
                ClusterDiagnosticLog.shared.append("[RUNTIME] stopWatchdogService falhou: ${t.javaClass.simpleName}: ${t.message}")
                try { android.util.Log.w("ClusterEngine", "stopWatchdogService falhou", t) } catch (_: Throwable) {}
            }
        },
        scheduleRecovery = { delayMs, reason, reqTs ->
            ClusterWatchdogService.scheduleRecovery(appContext, delayMs, reason, reqTs)
        },
        cancelPendingRecoveries = {
            ClusterWatchdogService.cancelPendingRecoveries()
        },
        setOverlayTrigger = { enabled, reason ->
            val res = ClusterDaemonManager.controller(appContext).setOverlayTriggerBlocking(enabled)
            ClusterDiagnosticLog.shared.append(
                "[OVERLAY-TRIGGER] enabled=$enabled reason=$reason ok=${res.success} detail=${res.detail.orEmpty()}",
            )
        },
        dismissPresentationOnly = { reason ->
            host.dismiss(emitClosed = false, reason = reason)
        },
    )

    fun startAsync(mode: ClusterMode, interactive: Boolean, reason: String) {
        val reqTs = android.os.SystemClock.elapsedRealtime()
        scheduler.execute {
            val transport = selector.select()
            val hasExternalDisplay = displayTracker.currentExternalDisplays().isNotEmpty()
            // No DiLink 3.0 (QtFissionTransport), não espera a barreira de 75 s / 8 s quando ainda não há display secundário,
            // pois é o próprio envio 16 -> 35 / 17 quem cria o displayId=1.
            if (!interactive && shouldWaitDisplayBarrier(transport, hasExternalDisplay)) {
                displayTracker.awaitStabilizationBarrier {
                    reqTs <= prefs.lastAccOffElapsedMs || prefs.sleepResident || !prefs.clusterEnabled
                }
            }
            val res = orchestrator.start(mode, interactive = interactive, reason = reason, reqTs = reqTs)
            if (res.ok) {
                ClusterWatchdogService.startMonitoring(appContext)
            }
        }
    }

    internal fun shouldWaitDisplayBarrier(
        transport: ClusterTransportStrategy,
        hasExternalDisplay: Boolean,
    ): Boolean = transport.requiresPreExistingDisplay || hasExternalDisplay

    fun switchModeAsync(mode: ClusterMode, reason: String = "ui_switch") {
        scheduler.execute {
            val res = orchestrator.switchMode(mode, interactive = true, reason = reason)
            if (res.ok && mode != ClusterMode.OFF) {
                ClusterWatchdogService.startMonitoring(appContext)
            }
        }
    }

    fun stopManualAsync(reason: String = "user-stopped") {
        scheduler.execute {
            orchestrator.stopManual(reason)
        }
    }

    fun yieldForAppleCarPlayAsync(reason: String = "apple_carplay_handoff") {
        scheduler.execute {
            orchestrator.yieldForExternalCluster(reason)
        }
    }

    fun restoreOriginalEmergencyAsync() {
        scheduler.execute {
            // stopManual já executa setOverlayTrigger(false) + stopWatchdogService() + 18 -> 1100 ms -> 0 + 1007.
            orchestrator.stopManual("emergency_restore")
        }
    }

    fun refreshRccCandidatesLocal() {
        val dir = java.io.File(ClusterRccInstaller.USER_RCC_DIR_PATH)
        val local = if (dir.exists() && dir.isDirectory) {
            dir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".rcc", ignoreCase = true) }
                ?.sortedBy { it.name }
                ?.map { it.name }
                ?: emptyList()
        } else {
            emptyList()
        }
        if (local.isNotEmpty()) {
            orchestrator.updateRccStatus(
                text = orchestrator.currentState().rccStatusText,
                busy = orchestrator.currentState().rccBusy,
                candidates = local,
            )
        }
    }

    fun queryRccStatusAsync() {
        scheduler.execute {
            orchestrator.updateRccStatus("Consultando 1001/4…", busy = true)
            val daemon = ClusterDaemonManager.controller(appContext)
            if (daemon.snapshot().status != com.bydmax.app.cluster.ClusterDaemonStatus.ACTIVE) {
                daemon.startDaemonBlocking()
            }
            val res = daemon.queryRccStatusFullBlocking()
            orchestrator.updateRccStatus(
                text = res.detail.ifBlank { if (res.ok) "OK" else "Falha 1001/4" },
                busy = false,
                candidates = res.rccFiles,
                triggerActive = res.triggerEnabled,
            )
        }
    }

    fun installRccAsync(
        fileName: String = ClusterRccInstaller.DEFAULT_BYDMAX_RCC_NAME,
        manualConfirmed: Boolean,
    ) {
        scheduler.execute {
            orchestrator.updateRccStatus("Instalando $fileName (Marcha P)…", busy = true)
            val daemon = ClusterDaemonManager.controller(appContext)
            if (daemon.snapshot().status != com.bydmax.app.cluster.ClusterDaemonStatus.ACTIVE) {
                daemon.startDaemonBlocking()
            }
            val res = daemon.installRccBlocking(fileName = fileName, manualConfirmed = manualConfirmed)
            orchestrator.updateRccStatus(res.detail.orEmpty().ifBlank { if (res.success) "Instalado" else "Falha" }, busy = false)
        }
    }

    fun rollbackRccOemAsync(installOemRccIfPresent: Boolean, manualConfirmed: Boolean) {
        scheduler.execute {
            orchestrator.updateRccStatus("Restaurando OEM…", busy = true)
            val res = ClusterDaemonManager.controller(appContext).rollbackRccOemBlocking(
                installOemRccIfPresent = installOemRccIfPresent,
                manualConfirmed = manualConfirmed,
            )
            orchestrator.updateRccStatus(res.detail.orEmpty().ifBlank { if (res.success) "OEM restaurado" else "Falha rollback" }, busy = false)
        }
    }

    fun refreshMetadata() {
        val transport = selector.select()
        val display = displayTracker.resolveBestExternalDisplay()?.second
        val daemon = ClusterDaemonManager.controller(appContext).snapshot()
        orchestrator.refreshMetadata(
            transport = transport,
            displaySummary = display?.summary() ?: daemon.displayInfo.summary(),
            daemonStatus = daemon.status,
        )
    }

    /** Agenda `stale-restore` após 25 s se o app morreu com `projection_active == true`. */
    fun scheduleStaleRestoreIfNeeded() {
        if (!prefs.consumeStaleProjectionActive()) return
        ClusterDiagnosticLog.shared.append("[STALE-RESTORE] App reiniciou após queda com projeção ativa; agendando restauração em 25 s")
        scheduler.schedule({
            if (!orchestrator.currentState().isActive()) {
                ClusterDiagnosticLog.shared.append("[STALE-RESTORE] Executando restauração canônica 18 -> 1100 ms -> 0 + 1007")
                orchestrator.stop("stale-restore")
            }
        }, STALE_RESTORE_DELAY_MS, TimeUnit.MILLISECONDS)
    }

    companion object {
        const val STALE_RESTORE_DELAY_MS = 25_000L
        private val lock = Any()

        @Volatile
        private var instance: ClusterEngineRuntime? = null

        @JvmStatic
        fun shared(context: Context): ClusterEngineRuntime {
            val existing = instance
            if (existing != null) return existing
            return synchronized(lock) {
                instance ?: ClusterEngineRuntime(context.applicationContext).also { instance = it }
            }
        }
    }
}
