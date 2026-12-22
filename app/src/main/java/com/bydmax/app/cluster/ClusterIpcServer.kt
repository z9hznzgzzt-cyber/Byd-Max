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
    // [CLUSTER-LAB-0.7.4] Handler IPC opcional do Laboratório 0.7.4
    private val labHandler: ((action: String?, argJson: String?) -> Triple<Boolean, String, String>)? = null,
) {
    private val running = AtomicBoolean(false)

    // [CLUSTER-LAB-0.7.4] Pool leve para evitar que operações longas do Lab bloqueiem heartbeats do watchdog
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
        // [CLUSTER-LAB-0.7.4] Pool concorrente para atender heartbeat sem fila durante sondas/backups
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
        workerPool?.shutdownNow() // [CLUSTER-LAB-0.7.4]
        workerPool = null // [CLUSTER-LAB-0.7.4]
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

            // [CLUSTER-LAB-0.7.4] Despacho IPC do Laboratório de Engenharia do Cluster (Fase 1)
            ClusterIpcProtocol.CMD_LAB -> {
                val handler = labHandler
                if (handler == null) {
                    ClusterIpcResponse(
                        ok = false,
                        error = "lab_unavailable",
                        detail = "Laboratório 0.7.4 não habilitado neste daemon",
                        mode = controller.currentMode(),
                        serviceAvailable = controller.isServiceAvailable(),
                        displayInfo = controller.inspectDisplay(),
                        watchdogRemainingMs = watchdog.remainingMs(),
                    )
                } else {
                    val (ok, detail, dataJson) = handler(req.labAction, req.labData)
                    ClusterIpcResponse(
                        ok = ok,
                        error = if (ok) null else "lab_action_failed",
                        detail = detail,
                        mode = controller.currentMode(),
                        serviceAvailable = controller.isServiceAvailable(),
                        displayInfo = controller.inspectDisplay(),
                        watchdogRemainingMs = watchdog.remainingMs(),
                        labData = dataJson,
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
        private const val CLIENT_TIMEOUT_MS = 6_000
    }
}
