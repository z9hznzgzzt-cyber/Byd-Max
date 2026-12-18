package com.bydmax.app.adb

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.bydmax.app.AdbSafetyBridge
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Singleton de aplicação para o ADB Bootstrap Local (`127.0.0.1:5555`), integrando:
 * - Transporte TCP loopback + RSA em `noBackupFilesDir`
 * - Checagem do `SafetyGate` (`speed > 0` ou modo Simular bloqueiam pareamento/recuperação)
 * - Registro dinâmico de wake de tela (`ACTION_SCREEN_ON` / `ACTION_USER_PRESENT`)
 */
object AdbBootstrapManager {
    private val lock = Any()

    @Volatile
    private var repo: AdbBootstrapRepository? = null

    @Volatile
    private var latestSpeedKmh: Double? = null

    @Volatile
    private var forcedMoving: Boolean = false

    private val wakeReceiverRegistered = AtomicBoolean(false)

    @JvmStatic
    fun repository(context: Context): AdbBootstrapRepository {
        val existing = repo
        if (existing != null) return existing
        return synchronized(lock) {
            repo ?: createRepository(context.applicationContext).also { repo = it }
        }
    }

    private fun createRepository(appContext: Context): AdbBootstrapRepository {
        val keyDir = appContext.noBackupFilesDir ?: appContext.filesDir
        val transport = DadbLocalTransport(keyDir)
        val scheduler = ExecutorRecoveryScheduler()
        return AdbBootstrapRepository(
            transport = transport,
            safetyProvider = { currentSafetyStatus() },
            scheduler = scheduler,
        ).also {
            it.refreshKeyStatus()
        }
    }

    @JvmStatic
    fun updateVehicleMotion(speedKmh: Double?, moving: Boolean) {
        latestSpeedKmh = speedKmh
        forcedMoving = moving
        repo?.refreshSafetyStatus()
        com.bydmax.app.cluster.ClusterDaemonManager.updateVehicleMotion(speedKmh, moving)
    }

    @JvmStatic
    fun currentSafetyStatus(): AdbSafetyStatus {
        return AdbSafetyBridge.evaluate(latestSpeedKmh, forcedMoving)
    }

    @JvmStatic
    fun ensureWakeReceiver(context: Context) {
        if (!wakeReceiverRegistered.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        try {
            appContext.registerReceiver(AdbRecoveryReceiver(), filter)
        } catch (_: Exception) {
            wakeReceiverRegistered.set(false)
        }
    }

    @JvmStatic
    fun onAppResumed(context: Context) {
        ensureWakeReceiver(context)
        val r = repository(context)
        r.refreshSafetyStatus()
        if (r.snapshot().state != AdbBootstrapState.CONNECTED) {
            r.requestAutoRecovery(AdbBootstrapTrigger.APP_START)
        }
    }

    @JvmStatic
    fun onSystemRecoveryEvent(context: Context, trigger: AdbBootstrapTrigger) {
        repository(context).requestAutoRecovery(trigger)
    }

    private class ExecutorRecoveryScheduler : AdbRecoveryScheduler {
        private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "bydmax-adb-bootstrap").apply { isDaemon = true }
        }

        override fun schedule(delayMs: Long, task: Runnable): AdbRecoveryScheduler.Cancellable {
            val future = executor.schedule(task, delayMs, TimeUnit.MILLISECONDS)
            return object : AdbRecoveryScheduler.Cancellable {
                override fun cancel() {
                    future.cancel(false)
                }
            }
        }

        override fun execute(task: Runnable) {
            executor.execute(task)
        }
    }
}
