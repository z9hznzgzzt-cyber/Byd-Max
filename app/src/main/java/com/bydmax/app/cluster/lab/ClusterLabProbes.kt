package com.bydmax.app.cluster.lab

import android.os.IBinder
import android.os.Parcel
import com.bydmax.app.cluster.AndroidAutoContainerTransport
import com.bydmax.app.cluster.AutoContainerCallResult
import com.bydmax.app.cluster.AutoContainerController
import com.bydmax.app.cluster.IntercomFlatBufferCodec
import java.io.File
import java.nio.file.Files

/**
 * Sondas 100% somente-leitura executadas no daemon privilegiado (`uid 2000`):
 * - Props do sistema (`inswver`, `fission_single_os`) + caminho esperado (`/sdcard/.cluster` vs `/cluster`)
 * - `INSTRUMENT_NAVI_TYPE` via `autoservice` (device 1007, feature 0x40C03032) com degradação graciosa
 * - Inventário recursivo com SHA-256 de `/sdcard/.cluster/` e `/cluster/` (raiz + `skin/carbody/nfc/translate`)
 * - Resumo de displays (`fission_*` / `FLAG_PRESENTATION`) + pilha de janelas/stacks/layers
 * - Fila serializada `CMDID_1_QUERY` (`subId=0..4`) no Canal 8 com timeout real + buffer passivo
 */
