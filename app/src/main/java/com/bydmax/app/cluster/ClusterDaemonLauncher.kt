package com.bydmax.app.cluster

import com.bydmax.app.adb.AdbBootstrapSnapshot
import com.bydmax.app.adb.DadbLocalTransport
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Resultado de execução de comando shell via ADB local (`127.0.0.1:5555`). */
data class AdbShellCommandResult(
    val success: Boolean,
    val stdout: String = "",
    val stderr: String = "",
)

/** Abstração mockável para rodar comandos shell sob UID shell (2000) via ADB loopback. */
interface ClusterAdbExecutor {
    fun runShell(command: String, timeoutMs: Int = DEFAULT_TIMEOUT_MS): AdbShellCommandResult

    companion object {
        const val DEFAULT_TIMEOUT_MS = 4_000
    }
}

/** Implementação real usando `dadb` estritamente em `127.0.0.1:5555` com o mesmo par RSA em `noBackupFilesDir`. */
class DadbClusterAdbExecutor(
    private val keyDir: File,
) : ClusterAdbExecutor {

    override fun runShell(command: String, timeoutMs: Int): AdbShellCommandResult {
        val transport = DadbLocalTransport(keyDir)
        val keyInfo = transport.ensureKeyPair()
        if (!keyInfo.ready) {
            return AdbShellCommandResult(false, stderr = "Chave RSA local indisponível")
        }
        val priv = File(keyDir, DadbLocalTransport.PRIVATE_KEY_NAME)
        val pub = File(keyDir, DadbLocalTransport.PUBLIC_KEY_NAME)
        val keyPair = try {
            AdbKeyPair.read(priv, pub)
        } catch (e: Exception) {
            return AdbShellCommandResult(false, stderr = "Falha ao ler chave RSA: ${e.javaClass.simpleName}")
        }

        val effectiveTimeout = timeoutMs.coerceAtLeast(1_000)
        val executor = Executors.newSingleThreadExecutor()
        var device: Dadb? = null
        return try {
            device = Dadb.create(
                AdbBootstrapSnapshot.LOCAL_HOST,
                com.bydmax.app.adb.AdbPortDiscovery.discoverTcpPort(),
                keyPair,
                effectiveTimeout,
                effectiveTimeout,
                false,
            )
            val adb = device
            val future = executor.submit(Callable { adb.shell(command) })
            val response = try {
                future.get(effectiveTimeout.toLong(), TimeUnit.MILLISECONDS)
            } finally {
                future.cancel(true)
            }
            AdbShellCommandResult(
                success = response.exitCode == 0,
                stdout = response.output.trim(),
                stderr = response.errorOutput.trim(),
            )
        } catch (t: Throwable) {
            AdbShellCommandResult(false, stderr = t.message ?: t.javaClass.simpleName)
        } finally {
            executor.shutdownNow()
            try {
                device?.close()
            } catch (_: Exception) {
            }
        }
    }
}

/**
 * Monta e executa os comandos de ciclo de vida do daemon `app_process64` via ADB local:
 * 1. Resolve dinamicamente `<apkPath>` (usando `sourceDir` ou `pm path com.bydmax.app`).
 * 2. Encerra eventual instância anterior (`bydmax_cluster_daemon`) para evitar processos zumbis.
 * 3. Sobe `CLASSPATH=<apkPath> exec /system/bin/app_process64 /system/bin --nice-name=bydmax_cluster_daemon ...`.
 */
object ClusterDaemonLauncher {
    const val PACKAGE_NAME = "com.bydmax.app"
    const val DAEMON_FQCN = "com.bydmax.app.cluster.ClusterDaemonMain"

    fun resolveApkPath(localSourceDir: String?, adb: ClusterAdbExecutor): String? {
        val local = localSourceDir?.trim()
        if (!local.isNullOrEmpty() && local.endsWith(".apk")) {
            return local
        }
        val pmOut = adb.runShell("pm path $PACKAGE_NAME")
        if (!pmOut.success) return null
        return parsePmPath(pmOut.stdout)
    }

    fun parsePmPath(output: String): String? {
        for (line in output.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("package:")) {
                val path = trimmed.removePrefix("package:").trim()
                if (path.endsWith(".apk")) return path
            }
        }
        return null
    }

    fun buildKillPreviousCommand(): String =
        "pkill -x ${ClusterDaemonSnapshot.DAEMON_NICE_NAME} 2>/dev/null || true"

    fun buildExecCommand(apkPath: String, port: Int, token: String, watchdogMs: Long): String {
        val safePath = sanitizeSingleArg(apkPath)
        val safeToken = sanitizeSingleArg(token)
        return "CLASSPATH=$safePath exec /system/bin/app_process64 /system/bin " +
            "--nice-name=${ClusterDaemonSnapshot.DAEMON_NICE_NAME} " +
            "$DAEMON_FQCN --port $port --token $safeToken --watchdog-ms $watchdogMs"
    }

    fun buildDetachedLaunchCommand(apkPath: String, port: Int, token: String, watchdogMs: Long): String {
        val execCmd = buildExecCommand(apkPath, port, token, watchdogMs)
        return "nohup sh -c '$execCmd' </dev/null >/dev/null 2>&1 &"
    }

    private fun sanitizeSingleArg(value: String): String {
        require(value.isNotBlank()) { "Argumento vazio" }
        require(value.none { it.isWhitespace() || it == '\'' || it == '"' || it == ';' || it == '|' || it == '&' || it == '$' || it == '`' }) {
            "Caractere inválido no argumento de inicialização"
        }
        return value
    }
}
