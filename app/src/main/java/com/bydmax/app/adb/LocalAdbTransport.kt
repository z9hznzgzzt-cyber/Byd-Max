package com.bydmax.app.adb

/** Metadados seguros do par de chaves RSA local (sem expor material privado). */
data class AdbKeyInfo(
    val ready: Boolean,
    val fingerprint: String? = null,
)

/** Resultado de execução de comando shell via ADB local (`127.0.0.1:<porta>`). */
data class AdbShellResult(
    val exitCode: Int,
    val stdout: String = "",
    val stderr: String = "",
) {
    val isSuccess: Boolean get() = exitCode == 0
}

/** Resultado da tentativa de handshake + `shell echo ok` no ADB local. */
sealed class AdbEchoResult {
    data class Success(val output: String) : AdbEchoResult()
    data class AwaitingAuth(val detail: String) : AdbEchoResult()
    data class PortClosed(val detail: String) : AdbEchoResult()
    data class Failure(val detail: String) : AdbEchoResult()
}

/** Interface mockável para transporte ADB TCP local (`127.0.0.1:<porta>`). */
interface LocalAdbTransport {
    fun ensureKeyPair(): AdbKeyInfo
    fun regenerateKeyPair(): AdbKeyInfo = ensureKeyPair()
    fun discoverPort(): Int = AdbBootstrapSnapshot.LOCAL_PORT
    fun probePort(host: String, port: Int, timeoutMs: Int): Boolean
    fun connectAndEcho(host: String, port: Int, timeoutMs: Int): AdbEchoResult
    fun runShell(host: String, port: Int, command: String, timeoutMs: Int = DEFAULT_SHELL_TIMEOUT_MS): AdbShellResult =
        AdbShellResult(exitCode = -1, stderr = "runShell não implementado")

    companion object {
        const val DEFAULT_SHELL_TIMEOUT_MS = 5_000
    }
}

/** Abstração de agendamento de retentativas para permitir testes determinísticos. */
interface AdbRecoveryScheduler {
    fun schedule(delayMs: Long, task: Runnable): Cancellable
    fun execute(task: Runnable)

    interface Cancellable {
        fun cancel()
    }
}
