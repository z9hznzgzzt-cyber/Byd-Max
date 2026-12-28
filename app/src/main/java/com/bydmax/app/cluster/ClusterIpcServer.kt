package com.bydmax.app.cluster

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Servidor IPC local estritamente em `127.0.0.1` (JSON-line / NDJSON) autenticado por token efêmero.
 */
class ClusterIpcServer(
    private val port: Int,
    private val sessionToken: String,
    private val controller: AutoContainerController,
    private val watchdog: ClusterWatchdog,
    private val onShutdownRequested: () -> Unit,
    private val naviTypeReader: () -> com.bydmax.app.cluster.engine.InstrumentNaviTypeInfo = {
        com.bydmax.app.cluster.engine.ClusterAutoServiceBinder.readInstrumentNaviType()
    },
    private val naviTypeRestorer: (Int) -> AutoContainerCallResult = { value ->
        com.bydmax.app.cluster.engine.ClusterAutoServiceBinder.writeInstrumentNaviTypeForRestore(value)
    },
    private val overlayTriggerWriter: (Boolean) -> com.bydmax.app.cluster.engine.ClusterOverlayTrigger.TriggerWriteResult = { enabled ->
        com.bydmax.app.cluster.engine.ClusterOverlayTrigger.writeTrigger(enabled)
    },
    private val rccInstaller: com.bydmax.app.cluster.engine.ClusterRccInstaller? = null,
) {
    private val running = AtomicBoolean(false)

    @Volatile
    private var workerPool: ExecutorService? = null

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var acceptThread: Thread? = null

    fun boundPort(): Int = serverSocket?.localPort ?: port

    fun isRunning(): Boolean = running.get()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val loopback = InetAddress.getByName(ClusterDaemonSnapshot.LOCAL_HOST)
        val socket = ServerSocket(port, 8, loopback)
        serverSocket = socket
        val pool = Executors.newFixedThreadPool(4) { r ->
            Thread(r, "bydmax-cluster-ipc-worker").apply { isDaemon = true }
        }
        workerPool = pool
        val thread = Thread({
            while (running.get() && !socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: Exception) {
                    break
                }
                try {
                    pool.execute { handleClient(client) }
                } catch (_: Exception) {
                    try { client.close() } catch (_: Exception) {}
                }
            }
        }, "bydmax-cluster-ipc").apply {
            isDaemon = true
        }
        acceptThread = thread
        thread.start()
    }

    fun stop() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        workerPool?.shutdownNow()
        workerPool = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            try {
                client.soTimeout = CLIENT_TIMEOUT_MS
                val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))
                val writer = BufferedWriter(OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8))
                val line = reader.readLine() ?: return
                val response = processLine(line)
                writer.write(ClusterIpcProtocol.encodeResponse(response))
                writer.newLine()
                writer.flush()
            } catch (_: Exception) {
                // Cliente encerrou ou expirou.
            }
        }
    }

    /** Processa uma linha NDJSON (exposto para testes diretos e uso pelo socket). */
    fun processLine(line: String): ClusterIpcResponse {
        val req = ClusterIpcProtocol.decodeRequest(line)
            ?: return ClusterIpcResponse(ok = false, error = "invalid_json")

        if (!EphemeralTokenGenerator.constantTimeEquals(sessionToken, req.token)) {
            return ClusterIpcResponse(ok = false, error = "unauthorized")
        }

        watchdog.touch()

        return when (req.cmd) {
            ClusterIpcProtocol.CMD_HEARTBEAT,
            ClusterIpcProtocol.CMD_STATUS -> ClusterIpcResponse(
                ok = true,
                detail = "ok",
                mode = controller.currentMode(),
                serviceAvailable = controller.isServiceAvailable(),
                displayInfo = controller.inspectDisplay(),
                watchdogRemainingMs = watchdog.remainingMs(),
            )

            ClusterIpcProtocol.CMD_SET_MODE -> {
                val targetCode = req.mode ?: -1
                val rejection = AutoContainerController.validateCommand(targetCode)
                if (rejection != null) {
                    return ClusterIpcResponse(
                        ok = false,
                        error = "blocked_command",
                        detail = rejection,
                        mode = controller.currentMode(),
                        serviceAvailable = controller.isServiceAvailable(),
                        displayInfo = controller.inspectDisplay(),
                        watchdogRemainingMs = watchdog.remainingMs(),
                    )
                }
                val target = ClusterMode.fromCode(targetCode)
                val result = controller.setMode(
                    target = target,
                    force = req.force,
                )
                ClusterIpcResponse(
                    ok = result.success,
                    error = if (result.success) null else "mode_transition_failed",
                    detail = result.detail,
                    mode = result.mode,
                    sentCommands = result.sentCommands,
                    serviceAvailable = result.serviceAvailable,
                    displayInfo = result.displayInfo,
                    watchdogRemainingMs = watchdog.remainingMs(),
                )
            }

            ClusterIpcProtocol.CMD_RAW_CMD -> {
                val code = req.rawCode ?: -1
                val rejection = AutoContainerController.validateCommand(code)
                if (rejection != null) {
                    return ClusterIpcResponse(
                        ok = false,
                        error = "blocked_command",
                        detail = rejection,
                        mode = controller.currentMode(),
                        serviceAvailable = controller.isServiceAvailable(),
                        displayInfo = controller.inspectDisplay(),
                        watchdogRemainingMs = watchdog.remainingMs(),
                    )
                }
                val result = controller.sendRawCommand(code)
                ClusterIpcResponse(
                    ok = result.success,
                    error = if (result.success) null else "raw_cmd_failed",
                    detail = result.detail,
                    mode = controller.currentMode(),
                    sentCommands = if (result.success) listOf(code) else emptyList(),
                    serviceAvailable = controller.isServiceAvailable(),
                    displayInfo = controller.inspectDisplay(),
                    watchdogRemainingMs = watchdog.remainingMs(),
                )
            }

            ClusterIpcProtocol.CMD_REGISTER_CALLBACK -> {
                val res = controller.registerCallback()
                ClusterIpcResponse(
                    ok = res.success,
                    error = if (res.success) null else "register_callback_failed",
                    detail = res.detail,
                    mode = controller.currentMode(),
                    serviceAvailable = controller.isServiceAvailable(),
                    displayInfo = controller.inspectDisplay(),
                    watchdogRemainingMs = watchdog.remainingMs(),
                )
            }

            ClusterIpcProtocol.CMD_DUMP_SIGNATURES -> {
                val sigs = controller.dumpInterfaceSignatures()
                ClusterIpcResponse(
                    ok = true,
                    detail = sigs.joinToString(" | "),
                    mode = controller.currentMode(),
                    serviceAvailable = controller.isServiceAvailable(),
                    displayInfo = controller.inspectDisplay(),
                    watchdogRemainingMs = watchdog.remainingMs(),
                )
            }

            ClusterIpcProtocol.CMD_PROJECTION_INFO -> {
                val res = controller.queryProjectionDisplayInfo()
                ClusterIpcResponse(
                    ok = res.success,
                    error = if (res.success) null else "projection_info_failed",
                    detail = res.detail,
                    mode = controller.currentMode(),
                    serviceAvailable = controller.isServiceAvailable(),
                    displayInfo = controller.inspectDisplay(),
                    watchdogRemainingMs = watchdog.remainingMs(),
                )
            }

            ClusterIpcProtocol.CMD_SEND_INFO2 -> {
                val channel = req.mode ?: -1
                val payload = req.payloadHex?.let { IntercomFlatBufferCodec.fromHex(it) }
                if (channel <= 0 || payload == null) {
                    ClusterIpcResponse(
                        ok = false,
                        error = "invalid_send_info2",
                        detail = "Canal ou payloadHex inválido para sendInfo2",
                        mode = controller.currentMode(),
                        serviceAvailable = controller.isServiceAvailable(),
                        displayInfo = controller.inspectDisplay(),
                        watchdogRemainingMs = watchdog.remainingMs(),
                    )
                } else {
                    val res = controller.sendInfo2(channel, payload)
                    ClusterIpcResponse(
                        ok = res.success,
                        error = if (res.success) null else "send_info2_failed",
                        detail = res.detail,
                        mode = controller.currentMode(),
                        serviceAvailable = controller.isServiceAvailable(),
                        displayInfo = controller.inspectDisplay(),
                        watchdogRemainingMs = watchdog.remainingMs(),
                    )
                }
            }

            ClusterIpcProtocol.CMD_READ_NAVI_TYPE -> {
                val info = naviTypeReader()
                ClusterIpcResponse(
                    ok = info.available,
                    error = if (info.available) null else "navi_type_unavailable",
                    detail = info.detail,
                    mode = controller.currentMode(),
                    serviceAvailable = controller.isServiceAvailable(),
                    displayInfo = controller.inspectDisplay(),
                    watchdogRemainingMs = watchdog.remainingMs(),
                    naviTypeValue = info.rawValue,
                )
            }

            ClusterIpcProtocol.CMD_RESTORE_NAVI_TYPE -> {
                val value = req.mode ?: -1
                val res = naviTypeRestorer(value)
                ClusterIpcResponse(
                    ok = res.success,
                    error = if (res.success) null else "navi_type_restore_failed",
                    detail = res.detail,
                    mode = controller.currentMode(),
                    serviceAvailable = controller.isServiceAvailable(),
                    displayInfo = controller.inspectDisplay(),
                    watchdogRemainingMs = watchdog.remainingMs(),
                    naviTypeValue = if (res.success) value else null,
                )
            }

            ClusterIpcProtocol.CMD_SET_OVERLAY_TRIGGER -> {
                val res = overlayTriggerWriter(req.force)
                ClusterIpcResponse(
                    ok = res.ok,
                    error = if (res.ok) null else "overlay_trigger_failed",
                    detail = res.detail,
                    mode = controller.currentMode(),
                    serviceAvailable = controller.isServiceAvailable(),
                    displayInfo = controller.inspectDisplay(),
                    watchdogRemainingMs = watchdog.remainingMs(),
                    naviTypeValue = if (res.enabled) 1 else 0,
                )
            }

            ClusterIpcProtocol.CMD_RCC_STATUS -> {
                val installer = rccInstaller
                if (installer == null) {
                    ClusterIpcResponse(
                        ok = false,
                        error = "rcc_installer_unavailable",
                        detail = "Instalador RCC indisponível neste daemon",
                    )
                } else {
                    val st = installer.queryStatus()
                    ClusterIpcResponse(
                        ok = st.ok,
                        error = if (st.ok) null else "rcc_status_failed",
                        detail = "${st.detail} | trigger=${if (st.triggerEnabled) "ON(2x1)" else "OFF(1x1)"} | candidatos=${st.userRccFiles.joinToString(",")}",
                        mode = controller.currentMode(),
                        serviceAvailable = controller.isServiceAvailable(),
                        displayInfo = controller.inspectDisplay(),
                        watchdogRemainingMs = watchdog.remainingMs(),
                        naviTypeValue = if (st.triggerEnabled) 1 else 0,
                        rccFiles = st.userRccFiles,
                    )
                }
            }

            ClusterIpcProtocol.CMD_RCC_INSTALL -> {
                val installer = rccInstaller
                val fileName = req.fileName.orEmpty()
                if (installer == null) {
                    ClusterIpcResponse(
                        ok = false,
                        error = "rcc_installer_unavailable",
                        detail = "Instalador RCC indisponível neste daemon",
                    )
                } else {
                    val res = installer.installRcc(fileName = fileName, manualConfirmed = req.force)
                    ClusterIpcResponse(
                        ok = res.ok,
                        error = if (res.ok) null else "rcc_install_failed",
                        detail = res.detail,
                        mode = controller.currentMode(),
                        serviceAvailable = controller.isServiceAvailable(),
                        displayInfo = controller.inspectDisplay(),
                        watchdogRemainingMs = watchdog.remainingMs(),
                    )
                }
            }

            ClusterIpcProtocol.CMD_RCC_ROLLBACK -> {
                val installer = rccInstaller
                if (installer == null) {
                    val offRes = overlayTriggerWriter(false)
                    ClusterIpcResponse(
                        ok = offRes.ok,
                        error = if (offRes.ok) null else "rcc_rollback_failed",
                        detail = offRes.detail,
                        mode = controller.currentMode(),
                        serviceAvailable = controller.isServiceAvailable(),
                        displayInfo = controller.inspectDisplay(),
                        watchdogRemainingMs = watchdog.remainingMs(),
                    )
                } else {
                    val res = installer.rollbackToOem(
                        installOemRccIfPresent = (req.mode ?: 0) == 1,
                        manualConfirmed = req.force,
                    )
                    ClusterIpcResponse(
                        ok = res.ok,
                        error = if (res.ok) null else "rcc_rollback_failed",
                        detail = res.detail,
                        mode = controller.currentMode(),
                        serviceAvailable = controller.isServiceAvailable(),
                        displayInfo = controller.inspectDisplay(),
                        watchdogRemainingMs = watchdog.remainingMs(),
                    )
                }
            }

            ClusterIpcProtocol.CMD_SHUTDOWN -> {
                val restore = controller.restoreOriginal(force = true)
                val resp = ClusterIpcResponse(
                    ok = restore.success,
                    detail = restore.detail,
                    mode = restore.mode,
                    sentCommands = restore.sentCommands,
                    serviceAvailable = restore.serviceAvailable,
                    displayInfo = restore.displayInfo,
                    watchdogRemainingMs = 0L,
                )
                if (restore.success) onShutdownRequested()
                resp
            }

            else -> ClusterIpcResponse(
                ok = false,
                error = "unknown_command",
                detail = "Comando IPC desconhecido: ${req.cmd}",
            )
        }
    }

    companion object {
        private const val CLIENT_TIMEOUT_MS = 20_000
    }
}
