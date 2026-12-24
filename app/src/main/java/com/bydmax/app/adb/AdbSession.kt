package com.bydmax.app.adb

/**
 * Sessão ADB pura para conexão loopback (`127.0.0.1:<porta>`), execução de comandos
 * controlados e controle do latch do daemon em `/data/local/tmp/bydmax_want_down`.
 *
 * Não depende de nenhuma tela ou componente de Cluster.
 * Exclui explicitamente comandos inseguros (`chmod -R 777`, `stop/start adbd`, `pm install -i vending`, `oom_score_adj -1000`).
 */
class AdbSession(
    private val transport: LocalAdbTransport,
    private val portProvider: () -> Int = { transport.discoverPort() },
    private val echoTimeoutMs: Int = DEFAULT_ECHO_TIMEOUT_MS,
) {
    fun currentPort(): Int {
        val discovered = portProvider()
        return if (discovered in AdbEndpointPolicy.MIN_PORT..AdbEndpointPolicy.MAX_PORT) {
            discovered
        } else {
            AdbEndpointPolicy.DEFAULT_PORT
        }
    }

    fun ensureAdbConnected(timeoutMs: Int = echoTimeoutMs): AdbEchoResult {
        val port = currentPort()
        return transport.connectAndEcho(AdbEndpointPolicy.LOCAL_HOST, port, timeoutMs)
    }

    fun runShell(command: String, timeoutMs: Int = LocalAdbTransport.DEFAULT_SHELL_TIMEOUT_MS): AdbShellResult {
        val port = currentPort()
        return transport.runShell(AdbEndpointPolicy.LOCAL_HOST, port, command, timeoutMs)
    }

    /**
     * Cria o arquivo-sinalizador `/data/local/tmp/bydmax_want_down` (0644) para suspender
     * daemons auxiliares durante economia de bateria.
     */
    fun armDaemonLatchViaAdb(): AdbShellResult {
        return runShell("printf '1\\n' > $DAEMON_LATCH_PATH && chmod 644 $DAEMON_LATCH_PATH")
    }

    /** Remove o latch `/data/local/tmp/bydmax_want_down` permitindo retomada do daemon. */
    fun clearDaemonLatchViaAdb(): AdbShellResult {
        return runShell("rm -f $DAEMON_LATCH_PATH")
    }

    /**
     * Encerra instâncias do daemon próprio do BYD Max (`bydmax_cluster_daemon`) sem tocar
     * em `adbd` nem em processos de sistema.
     */
    fun killDaemonsViaAdb(): AdbShellResult {
        return runShell(
            "pkill -x $DAEMON_NICE_NAME 2>/dev/null || true; " +
                "rm -f $DAEMON_PID_PATH; " +
                "sleep 0.2; " +
                "pkill -9 -x $DAEMON_NICE_NAME 2>/dev/null || true",
        )
    }

    companion object {
        const val DEFAULT_ECHO_TIMEOUT_MS = 4_000
        const val DAEMON_NICE_NAME = "bydmax_cluster_daemon"
        const val DAEMON_LATCH_PATH = "/data/local/tmp/bydmax_want_down"
        const val DAEMON_PID_PATH = "/data/local/tmp/bydmax_daemon.pid"
    }
}
