package com.bydmax.app.cluster.lab

import com.bydmax.app.cluster.lab.LabJson.arr
import com.bydmax.app.cluster.lab.LabJson.bool
import com.bydmax.app.cluster.lab.LabJson.int
import com.bydmax.app.cluster.lab.LabJson.long
import com.bydmax.app.cluster.lab.LabJson.str
import com.bydmax.app.cluster.lab.LabJson.strOrEmpty
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest

data class BackupManifestFileEntry(
    val rootKey: String, // sdcard_cluster | root_cluster
    val sourceRoot: String,
    val relativePath: String,
    val backupRelativePath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val sha256: String,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "rootKey" to rootKey,
        "sourceRoot" to sourceRoot,
        "relativePath" to relativePath,
        "backupRelativePath" to backupRelativePath,
        "sizeBytes" to sizeBytes,
        "lastModifiedMs" to lastModifiedMs,
        "sha256" to sha256,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): BackupManifestFileEntry? {
            val sha = map.str("sha256") ?: return null
            val rel = map.str("relativePath") ?: return null
            val backupRel = map.str("backupRelativePath") ?: return null
            return BackupManifestFileEntry(
                rootKey = map.strOrEmpty("rootKey"),
                sourceRoot = map.strOrEmpty("sourceRoot"),
                relativePath = rel,
                backupRelativePath = backupRel,
                sizeBytes = map.long("sizeBytes") ?: 0L,
                lastModifiedMs = map.long("lastModifiedMs") ?: 0L,
                sha256 = sha,
            )
        }
    }
}

data class BackupManifest(
    val backupId: String,
    val backupDirPath: String,
    val createdAtMs: Long,
    val createdAtIso: String,
    val totalFiles: Int,
    val totalBytes: Long,
    val verifiedAfterCopy: Boolean,
    val rootStatuses: Map<String, String> = emptyMap(),
    val files: List<BackupManifestFileEntry> = emptyList(),
    val notes: String = "",
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "schemaVersion" to 1,
        "backupId" to backupId,
        "backupDirPath" to backupDirPath,
        "createdAtMs" to createdAtMs,
        "createdAtIso" to createdAtIso,
        "totalFiles" to totalFiles,
        "totalBytes" to totalBytes,
        "verifiedAfterCopy" to verifiedAfterCopy,
        "rootStatuses" to rootStatuses,
        "files" to files.map { it.toMap() },
        "notes" to notes,
    )

    fun toJson(pretty: Boolean = true): String =
        if (pretty) LabJson.encodePretty(toMap()) else LabJson.encode(toMap())

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromMap(map: Map<String, Any?>): BackupManifest? {
            val id = map.str("backupId") ?: return null
            val statuses = LinkedHashMap<String, String>()
            (map["rootStatuses"] as? Map<String, Any?>)?.forEach { (k, v) ->
                if (v != null) statuses[k] = v.toString()
            }
            val files = map.arr("files")
                ?.mapNotNull { (it as? Map<String, Any?>)?.let(BackupManifestFileEntry::fromMap) }
                ?: emptyList()
            return BackupManifest(
                backupId = id,
                backupDirPath = map.strOrEmpty("backupDirPath"),
                createdAtMs = map.long("createdAtMs") ?: 0L,
                createdAtIso = map.strOrEmpty("createdAtIso"),
                totalFiles = map.int("totalFiles") ?: files.size,
                totalBytes = map.long("totalBytes") ?: files.sumOf { it.sizeBytes },
                verifiedAfterCopy = map.bool("verifiedAfterCopy") ?: false,
                rootStatuses = statuses,
                files = files,
                notes = map.strOrEmpty("notes"),
            )
        }

        fun fromJson(json: String): BackupManifest? = LabJson.parseObject(json)?.let(::fromMap)
    }
}

