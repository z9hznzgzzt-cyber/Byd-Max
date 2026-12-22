package com.bydmax.app.cluster.lab

import java.io.File

/**
 * Comparador determinístico **Snapshot A vs. Snapshot B** para a Fase 1 do Laboratório do Cluster:
 * - Arquivos adicionados, removidos ou modificados (tamanho ou SHA-256) em `/sdcard/.cluster/` e `/cluster/`
 * - Mudanças de status de diretório (`EXISTS_FILES`, `EXISTS_EMPTY`, `MISSING`, `PERMISSION_DENIED`)
 * - Diferenças em props do sistema e `INSTRUMENT_NAVI_TYPE`
 * - Diferenças campo a campo em `ClusterToPadRes` (`1001/0..4`)
 * - Diferenças em displays (`fission_*` / `FLAG_PRESENTATION`) e pilha de janelas do cluster
 */
object ClusterLabDiffEngine {

    fun diff(
        snapshotA: ClusterLabSnapshot,
        snapshotB: ClusterLabSnapshot,
        nowMs: Long = System.currentTimeMillis(),
    ): SnapshotDiffReport {
        val propDiffs = diffEnv(snapshotA.env, snapshotB.env)
        val naviDiff = diffNaviType(snapshotA.instrumentNaviType, snapshotB.instrumentNaviType)
        val displayDiffs = diffDisplays(snapshotA.displays, snapshotB.displays)
        val windowDiffs = diffWindows(snapshotA.clusterWindows, snapshotB.clusterWindows)
        val (dirDiffs, fileDiffs) = diffInventories(snapshotA.inventories, snapshotB.inventories)
        val ch8Diffs = diffChannel8(snapshotA.channel8Queries, snapshotB.channel8Queries)

        return SnapshotDiffReport(
            snapshotAId = snapshotA.id,
            snapshotALabel = snapshotA.label,
            snapshotBId = snapshotB.id,
            snapshotBLabel = snapshotB.label,
            generatedAtMs = nowMs,
            propDiffs = propDiffs,
            naviTypeDiff = naviDiff,
            displayDiffs = displayDiffs,
            windowDiffs = windowDiffs,
            dirStatusDiffs = dirDiffs,
            fileDiffs = fileDiffs,
            channel8Diffs = ch8Diffs,
        )
    }

    fun exportDiffToDir(
        report: SnapshotDiffReport,
        storageDir: File = File(ClusterLabPaths.LAB_STORAGE_DIR),
    ): File {
        if (!storageDir.exists()) storageDir.mkdirs()
        val fileName = "diff_${ClusterLabPaths.formatTimestampFolder(report.generatedAtMs)}.json"
        val outFile = File(storageDir, fileName)
        outFile.writeText(report.toJson(pretty = true), Charsets.UTF_8)
        return outFile
    }

    private fun diffEnv(a: SystemEnvInfo, b: SystemEnvInfo): List<FieldDiff> {
        val diffs = mutableListOf<FieldDiff>()
        fun cmp(name: String, va: String, vb: String) {
            if (va != vb) diffs.add(FieldDiff(name, va, vb))
        }
        cmp("apps.setting.product.inswver", a.inswver, b.inswver)
        cmp("ro.build.system.fission_single_os", a.fissionSingleOs, b.fissionSingleOs)
        cmp("expectedClusterPath", a.expectedClusterPath, b.expectedClusterPath)
        cmp("ro.product.model", a.deviceModel, b.deviceModel)
        cmp("ro.build.display.id", a.buildDisplay, b.buildDisplay)

        val allExtraKeys = (a.extraProps.keys + b.extraProps.keys).toSortedSet()
        for (k in allExtraKeys) {
            val va = a.extraProps[k].orEmpty()
            val vb = b.extraProps[k].orEmpty()
            if (va != vb) diffs.add(FieldDiff(k, va, vb))
        }
        val allCheckKeys = (a.serviceChecks.keys + b.serviceChecks.keys).toSortedSet()
        for (k in allCheckKeys) {
            val va = a.serviceChecks[k].orEmpty()
            val vb = b.serviceChecks[k].orEmpty()
            if (va != vb) diffs.add(FieldDiff(k, va, vb))
        }
        cmp(
            "autoContainerMarkers",
            a.autoContainerMarkers.joinToString(", "),
            b.autoContainerMarkers.joinToString(", "),
        )
        return diffs
    }

