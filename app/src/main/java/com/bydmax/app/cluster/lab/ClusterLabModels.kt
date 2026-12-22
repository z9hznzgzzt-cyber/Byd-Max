package com.bydmax.app.cluster.lab

import com.bydmax.app.cluster.SecondaryDisplayInfo
import com.bydmax.app.cluster.lab.LabJson.arr
import com.bydmax.app.cluster.lab.LabJson.bool
import com.bydmax.app.cluster.lab.LabJson.int
import com.bydmax.app.cluster.lab.LabJson.long
import com.bydmax.app.cluster.lab.LabJson.obj
import com.bydmax.app.cluster.lab.LabJson.str
import com.bydmax.app.cluster.lab.LabJson.strOrEmpty

/** Informações de ambiente do sistema e caminho esperado de cluster (`Di3.0/4.0` vs `Di5.0/6.0`). */
data class SystemEnvInfo(
    val inswver: String = "",
    val fissionSingleOs: String = "",
    val expectedClusterPath: String = "DESCONHECIDO",
    val expectedPathReason: String = "",
    val deviceModel: String = "",
    val buildDisplay: String = "",
    val extraProps: Map<String, String> = emptyMap(),
    val serviceChecks: Map<String, String> = emptyMap(),
    val autoContainerMarkers: List<String> = emptyList(),
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "inswver" to inswver,
        "fissionSingleOs" to fissionSingleOs,
        "expectedClusterPath" to expectedClusterPath,
        "expectedPathReason" to expectedPathReason,
        "deviceModel" to deviceModel,
        "buildDisplay" to buildDisplay,
        "extraProps" to extraProps,
        "serviceChecks" to serviceChecks,
        "autoContainerMarkers" to autoContainerMarkers,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): SystemEnvInfo {
            val extra = LinkedHashMap<String, String>()
            map.obj("extraProps")?.forEach { (k, v) -> if (v != null) extra[k] = v.toString() }
            val checks = LinkedHashMap<String, String>()
            map.obj("serviceChecks")?.forEach { (k, v) -> if (v != null) checks[k] = v.toString() }
            val markers = map.arr("autoContainerMarkers")?.mapNotNull { it as? String } ?: emptyList()
            return SystemEnvInfo(
                inswver = map.strOrEmpty("inswver"),
                fissionSingleOs = map.strOrEmpty("fissionSingleOs"),
                expectedClusterPath = map.str("expectedClusterPath") ?: "DESCONHECIDO",
                expectedPathReason = map.strOrEmpty("expectedPathReason"),
                deviceModel = map.strOrEmpty("deviceModel"),
                buildDisplay = map.strOrEmpty("buildDisplay"),
                extraProps = extra,
                serviceChecks = checks,
                autoContainerMarkers = markers,
            )
        }
    }
}

/** Leitura somente-leitura de `INSTRUMENT_NAVI_TYPE` (device 1007, feature 0x40C03032 / 1086337074). */
data class InstrumentNaviTypeInfo(
    val available: Boolean,
    val deviceId: Int = DEVICE_INSTRUMENT,
    val featureId: Int = FEATURE_INSTRUMENT_NAVI_TYPE,
    val rawValue: Int? = null,
    val label: String = "Indisponível",
    val methodUsed: String = "none",
    val detail: String = "",
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "available" to available,
        "deviceId" to deviceId,
        "featureId" to featureId,
        "featureHex" to "0x${featureId.toString(16).uppercase()}",
        "rawValue" to rawValue,
        "label" to label,
        "methodUsed" to methodUsed,
        "detail" to detail,
    )

    companion object {
        const val DEVICE_INSTRUMENT = 1007
        const val FEATURE_INSTRUMENT_NAVI_TYPE = 0x40C03032 // 1086337074

        fun labelForValue(value: Int?): String = when (value) {
            null -> "Indisponível"
            1 -> "1 = Off"
            2 -> "2 = Turn on by navi"
            3 -> "3 = Small"
            4 -> "4 = Full"
            else -> "$value = Desconhecido"
        }

        fun unavailable(detail: String, methodUsed: String = "none"): InstrumentNaviTypeInfo =
            InstrumentNaviTypeInfo(
                available = false,
                rawValue = null,
                label = "Indisponível",
                methodUsed = methodUsed,
                detail = detail,
            )

        fun fromMap(map: Map<String, Any?>): InstrumentNaviTypeInfo = InstrumentNaviTypeInfo(
            available = map.bool("available") ?: false,
            deviceId = map.int("deviceId") ?: DEVICE_INSTRUMENT,
            featureId = map.int("featureId") ?: FEATURE_INSTRUMENT_NAVI_TYPE,
            rawValue = map.int("rawValue"),
            label = map.str("label") ?: "Indisponível",
            methodUsed = map.str("methodUsed") ?: "none",
            detail = map.strOrEmpty("detail"),
        )
    }
}

