package com.bydmax.app.cluster

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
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
) {
    private val running = AtomicBoolean(false)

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
        val thread = Thread({
            while (running.get() && !socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: Exception) {
                    break
                }
                handleClient(client)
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
                    enableProfile29 = req.profile29,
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
