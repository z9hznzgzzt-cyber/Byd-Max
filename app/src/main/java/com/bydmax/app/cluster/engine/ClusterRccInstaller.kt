package com.bydmax.app.cluster.engine

import com.bydmax.app.cluster.AutoContainerCallResult
import com.bydmax.app.cluster.AutoContainerController
import com.bydmax.app.cluster.IntercomFlatBufferCodec
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Estado resumido do slot `translate` e arquivos clean-room disponíveis. */
data class RccStatusResult(
    val ok: Boolean,
    val uiVersion: String = "",
    val activeRccPath: String = "",
    val triggerEnabled: Boolean = false,
    val userRccFiles: List<String> = emptyList(),
    val detail: String = "",
)

/** Resultado de instalação/rollback clean-room `.rcc` via `cmdId=5`. */
data class RccInstallResult(
    val ok: Boolean,
    val detail: String,
    val copiedPath: String? = null,
    val backupDir: String? = null,
)

/**
 * Instalador e rollback clean-room minimalista para pacotes `.rcc` em `/sdcard/BYDMax/cluster_rcc/`.
 *
 * Travas fail-closed obrigatórias:
 * - Acionamento exclusivamente manual.
 * - Revalidação independente de **Marcha P** no daemon (`autoservice` Txn 5 `1011/0x21200038 == 1`).
 * - Bloqueio de path traversal; lê exclusivamente de `/sdcard/BYDMax/cluster_rcc/`.
 * - Header `"qres"` (`71 72 65 73`), `size > 0`, nome compatível com `uiVersion` retornado por `1001/4`.
 * - Backup SHA-256 dos arquivos `*.rcc` e `bydmax_mode.png` existentes antes da cópia (nunca toca `dasharc-*.png`).
 * - Cópia verificada SHA-256 antes do envio de `cmdId=5` (`cmdId=2, 3, 4` estritamente bloqueados).
 */