/** Status explícito de diretório no inventário do cluster. */
enum class LabDirStatus {
    EXISTS_FILES,
    EXISTS_EMPTY,
    MISSING,
    PERMISSION_DENIED;

    companion object {
        fun fromName(raw: String?): LabDirStatus =
            entries.firstOrNull { it.name == raw } ?: MISSING
    }
}

data class LabSubfolderStatus(
    val name: String,
    val status: LabDirStatus,
    val fileCount: Int = 0,
    val totalBytes: Long = 0L,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "name" to name,
        "status" to status.name,
        "fileCount" to fileCount,
        "totalBytes" to totalBytes,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): LabSubfolderStatus = LabSubfolderStatus(
            name = map.strOrEmpty("name"),
            status = LabDirStatus.fromName(map.str("status")),
            fileCount = map.int("fileCount") ?: 0,
            totalBytes = map.long("totalBytes") ?: 0L,
        )
    }
}

data class LabFileEntry(
    val relativePath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val sha256: String? = null,
    val sha256Status: String = "OK",
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "relativePath" to relativePath,
        "sizeBytes" to sizeBytes,
        "lastModifiedMs" to lastModifiedMs,
        "sha256" to sha256,
        "sha256Status" to sha256Status,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): LabFileEntry = LabFileEntry(
            relativePath = map.strOrEmpty("relativePath"),
            sizeBytes = map.long("sizeBytes") ?: 0L,
            lastModifiedMs = map.long("lastModifiedMs") ?: 0L,
            sha256 = map.str("sha256"),
            sha256Status = map.str("sha256Status") ?: "OK",
        )
    }
}

data class LabRootInventory(
    val rootPath: String,
    val rootStatus: LabDirStatus,
    val subfolders: List<LabSubfolderStatus> = emptyList(),
    val files: List<LabFileEntry> = emptyList(),
    val error: String? = null,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "rootPath" to rootPath,
        "rootStatus" to rootStatus.name,
        "subfolders" to subfolders.map { it.toMap() },
        "files" to files.map { it.toMap() },
        "error" to error,
    )

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromMap(map: Map<String, Any?>): LabRootInventory = LabRootInventory(
            rootPath = map.strOrEmpty("rootPath"),
            rootStatus = LabDirStatus.fromName(map.str("rootStatus")),
            subfolders = map.arr("subfolders")
                ?.mapNotNull { (it as? Map<String, Any?>)?.let(LabSubfolderStatus::fromMap) }
                ?: emptyList(),
            files = map.arr("files")
                ?.mapNotNull { (it as? Map<String, Any?>)?.let(LabFileEntry::fromMap) }
                ?: emptyList(),
            error = map.str("error"),
        )
    }
}

