package com.bydmax.app.adb

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Process
import com.bydmax.app.AdbSafetyBridge
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Singleton de aplicação para a suíte ADB Local (`127.0.0.1:<porta>`):
 * - Transporte TCP loopback dinâmico (`service.adb.tcp.port` / fallback `5555`) + RSA em `noBackupFilesDir`
 * - `AdbSession` puro (sem acoplamento de UI com Cluster)
 * - `AdbdReviveManager` (`adb_enabled` 0 → 1 com WakeLock e reparo de toggle interrompido)
 * - `Byd100fRecoveryCoordinator` (exclusivo BYD100F / Android 14)
 * - Checagem do `SafetyGate` (`speed > 0` ou modo Simular bloqueiam qualquer ação/recuperação)
 * - Registro dinâmico de wake de tela (`ACTION_SCREEN_ON` / `ACTION_USER_PRESENT`)
 */
object AdbBootstrapManager {
    private val lock = Any()

    @Volatile
    private var repo: AdbBootstrapRepository? = null

    @Volatile
    private var transportInstance: DadbLocalTransport? = null

    @Volatile
    private var sessionInstance: AdbSession? = null

    @Volatile
    private var reviveInstance: AdbdReviveManager? = null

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

    @JvmStatic
    fun transport(context: Context): LocalAdbTransport {
        val existing = transportInstance
        if (existing != null) return existing
        return synchronized(lock) {
            val app = context.applicationContext
            val keyDir = app.noBackupFilesDir ?: app.filesDir
            transportInstance ?: DadbLocalTransport(keyDir).also { transportInstance = it }
        }
    }

    @JvmStatic
    fun session(context: Context): AdbSession {
        val existing = sessionInstance
        if (existing != null) return existing
        return synchronized(lock) {
            sessionInstance ?: AdbSession(transport = transport(context.applicationContext)).also {
                sessionInstance = it
            }
        }
    }

    @JvmStatic
    fun reviveManager(context: Context): AdbdReviveManager {
        val existing = reviveInstance
        if (existing != null) return existing
        return synchronized(lock) {
            val app = context.applicationContext
            reviveInstance ?: AdbdReviveManager.createAndroid(
                context = app,
                transport = transport(app),
                safetyProvider = { currentSafetyStatus() },
            ).also { reviveInstance = it }
        }
    }

    @JvmStatic
    fun resolvedPort(): Int = AdbPortDiscovery.discoverTcpPort()

    @JvmStatic
    fun repairInterruptedRevive(context: Context): Boolean {
        return runCatching { reviveManager(context.applicationContext).repairIfInterrupted() }
            .getOrDefault(false)
    }

    private fun createRepository(appContext: Context): AdbBootstrapRepository {
        val t = transport(appContext)
        val s = session(appContext)
        val r = reviveManager(appContext)
        val scheduler = ExecutorRecoveryScheduler()
        val hooks = object : AdbPlatformHooks {
            override fun isDevToolsInstalled(): Boolean = BydDevToolsLauncher.isDevToolsInstalled(appContext)
            override fun isAppStartMgmtInstalled(): Boolean = BydDevToolsLauncher.isAppStartMgmtInstalled(appContext)
            override fun isByd100f(): Boolean = Byd100fQuirkDetector.isByd100f()
            override fun isByd100fEnabled(): Boolean = Byd100fRecoveryCoordinator.isEnabled(appContext)
            override fun isByd100fSuspended(): Boolean = Byd100fRecoveryCoordinator.isSuspended(appContext)
            override fun readAdbdServiceState(): String? = AdbPortDiscovery.readAdbdServiceState()
            override fun myUid(): Int = Process.myUid()
            override fun diagnoseRevive(): AdbdReviveResult = r.diagnoseReadiness()
            override fun reviveIfNeeded(port: Int): AdbdReviveResult = r.reviveIfNeeded(port)
            override fun markByd100fPrepared() = Byd100fRecoveryCoordinator.markPreparedAfterConnect(appContext)
            override fun applyByd100fNow(): Byd100fApplyReport =
                Byd100fRecoveryCoordinator.applyNow(appContext, ignoreThrottle = true)
        }
        return AdbBootstrapRepository(
            transport = t,
            safetyProvider = { currentSafetyStatus() },
            scheduler = scheduler,
            platformHooks = hooks,
            session = s,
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
        repairInterruptedRevive(context)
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
