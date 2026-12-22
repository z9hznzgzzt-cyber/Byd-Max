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

    open fun setMode(
        mode: ClusterMode,
        force: Boolean = false,
    ): ClusterIpcResponse =
        send(
            ClusterIpcRequest(
                token = token,
                cmd = ClusterIpcProtocol.CMD_SET_MODE,
                mode = mode.code,
                force = force,
            ),
            readTimeoutMs = MODE_TIMEOUT_MS,
        )

    open fun registerCallback(): ClusterIpcResponse =
        send(ClusterIpcRequest(token = token, cmd = ClusterIpcProtocol.CMD_REGISTER_CALLBACK), MODE_TIMEOUT_MS)

    open fun dumpSignatures(): ClusterIpcResponse =
        send(ClusterIpcRequest(token = token, cmd = ClusterIpcProtocol.CMD_DUMP_SIGNATURES), MODE_TIMEOUT_MS)

    open fun queryProjectionDisplayInfo(): ClusterIpcResponse =
        send(ClusterIpcRequest(token = token, cmd = ClusterIpcProtocol.CMD_PROJECTION_INFO), MODE_TIMEOUT_MS)

    open fun sendInfo2(channel: Int, payload: ByteArray): ClusterIpcResponse =
        send(
            ClusterIpcRequest(
                token = token,
                cmd = ClusterIpcProtocol.CMD_SEND_INFO2,
                mode = channel,
                payloadHex = IntercomFlatBufferCodec.toHex(payload),
            ),
            MODE_TIMEOUT_MS,
        )

    // [CLUSTER-LAB-0.7.4] Chamada IPC autenticada para ações do Laboratório 0.7.4
    open fun sendLabAction(
        action: String,
        argJson: String? = null,
        readTimeoutMs: Int = LAB_TIMEOUT_MS,
    ): ClusterIpcResponse =
        send(
            ClusterIpcRequest(
                token = token,
                cmd = ClusterIpcProtocol.CMD_LAB,
                labAction = action,
                labData = argJson,
            ),
            readTimeoutMs = readTimeoutMs,
        )

    open fun shutdown(): ClusterIpcResponse =
        send(
            ClusterIpcRequest(token = token, cmd = ClusterIpcProtocol.CMD_SHUTDOWN),
            readTimeoutMs = MODE_TIMEOUT_MS,
        )

    companion object {
        const val DEFAULT_TIMEOUT_MS = 2_500
        const val MODE_TIMEOUT_MS = 6_000
        const val LAB_TIMEOUT_MS = 35_000 // [CLUSTER-LAB-0.7.4]
    }
}
