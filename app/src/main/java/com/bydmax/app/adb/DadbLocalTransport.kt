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
 * Transporte ADB TCP estritamente loopback (`127.0.0.1:5555`) com par de chaves RSA
 * gerado e persistido no diretório privado `noBackupFilesDir` do app.
 */
class DadbLocalTransport(
    private val keyDir: File,
) : LocalAdbTransport {

    private val privateKeyFile: File
        get() = File(keyDir, PRIVATE_KEY_NAME)

    private val publicKeyFile: File
        get() = File(keyDir, PUBLIC_KEY_NAME)

    override fun ensureKeyPair(): AdbKeyInfo {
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
        return AdbKeyInfo(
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
        val keyPair = try {
            AdbKeyPair.read(privateKeyFile, publicKeyFile)
        } catch (e: Exception) {
            return AdbEchoResult.Failure("Falha ao ler chave RSA: ${e.javaClass.simpleName}")
        }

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
            classifyError(e.cause ?: e)
        } catch (e: Exception) {
            classifyError(e)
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

    private fun classifyError(t: Throwable): AdbEchoResult {
        return when {
            t is ConnectException -> AdbEchoResult.PortClosed("Porta 127.0.0.1:5555 fechada")
            t is SocketTimeoutException || t is TimeoutException ->
                AdbEchoResult.AwaitingAuth("Aguardando aceite da autorização RSA na central DiLink")
            t.message?.contains("Connection refused", ignoreCase = true) == true ->
                AdbEchoResult.PortClosed("Porta 127.0.0.1:5555 fechada")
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

        fun validateEndpoint(host: String, port: Int) {
            require(host == AdbBootstrapSnapshot.LOCAL_HOST) { "Somente loopback IPv4 (127.0.0.1)" }
            require(port == AdbBootstrapSnapshot.LOCAL_PORT) { "Porta ADB local deve ser 5555" }
        }
    }
}