class ClusterLabProbes(
    private val propReader: (String) -> String = ::defaultReadSystemProp,
    private val shellRunner: (List<String>) -> AndroidAutoContainerTransport.ShellOutput =
        AndroidAutoContainerTransport.Companion::defaultShellRunner,
    private val clusterRoots: List<File> = listOf(
        File(ClusterLabPaths.CLUSTER_ROOT_SDCARD),
        File(ClusterLabPaths.CLUSTER_ROOT_SYSTEM),
    ),
    private val naviTypeReader: () -> InstrumentNaviTypeInfo = ::defaultReadInstrumentNaviType,
    private val maxHashBytes: Long = ClusterLabPaths.MAX_HASH_FILE_BYTES,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val channel8Lock = Any()

    fun readSystemEnv(): SystemEnvInfo {
        val inswver = propReader("apps.setting.product.inswver").trim()
        val fissionSingleOs = propReader("ro.build.system.fission_single_os").trim()
        val model = propReader("ro.product.model").trim()
        val buildDisplay = propReader("ro.build.display.id").trim()
        val resolved = ClusterLabPaths.resolveExpectedClusterPath(inswver)

        val extraKeys = listOf(
            "ro.product.device",
            "ro.build.version.release",
            "ro.build.version.sdk",
            "ro.byd.cluster.type",
            "persist.sys.byd.cluster.theme",
            "persist.sys.fission.mode",
        )
        val extra = LinkedHashMap<String, String>()
        for (k in extraKeys) {
            val v = propReader(k).trim()
            if (v.isNotEmpty()) extra[k] = v
        }

        val serviceChecks = LinkedHashMap<String, String>()
        val markers = LinkedHashSet<String>()
        for (svcName in listOf(
            AndroidAutoContainerTransport.SERVICE_NAME,
            AndroidAutoContainerTransport.SERVICE_NAME_FALLBACK,
        )) {
            val out = shellRunner(listOf("service", "check", svcName))
            val combined = listOf(out.stdout.trim(), out.stderr.trim())
                .filter { it.isNotEmpty() }
                .joinToString(" | ")
                .ifEmpty { "exit=${out.exitCode}" }
            serviceChecks["service check $svcName"] = combined
            val lower = combined.lowercase()
            if (lower.contains("no-autocontainernative")) {
                markers.add("no-AutoContainerNative")
            }
            if (lower.contains("no autocontainernative")) {
                markers.add("no autocontainernative")
            }
        }

        return SystemEnvInfo(
            inswver = inswver,
            fissionSingleOs = fissionSingleOs,
            expectedClusterPath = resolved.expectedPath,
            expectedPathReason = resolved.reason,
            deviceModel = model,
            buildDisplay = buildDisplay,
            extraProps = extra,
            serviceChecks = serviceChecks,
            autoContainerMarkers = markers.toList(),
        )
    }

    fun readInstrumentNaviType(): InstrumentNaviTypeInfo = try {
        naviTypeReader()
    } catch (t: Throwable) {
        InstrumentNaviTypeInfo.unavailable("Exceção ao ler INSTRUMENT_NAVI_TYPE: ${t.javaClass.simpleName}: ${t.message}")
    }

    fun scanAllClusterRoots(): List<LabRootInventory> =
        clusterRoots.map { root -> scanClusterRoot(root) }

    fun scanClusterRoot(root: File): LabRootInventory {
        val rootPath = root.path.replace('\\', '/')
        val rootStatus = inspectDirStatus(root)
        if (rootStatus == LabDirStatus.MISSING || rootStatus == LabDirStatus.PERMISSION_DENIED) {
            val subStatuses = ClusterLabPaths.CLUSTER_SUBFOLDERS.map { sub ->
                LabSubfolderStatus(name = sub, status = rootStatus, fileCount = 0, totalBytes = 0L)
            }
            return LabRootInventory(
                rootPath = rootPath,
                rootStatus = rootStatus,
                subfolders = subStatuses,
                files = emptyList(),
                error = if (rootStatus == LabDirStatus.PERMISSION_DENIED) "Sem permissão de leitura em $rootPath" else null,
            )
        }

        val allFiles = mutableListOf<LabFileEntry>()
        val visitedDirs = HashSet<String>()
        collectFilesRecursive(root, root, depth = 0, visitedDirs = visitedDirs, out = allFiles)
        allFiles.sortBy { it.relativePath }

        val subfolderStatuses = ClusterLabPaths.CLUSTER_SUBFOLDERS.map { subName ->
            val subDir = File(root, subName)
            val status = inspectDirStatus(subDir)
            val prefix = "$subName/"
            val matching = allFiles.filter { it.relativePath.startsWith(prefix) }
            LabSubfolderStatus(
                name = subName,
                status = if (matching.isNotEmpty()) LabDirStatus.EXISTS_FILES else status,
                fileCount = matching.size,
                totalBytes = matching.sumOf { it.sizeBytes },
            )
        }

        val effectiveRootStatus = if (allFiles.isNotEmpty()) LabDirStatus.EXISTS_FILES else rootStatus
        return LabRootInventory(
            rootPath = rootPath,
            rootStatus = effectiveRootStatus,
            subfolders = subfolderStatuses,
            files = allFiles,
        )
    }

    private fun inspectDirStatus(dir: File): LabDirStatus {
        return try {
            if (!dir.exists()) return LabDirStatus.MISSING
            if (!dir.isDirectory) return LabDirStatus.MISSING
            if (!dir.canRead()) return LabDirStatus.PERMISSION_DENIED
            val children = dir.listFiles() ?: return LabDirStatus.PERMISSION_DENIED
            if (children.isEmpty()) LabDirStatus.EXISTS_EMPTY else LabDirStatus.EXISTS_FILES
        } catch (_: SecurityException) {
            LabDirStatus.PERMISSION_DENIED
        } catch (_: Throwable) {
            LabDirStatus.PERMISSION_DENIED
        }
    }

    private fun collectFilesRecursive(
        root: File,
        current: File,
        depth: Int,
        visitedDirs: MutableSet<String>,
        out: MutableList<LabFileEntry>,
    ) {
        if (depth > MAX_SCAN_DEPTH) return
        val canonical = try {
            current.canonicalPath
        } catch (_: Throwable) {
            current.absolutePath
        }
        if (!visitedDirs.add(canonical)) return
        val children = try {
            current.listFiles()
        } catch (_: Throwable) {
            null
        } ?: return

        val rootPrefix = root.absolutePath.trimEnd('/', '\\')
        for (child in children) {
            val isSymlink = try {
                Files.isSymbolicLink(child.toPath())
            } catch (_: Throwable) {
                false
            }
            if (isSymlink) continue
            if (child.isDirectory) {
                collectFilesRecursive(root, child, depth + 1, visitedDirs, out)
            } else if (child.isFile) {
                val rel = child.absolutePath
                    .removePrefix(rootPrefix)
                    .trimStart('/', '\\')
                    .replace('\\', '/')
                val hash = ClusterLabPaths.computeSha256(child, maxHashBytes)
                out.add(
                    LabFileEntry(
                        relativePath = rel,
                        sizeBytes = runCatching { child.length() }.getOrDefault(0L),
                        lastModifiedMs = runCatching { child.lastModified() }.getOrDefault(0L),
                        sha256 = hash.sha256,
                        sha256Status = hash.status,
                    ),
                )
            }
        }
    }

    fun inspectDisplaysAndWindows(): Pair<List<DisplaySummaryEntry>, List<WindowStackEntry>> {
        val displayDump = shellRunner(listOf("dumpsys", "display")).stdout
        val displays = parseClusterDisplays(displayDump)
        val clusterDisplayIds = displays.map { it.displayId }.filter { it != 0 }.toSet()
        val windowDump = if (clusterDisplayIds.isNotEmpty()) {
            shellRunner(listOf("dumpsys", "window", "windows")).stdout
        } else {
            ""
        }
        val windows = parseWindowsForDisplays(windowDump, clusterDisplayIds)
        return displays to windows
    }

    fun inspectActivityTopForDisplays(displayIds: Set<Int>): List<String> {
        if (displayIds.isEmpty()) return emptyList()
        val dump = shellRunner(listOf("dumpsys", "activity", "activities")).stdout
        if (dump.isBlank()) return emptyList()
        val lines = mutableListOf<String>()
        var inRelevantDisplay = false
        for (rawLine in dump.lineSequence()) {
            val trimmed = rawLine.trim()
            val displayMatch = ACTIVITY_DISPLAY_REGEX.find(trimmed)
            if (displayMatch != null) {
                val id = displayMatch.groupValues[1].toIntOrNull()
                inRelevantDisplay = id != null && id in displayIds
                if (inRelevantDisplay) lines.add(trimmed.take(180))
                continue
            }
            if (inRelevantDisplay && (
                trimmed.startsWith("Stack #") ||
                    trimmed.startsWith("Task ") ||
                    trimmed.startsWith("* Hist ") ||
                    trimmed.startsWith("mResumedActivity") ||
                    trimmed.startsWith("topResumedActivity")
                )
            ) {
                lines.add(trimmed.take(180))
                if (lines.size >= 40) break
            }
        }
        return lines
    }

    fun inspectSurfaceFlingerClusterLayers(): List<String> {
        val out = shellRunner(listOf("dumpsys", "SurfaceFlinger", "--list")).stdout
        if (out.isBlank()) return emptyList()
        return out.lineSequence()
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() && SF_LAYER_KEYWORDS.any { kw -> line.contains(kw, ignoreCase = true) }
            }
            .take(60)
            .toList()
    }

    /**
     * Executa fila serializada `CMDID_1_QUERY` (`subId=0..4`) no Canal 8 (100% somente-leitura),
     * aguardando a resposta real `ClusterToPadRes` (`1001/subId`) no buffer do `IContainerCallback`
     * com timeout real por consulta.
     */
    fun queryChannel8AllReadOnly(
        controller: AutoContainerController,
        passiveBuffer: PassiveChannel8RingBuffer,
        perQueryTimeoutMs: Long = DEFAULT_QUERY_TIMEOUT_MS,
        onHeartbeatKeepAlive: () -> Unit = {},
    ): List<Channel8QueryResult> = synchronized(channel8Lock) {
        if (!controller.isServiceAvailable()) {
            return ClusterToPadResCodec.ALLOWED_QUERY_SUBIDS.map { subId ->
                Channel8QueryResult(
                    subId = subId,
                    subIdName = ClusterToPadResCodec.subIdLabel(subId),
                    sentOk = false,
                    sendReturnCode = -1,
                    sendDetail = "AutoContainer indisponível neste dispositivo",
                    responded = false,
                    timedOut = false,
                    statusSummary = "Serviço indisponível",
                )
            }
        }

        // Garante callback Binder registrado antes de enviar sendInfo2(8, byte[])
        controller.registerCallback()

        val results = mutableListOf<Channel8QueryResult>()
        for (subId in ClusterToPadResCodec.ALLOWED_QUERY_SUBIDS) {
            onHeartbeatKeepAlive()
            val payload = ClusterToPadResCodec.encodeReadOnlyQuery(subId)
            val validationErr = ClusterToPadResCodec.validatePhase1ReadOnlyChannel8(payload)
            if (validationErr != null) {
                results.add(
                    Channel8QueryResult(
                        subId = subId,
                        subIdName = ClusterToPadResCodec.subIdLabel(subId),
                        sentOk = false,
                        sendReturnCode = -2,
                        sendDetail = validationErr,
                        statusSummary = "Bloqueado pela trava Fase 1",
                    ),
                )
                continue
            }

            val startMs = clockMs()
            var sendResult = AutoContainerCallResult(success = false, returnCode = -1, detail = "não enviado")
            val event = passiveBuffer.awaitQueryResponse(
                expectedSubId = subId,
                timeoutMs = perQueryTimeoutMs,
            ) {
                sendResult = controller.sendInfo2(IntercomFlatBufferCodec.CHANNEL_INTERCOM, payload)
            }
            val elapsedMs = (clockMs() - startMs).coerceAtLeast(0L)
            onHeartbeatKeepAlive()

            if (!sendResult.success) {
                val rcInfo = ClusterToPadResCodec.describeStatus(sendResult.returnCode ?: -1)
                results.add(
                    Channel8QueryResult(
                        subId = subId,
                        subIdName = ClusterToPadResCodec.subIdLabel(subId),
                        sentOk = false,
                        sendReturnCode = sendResult.returnCode,
                        sendDetail = sendResult.detail.orEmpty(),
                        responded = false,
                        timedOut = false,
                        latencyMs = elapsedMs,
                        statusSummary = "Falha envio: ${rcInfo.code} (${rcInfo.name})",
                    ),
                )
            } else if (event?.decoded != null) {
                val decoded = event.decoded
                val st = decoded.statusInfo()
                results.add(
                    Channel8QueryResult(
                        subId = subId,
                        subIdName = ClusterToPadResCodec.subIdLabel(subId),
                        sentOk = true,
                        sendReturnCode = sendResult.returnCode,
                        sendDetail = sendResult.detail.orEmpty(),
                        responded = true,
                        timedOut = false,
                        latencyMs = elapsedMs,
                        response = decoded,
                        rawResponseHex = event.payloadHex,
                        statusSummary = "${st.code} (${st.name}): ${st.description}",
                    ),
                )
            } else {
                results.add(
                    Channel8QueryResult(
                        subId = subId,
                        subIdName = ClusterToPadResCodec.subIdLabel(subId),
                        sentOk = true,
                        sendReturnCode = sendResult.returnCode,
                        sendDetail = sendResult.detail.orEmpty(),
                        responded = false,
                        timedOut = true,
                        latencyMs = elapsedMs,
                        statusSummary = "Timeout (${perQueryTimeoutMs} ms) aguardando 1001/$subId",
                    ),
                )
            }
        }
        results
    }

    companion object {
        const val DEFAULT_QUERY_TIMEOUT_MS = 1_500L
        private const val MAX_SCAN_DEPTH = 16

        private val DISPLAY_HEADER_REGEX = Regex("""DisplayInfo\{"([^"]+)",\s*displayId\s+(\d+)""")
        private val REAL_SIZE_REGEX = Regex("""real\s+(\d+)\s*x\s*(\d+)""")
        private val DENSITY_REGEX = Regex("""density\s+(\d+)""")
        private val FLAGS_REGEX = Regex("""flags\s+([^,}\n]+)""")
        private val OWNER_REGEX = Regex("""owner\s+([^\s,}]+)""")
        private val WINDOW_HEADER_REGEX = Regex("""Window\s+#\d+\s+Window\{[0-9a-fA-F]+\s+u\d+\s+([^}]+)\}""")
        private val DISPLAY_ID_INLINE_REGEX = Regex("""displayId=(\d+)""")
        private val PACKAGE_INLINE_REGEX = Regex("""package=([^\s]+)""")
        private val TYPE_INLINE_REGEX = Regex("""ty=([^\s,}]+)""")
        private val ACTIVITY_DISPLAY_REGEX = Regex("""Display\s+#(\d+)""")

        private val SF_LAYER_KEYWORDS = listOf(
            "fission",
            "cluster",
            "bydmax",
            "dasharc",
            "Presentation",
            "VirtualSurface",
            "AutoContainer",
            "SurfaceView",
            "Qt",
        )

        fun parseClusterDisplays(dump: String): List<DisplaySummaryEntry> {
            if (dump.isBlank()) return emptyList()
            val out = mutableListOf<DisplaySummaryEntry>()
            val seenIds = HashSet<Int>()
            for (line in dump.lineSequence()) {
                val header = DISPLAY_HEADER_REGEX.find(line) ?: continue
                val name = header.groupValues[1]
                val id = header.groupValues[2].toIntOrNull() ?: continue
                val isClusterRelevant = id != 0 ||
                    name.contains("fission", ignoreCase = true) ||
                    line.contains("FLAG_PRESENTATION", ignoreCase = true)
                if (!isClusterRelevant) continue
                if (!seenIds.add(id)) continue
                val sizeMatch = REAL_SIZE_REGEX.find(line)
                val dpiMatch = DENSITY_REGEX.find(line)
                val flagsMatch = FLAGS_REGEX.find(line)
                val ownerMatch = OWNER_REGEX.find(line)
                out.add(
                    DisplaySummaryEntry(
                        displayId = id,
                        name = name,
                        width = sizeMatch?.groupValues?.get(1)?.toIntOrNull(),
                        height = sizeMatch?.groupValues?.get(2)?.toIntOrNull(),
                        dpi = dpiMatch?.groupValues?.get(1)?.toIntOrNull(),
                        flags = flagsMatch?.groupValues?.get(1)?.trim().orEmpty(),
                        owner = ownerMatch?.groupValues?.get(1)?.trim().orEmpty(),
                        rawLine = line.trim().take(260),
                    ),
                )
            }
            return out.sortedBy { it.displayId }
        }

        fun parseWindowsForDisplays(dump: String, targetDisplayIds: Set<Int>): List<WindowStackEntry> {
            if (dump.isBlank() || targetDisplayIds.isEmpty()) return emptyList()
            val result = mutableListOf<WindowStackEntry>()
            var currentName: String? = null
            var currentDisplayId: Int? = null
            var currentPkg = ""
            var currentType = ""
            var currentVisible = true
            var currentRaw = ""

            fun flush() {
                val name = currentName ?: return
                val dId = currentDisplayId ?: return
                if (dId in targetDisplayIds) {
                    result.add(
                        WindowStackEntry(
                            displayId = dId,
                            windowName = name,
                            packageName = currentPkg,
                            layerType = currentType,
                            visible = currentVisible,
                            rawLine = currentRaw,
                        ),
                    )
                }
            }

            for (rawLine in dump.lineSequence()) {
                val trimmed = rawLine.trim()
                val header = WINDOW_HEADER_REGEX.find(trimmed)
                if (header != null) {
                    flush()
                    currentName = header.groupValues[1].trim()
                    currentDisplayId = null
                    currentPkg = ""
                    currentType = ""
                    currentVisible = true
                    currentRaw = trimmed.take(200)
                    continue
                }
                if (currentName == null) continue
                if (currentDisplayId == null) {
                    DISPLAY_ID_INLINE_REGEX.find(trimmed)?.groupValues?.get(1)?.toIntOrNull()?.let {
                        currentDisplayId = it
                    }
                }
                if (currentPkg.isEmpty()) {
                    PACKAGE_INLINE_REGEX.find(trimmed)?.groupValues?.get(1)?.let { currentPkg = it }
                }
                if (currentType.isEmpty()) {
                    TYPE_INLINE_REGEX.find(trimmed)?.groupValues?.get(1)?.let { currentType = it }
                }
                if (trimmed.contains("mViewVisibility=0x8") || trimmed.contains("mViewVisibility=0x4") ||
                    trimmed.contains("isVisible=false") || trimmed.contains("mHasSurface=false")
                ) {
                    currentVisible = false
                }
            }
            flush()
            return result
        }

        fun defaultReadSystemProp(key: String): String {
            try {
                val sp = Class.forName("android.os.SystemProperties")
                val get = sp.getMethod("get", String::class.java, String::class.java)
                val value = get.invoke(null, key, "") as? String
                if (!value.isNullOrEmpty()) return value
            } catch (_: Throwable) {
            }
            val out = AndroidAutoContainerTransport.defaultShellRunner(listOf("getprop", key))
            return if (out.exitCode == 0) out.stdout.trim() else ""
        }

        /**
         * Leitura estritamente SOMENTE-LEITURA de `INSTRUMENT_NAVI_TYPE` (`device=1007`,
         * `feature=0x40C03032` / `1086337074`) via `autoservice` sob UID 2000.
         * Trata ausência, SecurityException ou erro SDK de forma graciosa.
         */
        fun defaultReadInstrumentNaviType(): InstrumentNaviTypeInfo {
            val deviceId = InstrumentNaviTypeInfo.DEVICE_INSTRUMENT
            val featureId = InstrumentNaviTypeInfo.FEATURE_INSTRUMENT_NAVI_TYPE

            // 1. Tentativa via ServiceManager.getService("autoservice") + reflexão de getters read-only
            try {
                val sm = Class.forName("android.os.ServiceManager")
                val getService = sm.getMethod("getService", String::class.java)
                val binder = getService.invoke(null, "autoservice") as? IBinder
                if (binder != null) {
                    val descriptor = runCatching { binder.interfaceDescriptor }.getOrNull()
                    val candidateInterfaces = buildList {
                        if (!descriptor.isNullOrBlank()) add(descriptor)
                        add("android.hardware.bydauto.IBYDAutoService")
                        add("android.hardware.IBYDAutoService")
                        add("com.byd.autoservice.IAutoService")
                    }
                    for (ifaceName in candidateInterfaces) {
                        val stub = runCatching { Class.forName("$ifaceName\$Stub") }.getOrNull() ?: continue
                        val proxy = runCatching {
                            stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
                        }.getOrNull() ?: continue
                        val readOnlyGetter = proxy.javaClass.methods.firstOrNull { m ->
                            val lower = m.name.lowercase()
                            (lower == "get" || lower == "getint" || lower == "getintvalue" || lower == "getvalue" || lower == "getfeaturevalue") &&
                                !lower.startsWith("set") &&
                                m.parameterTypes.size == 2 &&
                                m.parameterTypes[0] == Int::class.javaPrimitiveType &&
                                m.parameterTypes[1] == Int::class.javaPrimitiveType
                        }
                        if (readOnlyGetter != null) {
                            val raw = (readOnlyGetter.invoke(proxy, deviceId, featureId) as? Number)?.toInt()
                            if (raw != null && isValidBydAutoInt(raw)) {
                                return InstrumentNaviTypeInfo(
                                    available = true,
                                    rawValue = raw,
                                    label = InstrumentNaviTypeInfo.labelForValue(raw),
                                    methodUsed = "autoservice:${readOnlyGetter.name}(1007, 0x40C03032)",
                                    detail = "Leitura Binder ok (raw=$raw)",
                                )
                            } else if (raw != null) {
                                return InstrumentNaviTypeInfo.unavailable(
                                    detail = "autoservice:${readOnlyGetter.name} retornou sentinela/erro=$raw",
                                    methodUsed = "autoservice:${readOnlyGetter.name}",
                                )
                            }
                        }
                    }

                    // 2. Fallback: tentativa via dumpsys autoservice (100% passivo/read-only)
                    val dump = AndroidAutoContainerTransport.defaultShellRunner(listOf("dumpsys", "autoservice"))
                    if (dump.exitCode == 0 && dump.stdout.isNotBlank()) {
                        val parsed = parseNaviTypeFromDumpsys(dump.stdout)
                        if (parsed != null) {
                            return InstrumentNaviTypeInfo(
                                available = true,
                                rawValue = parsed,
                                label = InstrumentNaviTypeInfo.labelForValue(parsed),
                                methodUsed = "dumpsys autoservice",
                                detail = "Extraído de dumpsys autoservice (raw=$parsed)",
                            )
                        }
                    }

                    // 3. Fallback controlado: transação Binder apenas se o código getInt existir em Stub
                    val viaStubTxn = tryReadViaStubTransaction(binder, descriptor, deviceId, featureId)
                    if (viaStubTxn != null) return viaStubTxn

                    return InstrumentNaviTypeInfo.unavailable(
                        detail = "Serviço autoservice presente (descriptor=${descriptor ?: "?"}), mas sem getter read-only compatível para 1007/0x40C03032",
                        methodUsed = "autoservice:reflection",
                    )
                }
            } catch (t: Throwable) {
                val cause = t.cause ?: t
                return InstrumentNaviTypeInfo.unavailable(
                    detail = "Falha ao consultar autoservice: ${cause.javaClass.simpleName}: ${cause.message}",
                    methodUsed = "autoservice:exception",
                )
            }

            return InstrumentNaviTypeInfo.unavailable(
                detail = "Serviço autoservice ausente no ServiceManager (dispositivo não-BYD ou sem HAL)",
                methodUsed = "service_unavailable",
            )
        }

        private fun tryReadViaStubTransaction(
            binder: IBinder,
            descriptor: String?,
            deviceId: Int,
            featureId: Int,
        ): InstrumentNaviTypeInfo? {
            if (descriptor.isNullOrBlank()) return null
            val stubClass = runCatching { Class.forName("$descriptor\$Stub") }.getOrNull() ?: return null
            val txnField = stubClass.declaredFields.firstOrNull { f ->
                val n = f.name.uppercase()
                (n == "TRANSACTION_GET" || n == "TRANSACTION_GETINT" || n == "TRANSACTION_GETINTVALUE" || n == "TRANSACTION_GETVALUE") &&
                    f.type == Int::class.javaPrimitiveType
            } ?: return null
            txnField.isAccessible = true
            val code = runCatching { txnField.getInt(null) }.getOrNull() ?: return null
            var data: Parcel? = null
            var reply: Parcel? = null
            return try {
                data = Parcel.obtain()
                reply = Parcel.obtain()
                data.writeInterfaceToken(descriptor)
                data.writeInt(deviceId)
                data.writeInt(featureId)
                if (binder.transact(code, data, reply, 0)) {
                    reply.readException()
                    val raw = if (reply.dataAvail() >= 4) reply.readInt() else null
                    if (raw != null && isValidBydAutoInt(raw)) {
                        InstrumentNaviTypeInfo(
                            available = true,
                            rawValue = raw,
                            label = InstrumentNaviTypeInfo.labelForValue(raw),
                            methodUsed = "autoservice:${txnField.name}",
                            detail = "Transação Binder ok (raw=$raw)",
                        )
                    } else {
                        null
                    }
                } else {
                    null
                }
            } catch (_: Throwable) {
                null
            } finally {
                try { data?.recycle() } catch (_: Throwable) {}
                try { reply?.recycle() } catch (_: Throwable) {}
            }
        }

        internal fun parseNaviTypeFromDumpsys(dump: String): Int? {
            val regex = Regex("""(?:INSTRUMENT_NAVI_TYPE|40[cC]03032|1086337074)[^\d-]{0,24}(-?\d+)""")
            val match = regex.find(dump) ?: return null
            val v = match.groupValues[1].toIntOrNull() ?: return null
            return if (isValidBydAutoInt(v)) v else null
        }

        private fun isValidBydAutoInt(value: Int): Boolean =
            value in 0..1000 && value != 65535 && value != -10011 && value != -10013
    }
}
