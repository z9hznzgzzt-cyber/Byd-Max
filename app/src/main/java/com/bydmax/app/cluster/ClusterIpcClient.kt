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

    open fun readNaviType(): ClusterIpcResponse =
        send(ClusterIpcRequest(token = token, cmd = ClusterIpcProtocol.CMD_READ_NAVI_TYPE), MODE_TIMEOUT_MS)

    open fun restoreNaviType(value: Int): ClusterIpcResponse =
        send(
            ClusterIpcRequest(
                token = token,
                cmd = ClusterIpcProtocol.CMD_RESTORE_NAVI_TYPE,
                mode = value,
            ),
            MODE_TIMEOUT_MS,
        )

    open fun setOverlayTrigger(enabled: Boolean): ClusterIpcResponse =
        send(
            ClusterIpcRequest(
                token = token,
                cmd = ClusterIpcProtocol.CMD_SET_OVERLAY_TRIGGER,
                force = enabled,
            ),
            DEFAULT_TIMEOUT_MS,
        )

    open fun rccStatus(): ClusterIpcResponse =
        send(
            ClusterIpcRequest(token = token, cmd = ClusterIpcProtocol.CMD_RCC_STATUS),
            RCC_TIMEOUT_MS,
        )

    open fun rccInstall(fileName: String, manualConfirmed: Boolean): ClusterIpcResponse =
        send(
            ClusterIpcRequest(
                token = token,
                cmd = ClusterIpcProtocol.CMD_RCC_INSTALL,
                fileName = fileName,
                force = manualConfirmed,
            ),
            RCC_TIMEOUT_MS,
        )

    open fun rccRollback(installOemRccIfPresent: Boolean, manualConfirmed: Boolean): ClusterIpcResponse =
        send(
            ClusterIpcRequest(
                token = token,
                cmd = ClusterIpcProtocol.CMD_RCC_ROLLBACK,
                mode = if (installOemRccIfPresent) 1 else 0,
                force = manualConfirmed,
            ),
            RCC_TIMEOUT_MS,
        )

    open fun shutdown(): ClusterIpcResponse =
        send(
            ClusterIpcRequest(token = token, cmd = ClusterIpcProtocol.CMD_SHUTDOWN),
            readTimeoutMs = MODE_TIMEOUT_MS,
        )

    companion object {
        const val DEFAULT_TIMEOUT_MS = 2_500
        const val MODE_TIMEOUT_MS = 6_000
        const val RCC_TIMEOUT_MS = 18_000
    }
}
