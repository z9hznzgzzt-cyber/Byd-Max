package com.bydmax.app.adb

import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Transporte ADB TCP estritamente loopback (`127.0.0.1:<porta>`) com par de chaves RSA
 * gerado e persistido no diretório privado `noBackupFilesDir` do app (permissão 0600).
 */
class DadbLocalTransport(
    private val keyDir: File,
    private val propReader: (String) -> String? = SystemPropertiesAccessor::get,
) : LocalAdbTransport {

    private val keyLock = Any()

    private val privateKeyFile: File
        get() = File(keyDir, PRIVATE_KEY_NAME)

    private val publicKeyFile: File
        get() = File(keyDir, PUBLIC_KEY_NAME)

    override fun discoverPort(): Int = AdbPortDiscovery.discoverTcpPort(propReader)

    override fun ensureKeyPair(): AdbKeyInfo = synchronized(keyLock) {
        if (!keyDir.exists()) {
            keyDir.mkdirs()
        }
        val priv = privateKeyFile
        val pub = publicKeyFile
        if (!priv.isFile || !pub.isFile || priv.length() == 0L || pub.length() == 0L) {
            if (priv.exists()) priv.delete()
            if (pub.exists()) pub.delete()
            AdbKeyPair.generate(priv, pub)
        }
        lockDownPrivateKey(priv)
        AdbKeyInfo(
            ready = priv.isFile && pub.isFile,
            fingerprint = computeFingerprint(pub),
        )
    }

    override fun regenerateKeyPair(): AdbKeyInfo = synchronized(keyLock) {
        if (!keyDir.exists()) {
            keyDir.mkdirs()
        }
        val priv = privateKeyFile
        val pub = publicKeyFile
        if (priv.exists()) priv.delete()
        if (pub.exists()) pub.delete()
        AdbKeyPair.generate(priv, pub)
        lockDownPrivateKey(priv)
        AdbKeyInfo(
            ready = priv.isFile && pub.isFile,
            fingerprint = computeFingerprint(pub),
        )
    }

    override fun probePort(host: String, port: Int, timeoutMs: Int): Boolean {
        validateEndpoint(host, port)
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs.coerceAtLeast(200))
            }
            true
        } catch (_: IOException) {
            false
        }
    }

    override fun connectAndEcho(host: String, port: Int, timeoutMs: Int): AdbEchoResult {
        validateEndpoint(host, port)
        val keyInfo = ensureKeyPair()
        if (!keyInfo.ready) {
            return AdbEchoResult.Failure("Chave RSA local indisponível")
        }
        val effectiveTimeout = timeoutMs.coerceAtLeast(500)
        val keyPair = readKeyPairOrNull()
            ?: return AdbEchoResult.Failure("Falha ao ler chave RSA em noBackupFilesDir")

        val executor = Executors.newSingleThreadExecutor()
        var device: Dadb? = null
        return try {
            device = Dadb.create(host, port, keyPair, effectiveTimeout, effectiveTimeout, false)
            val adb = device
            val future = executor.submit(Callable {
                adb.shell(ECHO_COMMAND)
            })
            val response = try {
                future.get(effectiveTimeout.toLong(), TimeUnit.MILLISECONDS)
            } finally {
                future.cancel(true)
            }
            val out = response.output.trim()
            val err = response.errorOutput.trim()
            if (response.exitCode == 0 && out == EXPECTED_ECHO) {
                AdbEchoResult.Success(out)
            } else if (response.exitCode == 0 && out.isNotEmpty()) {
                AdbEchoResult.Success(out)
            } else {
                val msg = err.ifEmpty { "Código de saída ${response.exitCode}" }
                AdbEchoResult.Failure(msg)
            }
        } catch (_: TimeoutException) {
            AdbEchoResult.AwaitingAuth("Aguardando aceite da autorização RSA na central DiLink")
        } catch (_: SocketTimeoutException) {
            AdbEchoResult.AwaitingAuth("Aguardando aceite da autorização RSA na central DiLink")
        } catch (e: ExecutionException) {
            classifyError(e.cause ?: e, port)
        } catch (e: Exception) {
            classifyError(e, port)
        } catch (e: LinkageError) {
            AdbEchoResult.Failure("Erro de biblioteca ADB: ${e.javaClass.simpleName}")
        } finally {
            executor.shutdownNow()
            try {
                device?.close()
            } catch (_: Exception) {
            }
        }
    }

    override fun runShell(host: String, port: Int, command: String, timeoutMs: Int): AdbShellResult {
        validateEndpoint(host, port)
        val keyInfo = ensureKeyPair()
        if (!keyInfo.ready) {
            return AdbShellResult(exitCode = -1, stderr = "Chave RSA local indisponível")
        }
        val keyPair = readKeyPairOrNull()
            ?: return AdbShellResult(exitCode = -1, stderr = "Falha ao ler chave RSA local")
        val effectiveTimeout = timeoutMs.coerceAtLeast(1_000)
        val executor = Executors.newSingleThreadExecutor()
        var device: Dadb? = null
        return try {
            device = Dadb.create(host, port, keyPair, effectiveTimeout, effectiveTimeout, false)
            val adb = device
            val future = executor.submit(Callable { adb.shell(command) })
            val response = try {
                future.get(effectiveTimeout.toLong(), TimeUnit.MILLISECONDS)
            } finally {
                future.cancel(true)
            }
            AdbShellResult(
                exitCode = response.exitCode,
                stdout = response.output.trim(),
                stderr = response.errorOutput.trim(),
            )
        } catch (t: Throwable) {
            AdbShellResult(exitCode = -1, stderr = t.message?.take(160) ?: t.javaClass.simpleName)
        } finally {
            executor.shutdownNow()
            try {
                device?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun readKeyPairOrNull(): AdbKeyPair? = synchronized(keyLock) {
        try {
            AdbKeyPair.read(privateKeyFile, publicKeyFile)
        } catch (_: Exception) {
            null
        }
    }

    private fun classifyError(t: Throwable, port: Int): AdbEchoResult {
        return when {
            t is ConnectException -> AdbEchoResult.PortClosed("Porta 127.0.0.1:$port fechada")
            t is SocketTimeoutException || t is TimeoutException ->
                AdbEchoResult.AwaitingAuth("Aguardando aceite da autorização RSA na central DiLink")
            t.message?.contains("Connection refused", ignoreCase = true) == true ->
                AdbEchoResult.PortClosed("Porta 127.0.0.1:$port fechada")
            t.message?.contains("auth", ignoreCase = true) == true ->
                AdbEchoResult.AwaitingAuth("Autorização RSA pendente na central")
            else -> AdbEchoResult.Failure(t.message?.take(120) ?: t.javaClass.simpleName)
        }
    }

    private fun lockDownPrivateKey(file: File) {
        file.setReadable(false, false)
        file.setWritable(false, false)
        file.setExecutable(false, false)
        file.setReadable(true, true)
        file.setWritable(true, true)
    }

    private fun computeFingerprint(pubFile: File): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256").digest(pubFile.readBytes())
            digest.take(8).joinToString(":") { b -> "%02X".format(b) }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val PRIVATE_KEY_NAME = "adb_lab_key"
        const val PUBLIC_KEY_NAME = "adb_lab_key.pub"
        const val ECHO_COMMAND = "echo ok"
        const val EXPECTED_ECHO = "ok"

        @JvmStatic
        fun validateEndpoint(host: String, port: Int) {
            AdbEndpointPolicy.validateLoopback(host, port)
        }
    }
}
