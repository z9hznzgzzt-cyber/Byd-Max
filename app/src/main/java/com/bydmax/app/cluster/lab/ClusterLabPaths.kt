package com.bydmax.app.cluster.lab

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Caminhos fixos de persistência e utilitários criptográficos/temporais do Laboratório 0.7.4.
 */
object ClusterLabPaths {
    const val LAB_STORAGE_DIR = "/sdcard/Android/data/com.bydmax.app/files/cluster_lab"
    const val BACKUP_ROOT_DIR = "/sdcard/BYDMax/cluster_backup"
    const val USER_RCC_DIR = "/sdcard/BYDMax/cluster_rcc"
    const val JOURNAL_FILE_PATH = "/data/local/tmp/bydmax_cluster_journal.json"

    const val CLUSTER_ROOT_SDCARD = "/sdcard/.cluster"
    const val CLUSTER_ROOT_SYSTEM = "/cluster"
    const val CLUSTER_TRANSLATE_SDCARD_DIR = "/sdcard/.cluster/translate"

    val RCC_MAGIC_QRES: ByteArray = byteArrayOf(0x71, 0x72, 0x65, 0x73) // "qres"

    val CLUSTER_SUBFOLDERS: List<String> = listOf("skin", "carbody", "nfc", "translate")

    /** Limite seguro (64 MB) para cálculo de SHA-256 durante inventário/watcher sem travar o daemon. */
    const val MAX_HASH_FILE_BYTES: Long = 64L * 1024L * 1024L

    /** Intervalo mínimo obrigatório entre comandos `sendInfo(1000, ...)` na Fase 1. */
    const val MIN_TYPE1000_INTERVAL_MS: Long = 1_100L

    /** Prefixos de `apps.setting.product.inswver` mapeados para `/sdcard/.cluster`. */
    private val SDCARD_CLUSTER_PREFIXES = listOf("Di3.0", "6125f", "Di4.0")

    /** Prefixos de `apps.setting.product.inswver` mapeados para `/cluster`. */
    private val ROOT_CLUSTER_PREFIXES = listOf("DiLink50F_LC", "Di5.0", "Di6.0", "DiLink100f")

    data class ExpectedPathResolution(
        val expectedPath: String,
        val reason: String,
    )

    fun resolveExpectedClusterPath(inswver: String?): ExpectedPathResolution {
        val raw = inswver?.trim().orEmpty()
        if (raw.isEmpty()) {
            return ExpectedPathResolution(
                expectedPath = "DESCONHECIDO",
                reason = "Prop apps.setting.product.inswver ausente; ambos os caminhos serão inspecionados",
            )
        }
        val sdMatch = SDCARD_CLUSTER_PREFIXES.firstOrNull { raw.startsWith(it, ignoreCase = true) }
        if (sdMatch != null) {
            return ExpectedPathResolution(
                expectedPath = CLUSTER_ROOT_SDCARD,
                reason = "inswver='$raw' casa com prefixo '$sdMatch*' -> $CLUSTER_ROOT_SDCARD",
            )
        }
        val rootMatch = ROOT_CLUSTER_PREFIXES.firstOrNull { raw.startsWith(it, ignoreCase = true) }
        if (rootMatch != null) {
            return ExpectedPathResolution(
                expectedPath = CLUSTER_ROOT_SYSTEM,
                reason = "inswver='$raw' casa com prefixo '$rootMatch*' -> $CLUSTER_ROOT_SYSTEM",
            )
        }
        return ExpectedPathResolution(
            expectedPath = "DESCONHECIDO",
            reason = "inswver='$raw' fora dos prefixos conhecidos; ambos os caminhos serão inspecionados",
        )
    }

    fun formatTimestampFolder(nowMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date(nowMs))

    fun formatIsoTimestamp(nowMs: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.ROOT).format(Date(nowMs))

    data class HashComputation(
        val sha256: String?,
        val status: String,
    )

    fun computeSha256(file: File, maxBytes: Long = MAX_HASH_FILE_BYTES): HashComputation {
        return try {
            if (!file.exists() || !file.isFile) {
                return HashComputation(null, "MISSING")
            }
            val length = file.length()
            if (length > maxBytes) {
                return HashComputation(null, "SKIPPED_OVER_LIMIT")
            }
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(16 * 1024)
            FileInputStream(file).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            HashComputation(hex, "OK")
        } catch (t: SecurityException) {
            HashComputation(null, "PERMISSION_DENIED")
        } catch (_: Throwable) {
            HashComputation(null, "READ_ERROR")
        }
    }
}