    private fun diffNaviType(a: InstrumentNaviTypeInfo, b: InstrumentNaviTypeInfo): FieldDiff? {
        val sa = if (a.available) "${a.label} (raw=${a.rawValue})" else "Indisponível (${a.detail})"
        val sb = if (b.available) "${b.label} (raw=${b.rawValue})" else "Indisponível (${b.detail})"
        if (a.available == b.available && a.rawValue == b.rawValue && a.label == b.label) return null
        return FieldDiff("INSTRUMENT_NAVI_TYPE (1007/0x40C03032)", sa, sb)
    }

    private fun diffDisplays(
        a: List<DisplaySummaryEntry>,
        b: List<DisplaySummaryEntry>,
    ): List<String> {
        val diffs = mutableListOf<String>()
        val mapA = a.associateBy { it.displayId }
        val mapB = b.associateBy { it.displayId }
        val allIds = (mapA.keys + mapB.keys).toSortedSet()
        for (id in allIds) {
            val da = mapA[id]
            val db = mapB[id]
            when {
                da == null && db != null -> diffs.add("+ ADICIONADO: ${db.summary()}")
                da != null && db == null -> diffs.add("- REMOVIDO: ${da.summary()}")
                da != null && db != null && (
                    da.name != db.name ||
                        da.width != db.width ||
                        da.height != db.height ||
                        da.dpi != db.dpi ||
                        da.flags != db.flags ||
                        da.owner != db.owner
                    ) -> diffs.add("~ ALTERADO ID $id: [${da.summary()}] -> [${db.summary()}]")
            }
        }
        return diffs
    }

    private fun diffWindows(
        a: List<WindowStackEntry>,
        b: List<WindowStackEntry>,
    ): List<String> {
        val diffs = mutableListOf<String>()
        val sigA = a.map { it.signature() }.toSet()
        val sigB = b.map { it.signature() }.toSet()
        for (added in (sigB - sigA).sorted()) {
            diffs.add("+ JANELA: $added")
        }
        for (removed in (sigA - sigB).sorted()) {
            diffs.add("- JANELA: $removed")
        }
        return diffs
    }

