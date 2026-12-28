package com.bydmax.app.cluster

import android.content.Context
import com.bydmax.app.AdbSafetyBridge
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Gerenciador de ciclo de vida do daemon de cluster no processo do app:
 * - Gera token efêmero de sessão com `SecureRandom` a cada subida.
 * - Encerra instâncias anteriores (`bydmax_cluster_daemon`) e inicia via ADB local (`127.0.0.1:5555`).
 * - Mantém heartbeat autenticado a cada ~1 s enquanto conectado.
 * - Aplica `SafetyGate` para modos 16 e 17 (bloqueados com `speed > 0` ou Simular) e NUNCA bloqueia modo 18.
 */
class ClusterDaemonControllerClient(
    private val apkPathProvider: () -> String?,
    private val adbExecutor: ClusterAdbExecutor,
    private val clientFactory: (port: Int, token: String) -> ClusterIpcClient = { port, token ->
        ClusterIpcClient(port = port, token = token)
    },
    private val tokenGenerator: () -> String = { EphemeralTokenGenerator.generate() },
    private val port: Int = ClusterDaemonSnapshot.DEFAULT_IPC_PORT,
    private val watchdogTimeoutMs: Long = ClusterWatchdog.DEFAULT_TIMEOUT_MS,
    private val heartbeatIntervalMs: Long = ClusterWatchdog.HEARTBEAT_INTERVAL_MS,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) },
    private val scheduler: ScheduledExecutorService = defaultExecutor(),
) {
    private val lock = Any()
    private val listeners = CopyOnWriteArrayList<(ClusterDaemonSnapshot) -> Unit>()

    @Volatile
    private var currentSnapshot = ClusterDaemonSnapshot(port = port)

    @Volatile
    private var activeClient: ClusterIpcClient? = null

    @Volatile
    private var heartbeatTask: ScheduledFuture<*>? = null

    @Volatile
    private var latestSpeedKmh: Double? = null

    @Volatile
    private var forcedMoving: Boolean = false

    @Volatile
    private var consecutiveHeartbeatFailures: Int = 0

    fun snapshot(): ClusterDaemonSnapshot = currentSnapshot

    fun addListener(listener: (ClusterDaemonSnapshot) -> Unit) {
        listeners.add(listener)
        listener(currentSnapshot)
    }

    fun removeListener(listener: (ClusterDaemonSnapshot) -> Unit) {
        listeners.remove(listener)
    }

    fun updateVehicleMotion(speedKmh: Double?, moving: Boolean) {
        latestSpeedKmh = speedKmh
        forcedMoving = moving
        refreshSafetyStatus()
    }

    fun refreshSafetyStatus() {
        val safety = AdbSafetyBridge.evaluate(latestSpeedKmh, forcedMoving)
        updateSnapshot {
            it.copy(
                blockedByMotion = safety.moving,
                blockedBySimulation = safety.simulation,
            )
        }
    }

    fun startDaemon() {
        val safety = AdbSafetyBridge.evaluate(latestSpeedKmh, forcedMoving)
        if (safety.moving || safety.simulation) {
            updateSnapshot {
                it.copy(
                    blockedByMotion = safety.moving,
                    blockedBySimulation = safety.simulation,
                    lastError = if (safety.moving) "Pare o veículo (0 km/h) para iniciar o daemon"
                    else "Desative o modo Simular para iniciar o daemon",
                )
            }
            return
        }

        scheduler.execute {
            startDaemonBlocking()
        }
    }

    internal fun startDaemonBlocking() {
        synchronized(lock) {
            if (currentSnapshot.status == ClusterDaemonStatus.STARTING) return
            stopHeartbeatLocked()
            updateSnapshot {
                it.copy(
                    status = ClusterDaemonStatus.STARTING,
                    lastError = null,
                )
            }
        }

        val apkPath = ClusterDaemonLauncher.resolveApkPath(apkPathProvider(), adbExecutor)
        if (apkPath.isNullOrBlank()) {
            updateSnapshot {
                it.copy(
                    status = ClusterDaemonStatus.ERROR,
                    lastError = "Não foi possível resolver o caminho do APK para iniciar app_process64",
                )
            }
            return
        }

        // Encerra instância anterior para evitar processos zumbis.
        adbExecutor.runShell(ClusterDaemonLauncher.buildKillPreviousCommand())

        val token = tokenGenerator()
        val launchCmd = ClusterDaemonLauncher.buildDetachedLaunchCommand(
            apkPath = apkPath,
            port = port,
            token = token,
            watchdogMs = watchdogTimeoutMs,
        )
        val launchResult = adbExecutor.runShell(launchCmd)
        if (!launchResult.success) {
            updateSnapshot {
                it.copy(
                    status = ClusterDaemonStatus.ERROR,
                    lastError = launchResult.stderr.ifBlank {
                        "Falha ao iniciar daemon via ADB local (127.0.0.1:5555)"
                    },
                )
            }
            return
        }

        val client = clientFactory(port, token)
        var connected: ClusterIpcResponse? = null
        var lastErr: String? = null
        for (attempt in 0 until STARTUP_PROBE_ATTEMPTS) {
            try {
                val resp = client.heartbeat()
                if (resp.ok) {
                    connected = resp
                    break
                }
                lastErr = resp.detail ?: resp.error
            } catch (t: Throwable) {
                lastErr = t.message ?: t.javaClass.simpleName
            }
            if (attempt + 1 < STARTUP_PROBE_ATTEMPTS) {
                sleeper(STARTUP_PROBE_DELAY_MS)
            }
        }

        if (connected == null) {
            updateSnapshot {
                it.copy(
                    status = ClusterDaemonStatus.ERROR,
                    lastError = lastErr ?: "Daemon não respondeu em 127.0.0.1:$port",
                )
            }
            return
        }

        synchronized(lock) {
            consecutiveHeartbeatFailures = 0
            activeClient = client
            startHeartbeatLocked()
        }
        applyIpcResponse(connected, ClusterDaemonStatus.ACTIVE)
    }

    fun stopOnFinish() {
        scheduler.execute {
            if (synchronized(lock) { activeClient != null }) stopDaemonBlocking()
        }
    }

    fun stopDaemon() {
        scheduler.execute {
            stopDaemonBlocking()
        }
    }

    internal fun stopDaemonBlocking() {
        val client = synchronized(lock) {
            stopHeartbeatLocked()
            val existing = activeClient
            activeClient = null
            existing
        }
        if (client != null) {
            try {
                val resp = client.shutdown()
                check(resp.ok) { resp.detail.orEmpty() }
                updateSnapshot {
                    it.copy(
                        status = ClusterDaemonStatus.STOPPED,
                        currentMode = resp.mode,
                        displayInfo = resp.displayInfo,
                        autoContainerAvailable = resp.serviceAvailable,
                        lastError = null,
                    )
                }
                return
            } catch (_: Exception) {
                // Sem heartbeat, o watchdog ainda pode restaurar 18 + 0.
                updateSnapshot {
                    it.copy(status = ClusterDaemonStatus.ERROR, lastError = "Restauração sem confirmação IPC")
                }
                return
            }
        }
        adbExecutor.runShell(ClusterDaemonLauncher.buildKillPreviousCommand())
        updateSnapshot {
            it.copy(
                status = ClusterDaemonStatus.STOPPED,
                lastError = null,
            )
        }
    }

    /**
     * Restauração de emergência/padrão `18 -> (~1,09 s) -> 0` via daemon uid 2000 (ou fallback direto
     * via ADB local uid 2000 caso o daemon/projeção não esteja marcado como ativo). Nunca bloqueada.
     */
    fun restorePanelByd() {
        scheduler.execute {
            restorePanelBydBlocking()
        }
    }

    internal fun restorePanelBydBlocking(): Boolean {
        val client = activeClient
        if (client != null) {
            try {
                val resp = client.setMode(mode = ClusterMode.ORIGINAL_BYD, force = true)
                applyIpcResponse(resp, ClusterDaemonStatus.ACTIVE)
                if (resp.ok) return true
            } catch (_: Throwable) {
                // Cai para fallback direto via ADB shell uid 2000 abaixo
            }
        }
        val cmd18 = adbExecutor.runShell("service call AutoContainer 2 i32 1000 i32 18 s16 ''")
        sleeper(AutoContainerController.RESTORE_18_TO_0_DELAY_MS)
        val cmd0 = adbExecutor.runShell("service call AutoContainer 2 i32 1000 i32 0 s16 ''")
        val ok = cmd18.success && cmd0.success
        updateSnapshot {
            it.copy(
                currentMode = if (ok) ClusterMode.ORIGINAL_BYD else it.currentMode,
                lastError = if (ok) null else (cmd18.stderr.ifBlank { cmd0.stderr }.ifBlank { "Falha ao restaurar 18 → 0 via ADB" }),
            )
        }
        return ok
    }

    internal fun registerCallbackBlocking(): AutoContainerCallResult {
        val client = activeClient ?: return AutoContainerCallResult(
            success = false,
            detail = "Daemon inativo ao registrar callback",
            returnCode = -1,
        )
        return try {
            val resp = client.registerCallback()
            AutoContainerCallResult(
                success = resp.ok,
                detail = resp.detail ?: resp.error,
                returnCode = if (resp.ok) 0 else -4,
            )
        } catch (t: Throwable) {
            AutoContainerCallResult(success = false, detail = t.message ?: t.javaClass.simpleName, returnCode = -1)
        }
    }

    internal fun dumpSignaturesBlocking(): List<String> {
        val client = activeClient ?: return emptyList()
        return try {
            val resp = client.dumpSignatures()
            resp.detail?.split(" | ")?.filter { it.isNotBlank() } ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    internal fun queryProjectionDisplayInfoBlocking(): AutoContainerCallResult {
        val client = activeClient ?: return AutoContainerCallResult(
            success = false,
            detail = "Daemon inativo ao consultar getProjectionDisplayInfo",
            returnCode = -1,
        )
        return try {
            val resp = client.queryProjectionDisplayInfo()
            AutoContainerCallResult(
                success = resp.ok,
                detail = resp.detail ?: resp.error,
                returnCode = if (resp.ok) 0 else -1,
            )
        } catch (t: Throwable) {
            AutoContainerCallResult(success = false, detail = t.message ?: t.javaClass.simpleName, returnCode = -1)
        }
    }

    /** Lê `INSTRUMENT_NAVI_TYPE` (`device 1007`) via daemon `uid 2000` (Txn 5). */
    fun readNaviTypeBlocking(): Int? {
        val client = activeClient ?: return null
        return try {
            val resp = client.readNaviType()
            if (resp.ok) resp.naviTypeValue else null
        } catch (_: Throwable) {
            null
        }
    }

    /** Restaura `INSTRUMENT_NAVI_TYPE` (`device 1007`) via daemon `uid 2000` (Txn 6). */
    fun restoreNaviTypeBlocking(value: Int): AutoContainerCallResult {
        if (value !in 1..4) {
            return AutoContainerCallResult(false, detail = "Valor inválido de INSTRUMENT_NAVI_TYPE: $value", returnCode = -2)
        }
        val client = activeClient ?: return AutoContainerCallResult(
            success = false,
            detail = "Daemon inativo para restaurar INSTRUMENT_NAVI_TYPE",
            returnCode = -1,
        )
        return try {
            val resp = client.restoreNaviType(value)
            AutoContainerCallResult(
                success = resp.ok,
                detail = resp.detail ?: resp.error,
                returnCode = if (resp.ok) 0 else -1,
            )
        } catch (t: Throwable) {
            AutoContainerCallResult(false, detail = t.message ?: t.javaClass.simpleName, returnCode = -1)
        }
    }

    /** Alterna atomicamente `/sdcard/.cluster/translate/bydmax_mode.png` (`2×1` = ON, `1×1` = OFF) via daemon `uid 2000`. */
    fun setOverlayTriggerBlocking(enabled: Boolean): AutoContainerCallResult {
        val client = activeClient
        if (client != null) {
            try {
                val resp = client.setOverlayTrigger(enabled)
                if (resp.ok || !enabled) {
                    return AutoContainerCallResult(
                        success = resp.ok,
                        detail = resp.detail ?: resp.error,
                        returnCode = if (resp.ok) 0 else -1,
                    )
                }
            } catch (_: Throwable) {
                // Fallback abaixo quando tentando desligar em emergência
            }
        }
        val localRes = com.bydmax.app.cluster.engine.ClusterOverlayTrigger.writeTrigger(enabled)
        return AutoContainerCallResult(
            success = localRes.ok,
            detail = localRes.detail,
            returnCode = if (localRes.ok) 0 else -1,
        )
    }

    data class RccStatusQueryResult(
        val ok: Boolean,
        val detail: String,
        val rccFiles: List<String> = emptyList(),
        val triggerEnabled: Boolean? = null,
    )

    fun queryRccStatusFullBlocking(): RccStatusQueryResult {
        val client = activeClient ?: return RccStatusQueryResult(
            ok = false,
            detail = "Daemon inativo para consultar status RCC (1001/4)",
            rccFiles = listLocalUserRccFiles(),
        )
        return try {
            val resp = client.rccStatus()
            val files = resp.rccFiles.ifEmpty { listLocalUserRccFiles() }
            RccStatusQueryResult(
                ok = resp.ok,
                detail = resp.detail ?: resp.error ?: if (resp.ok) "OK" else "Falha 1001/4",
                rccFiles = files,
                triggerEnabled = resp.naviTypeValue?.let { it == 1 },
            )
        } catch (t: Throwable) {
            RccStatusQueryResult(
                ok = false,
                detail = t.message ?: t.javaClass.simpleName,
                rccFiles = listLocalUserRccFiles(),
            )
        }
    }

    private fun listLocalUserRccFiles(): List<String> {
        val dir = java.io.File(com.bydmax.app.cluster.engine.ClusterRccInstaller.USER_RCC_DIR_PATH)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".rcc", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?.map { it.name }
            ?: emptyList()
    }

    fun queryRccStatusBlocking(): AutoContainerCallResult {
        val res = queryRccStatusFullBlocking()
        return AutoContainerCallResult(
            success = res.ok,
            detail = res.detail,
            returnCode = if (res.ok) 0 else -1,
        )
    }

    fun installRccBlocking(fileName: String, manualConfirmed: Boolean): AutoContainerCallResult {
        val client = activeClient ?: return AutoContainerCallResult(
            success = false,
            detail = "Daemon inativo para instalar RCC via cmdId=5",
            returnCode = -1,
        )
        return try {
            val resp = client.rccInstall(fileName = fileName, manualConfirmed = manualConfirmed)
            AutoContainerCallResult(
                success = resp.ok,
                detail = resp.detail ?: resp.error,
                returnCode = if (resp.ok) 0 else -1,
            )
        } catch (t: Throwable) {
            AutoContainerCallResult(false, detail = t.message ?: t.javaClass.simpleName, returnCode = -1)
        }
    }

    fun rollbackRccOemBlocking(installOemRccIfPresent: Boolean, manualConfirmed: Boolean): AutoContainerCallResult {
        val client = activeClient ?: run {
            val offRes = com.bydmax.app.cluster.engine.ClusterOverlayTrigger.writeTrigger(enabled = false)
            return AutoContainerCallResult(
                success = offRes.ok && !installOemRccIfPresent,
                detail = if (installOemRccIfPresent) {
                    "${offRes.detail} | Daemon inativo para instalar OEMRestore*.rcc"
                } else {
                    offRes.detail
                },
                returnCode = if (offRes.ok) 0 else -1,
            )
        }
        return try {
            val resp = client.rccRollback(
                installOemRccIfPresent = installOemRccIfPresent,
                manualConfirmed = manualConfirmed,
            )
            AutoContainerCallResult(
                success = resp.ok,
                detail = resp.detail ?: resp.error,
                returnCode = if (resp.ok) 0 else -1,
            )
        } catch (t: Throwable) {
            AutoContainerCallResult(false, detail = t.message ?: t.javaClass.simpleName, returnCode = -1)
        }
    }

    internal fun sendInfo2Blocking(channel: Int, payload: ByteArray): AutoContainerCallResult {
        val decoded = IntercomFlatBufferCodec.decode(payload)
        val hex = IntercomFlatBufferCodec.toHex(payload)
        val client = activeClient ?: return AutoContainerCallResult(
            success = false,
            detail = "Daemon inativo para sendInfo2(ch=$channel, cmdId=${decoded?.cmdId}, subId=${decoded?.subId}, len=${payload.size}, hex=$hex)",
            returnCode = -1,
        )
        return try {
            val resp = client.sendInfo2(channel, payload)
            val rc = if (resp.ok) 0 else -4
            ClusterDiagnosticLog.shared.append(
                "[IAutoContainer] sendInfo2(ch=$channel, cmdId=${decoded?.cmdId}, subId=${decoded?.subId}, len=${payload.size}, hex=$hex) rc=$rc detail=${resp.detail ?: resp.error ?: "ok"}",
            )
            AutoContainerCallResult(
                success = resp.ok,
                detail = resp.detail ?: resp.error,
                returnCode = rc,
            )
        } catch (t: Throwable) {
            AutoContainerCallResult(
                success = false,
                detail = t.message ?: t.javaClass.simpleName,
                returnCode = -1,
            )
        }
    }

    internal fun sendWhitelistedRawBlocking(cmd: Int): AutoContainerCallResult {
        val rejection = AutoContainerController.validateCommand(cmd)
        if (rejection != null) {
            return AutoContainerCallResult(success = false, detail = rejection, returnCode = -1)
        }
        val client = activeClient
        if (client != null) {
            return try {
                val resp = client.send(
                    ClusterIpcRequest(token = null, cmd = ClusterIpcProtocol.CMD_RAW_CMD, rawCode = cmd),
                    readTimeoutMs = ClusterIpcClient.MODE_TIMEOUT_MS,
                )
                AutoContainerCallResult(
                    success = resp.ok,
                    detail = resp.detail ?: resp.error,
                    returnCode = if (resp.ok) 0 else -4,
                )
            } catch (t: Throwable) {
                AutoContainerCallResult(success = false, detail = t.message ?: t.javaClass.simpleName, returnCode = -1)
            }
        }
        val res = adbExecutor.runShell("service call AutoContainer 2 i32 1000 i32 $cmd s16 ''")
        return AutoContainerCallResult(
            success = res.success,
            viaShellFallback = true,
            detail = res.stderr.ifBlank { res.stdout }.ifBlank { if (res.success) "ok" else "erro" },
            returnCode = if (res.success) 0 else -1,
        )
    }

    fun requestMode(target: ClusterMode) {
        if (target == ClusterMode.UNKNOWN) return
        val allowed = AdbSafetyBridge.isClusterModeAllowed(latestSpeedKmh, forcedMoving, target.code)
        if (!allowed) {
            refreshSafetyStatus()
            updateSnapshot {
                it.copy(
                    lastError = "SafetyGate bloqueou ${target.label}: pare o veículo (0 km/h) fora de Simular. Restauração 18 segue liberada.",
                )
            }
            return
        }

        scheduler.execute {
            requestModeBlocking(target)
        }
    }

    internal fun requestModeBlocking(target: ClusterMode) {
        val client = activeClient
        if (client == null) {
            updateSnapshot {
                it.copy(lastError = "Inicie o daemon antes de enviar ${target.label}")
            }
            return
        }
        try {
            val force = target == ClusterMode.ORIGINAL_BYD
            val resp = client.setMode(
                mode = target,
                force = force,
            )
            applyIpcResponse(resp, ClusterDaemonStatus.ACTIVE)
        } catch (t: Throwable) {
            handleLostConnection("Falha IPC ao aplicar ${target.label}: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun startHeartbeatLocked() {
        stopHeartbeatLocked()
        heartbeatTask = scheduler.scheduleWithFixedDelay(
            { sendHeartbeatTick() },
            heartbeatIntervalMs,
            heartbeatIntervalMs,
            TimeUnit.MILLISECONDS,
        )
    }

    private fun stopHeartbeatLocked() {
        heartbeatTask?.cancel(false)
        heartbeatTask = null
    }

    internal fun sendHeartbeatTick() {
        val client = activeClient ?: return
        try {
            val resp = client.heartbeat()
            if (resp.ok) {
                consecutiveHeartbeatFailures = 0
                applyIpcResponse(resp, ClusterDaemonStatus.ACTIVE)
            } else {
                onHeartbeatFailure(resp.detail ?: resp.error ?: "Heartbeat recusado")
            }
        } catch (t: Throwable) {
            onHeartbeatFailure("Conexão perdida com o daemon: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    private fun onHeartbeatFailure(reason: String) {
        val failures = synchronized(lock) {
            consecutiveHeartbeatFailures += 1
            consecutiveHeartbeatFailures
        }
        if (failures > MAX_CONSECUTIVE_HEARTBEAT_FAILURES) {
            handleLostConnection(reason)
        }
    }

    private fun handleLostConnection(reason: String) {
        synchronized(lock) {
            stopHeartbeatLocked()
            activeClient = null
            consecutiveHeartbeatFailures = 0
        }
        updateSnapshot {
            it.copy(
                status = ClusterDaemonStatus.ERROR,
                lastError = reason,
            )
        }
    }

    private fun applyIpcResponse(resp: ClusterIpcResponse, status: ClusterDaemonStatus) {
        if (resp.ok) {
            consecutiveHeartbeatFailures = 0
        }
        val safety = AdbSafetyBridge.evaluate(latestSpeedKmh, forcedMoving)
        updateSnapshot {
            it.copy(
                status = status,
                currentMode = resp.mode,
                displayInfo = resp.displayInfo,
                autoContainerAvailable = resp.serviceAvailable,
                blockedByMotion = safety.moving,
                blockedBySimulation = safety.simulation,
                lastHeartbeatAtMs = clockMs(),
                lastError = if (resp.ok) null else (resp.detail ?: resp.error),
            )
        }
    }

    private fun updateSnapshot(transform: (ClusterDaemonSnapshot) -> ClusterDaemonSnapshot) {
        val next = synchronized(lock) {
            val updated = transform(currentSnapshot)
            currentSnapshot = updated
            updated
        }
        for (listener in listeners) {
            listener(next)
        }
    }

    companion object {
        private const val STARTUP_PROBE_ATTEMPTS = 12
        private const val STARTUP_PROBE_DELAY_MS = 250L
        const val MAX_CONSECUTIVE_HEARTBEAT_FAILURES = 2

        private fun defaultExecutor(): ScheduledExecutorService =
            Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "bydmax-cluster-client").apply { isDaemon = true }
            }
    }
}

/** Singleton de aplicação para o gerenciador do daemon de cluster. */
object ClusterDaemonManager {
    @JvmStatic
    fun onAppFinish() {
        instance?.stopOnFinish()
    }

    private val lock = Any()

    @Volatile
    private var instance: ClusterDaemonControllerClient? = null

    @JvmStatic
    fun controller(context: Context): ClusterDaemonControllerClient {
        val existing = instance
        if (existing != null) return existing
        return synchronized(lock) {
            instance ?: create(context.applicationContext).also { instance = it }
        }
    }

    private fun create(appContext: Context): ClusterDaemonControllerClient {
        val keyDir = appContext.noBackupFilesDir ?: appContext.filesDir
        return ClusterDaemonControllerClient(
            apkPathProvider = { appContext.applicationInfo?.sourceDir },
            adbExecutor = DadbClusterAdbExecutor(keyDir),
        )
    }

    @JvmStatic
    fun updateVehicleMotion(speedKmh: Double?, moving: Boolean) {
        instance?.updateVehicleMotion(speedKmh, moving)
    }
}
