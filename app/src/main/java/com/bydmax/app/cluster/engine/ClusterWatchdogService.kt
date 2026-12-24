package com.bydmax.app.cluster.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import com.bydmax.app.R
import com.bydmax.app.cluster.ClusterDiagnosticLog
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Serviço foreground leve para:
 * - Executar o motor de retry single-thread (`2500 -> 8000 -> 20000 ms`, aborta em `no-cluster-display` ou `ACC_OFF`).
 * - Executar watchdog periódico de **30 s** enquanto a tela estiver interativa e `clusterEnabled == true`.
 * - Encerrar automaticamente (`stopSelf()`) quando o usuário desligar o cluster.
 */
class ClusterWatchdogService : Service() {
    private val retryExecutor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "bydmax-cluster-retry").apply { isDaemon = true }
    }
    private val retryEngine = ClusterRetryEngine()
    private var periodicWatchdog: ScheduledFuture<*>? = null
    private var pendingRetry: ScheduledFuture<*>? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundSafe()
        startPeriodicWatchdog()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val runtime = ClusterEngineRuntime.shared(applicationContext)
        if (!runtime.prefs.clusterEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }

        val action = intent?.action
        if (action == ACTION_SCHEDULE_RECOVERY) {
            val delayMs = intent.getLongExtra(EXTRA_DELAY_MS, 0L).coerceAtLeast(0L)
            val reason = intent.getStringExtra(EXTRA_REASON) ?: "recovery"
            val reqTs = intent.getLongExtra(EXTRA_REQ_TS, SystemClock.elapsedRealtime())
            val mySeq = recoverySequence.incrementAndGet()
            pendingRetry?.cancel(false)
            pendingRetry = retryExecutor.schedule({
                if (mySeq != recoverySequence.get()) return@schedule
                if (!runtime.prefs.clusterEnabled || runtime.prefs.sleepResident) return@schedule
                val transport = runtime.selector.select()
                val hasExternalDisplay = runtime.displayTracker.currentExternalDisplays().isNotEmpty()
                if (runtime.shouldWaitDisplayBarrier(transport, hasExternalDisplay)) {
                    runtime.displayTracker.awaitStabilizationBarrier {
                        mySeq != recoverySequence.get() || reqTs <= runtime.prefs.lastAccOffElapsedMs || runtime.prefs.sleepResident
                    }
                }
                retryEngine.runWithRetry(
                    reqTs = reqTs,
                    lastAccOffProvider = { runtime.prefs.lastAccOffElapsedMs },
                ) { attempt ->
                    if (mySeq != recoverySequence.get()) {
                        return@runWithRetry TransportResult(ok = false, terminalError = "stale_acc_off", detail = "Cancelado")
                    }
                    runtime.orchestrator.start(
                        mode = runtime.prefs.selectedMode,
                        interactive = false,
                        reason = "${reason}_attempt_$attempt",
                        reqTs = reqTs,
                    )
                }
            }, delayMs, TimeUnit.MILLISECONDS)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        pendingRetry?.cancel(true)
        periodicWatchdog?.cancel(true)
        retryExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun startPeriodicWatchdog() {
        periodicWatchdog?.cancel(false)
        periodicWatchdog = retryExecutor.scheduleWithFixedDelay({
            val runtime = ClusterEngineRuntime.shared(applicationContext)
            if (!runtime.prefs.clusterEnabled) {
                stopSelf()
                return@scheduleWithFixedDelay
            }
            if (runtime.prefs.sleepResident) return@scheduleWithFixedDelay
            val pm = getSystemService(PowerManager::class.java)
            if (pm != null && !pm.isInteractive) return@scheduleWithFixedDelay
            try {
                runtime.orchestrator.onWatchdogTick()
            } catch (t: Throwable) {
                ClusterDiagnosticLog.shared.append("[WATCHDOG-30S] Erro: ${t.message}")
            }
        }, WATCHDOG_INTERVAL_MS, WATCHDOG_INTERVAL_MS, TimeUnit.MILLISECONDS)
    }

    private fun startForegroundSafe() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            val ch = NotificationChannel(CHANNEL_ID, "Projeção no Cluster", NotificationManager.IMPORTANCE_LOW)
            nm.createNotificationChannel(ch)
        }
        val notif = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.rail_panel)
                .setContentTitle("BYD Max · Cluster")
                .setContentText("Monitorando projeção no painel")
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setSmallIcon(R.drawable.rail_panel)
                .setContentTitle("BYD Max · Cluster")
                .setContentText("Monitorando projeção no painel")
                .setOngoing(true)
                .build()
        }
        try {
            startForeground(NOTIFICATION_ID, notif)
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val CHANNEL_ID = "bydmax_cluster_watchdog"
        private const val NOTIFICATION_ID = 7401
        const val WATCHDOG_INTERVAL_MS = 30_000L
        const val ACTION_SCHEDULE_RECOVERY = "com.bydmax.app.cluster.SCHEDULE_RECOVERY"
        const val EXTRA_DELAY_MS = "delay_ms"
        const val EXTRA_REASON = "reason"
        const val EXTRA_REQ_TS = "req_ts"

        private val recoverySequence = AtomicLong(0L)

        fun startMonitoring(context: Context) {
            val app = context.applicationContext
            val intent = Intent(app, ClusterWatchdogService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(intent)
                else app.startService(intent)
            } catch (_: Throwable) {
            }
        }

        fun scheduleRecovery(context: Context, delayMs: Long, reason: String, reqTs: Long) {
            val app = context.applicationContext
            val intent = Intent(app, ClusterWatchdogService::class.java)
                .setAction(ACTION_SCHEDULE_RECOVERY)
                .putExtra(EXTRA_DELAY_MS, delayMs)
                .putExtra(EXTRA_REASON, reason)
                .putExtra(EXTRA_REQ_TS, reqTs)
            try {
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(intent)
                else app.startService(intent)
            } catch (_: Throwable) {
            }
        }

        fun cancelPendingRecoveries() {
            recoverySequence.incrementAndGet()
        }
    }
}
