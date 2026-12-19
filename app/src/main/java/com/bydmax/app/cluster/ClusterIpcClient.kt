package com.bydmax.app.cluster

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets

/** Cliente IPC síncrono estritamente em `127.0.0.1` usando NDJSON + token efêmero de sessão. */
open class ClusterIpcClient(
    private val port: Int,
    private val token: String,
    private val timeoutMs: Int = DEFAULT_TIMEOUT_MS,
) {
    open fun send(request: ClusterIpcRequest, readTimeoutMs: Int = timeoutMs): ClusterIpcResponse {
        val authorizedRequest = if (request.token == null) request.copy(token = token) else request
        Socket().use { socket ->
            socket.connect(InetSocketAddress(ClusterDaemonSnapshot.LOCAL_HOST, port), timeoutMs)
            socket.soTimeout = readTimeoutMs
            val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
            writer.write(ClusterIpcProtocol.encodeRequest(authorizedRequest))
            writer.newLine()
            writer.flush()
            val line = reader.readLine()
                ?: return ClusterIpcResponse(ok = false, error = "empty_response")
            return ClusterIpcProtocol.decodeResponse(line)
                ?: ClusterIpcResponse(ok = false, error = "invalid_response")
        }
    }

    open fun heartbeat(): ClusterIpcResponse =
        send(ClusterIpcRequest(token = token, cmd = ClusterIpcProtocol.CMD_HEARTBEAT), timeoutMs)

    open fun status(): ClusterIpcResponse =
        send(ClusterIpcRequest(token = token, cmd = ClusterIpcProtocol.CMD_STATUS), timeoutMs)

    open fun setMode(mode: ClusterMode, step35: Boolean = false, force: Boolean = false): ClusterIpcResponse =
        setMode(mode = mode, step35 = step35, force = force, profile30 = false)

    open fun setMode(
        mode: ClusterMode,
        step35: Boolean,
        force: Boolean,
        profile30: Boolean,
    ): ClusterIpcResponse =
        send(
            ClusterIpcRequest(
                token = token,
                cmd = ClusterIpcProtocol.CMD_SET_MODE,
                mode = mode.code,
                step35 = step35,
                force = force,
                profile30 = profile30,
            ),
            readTimeoutMs = MODE_TIMEOUT_MS,
        )

    open fun shutdown(): ClusterIpcResponse =
        send(
            ClusterIpcRequest(token = token, cmd = ClusterIpcProtocol.CMD_SHUTDOWN),
            readTimeoutMs = MODE_TIMEOUT_MS,
        )

    companion object {
        const val DEFAULT_TIMEOUT_MS = 2_500
        const val MODE_TIMEOUT_MS = 6_000
    }
}