data class BackupVerifyResult(
    val ok: Boolean,
    val backupId: String,
    val totalFiles: Int,
    val verifiedFiles: Int,
    val missingFiles: List<String> = emptyList(),
    val corruptedFiles: List<String> = emptyList(),
    val detail: String = "",
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "ok" to ok,
        "backupId" to backupId,
        "totalFiles" to totalFiles,
        "verifiedFiles" to verifiedFiles,
        "missingFiles" to missingFiles,
        "corruptedFiles" to corruptedFiles,
        "detail" to detail,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): BackupVerifyResult = BackupVerifyResult(
            ok = map.bool("ok") ?: false,
            backupId = map.strOrEmpty("backupId"),
            totalFiles = map.int("totalFiles") ?: 0,
            verifiedFiles = map.int("verifiedFiles") ?: 0,
            missingFiles = map.arr("missingFiles")?.mapNotNull { it as? String } ?: emptyList(),
            corruptedFiles = map.arr("corruptedFiles")?.mapNotNull { it as? String } ?: emptyList(),
            detail = map.strOrEmpty("detail"),
        )
    }
}

data class BackupRestoreResult(
    val ok: Boolean,
    val backupId: String,
    val preVerifyOk: Boolean,
    val restoredFiles: Int,
    val postVerifiedFiles: Int,
    val failedFiles: List<String> = emptyList(),
    val detail: String = "",
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "ok" to ok,
        "backupId" to backupId,
        "preVerifyOk" to preVerifyOk,
        "restoredFiles" to restoredFiles,
        "postVerifiedFiles" to postVerifiedFiles,
        "failedFiles" to failedFiles,
        "detail" to detail,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): BackupRestoreResult = BackupRestoreResult(
            ok = map.bool("ok") ?: false,
            backupId = map.strOrEmpty("backupId"),
            preVerifyOk = map.bool("preVerifyOk") ?: false,
            restoredFiles = map.int("restoredFiles") ?: 0,
            postVerifiedFiles = map.int("postVerifiedFiles") ?: 0,
            failedFiles = map.arr("failedFiles")?.mapNotNull { it as? String } ?: emptyList(),
            detail = map.strOrEmpty("detail"),
        )
    }
}

/**
 * Gerenciador de Backup 1-Clique + Manifesto SHA-256 + Restauração Manual Validada (daemon `uid 2000`):
 * - Copia todo o conteúdo existente de `/sdcard/.cluster/` e `/cluster/` para
 *   `/sdcard/BYDMax/cluster_backup/<yyyyMMdd_HHmmss>/` sem jamais alterar ou apagar a origem.
 * - Valida SHA-256 pós-cópia no backup e pré/pós-cópia na restauração manual.
 */
