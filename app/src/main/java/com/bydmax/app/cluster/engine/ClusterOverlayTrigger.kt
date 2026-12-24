package com.bydmax.app.cluster.engine

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * Gerenciador atômico do gatilho clean-room `bydmax_mode.png` consumido pelo
 * `BYDMax05.rcc` (`cluster.qml` v2 / `Presentation.qml` v2):
 * - PNG válido `2×1` -> ON (`bydMaxFlagOn = true` quando `POWER_GEAR_ON`).
 * - PNG válido `1×1` (ou arquivo ausente) -> OFF (painel 100% OEM).
 *
 * Nunca lê, grava ou remove arquivos `dasharc-*.png`.
 */
object ClusterOverlayTrigger {
    const val TRANSLATE_DIR_PATH = "/sdcard/.cluster/translate"
    const val TRIGGER_FILE_NAME = "bydmax_mode.png"
    private const val TEMP_FILE_NAME = ".bydmax_mode.png.tmp"

    val FLAG_ON_PNG: ByteArray by lazy { buildMinimalRgbaPng(width = 2, height = 1) }
    val FLAG_OFF_PNG: ByteArray by lazy { buildMinimalRgbaPng(width = 1, height = 1) }

    data class TriggerWriteResult(
        val ok: Boolean,
        val enabled: Boolean,
        val targetPath: String,
        val detail: String,
    )

    /**
     * Grava `bydmax_mode.png` de forma atômica (`temp` -> `fsync` -> `renameTo`).
     * Quando `enabled = false` e o diretório não existe, considera OFF com sucesso (fail-closed).
     */
    fun writeTrigger(
        enabled: Boolean,
        translateDir: File = File(TRANSLATE_DIR_PATH),
    ): TriggerWriteResult {
        val target = File(translateDir, TRIGGER_FILE_NAME)
        if (!translateDir.exists() || !translateDir.isDirectory) {
            return if (!enabled) {
                TriggerWriteResult(
                    ok = true,
                    enabled = false,
                    targetPath = target.absolutePath,
                    detail = "Gatilho ausente (OFF)",
                )
            } else {
                TriggerWriteResult(
                    ok = false,
                    enabled = false,
                    targetPath = target.absolutePath,
                    detail = "Diretório ${translateDir.path} não existe (instale BYDMax05.rcc primeiro)",
                )
            }
        }

        val bytes = if (enabled) FLAG_ON_PNG else FLAG_OFF_PNG
        val temp = File(translateDir, TEMP_FILE_NAME)
        return try {
            FileOutputStream(temp).use { fos ->
                fos.write(bytes)
                fos.flush()
                try {
                    fos.fd.sync()
                } catch (_: Throwable) {
                    // Em alguns filesystems virtuais/emulados sync pode falhar mesmo após flush.
                }
            }
            if (!temp.renameTo(target)) {
                // Fallback seguro caso o FS exija remover o destino antes do rename.
                if (target.exists() && !target.delete()) {
                    temp.delete()
                    return TriggerWriteResult(
                        ok = false,
                        enabled = !enabled,
                        targetPath = target.absolutePath,
                        detail = "Falha ao substituir ${target.name}",
                    )
                }
                if (!temp.renameTo(target)) {
                    temp.delete()
                    return TriggerWriteResult(
                        ok = false,
                        enabled = !enabled,
                        targetPath = target.absolutePath,
                        detail = "Falha no rename atômico para ${target.name}",
                    )
                }
            }
            TriggerWriteResult(
                ok = true,
                enabled = enabled,
                targetPath = target.absolutePath,
                detail = if (enabled) "bydmax_mode.png=2x1 (ON)" else "bydmax_mode.png=1x1 (OFF)",
            )
        } catch (t: Throwable) {
            try { temp.delete() } catch (_: Throwable) {}
            TriggerWriteResult(
                ok = false,
                enabled = false,
                targetPath = target.absolutePath,
                detail = "Erro ao gravar ${target.name}: ${t.javaClass.simpleName}: ${t.message}",
            )
        }
    }

    /** Verifica se `bydmax_mode.png` está atualmente gravado como `2×1` (ON). */
    fun isTriggerEnabled(translateDir: File = File(TRANSLATE_DIR_PATH)): Boolean {
        val target = File(translateDir, TRIGGER_FILE_NAME)
        if (!target.exists() || !target.isFile || target.length() < 24L) return false
        return try {
            val width = readPngWidth(target.readBytes())
            width != null && width >= 2
        } catch (_: Throwable) {
            false
        }
    }

    /** Lê a largura do chunk `IHDR` de um PNG válido. */
    fun readPngWidth(bytes: ByteArray): Int? {
        if (bytes.size < 24) return null
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        for (i in sig.indices) {
            if (bytes[i] != sig[i]) return null
        }
        val ihdrType = String(bytes, 12, 4, Charsets.US_ASCII)
        if (ihdrType != "IHDR") return null
        return ByteBuffer.wrap(bytes, 16, 4).order(ByteOrder.BIG_ENDIAN).int
    }

    /** Gera um PNG RGBA transparente mínimo e válido (assinatura + `IHDR` + `IDAT` + `IEND` com CRC32). */
    internal fun buildMinimalRgbaPng(width: Int, height: Int): ByteArray {
        require(width > 0 && height > 0) { "Dimensões PNG inválidas: ${width}x$height" }
        val out = ByteArrayOutputStream(96)
        // Assinatura PNG
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))

        // IHDR (13 bytes)
        val ihdr = ByteBuffer.allocate(13).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(width)
            putInt(height)
            put(8) // bit depth
            put(6) // color type: RGBA
            put(0) // compression
            put(0) // filter
            put(0) // interlace
        }.array()
        writePngChunk(out, "IHDR", ihdr)

        // Scanlines: 1 byte de filtro (0) + width * 4 bytes RGBA (zeros = transparente)
        val raw = ByteArray(height * (1 + width * 4))
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        deflater.setInput(raw)
        deflater.finish()
        val idatOut = ByteArrayOutputStream()
        val buf = ByteArray(64)
        while (!deflater.finished()) {
            val count = deflater.deflate(buf)
            if (count > 0) idatOut.write(buf, 0, count)
        }
        deflater.end()
        writePngChunk(out, "IDAT", idatOut.toByteArray())

        // IEND
        writePngChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun writePngChunk(out: ByteArrayOutputStream, typeAscii: String, data: ByteArray) {
        val typeBytes = typeAscii.toByteArray(Charsets.US_ASCII)
        val lenBuf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(data.size).array()
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }
        val crcBuf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(crc.value.toInt()).array()
        out.write(lenBuf)
        out.write(typeBytes)
        out.write(data)
        out.write(crcBuf)
    }
}
