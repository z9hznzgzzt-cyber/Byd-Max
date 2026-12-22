package com.bydmax.app.cluster

import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Entrypoint do daemon privilegiado iniciado via `app_process64` sob UID shell (2000).
 *
 * 100% independente de `Application`, `Resources`, `Context` e `Compose`.
 * Exemplo de disparo via ADB local (`127.0.0.1:5555`):
 * `CLASSPATH=<apkPath> exec /system/bin/app_process64 /system/bin --nice-name=bydmax_cluster_daemon com.bydmax.app.cluster.ClusterDaemonMain --port 45718 --token <token>`
 */
object ClusterDaemonMain {
    data class LaunchArgs(
        val port: Int = ClusterDaemonSnapshot.DEFAULT_IPC_PORT,
        val token: String = "",
        val watchdogTimeoutMs: Long = ClusterWatchdog.DEFAULT_TIMEOUT_MS,
    )

    @JvmStatic
    fun parseArgs(args: Array<String>): LaunchArgs {
        var port = ClusterDaemonSnapshot.DEFAULT_IPC_PORT
        var token = ""
        var watchdogMs = ClusterWatchdog.DEFAULT_TIMEOUT_MS
        var i = 0
        while (i < args.size) {
            when (args[i]) {
                "--port" -> if (i + 1 < args.size) {
                    port = args[i + 1].toIntOrNull() ?: port
                    i++
                }
                "--token" -> if (i + 1 < args.size) {
                    token = args[i + 1]
                    i++
                }
                "--watchdog-ms" -> if (i + 1 < args.size) {
                    watchdogMs = args[i + 1].toLongOrNull()?.coerceAtLeast(1_000L) ?: watchdogMs
                    i++
                }
            }
            i++
        }
        return LaunchArgs(port = port, token = token, watchdogTimeoutMs = watchdogMs)
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val parsed = parseArgs(args)
        if (parsed.token.isBlank()) {
            System.err.println("bydmax_cluster_daemon: --token obrigatório")
            return
        }

        // Prepara MainLooper caso algum componente Binder/Handler do runtime precise dele.
        try {
            if (Looper.getMainLooper() == null) {
                @Suppress("DEPRECATION")
                Looper.prepareMainLooper()
            }
        } catch (_: Throwable) {
            // Ignora em ambientes onde Looper já existe ou fora do runtime Android.
        }

        HiddenApiExemption.exempt()

        val transport = AndroidAutoContainerTransport()
        val controller = AutoContainerController(
            transport = transport,
            displayInspector = AndroidSecondaryDisplayInspector(),
        )
        val stopLatch = CountDownLatch(1)
        val cleanedUp = AtomicBoolean(false)

        var server: ClusterIpcServer? = null
        lateinit var watchdog: ClusterWatchdog
        var labBridge: com.bydmax.app.cluster.lab.ClusterLabDaemonBridge? = null // [CLUSTER-LAB-0.7.4]

        fun shutdownAndRestore(reason: String) {
            if (!cleanedUp.compareAndSet(false, true)) return
            try {
                labBridge?.detachFromDaemon() // [CLUSTER-LAB-0.7.4]
            } catch (_: Throwable) {
            }
            try {
                if (reason != "ipc_shutdown") controller.restoreOriginal(force = true)
            } catch (_: Throwable) {
            }
            try {
                watchdog.stop()
            } catch (_: Throwable) {
            }
            try {
                server?.stop()
            } catch (_: Throwable) {
            }
            System.out.println("bydmax_cluster_daemon: encerrado ($reason)")
            stopLatch.countDown()
        }

        watchdog = ClusterWatchdog(
            timeoutMs = parsed.watchdogTimeoutMs,
            onTimeout = { shutdownAndRestore("watchdog_timeout") },
        )

        // [CLUSTER-LAB-0.7.4] Conecta fachada isolada do Laboratório (buffer passivo Canal 8, journal DIRTY/CLEAN e dead-man switch)
        val activeLabBridge = com.bydmax.app.cluster.lab.ClusterLabDaemonBridge(
            controller = controller,
            transport = transport,
            watchdog = watchdog,
        ).also {
            labBridge = it
            it.attachToDaemon()
        }

        server = ClusterIpcServer(
            port = parsed.port,
            sessionToken = parsed.token,
            controller = controller,
            watchdog = watchdog,
            onShutdownRequested = {
                Thread({
                    // Aguarda um instante curto para a resposta IPC terminar o flush antes de fechar o socket.
                    try {
                        Thread.sleep(80L)
                    } catch (_: InterruptedException) {
                    }
                    shutdownAndRestore("ipc_shutdown")
                }, "bydmax-cluster-shutdown").start()
            },
            labHandler = { action, argJson -> activeLabBridge.handleAction(action, argJson) }, // [CLUSTER-LAB-0.7.4]
        )

        Runtime.getRuntime().addShutdownHook(
            Thread({
                shutdownAndRestore("jvm_shutdown_hook")
            }, "bydmax-cluster-shutdown-hook"),
        )

        try {
            server.start()
            watchdog.start()
            System.out.println("bydmax_cluster_daemon: pronto em 127.0.0.1:${server.boundPort()}")
            stopLatch.await()
        } catch (t: Throwable) {
            System.err.println("bydmax_cluster_daemon: erro fatal ${t.javaClass.simpleName}: ${t.message}")
            shutdownAndRestore("fatal_error")
        }
        kotlin.system.exitProcess(0)
    }
}