data class Channel8QueryResult(
    val subId: Int,
    val subIdName: String,
    val sentOk: Boolean,
    val sendReturnCode: Int? = null,
    val sendDetail: String = "",
    val responded: Boolean = false,
    val timedOut: Boolean = false,
    val latencyMs: Long = 0L,
    val response: ClusterToPadRes? = null,
    val rawResponseHex: String? = null,
    val statusSummary: String = "",
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "subId" to subId,
        "subIdName" to subIdName,
        "sentOk" to sentOk,
        "sendReturnCode" to sendReturnCode,
        "sendDetail" to sendDetail,
        "responded" to responded,
        "timedOut" to timedOut,
        "latencyMs" to latencyMs,
        "response" to response?.toMap(),
        "rawResponseHex" to rawResponseHex,
        "statusSummary" to statusSummary,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): Channel8QueryResult = Channel8QueryResult(
            subId = map.int("subId") ?: 0,
            subIdName = map.str("subIdName") ?: ClusterToPadResCodec.subIdLabel(map.int("subId") ?: 0),
            sentOk = map.bool("sentOk") ?: false,
            sendReturnCode = map.int("sendReturnCode"),
            sendDetail = map.strOrEmpty("sendDetail"),
            responded = map.bool("responded") ?: false,
            timedOut = map.bool("timedOut") ?: false,
            latencyMs = map.long("latencyMs") ?: 0L,
            response = map.obj("response")?.let(ClusterToPadRes::fromMap),
            rawResponseHex = map.str("rawResponseHex"),
            statusSummary = map.strOrEmpty("statusSummary"),
        )
    }
}

data class DisplaySummaryEntry(
    val displayId: Int,
    val name: String,
    val width: Int? = null,
    val height: Int? = null,
    val dpi: Int? = null,
    val flags: String = "",
    val owner: String = "",
    val rawLine: String = "",
) {
    fun compactKey(): String = "displayId=$displayId ($name)"

    fun summary(): String =
        "ID $displayId · $name · ${width ?: "?"}x${height ?: "?"}@${dpi ?: "?"}dpi" +
            (if (owner.isNotBlank()) " · owner=$owner" else "") +
            (if (flags.isNotBlank()) " · flags=$flags" else "")

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "displayId" to displayId,
        "name" to name,
        "width" to width,
        "height" to height,
        "dpi" to dpi,
        "flags" to flags,
        "owner" to owner,
        "rawLine" to rawLine,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): DisplaySummaryEntry = DisplaySummaryEntry(
            displayId = map.int("displayId") ?: -1,
            name = map.strOrEmpty("name"),
            width = map.int("width"),
            height = map.int("height"),
            dpi = map.int("dpi"),
            flags = map.strOrEmpty("flags"),
            owner = map.strOrEmpty("owner"),
            rawLine = map.strOrEmpty("rawLine"),
        )
    }
}

data class WindowStackEntry(
    val displayId: Int,
    val windowName: String,
    val packageName: String = "",
    val layerType: String = "",
    val visible: Boolean = true,
    val rawLine: String = "",
) {
    fun signature(): String = "d$displayId|$windowName|$packageName|$layerType|vis=$visible"

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "displayId" to displayId,
        "windowName" to windowName,
        "packageName" to packageName,
        "layerType" to layerType,
        "visible" to visible,
        "rawLine" to rawLine,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): WindowStackEntry = WindowStackEntry(
            displayId = map.int("displayId") ?: -1,
            windowName = map.strOrEmpty("windowName"),
            packageName = map.strOrEmpty("packageName"),
            layerType = map.strOrEmpty("layerType"),
            visible = map.bool("visible") ?: true,
            rawLine = map.strOrEmpty("rawLine"),
        )
    }
}

