package com.bydmax.app.adb

/** Metadados seguros do par de chaves RSA local (sem expor material privado). */
data class AdbKeyInfo(
    val ready: Boolean,
    val fingerprint: String? = null,
)

/** Resultado da tentativa de handshake + `shell echo ok` no ADB local. */
sealed class AdbEchoResult {
    data class Success(val output: String) : AdbEchoResult()
    data class AwaitingAuth(val detail: String) : AdbEchoResult()
    data class PortClosed(val detail: String) : AdbEchoResult()
    data class Failure(val detail: String) : AdbEchoResult()
}

/** Interface mockável para transporte ADB TCP local (`127.0.0.1:5555`). */
interface LocalAdbTransport {
    fun ensureKeyPair(): AdbKeyInfo
    fun probePort(host: String, port: Int, timeoutMs: Int): Boolean
    fun connectAndEcho(host: String, port: Int, timeoutMs: Int): AdbEchoResult
}

/** Abstração de agendamento de retentativas para permitir testes determinísticos. */
interface AdbRecoveryScheduler {
    fun schedule(delayMs: Long, task: Runnable): Cancellable
    fun execute(task: Runnable)

    interface Cancellable {
        fun cancel()
    }
}