    private fun diffInventories(
        invA: List<LabRootInventory>,
        invB: List<LabRootInventory>,
    ): Pair<List<FieldDiff>, List<FileDiffEntry>> {
        val dirDiffs = mutableListOf<FieldDiff>()
        val fileDiffs = mutableListOf<FileDiffEntry>()

        val mapA = invA.associateBy { it.rootPath }
        val mapB = invB.associateBy { it.rootPath }
        val allRoots = (mapA.keys + mapB.keys).toSortedSet()

        for (rootPath in allRoots) {
            val ra = mapA[rootPath]
            val rb = mapB[rootPath]
            val statusA = ra?.rootStatus?.name ?: "AUSENTE_NO_SNAP"
            val statusB = rb?.rootStatus?.name ?: "AUSENTE_NO_SNAP"
            if (statusA != statusB) {
                dirDiffs.add(FieldDiff("$rootPath (raiz)", statusA, statusB))
            }

            val subA = ra?.subfolders?.associateBy { it.name }.orEmpty()
            val subB = rb?.subfolders?.associateBy { it.name }.orEmpty()
            for (subName in (subA.keys + subB.keys).toSortedSet()) {
                val sa = subA[subName]?.status?.name ?: "AUSENTE"
                val sb = subB[subName]?.status?.name ?: "AUSENTE"
                if (sa != sb) {
                    dirDiffs.add(FieldDiff("$rootPath/$subName", sa, sb))
                }
            }

            val filesA = ra?.files?.associateBy { it.relativePath }.orEmpty()
            val filesB = rb?.files?.associateBy { it.relativePath }.orEmpty()
            for (rel in (filesA.keys + filesB.keys).toSortedSet()) {
                val fa = filesA[rel]
                val fb = filesB[rel]
                when {
                    fa == null && fb != null -> fileDiffs.add(
                        FileDiffEntry(
                            rootPath = rootPath,
                            relativePath = rel,
                            changeType = FileChangeType.ADDED,
                            sizeB = fb.sizeBytes,
                            sha256B = fb.sha256,
                        ),
                    )
                    fa != null && fb == null -> fileDiffs.add(
                        FileDiffEntry(
                            rootPath = rootPath,
                            relativePath = rel,
                            changeType = FileChangeType.REMOVED,
                            sizeA = fa.sizeBytes,
                            sha256A = fa.sha256,
                        ),
                    )
                    fa != null && fb != null && (fa.sizeBytes != fb.sizeBytes || fa.sha256 != fb.sha256) -> fileDiffs.add(
                        FileDiffEntry(
                            rootPath = rootPath,
                            relativePath = rel,
                            changeType = FileChangeType.MODIFIED,
                            sizeA = fa.sizeBytes,
                            sizeB = fb.sizeBytes,
                            sha256A = fa.sha256,
                            sha256B = fb.sha256,
                        ),
                    )
                }
            }
        }
        return dirDiffs to fileDiffs
    }

    private fun diffChannel8(
        qA: List<Channel8QueryResult>,
        qB: List<Channel8QueryResult>,
    ): List<Channel8FieldDiff> {
        val diffs = mutableListOf<Channel8FieldDiff>()
        val mapA = qA.associateBy { it.subId }
        val mapB = qB.associateBy { it.subId }
        val allSubs = (mapA.keys + mapB.keys).toSortedSet()

        for (subId in allSubs) {
            val a = mapA[subId]
            val b = mapB[subId]
            val subName = b?.subIdName ?: a?.subIdName ?: ClusterToPadResCodec.subIdLabel(subId)

            fun cmp(field: String, va: String?, vb: String?) {
                val na = va ?: "null"
                val nb = vb ?: "null"
                if (na != nb) {
                    diffs.add(Channel8FieldDiff(subId, subName, field, na, nb))
                }
            }

            cmp("responded", a?.responded?.toString(), b?.responded?.toString())
            val ra = a?.response
            val rb = b?.response
            if (ra != null || rb != null) {
                cmp("cmdId", ra?.cmdId?.toString(), rb?.cmdId?.toString())
                cmp("intParam1", ra?.intParam1?.toString(), rb?.intParam1?.toString())
                cmp("intParam2", ra?.intParam2?.toString(), rb?.intParam2?.toString())
                cmp("intParam3", ra?.intParam3?.toString(), rb?.intParam3?.toString())
                cmp("intParam4", ra?.intParam4?.toString(), rb?.intParam4?.toString())
                cmp("intParam5", ra?.intParam5?.toString(), rb?.intParam5?.toString())
                cmp("strParam1", ra?.strParam1, rb?.strParam1)
                cmp("strParam2", ra?.strParam2, rb?.strParam2)
                cmp("strParam3", ra?.strParam3, rb?.strParam3)
                cmp("strParam4", ra?.strParam4, rb?.strParam4)
                cmp("strParam5", ra?.strParam5, rb?.strParam5)
                cmp("arrayParamSize", ra?.arrayParamSize?.toString(), rb?.arrayParamSize?.toString())
                cmp("arrayParamPreviewHex", ra?.arrayParamPreviewHex, rb?.arrayParamPreviewHex)
            }
        }
        return diffs
    }
}