/** Snapshot completo do estado do cluster capturado pela Fase 1 (salvo em JSON). */
data class ClusterLabSnapshot(
    val id: String,
    val label: String,
    val capturedAtMs: Long,
    val capturedAtIso: String,
    val env: SystemEnvInfo = SystemEnvInfo(),
    val detectedClusterDisplay: SecondaryDisplayInfo = SecondaryDisplayInfo.unavailable(),
    val instrumentNaviType: InstrumentNaviTypeInfo = InstrumentNaviTypeInfo.unavailable("Não sondado"),
    val displays: List<DisplaySummaryEntry> = emptyList(),
    val clusterWindows: List<WindowStackEntry> = emptyList(),
    val inventories: List<LabRootInventory> = emptyList(),
    val channel8Queries: List<Channel8QueryResult> = emptyList(),
    val passiveEvents: List<PassiveChannel8Event> = emptyList(),
    val savedPath: String? = null,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "schemaVersion" to 1,
        "phase" to "0.7.4-phase1-readonly",
        "id" to id,
        "label" to label,
        "capturedAtMs" to capturedAtMs,
        "capturedAtIso" to capturedAtIso,
        "env" to env.toMap(),
        "detectedClusterDisplay" to linkedMapOf(
            "available" to detectedClusterDisplay.available,
            "displayId" to detectedClusterDisplay.displayId,
            "name" to detectedClusterDisplay.name,
            "width" to detectedClusterDisplay.width,
            "height" to detectedClusterDisplay.height,
            "dpi" to detectedClusterDisplay.dpi,
            "detail" to detectedClusterDisplay.detail,
        ),
        "instrumentNaviType" to instrumentNaviType.toMap(),
        "displays" to displays.map { it.toMap() },
        "clusterWindows" to clusterWindows.map { it.toMap() },
        "inventories" to inventories.map { it.toMap() },
        "channel8Queries" to channel8Queries.map { it.toMap() },
        "passiveEvents" to passiveEvents.map { it.toMap() },
        "savedPath" to savedPath,
    )

    fun toJson(pretty: Boolean = true): String =
        if (pretty) LabJson.encodePretty(toMap()) else LabJson.encode(toMap())

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromMap(map: Map<String, Any?>): ClusterLabSnapshot? {
            val id = map.str("id") ?: return null
            val dispObj = map.obj("detectedClusterDisplay")
            val detected = if (dispObj != null) {
                SecondaryDisplayInfo(
                    available = dispObj.bool("available") ?: false,
                    displayId = dispObj.int("displayId"),
                    name = dispObj.str("name"),
                    width = dispObj.int("width"),
                    height = dispObj.int("height"),
                    dpi = dispObj.int("dpi"),
                    detail = dispObj.str("detail"),
                )
            } else {
                SecondaryDisplayInfo.unavailable()
            }
            return ClusterLabSnapshot(
                id = id,
                label = map.str("label") ?: id,
                capturedAtMs = map.long("capturedAtMs") ?: 0L,
                capturedAtIso = map.strOrEmpty("capturedAtIso"),
                env = map.obj("env")?.let(SystemEnvInfo::fromMap) ?: SystemEnvInfo(),
                detectedClusterDisplay = detected,
                instrumentNaviType = map.obj("instrumentNaviType")?.let(InstrumentNaviTypeInfo::fromMap)
                    ?: InstrumentNaviTypeInfo.unavailable("Ausente no JSON"),
                displays = map.arr("displays")
                    ?.mapNotNull { (it as? Map<String, Any?>)?.let(DisplaySummaryEntry::fromMap) }
                    ?: emptyList(),
                clusterWindows = map.arr("clusterWindows")
                    ?.mapNotNull { (it as? Map<String, Any?>)?.let(WindowStackEntry::fromMap) }
                    ?: emptyList(),
                inventories = map.arr("inventories")
                    ?.mapNotNull { (it as? Map<String, Any?>)?.let(LabRootInventory::fromMap) }
                    ?: emptyList(),
                channel8Queries = map.arr("channel8Queries")
                    ?.mapNotNull { (it as? Map<String, Any?>)?.let(Channel8QueryResult::fromMap) }
                    ?: emptyList(),
                passiveEvents = map.arr("passiveEvents")
                    ?.mapNotNull { (it as? Map<String, Any?>)?.let(PassiveChannel8Event::fromMap) }
                    ?: emptyList(),
                savedPath = map.str("savedPath"),
            )
        }

        fun fromJson(json: String): ClusterLabSnapshot? =
            LabJson.parseObject(json)?.let(::fromMap)
    }
}