class ClusterLabBackupManager(
    private val backupRootDir: File = File(ClusterLabPaths.BACKUP_ROOT_DIR),
    private val sdcardClusterDir: File = File(ClusterLabPaths.CLUSTER_ROOT_SDCARD),
    private val systemClusterDir: File = File(ClusterLabPaths.CLUSTER_ROOT_SYSTEM),
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()

    fun createOneClickBackup(onProgress: () -> Unit = {}): Pair<Boolean, BackupManifest?> = synchronized(lock) {
        val now = clockMs()
        val backupId = resolveUniqueBackupId(ClusterLabPaths.formatTimestampFolder(now))
        val targetDir = File(backupRootDir, backupId)
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            return false to null
        }

        val sources = listOf(
            ROOT_KEY_SDCARD to sdcardClusterDir,
            ROOT_KEY_SYSTEM to systemClusterDir,
        )
        val rootStatuses = LinkedHashMap<String, String>()
        val entries = mutableListOf<BackupManifestFileEntry>()
        val failures = mutableListOf<String>()

        for ((rootKey, srcRoot) in sources) {
            val status = inspectRootStatus(srcRoot)
            rootStatuses[srcRoot.path.replace('\\', '/')] = status.name
            if (status != LabDirStatus.EXISTS_FILES) continue

            val files = collectRegularFiles(srcRoot)
            val srcPrefix = srcRoot.absolutePath.trimEnd('/', '\\')
            for (srcFile in files) {
                onProgress()
                val rel = srcFile.absolutePath.removePrefix(srcPrefix).trimStart('/', '\\').replace('\\', '/')
                val backupRel = "$rootKey/$rel"
                val destFile = File(targetDir, backupRel)
                val copyResult = copyAndVerifySha256(srcFile, destFile)
                if (copyResult == null) {
                    failures.add("$rootKey/$rel")
                } else {
                    entries.add(
                        BackupManifestFileEntry(
                            rootKey = rootKey,
                            sourceRoot = srcRoot.path.replace('\\', '/'),
                            relativePath = rel,
                            backupRelativePath = backupRel,
                            sizeBytes = copyResult.second,
                            lastModifiedMs = srcFile.lastModified(),
                            sha256 = copyResult.first,
                        ),
                    )
                }
            }
        }

        val manifest = BackupManifest(
            backupId = backupId,
            backupDirPath = targetDir.absolutePath,
            createdAtMs = now,
            createdAtIso = ClusterLabPaths.formatIsoTimestamp(now),
            totalFiles = entries.size,
            totalBytes = entries.sumOf { it.sizeBytes },
            verifiedAfterCopy = failures.isEmpty(),
            rootStatuses = rootStatuses,
            files = entries.sortedBy { it.backupRelativePath },
            notes = if (failures.isEmpty()) {
                if (entries.isEmpty()) "Backup concluído (diretórios de origem vazios ou ausentes)"
                else "Backup concluído e verificado via SHA-256"
            } else {
                "Falha ao copiar/verificar: ${failures.joinToString(", ")}"
            },
        )

        val manifestFile = File(targetDir, MANIFEST_FILENAME)
        manifestFile.writeText(manifest.toJson(pretty = true), StandardCharsets.UTF_8)
        manifest.verifiedAfterCopy to manifest
    }

    /** Backup automático específico de `/sdcard/.cluster/translate` com verificação SHA-256 pós-cópia (Fase 2). */
    fun createTranslateBackup(onProgress: () -> Unit = {}): Pair<Boolean, BackupManifest?> = synchronized(lock) {
        val now = clockMs()
        val backupId = resolveUniqueBackupId("${ClusterLabPaths.formatTimestampFolder(now)}_translate")
        val targetDir = File(backupRootDir, backupId)
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            return false to null
        }

        val translateSrc = File(sdcardClusterDir, "translate")
        val status = inspectRootStatus(translateSrc)
        val rootStatuses = linkedMapOf(translateSrc.path.replace('\\', '/') to status.name)
        val entries = mutableListOf<BackupManifestFileEntry>()
        val failures = mutableListOf<String>()

        if (status == LabDirStatus.EXISTS_FILES) {
            val files = collectRegularFiles(translateSrc)
            val srcPrefix = sdcardClusterDir.absolutePath.trimEnd('/', '\\')
            for (srcFile in files) {
                onProgress()
                val rel = srcFile.absolutePath.removePrefix(srcPrefix).trimStart('/', '\\').replace('\\', '/')
                val backupRel = "$ROOT_KEY_SDCARD/$rel"
                val destFile = File(targetDir, backupRel)
                val copyResult = copyAndVerifySha256(srcFile, destFile)
                if (copyResult == null) {
                    failures.add(backupRel)
                } else {
                    entries.add(
                        BackupManifestFileEntry(
                            rootKey = ROOT_KEY_SDCARD,
                            sourceRoot = sdcardClusterDir.path.replace('\\', '/'),
                            relativePath = rel,
                            backupRelativePath = backupRel,
                            sizeBytes = copyResult.second,
                            lastModifiedMs = srcFile.lastModified(),
                            sha256 = copyResult.first,
                        ),
                    )
                }
            }
        }

        val manifest = BackupManifest(
            backupId = backupId,
            backupDirPath = targetDir.absolutePath,
            createdAtMs = now,
            createdAtIso = ClusterLabPaths.formatIsoTimestamp(now),
            totalFiles = entries.size,
            totalBytes = entries.sumOf { it.sizeBytes },
            verifiedAfterCopy = failures.isEmpty(),
            rootStatuses = rootStatuses,
            files = entries.sortedBy { it.backupRelativePath },
            notes = if (failures.isEmpty()) {
                if (entries.isEmpty()) "Backup translate/ concluído (vazio ou ausente)"
                else "Backup translate/ concluído e verificado via SHA-256"
            } else {
                "Falha no backup translate/: ${failures.joinToString(", ")}"
            },
        )
        File(targetDir, MANIFEST_FILENAME).writeText(manifest.toJson(pretty = true), StandardCharsets.UTF_8)
        manifest.verifiedAfterCopy to manifest
    }

    fun listBackups(): List<BackupManifest> = synchronized(lock) {
        if (!backupRootDir.exists() || !backupRootDir.isDirectory) return emptyList()
        val dirs = backupRootDir.listFiles()?.filter { it.isDirectory } ?: return emptyList()
        dirs.mapNotNull { dir ->
            val manifestFile = File(dir, MANIFEST_FILENAME)
            if (!manifestFile.exists()) return@mapNotNull null
            runCatching { BackupManifest.fromJson(manifestFile.readText(StandardCharsets.UTF_8)) }.getOrNull()
        }.sortedByDescending { it.createdAtMs }
    }

    fun verifyBackup(backupId: String): BackupVerifyResult = synchronized(lock) {
        val backupDir = resolveSafeBackupDir(backupId)
            ?: return BackupVerifyResult(false, backupId, 0, 0, detail = "ID de backup inválido")
        val manifestFile = File(backupDir, MANIFEST_FILENAME)
        if (!manifestFile.exists()) {
            return BackupVerifyResult(false, backupId, 0, 0, detail = "manifest.json ausente em $backupId")
        }
        val manifest = BackupManifest.fromJson(manifestFile.readText(StandardCharsets.UTF_8))
            ?: return BackupVerifyResult(false, backupId, 0, 0, detail = "manifest.json corrompido")

        val missing = mutableListOf<String>()
        val corrupted = mutableListOf<String>()
        var verified = 0

        for (entry in manifest.files) {
            val file = safeResolveChild(backupDir, entry.backupRelativePath)
            if (file == null || !file.exists() || !file.isFile) {
                missing.add(entry.backupRelativePath)
                continue
            }
            val actualHash = ClusterLabPaths.computeSha256(file, Long.MAX_VALUE)
            if (actualHash.sha256 != null && actualHash.sha256.equals(entry.sha256, ignoreCase = true) &&
                file.length() == entry.sizeBytes
            ) {
                verified++
            } else {
                corrupted.add(entry.backupRelativePath)
            }
        }

        val ok = missing.isEmpty() && corrupted.isEmpty()
        BackupVerifyResult(
            ok = ok,
            backupId = backupId,
            totalFiles = manifest.files.size,
            verifiedFiles = verified,
            missingFiles = missing,
            corruptedFiles = corrupted,
            detail = if (ok) "Integridade SHA-256 confirmada ($verified/${manifest.files.size} arquivos)"
            else "Falha SHA-256: ausentes=${missing.size}, corrompidos=${corrupted.size}",
        )
    }

    /**
     * Restauração manual:
     * 1. Valida SHA-256 de TODOS os arquivos do backup ANTES de tocar qualquer destino.
     * 2. Copia cada arquivo de volta ao root original e re-valida SHA-256 pós-cópia.
     */
    fun restoreBackup(backupId: String, onProgress: () -> Unit = {}): BackupRestoreResult = synchronized(lock) {
        val preVerify = verifyBackup(backupId)
        if (!preVerify.ok) {
            return BackupRestoreResult(
                ok = false,
                backupId = backupId,
                preVerifyOk = false,
                restoredFiles = 0,
                postVerifiedFiles = 0,
                failedFiles = preVerify.missingFiles + preVerify.corruptedFiles,
                detail = "Restauração abortada na pré-validação SHA-256: ${preVerify.detail}",
            )
        }

        val backupDir = resolveSafeBackupDir(backupId)!!
        val manifest = BackupManifest.fromJson(File(backupDir, MANIFEST_FILENAME).readText(StandardCharsets.UTF_8))!!
        var restored = 0
        var postVerified = 0
        val failed = mutableListOf<String>()

        for (entry in manifest.files) {
            onProgress()
            val src = safeResolveChild(backupDir, entry.backupRelativePath)
            val destRoot = when (entry.rootKey) {
                ROOT_KEY_SDCARD -> sdcardClusterDir
                ROOT_KEY_SYSTEM -> systemClusterDir
                else -> null
            }
            val dest = if (destRoot != null) safeResolveChild(destRoot, entry.relativePath) else null
            if (src == null || dest == null) {
                failed.add(entry.backupRelativePath)
                continue
            }
            val copied = copyAndVerifySha256(src, dest, expectedSha256 = entry.sha256)
            if (copied != null) {
                restored++
                postVerified++
            } else {
                failed.add(entry.backupRelativePath)
            }
        }

        val ok = failed.isEmpty()
        BackupRestoreResult(
            ok = ok,
            backupId = backupId,
            preVerifyOk = true,
            restoredFiles = restored,
            postVerifiedFiles = postVerified,
            failedFiles = failed,
            detail = if (ok) "Restaurado e verificado SHA-256 pós-cópia ($postVerified/${manifest.files.size} arquivos)"
            else "Falha ao restaurar/verificar ${failed.size} arquivo(s): ${failed.joinToString(", ")}",
        )
    }

    private fun resolveUniqueBackupId(base: String): String {
        if (!File(backupRootDir, base).exists()) return base
        var idx = 1
        while (File(backupRootDir, "${base}_$idx").exists()) idx++
        return "${base}_$idx"
    }

    private fun resolveSafeBackupDir(backupId: String): File? {
        if (backupId.isBlank() || backupId.contains("..") || backupId.contains('/') || backupId.contains('\\')) {
            return null
        }
        return File(backupRootDir, backupId)
    }

    private fun safeResolveChild(baseDir: File, relativePath: String): File? {
        if (relativePath.isBlank() || relativePath.contains("..")) return null
        val target = File(baseDir, relativePath)
        val baseCanon = runCatching { baseDir.canonicalPath }.getOrDefault(baseDir.absolutePath)
        val targetCanon = runCatching { target.canonicalPath }.getOrDefault(target.absolutePath)
        if (!targetCanon.startsWith(baseCanon)) return null
        return target
    }

    private fun inspectRootStatus(root: File): LabDirStatus {
        return try {
            if (!root.exists() || !root.isDirectory) return LabDirStatus.MISSING
            if (!root.canRead()) return LabDirStatus.PERMISSION_DENIED
            val list = root.listFiles() ?: return LabDirStatus.PERMISSION_DENIED
            if (list.isEmpty()) LabDirStatus.EXISTS_EMPTY else LabDirStatus.EXISTS_FILES
        } catch (_: Throwable) {
            LabDirStatus.PERMISSION_DENIED
        }
    }

    private fun collectRegularFiles(root: File): List<File> {
        val result = mutableListOf<File>()
        fun walk(dir: File, depth: Int) {
            if (depth > 16) return
            val list = try { dir.listFiles() } catch (_: Throwable) { null } ?: return
            for (f in list) {
                val isSym = try { Files.isSymbolicLink(f.toPath()) } catch (_: Throwable) { false }
                if (isSym) continue
                if (f.isDirectory) walk(f, depth + 1)
                else if (f.isFile) result.add(f)
            }
        }
        walk(root, 0)
        return result
    }

    /**
     * Copia [src] para [dest] calculando SHA-256 na leitura e re-lendo [dest] após escrita
     * para garantir integridade 100%. Nunca modifica [src].
     */
    private fun copyAndVerifySha256(
        src: File,
        dest: File,
        expectedSha256: String? = null,
    ): Pair<String, Long>? {
        return try {
            dest.parentFile?.let { parent ->
                if (!parent.exists() && !parent.mkdirs()) return null
            }
            val srcDigest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            val buf = ByteArray(16 * 1024)
            FileInputStream(src).use { input ->
                FileOutputStream(dest).use { output ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        srcDigest.update(buf, 0, read)
                        output.write(buf, 0, read)
                        totalBytes += read
                    }
                    output.fd.sync()
                }
            }
            val srcHex = srcDigest.digest().joinToString("") { "%02x".format(it) }
            if (expectedSha256 != null && !srcHex.equals(expectedSha256, ignoreCase = true)) {
                return null
            }
            val verifyDest = ClusterLabPaths.computeSha256(dest, Long.MAX_VALUE)
            if (verifyDest.sha256 == null || !verifyDest.sha256.equals(srcHex, ignoreCase = true)) {
                return null
            }
            srcHex to totalBytes
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val MANIFEST_FILENAME = "manifest.json"
        const val ROOT_KEY_SDCARD = "sdcard_cluster"
        const val ROOT_KEY_SYSTEM = "root_cluster"
    }
}