class ClusterRccInstaller(
    private val controller: AutoContainerController,
    private val replyBuffer: Channel8ReplyBuffer,
    private val userRccDir: File = File(USER_RCC_DIR_PATH),
    private val translateDestDir: File = File(ClusterOverlayTrigger.TRANSLATE_DIR_PATH),
    private val backupRootDir: File = File(BACKUP_ROOT_DIR_PATH),
    private val propReader: (String) -> String = QtFissionTransport::defaultReadSystemProp,
    private val parkGearChecker: () -> Pair<Boolean, String> = {
        val gear = ClusterAutoServiceBinder.readGearIsParkDirect()
        gear.isPark to gear.detail
    },
    private val apkPathProvider: () -> String? = ::defaultApkPathFromClasspath,
) {
    private val lock = Any()

    /**
     * Provisiona automaticamente os pacotes clean-room embutidos em `assets/cluster_rcc/` do APK
     * para `/sdcard/BYDMax/cluster_rcc/` sem apagar nem sobrescrever arquivos já existentes com mesmo tamanho.
     */
    fun provisionBundledRccAssets(): Int {
        val apkPath = apkPathProvider()?.takeIf { it.isNotBlank() } ?: return 0
        val apkFile = File(apkPath)
        if (!apkFile.exists() || !apkFile.isFile) return 0
        if (!userRccDir.exists() && !userRccDir.mkdirs()) return 0
        var extracted = 0
        try {
            ZipFile(apkFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name
                    if (!name.startsWith(BUNDLED_ASSETS_PREFIX) || !name.endsWith(".rcc", ignoreCase = true)) {
                        continue
                    }
                    val baseName = name.removePrefix(BUNDLED_ASSETS_PREFIX)
                    if (baseName.isBlank() || baseName.contains('/') || baseName.contains('\\') || baseName.contains("..")) {
                        continue
                    }
                    val target = File(userRccDir, baseName)
                    if (target.exists() && target.isFile && entry.size > 0L && target.length() == entry.size) {
                        continue
                    }
                    val temp = File(userRccDir, ".$baseName.tmp")
                    try {
                        zip.getInputStream(entry).use { input ->
                            FileOutputStream(temp).use { output ->
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    output.write(buf, 0, n)
                                }
                                output.flush()
                                try { output.fd.sync() } catch (_: Throwable) {}
                            }
                        }
                        if (!temp.renameTo(target)) {
                            if (target.exists()) target.delete()
                            if (!temp.renameTo(target)) {
                                temp.delete()
                                continue
                            }
                        }
                        extracted++
                    } catch (_: Throwable) {
                        try { temp.delete() } catch (_: Throwable) {}
                    }
                }
            }
        } catch (_: Throwable) {
            // Falha ao ler APK não deve impedir o uso de arquivos colocados manualmente pelo usuário.
        }
        return extracted
    }

    fun queryStatus(timeoutMs: Long = QUERY_TIMEOUT_MS): RccStatusResult {
        provisionBundledRccAssets()
        val triggerOn = ClusterOverlayTrigger.isTriggerEnabled(translateDestDir)
        val candidates = listUserRccFiles()
        if (!controller.isServiceAvailable()) {
            return RccStatusResult(
                ok = false,
                triggerEnabled = triggerOn,
                userRccFiles = candidates,
                detail = "AutoContainer indisponível",
            )
        }
        controller.registerCallback()
        val payload = ClusterRccProtocol.encodeQueryTranslate()
        var sendRes = AutoContainerCallResult(success = false, returnCode = -1, detail = "não enviado")
        val reply = replyBuffer.awaitMessage(
            timeoutMs = timeoutMs,
            predicate = {
                it.cmdId == IntercomFlatBufferCodec.CMD_QUERY_RESPOND &&
                    it.subId == IntercomFlatBufferCodec.SUBID_QUERY_TRANSLATE
            },
            trigger = {
                sendRes = controller.sendInfo2(IntercomFlatBufferCodec.CHANNEL_INTERCOM, payload)
            },
        )
        if (!sendRes.success) {
            return RccStatusResult(
                ok = false,
                triggerEnabled = triggerOn,
                userRccFiles = candidates,
                detail = "Falha envio 1/4: ${sendRes.detail.orEmpty()}",
            )
        }
        if (reply == null) {
            return RccStatusResult(
                ok = false,
                triggerEnabled = triggerOn,
                userRccFiles = candidates,
                detail = "Timeout aguardando resposta 1001/4",
            )
        }
        val uiVer = reply.strParam1.orEmpty()
        val activePath = reply.strParam3.orEmpty()
        return RccStatusResult(
            ok = true,
            uiVersion = uiVer,
            activeRccPath = activePath,
            triggerEnabled = triggerOn,
            userRccFiles = candidates,
            detail = "1001/4 ok: uiVersion=$uiVer ativo=$activePath",
        )
    }

    fun listUserRccFiles(): List<String> {
        if (!userRccDir.exists() || !userRccDir.isDirectory) return emptyList()
        return userRccDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".rcc", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?.map { it.name }
            ?: emptyList()
    }

    fun installRcc(
        fileName: String,
        manualConfirmed: Boolean,
        expectedUiVersionOverride: String? = null,
        responseTimeoutMs: Long = INSTALL_TIMEOUT_MS,
    ): RccInstallResult = synchronized(lock) {
        if (!manualConfirmed) {
            return RccInstallResult(false, "Instalação .rcc exige confirmação manual explícita.")
        }

        provisionBundledRccAssets()

        val (isPark, gearDetail) = try {
            parkGearChecker()
        } catch (t: Throwable) {
            false to "Erro ao verificar marcha P: ${t.javaClass.simpleName}: ${t.message}"
        }
        if (!isPark) {
            return RccInstallResult(false, "Bloqueado: exige Marcha P confirmada ($gearDetail).")
        }

        if (fileName.isBlank() || fileName.contains("..") || fileName.contains('/') || fileName.contains('\\')) {
            return RccInstallResult(false, "Nome de arquivo inválido (leitura apenas de ${userRccDir.path}).")
        }
        val source = File(userRccDir, fileName)
        if (!source.exists() || !source.isFile || source.length() <= 0L) {
            return RccInstallResult(false, "Arquivo ausente ou vazio: ${source.absolutePath}")
        }
        val header = readMagic4(source)
        if (header == null || !header.contentEquals(QRES_MAGIC)) {
            return RccInstallResult(false, "Header inválido em $fileName (esperado 'qres').")
        }

        val uiVersion = expectedUiVersionOverride?.takeIf { it.isNotBlank() }
            ?: queryStatus().let { st ->
                if (!st.ok || st.uiVersion.isBlank()) {
                    return RccInstallResult(false, "Não foi possível confirmar uiVersion em 1001/4 (${st.detail}).")
                }
                st.uiVersion
            }
        if (!fileName.startsWith(uiVersion)) {
            return RccInstallResult(
                false,
                "Arquivo '$fileName' incompatível com uiVersion atual '$uiVersion'.",
            )
        }

        if (!translateDestDir.exists() && !translateDestDir.mkdirs()) {
            return RccInstallResult(false, "Não foi possível criar ${translateDestDir.path}.")
        }

        val backupDir = createBackup(translateDestDir)
            ?: return RccInstallResult(false, "Falha no backup SHA-256 antes da instalação.")

        val dest = File(translateDestDir, fileName)
        val existedBefore = dest.exists()
        val copiedSha = copyVerifiedSha256(source, dest)
            ?: return RccInstallResult(
                ok = false,
                detail = "Falha na cópia verificada SHA-256 para ${dest.absolutePath}",
                backupDir = backupDir.absolutePath,
            )

        val cb = controller.registerCallback()
        if (!cb.success) {
            val cleanup = if (!existedBefore) {
                dest.delete()
                " [removido de .cluster/translate]"
            } else {
                " [pré-existente mantido]"
            }
            return RccInstallResult(
                ok = false,
                detail = "Falha ao registrar callback antes de cmdId=5: ${cb.detail.orEmpty()}$cleanup",
                backupDir = backupDir.absolutePath,
            )
        }

        val inswver = propReader("apps.setting.product.inswver").trim()
        val payload = ClusterRccProtocol.encodeSetTranslateRequest(fileName, inswver)
        var sendRes = AutoContainerCallResult(success = false, returnCode = -1, detail = "não enviado")
        val replyMsg = replyBuffer.awaitMessage(
            timeoutMs = responseTimeoutMs,
            predicate = { it.cmdId == IntercomFlatBufferCodec.CMD_SET_TRANSLATE_RESPOND },
            trigger = {
                sendRes = controller.sendSetTranslateControlled(payload)
            },
        )
        if (!sendRes.success) {
            val cleanup = if (!existedBefore) {
                dest.delete()
                " [removido de .cluster/translate]"
            } else {
                " [pré-existente mantido]"
            }
            return RccInstallResult(
                ok = false,
                detail = "Falha ao enviar cmdId=5: ${sendRes.detail.orEmpty()}$cleanup",
                backupDir = backupDir.absolutePath,
            )
        }
        if (replyMsg == null) {
            // NÃO apagar dest em timeout: o cluster pode ter aceito ou enfileirado o .rcc sem responder dentro da janela.
            return RccInstallResult(
                ok = false,
                detail = "Timeout (${responseTimeoutMs}ms) aguardando resposta 1005 após cmdId=5 [arquivo mantido em ${dest.absolutePath}; consulte 1001/4]",
                copiedPath = dest.absolutePath,
                backupDir = backupDir.absolutePath,
            )
        }
        val decoded = ClusterRccProtocol.decodeSetTranslateReply(replyMsg)
        if (!decoded.isSuccess) {
            val explicitError = decoded.errorCode != 0 && !decoded.isIdempotentAlreadyActive
            val cleanup = if (explicitError && !existedBefore) {
                dest.delete()
                " [removido de .cluster/translate]"
            } else {
                " [mantido em .cluster/translate]"
            }
            return RccInstallResult(
                ok = false,
                detail = "Cluster recusou $fileName: ${decoded.detail}$cleanup",
                copiedPath = if (explicitError && !existedBefore) null else dest.absolutePath,
                backupDir = backupDir.absolutePath,
            )
        }
        return RccInstallResult(
            ok = true,
            detail = "Instalado ($fileName, sha256=${copiedSha.take(12)}): ${decoded.detail}. Execute fission_reboot (ou ciclo OFF→ON) para aplicar no boot frio.",
            copiedPath = dest.absolutePath,
            backupDir = backupDir.absolutePath,
        )
    }

    /** Desativa imediatamente o gatilho `bydmax_mode.png` (`1×1`) e, se pedido em Marcha P, instala `OEMRestore01.rcc`. */
    fun rollbackToOem(
        installOemRccIfPresent: Boolean,
        manualConfirmed: Boolean,
        expectedUiVersionOverride: String? = null,
    ): RccInstallResult = synchronized(lock) {
        provisionBundledRccAssets()
        val offRes = ClusterOverlayTrigger.writeTrigger(enabled = false, translateDir = translateDestDir)
        if (!installOemRccIfPresent) {
            return RccInstallResult(
                ok = offRes.ok,
                detail = "Gatilho OEM restaurado (${offRes.detail}).",
            )
        }
        val restoreFile = listUserRccFiles().firstOrNull { it.contains("OEMRestore", ignoreCase = true) }
            ?: return RccInstallResult(
                ok = offRes.ok,
                detail = "Gatilho OFF (${offRes.detail}). Nenhum OEMRestore*.rcc encontrado em ${userRccDir.path}.",
            )
        val installRes = installRcc(
            fileName = restoreFile,
            manualConfirmed = manualConfirmed,
            expectedUiVersionOverride = expectedUiVersionOverride,
        )
        return installRes.copy(detail = "${offRes.detail} | ${installRes.detail}")
    }

    private fun createBackup(sourceDir: File): File? {
        return try {
            val stamp = System.currentTimeMillis()
            val targetDir = File(backupRootDir, "backup_$stamp")
            if (!targetDir.mkdirs()) return null
            val files = sourceDir.listFiles()?.filter {
                it.isFile && (
                    it.name.endsWith(".rcc", ignoreCase = true) ||
                        it.name == ClusterOverlayTrigger.TRIGGER_FILE_NAME
                    )
            } ?: emptyList()
            for (f in files) {
                val outFile = File(targetDir, f.name)
                if (copyVerifiedSha256(f, outFile) == null) return null
            }
            targetDir
        } catch (_: Throwable) {
            null
        }
    }

    private fun readMagic4(file: File): ByteArray? = try {
        FileInputStream(file).use { fis ->
            val buf = ByteArray(4)
            if (fis.read(buf) == 4) buf else null
        }
    } catch (_: Throwable) {
        null
    }

    private fun copyVerifiedSha256(src: File, dst: File): String? {
        val temp = File(dst.parentFile, ".${dst.name}.tmp")
        return try {
            val srcDigest = MessageDigest.getInstance("SHA-256")
            FileInputStream(src).use { input ->
                FileOutputStream(temp).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        srcDigest.update(buf, 0, n)
                        output.write(buf, 0, n)
                    }
                    output.flush()
                    try { output.fd.sync() } catch (_: Throwable) {}
                }
            }
            val srcHash = srcDigest.digest().toHexLower()
            val dstHash = sha256File(temp)
            if (dstHash != srcHash) {
                temp.delete()
                return null
            }
            if (!temp.renameTo(dst)) {
                if (dst.exists()) dst.delete()
                if (!temp.renameTo(dst)) {
                    temp.delete()
                    return null
                }
            }
            dstHash
        } catch (_: Throwable) {
            try { temp.delete() } catch (_: Throwable) {}
            null
        }
    }

    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().toHexLower()
    }

    private fun ByteArray.toHexLower(): String = joinToString("") { "%02x".format(it) }

    companion object {
        const val USER_RCC_DIR_PATH = "/sdcard/BYDMax/cluster_rcc"
        const val BACKUP_ROOT_DIR_PATH = "/sdcard/BYDMax/cluster_rcc_backups"
        const val BUNDLED_ASSETS_PREFIX = "assets/cluster_rcc/"
        const val DEFAULT_BYDMAX_RCC_NAME = "Di3F_DynastyOceanTranslate_V0001_Translate_BYDMax07.rcc"
        const val QUERY_TIMEOUT_MS = 4_000L
        const val INSTALL_TIMEOUT_MS = 12_000L
        private val QRES_MAGIC = byteArrayOf(0x71, 0x72, 0x65, 0x73) // "qres"

        fun defaultApkPathFromClasspath(): String? {
            val cp = System.getProperty("java.class.path") ?: return null
            return cp.split(File.pathSeparatorChar)
                .map { it.trim() }
                .firstOrNull { it.endsWith(".apk", ignoreCase = true) && File(it).isFile }
        }
    }
}