data class FieldDiff(
    val field: String,
    val valueA: String,
    val valueB: String,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "field" to field,
        "valueA" to valueA,
        "valueB" to valueB,
    )
}

enum class FileChangeType { ADDED, REMOVED, MODIFIED }

data class FileDiffEntry(
    val rootPath: String,
    val relativePath: String,
    val changeType: FileChangeType,
    val sizeA: Long? = null,
    val sizeB: Long? = null,
    val sha256A: String? = null,
    val sha256B: String? = null,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "rootPath" to rootPath,
        "relativePath" to relativePath,
        "changeType" to changeType.name,
        "sizeA" to sizeA,
        "sizeB" to sizeB,
        "sha256A" to sha256A,
        "sha256B" to sha256B,
    )
}

data class Channel8FieldDiff(
    val subId: Int,
    val subIdName: String,
    val field: String,
    val valueA: String,
    val valueB: String,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "subId" to subId,
        "subIdName" to subIdName,
        "field" to field,
        "valueA" to valueA,
        "valueB" to valueB,
    )
}

data class SnapshotDiffReport(
    val snapshotAId: String,
    val snapshotALabel: String,
    val snapshotBId: String,
    val snapshotBLabel: String,
    val generatedAtMs: Long,
    val propDiffs: List<FieldDiff> = emptyList(),
    val naviTypeDiff: FieldDiff? = null,
    val displayDiffs: List<String> = emptyList(),
    val windowDiffs: List<String> = emptyList(),
    val dirStatusDiffs: List<FieldDiff> = emptyList(),
    val fileDiffs: List<FileDiffEntry> = emptyList(),
    val channel8Diffs: List<Channel8FieldDiff> = emptyList(),
) {
    val hasAnyDifference: Boolean
        get() = propDiffs.isNotEmpty() ||
            naviTypeDiff != null ||
            displayDiffs.isNotEmpty() ||
            windowDiffs.isNotEmpty() ||
            dirStatusDiffs.isNotEmpty() ||
            fileDiffs.isNotEmpty() ||
            channel8Diffs.isNotEmpty()

    val summaryLine: String
        get() = if (!hasAnyDifference) {
            "Nenhuma diferença detectada entre '$snapshotALabel' e '$snapshotBLabel'"
        } else {
            "Arquivos=${fileDiffs.size} · Props=${propDiffs.size} · Navi=${if (naviTypeDiff != null) 1 else 0} · " +
                "Canal8=${channel8Diffs.size} · Displays=${displayDiffs.size} · Janelas=${windowDiffs.size}"
        }

    fun toMap(): Map<String, Any?> = linkedMapOf(
        "snapshotAId" to snapshotAId,
        "snapshotALabel" to snapshotALabel,
        "snapshotBId" to snapshotBId,
        "snapshotBLabel" to snapshotBLabel,
        "generatedAtMs" to generatedAtMs,
        "hasAnyDifference" to hasAnyDifference,
        "summary" to summaryLine,
        "propDiffs" to propDiffs.map { it.toMap() },
        "naviTypeDiff" to naviTypeDiff?.toMap(),
        "displayDiffs" to displayDiffs,
        "windowDiffs" to windowDiffs,
        "dirStatusDiffs" to dirStatusDiffs.map { it.toMap() },
        "fileDiffs" to fileDiffs.map { it.toMap() },
        "channel8Diffs" to channel8Diffs.map { it.toMap() },
    )

    fun toJson(pretty: Boolean = true): String =
        if (pretty) LabJson.encodePretty(toMap()) else LabJson.encode(toMap())
}
