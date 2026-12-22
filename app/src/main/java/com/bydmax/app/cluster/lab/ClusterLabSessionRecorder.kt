package com.bydmax.app.cluster.lab

import com.bydmax.app.cluster.lab.LabJson.arr
import com.bydmax.app.cluster.lab.LabJson.bool
import com.bydmax.app.cluster.lab.LabJson.int
import com.bydmax.app.cluster.lab.LabJson.long
import com.bydmax.app.cluster.lab.LabJson.str
import com.bydmax.app.cluster.lab.LabJson.strOrEmpty
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Evento detectado pelo file watcher contínuo (~300 ms) sobre `/sdcard/.cluster/` e `/cluster/`. */
data class RecorderFileEvent(
    val timestampMs: Long,
    val changeType: String, // CREATED, MODIFIED, DELETED
    val rootPath: String,
    val relativePath: String,
    val sizeBytes: Long,
    val sha256: String?,
    val headerHex: String? = null,
    val headerAscii: String? = null,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "timestampMs" to timestampMs,
        "changeType" to changeType,
        "rootPath" to rootPath,
        "relativePath" to relativePath,
        "sizeBytes" to sizeBytes,
        "sha256" to sha256,
        "headerHex" to headerHex,
        "headerAscii" to headerAscii,
    )

    companion object {
        fun fromMap(map: Map<String, Any?>): RecorderFileEvent = RecorderFileEvent(
            timestampMs = map.long("timestampMs") ?: 0L,
            changeType = map.strOrEmpty("changeType"),
            rootPath = map.strOrEmpty("rootPath"),
            relativePath = map.strOrEmpty("relativePath"),
            sizeBytes = map.long("sizeBytes") ?: 0L,
            sha256 = map.str("sha256"),
            headerHex = map.str("headerHex"),
            headerAscii = map.str("headerAscii"),
        )
    }
}

/** Amostra periódica (~1,5 s) ou manual de `dumpsys` + eventos novos do Canal 8. */
data class RecorderPeriodicSample(
    val timestampMs: Long,
    val trigger: String, // periodic | manual
    val displays: List<DisplaySummaryEntry>,
    val clusterWindows: List<WindowStackEntry>,
    val activityStacks: List<String>,
    val surfaceFlingerLayers: List<String>,
    val newChannel8Events: List<PassiveChannel8Event>,
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "timestampMs" to timestampMs,
        "trigger" to trigger,
        "displays" to displays.map { it.toMap() },
        "clusterWindows" to clusterWindows.map { it.toMap() },
        "activityStacks" to activityStacks,
        "surfaceFlingerLayers" to surfaceFlingerLayers,
        "newChannel8Events" to newChannel8Events.map { it.toMap() },
    )
}

/** Estado em tempo real do Gravador de Sessão retornado para a UI Compose. */
data class RecorderStatusSnapshot(
    val running: Boolean = false,
    val sessionId: String = "",
    val startedAtMs: Long = 0L,
    val elapsedMs: Long = 0L,
    val maxDurationMs: Long = ClusterLabSessionRecorder.DEFAULT_MAX_DURATION_MS,
    val maxSizeBytes: Long = ClusterLabSessionRecorder.DEFAULT_MAX_SIZE_BYTES,
    val estimatedBytes: Long = 0L,
    val logcatLines: Long = 0L,
    val fileEventsCount: Int = 0,
    val periodicSamplesCount: Int = 0,
    val channel8EventsCount: Int = 0,
    val stopReason: String = "",
    val savedJsonPath: String? = null,
    val savedLogcatPath: String? = null,
    val recentFileEvents: List<RecorderFileEvent> = emptyList(),
    val recentHighlights: List<String> = emptyList(),
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "running" to running,
        "sessionId" to sessionId,
        "startedAtMs" to startedAtMs,
        "elapsedMs" to elapsedMs,
        "maxDurationMs" to maxDurationMs,
        "maxSizeBytes" to maxSizeBytes,
        "estimatedBytes" to estimatedBytes,
        "logcatLines" to logcatLines,
        "fileEventsCount" to fileEventsCount,
        "periodicSamplesCount" to periodicSamplesCount,
        "channel8EventsCount" to channel8EventsCount,
        "stopReason" to stopReason,
        "savedJsonPath" to savedJsonPath,
        "savedLogcatPath" to savedLogcatPath,
        "recentFileEvents" to recentFileEvents.map { it.toMap() },
        "recentHighlights" to recentHighlights,
    )

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromMap(map: Map<String, Any?>): RecorderStatusSnapshot = RecorderStatusSnapshot(
            running = map.bool("running") ?: false,
            sessionId = map.strOrEmpty("sessionId"),
            startedAtMs = map.long("startedAtMs") ?: 0L,
            elapsedMs = map.long("elapsedMs") ?: 0L,
            maxDurationMs = map.long("maxDurationMs") ?: ClusterLabSessionRecorder.DEFAULT_MAX_DURATION_MS,
            maxSizeBytes = map.long("maxSizeBytes") ?: ClusterLabSessionRecorder.DEFAULT_MAX_SIZE_BYTES,
            estimatedBytes = map.long("estimatedBytes") ?: 0L,
            logcatLines = map.long("logcatLines") ?: 0L,
            fileEventsCount = map.int("fileEventsCount") ?: 0,
            periodicSamplesCount = map.int("periodicSamplesCount") ?: 0,
            channel8EventsCount = map.int("channel8EventsCount") ?: 0,
            stopReason = map.strOrEmpty("stopReason"),
            savedJsonPath = map.str("savedJsonPath"),
            savedLogcatPath = map.str("savedLogcatPath"),
            recentFileEvents = map.arr("recentFileEvents")
                ?.mapNotNull { (it as? Map<String, Any?>)?.let(RecorderFileEvent::fromMap) }
                ?: emptyList(),
            recentHighlights = map.arr("recentHighlights")
                ?.mapNotNull { it as? String }
                ?: emptyList(),
        )
    }
}

/**
 * Gravador de Sessão ao Vivo (100% somente-leitura) no daemon (`uid 2000`):
 * 1. `logcat` filtrado em tempo real com timestamp em ms para tags do subsistema de cluster
 * 2. File watcher contínuo (~300 ms) sobre `/sdcard/.cluster/` e `/cluster/` (recursivo)
 * 3. Amostragem periódica (~1,5 s) + captura manual de `dumpsys display/window/activity/SurfaceFlinger --list`
 *    e novos eventos do buffer passivo `IContainerCallback`
 * 4. Limite seguro de duração (5 min) e tamanho (10 MB) com exportação automática em `/sdcard/Android/data/com.bydmax.app/files/cluster_lab/`
 */
class ClusterLabSessionRecorder(
    private val probes: ClusterLabProbes,
    private val passiveBuffer: PassiveChannel8RingBuffer,
    private val storageDir: File = File(ClusterLabPaths.LAB_STORAGE_DIR),
    private val watchRoots: List<File> = listOf(
        File(ClusterLabPaths.CLUSTER_ROOT_SDCARD),
        File(ClusterLabPaths.CLUSTER_ROOT_SYSTEM),
    ),
    private val maxDurationMs: Long = DEFAULT_MAX_DURATION_MS,
    private val maxSizeBytes: Long = DEFAULT_MAX_SIZE_BYTES,
    private val fileWatchIntervalMs: Long = DEFAULT_FILE_WATCH_INTERVAL_MS,
    private val sampleIntervalMs: Long = DEFAULT_SAMPLE_INTERVAL_MS,
    private val enableLogcatProcess: Boolean = true,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val stateLock = Any()
    private val running = AtomicBoolean(false)
    private val logcatLines = AtomicLong(0L)
    private val estimatedBytes = AtomicLong(0L)

    @Volatile
    private var sessionId: String = ""

    @Volatile
    private var startedAtMs: Long = 0L

    @Volatile
    private var stopReason: String = ""

    @Volatile
    private var savedJsonPath: String? = null

    @Volatile
    private var savedLogcatPath: String? = null

    @Volatile
    private var lastChannel8Seq: Long = 0L

    @Volatile
    private var logcatProcess: Process? = null

    @Volatile
    private var logcatThread: Thread? = null

    @Volatile
    private var watcherThread: Thread? = null

    @Volatile
    private var samplerThread: Thread? = null

    private val fileEvents = CopyOnWriteArrayList<RecorderFileEvent>()
    private val periodicSamples = CopyOnWriteArrayList<RecorderPeriodicSample>()
    private val highlights = CopyOnWriteArrayList<String>()
    private var totalChannel8Captured = AtomicLong(0L)

    fun start(label: String = "sessao"): RecorderStatusSnapshot {
        synchronized(stateLock) {
            if (!running.compareAndSet(false, true)) {
                return status()
            }
            if (!storageDir.exists()) storageDir.mkdirs()
            val now = clockMs()
            val cleanLabel = label.trim().replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24).ifEmpty { "sessao" }
            sessionId = "session_${ClusterLabPaths.formatTimestampFolder(now)}_$cleanLabel"
            startedAtMs = now
            stopReason = ""
            savedJsonPath = null
            savedLogcatPath = File(storageDir, "${sessionId}_logcat.txt").absolutePath
            lastChannel8Seq = passiveBuffer.latestSeq()
            logcatLines.set(0L)
            estimatedBytes.set(0L)
            totalChannel8Captured.set(0L)
            fileEvents.clear()
            periodicSamples.clear()
            highlights.clear()
            addHighlight("Captura iniciada ($sessionId)")

            if (enableLogcatProcess) {
                startLogcatCollector(File(savedLogcatPath!!))
            }
            startFileWatcher()
            startPeriodicSampler()
            return status()
        }
    }

    fun captureManualSample(): RecorderStatusSnapshot {
        if (!running.get()) return status()
        collectSample("manual")
        return status()
    }

    fun stop(reason: String = "manual"): RecorderStatusSnapshot {
        val wasRunning: Boolean
        val procToKill: Process?
        synchronized(stateLock) {
            wasRunning = running.compareAndSet(true, false)
            if (!wasRunning && sessionId.isEmpty()) return status()
            if (wasRunning) {
                stopReason = reason
                addHighlight("Captura encerrada ($reason)")
            }
            procToKill = logcatProcess
            logcatProcess = null
            logcatThread?.interrupt()
            watcherThread?.interrupt()
            samplerThread?.interrupt()
            logcatThread = null
            watcherThread = null
            samplerThread = null

            if (wasRunning || savedJsonPath == null) {
                persistBundleLocked()
            }
        }
        try { procToKill?.destroy() } catch (_: Throwable) {}
        try { procToKill?.destroyForcibly() } catch (_: Throwable) {}
        return status()
    }

    fun status(): RecorderStatusSnapshot {
        val isRun = running.get()
        val elapsed = if (startedAtMs > 0L) (clockMs() - startedAtMs).coerceAtLeast(0L) else 0L
        return RecorderStatusSnapshot(
            running = isRun,
            sessionId = sessionId,
            startedAtMs = startedAtMs,
            elapsedMs = elapsed,
            maxDurationMs = maxDurationMs,
            maxSizeBytes = maxSizeBytes,
            estimatedBytes = estimatedBytes.get(),
            logcatLines = logcatLines.get(),
            fileEventsCount = fileEvents.size,
            periodicSamplesCount = periodicSamples.size,
            channel8EventsCount = totalChannel8Captured.get().toInt(),
            stopReason = stopReason,
            savedJsonPath = savedJsonPath,
            savedLogcatPath = savedLogcatPath,
            recentFileEvents = fileEvents.takeLast(15),
            recentHighlights = highlights.takeLast(15),
        )
    }

    private fun startLogcatCollector(logFile: File) {
        val thread = Thread({
            var writer: BufferedWriter? = null
            var proc: Process? = null
            try {
                writer = BufferedWriter(OutputStreamWriter(FileOutputStream(logFile), StandardCharsets.UTF_8))
                val cmd = buildLogcatCommand()
                val started = ProcessBuilder(cmd).redirectErrorStream(true).start()
                val shouldRun = synchronized(stateLock) {
                    if (!running.get()) {
                        false
                    } else {
                        logcatProcess = started
                        true
                    }
                }
                if (!shouldRun) {
                    try { started.destroy() } catch (_: Throwable) {}
                    try { started.destroyForcibly() } catch (_: Throwable) {}
                    return@Thread
                }
                proc = started
                val reader = BufferedReader(InputStreamReader(started.inputStream, StandardCharsets.UTF_8))
                while (running.get()) {
                    if (checkLimitsExceeded()) break
                    val line = reader.readLine() ?: break
                    val stamped = "${clockMs()} | $line"
                    writer.write(stamped)
                    writer.newLine()
                    val count = logcatLines.incrementAndGet()
                    estimatedBytes.addAndGet(stamped.length.toLong() + 1L)
                    if (count % 25L == 0L) writer.flush()
                }
                writer.flush()
            } catch (_: Throwable) {
                // Encerramento normal ou logcat indisponível no ambiente
            } finally {
                if (proc != null) {
                    synchronized(stateLock) {
                        if (logcatProcess === proc) logcatProcess = null
                    }
                    try { proc.destroy() } catch (_: Throwable) {}
                    try { proc.destroyForcibly() } catch (_: Throwable) {}
                }
                try { writer?.close() } catch (_: Throwable) {}
            }
        }, "bydmax-lab-logcat").apply { isDaemon = true }
        logcatThread = thread
        thread.start()
    }

    private fun startFileWatcher() {
        val thread = Thread({
            var previous = snapshotWatchTree()
            while (running.get()) {
                if (checkLimitsExceeded()) break
                try {
                    Thread.sleep(fileWatchIntervalMs.coerceAtLeast(100L))
                } catch (_: InterruptedException) {
                    break
                }
                if (!running.get()) break
                val current = snapshotWatchTree()
                val now = clockMs()

                for ((key, curMeta) in current) {
                    val prevMeta = previous[key]
                    if (prevMeta == null) {
                        val (headerHex, headerAscii) = readFileHeader(curMeta.file)
                        val sha = ClusterLabPaths.computeSha256(curMeta.file).sha256
                        val ev = RecorderFileEvent(
                            timestampMs = now,
                            changeType = "CREATED",
                            rootPath = curMeta.rootPath,
                            relativePath = curMeta.relPath,
                            sizeBytes = curMeta.size,
                            sha256 = sha,
                            headerHex = headerHex,
                            headerAscii = headerAscii,
                        )
                        recordFileEvent(ev)
                    } else if (prevMeta.size != curMeta.size || prevMeta.mtime != curMeta.mtime) {
                        val (headerHex, headerAscii) = readFileHeader(curMeta.file)
                        val sha = ClusterLabPaths.computeSha256(curMeta.file).sha256
                        val ev = RecorderFileEvent(
                            timestampMs = now,
                            changeType = "MODIFIED",
                            rootPath = curMeta.rootPath,
                            relativePath = curMeta.relPath,
                            sizeBytes = curMeta.size,
                            sha256 = sha,
                            headerHex = headerHex,
                            headerAscii = headerAscii,
                        )
                        recordFileEvent(ev)
                    }
                }
                for ((key, prevMeta) in previous) {
                    if (key !in current) {
                        val ev = RecorderFileEvent(now, "DELETED", prevMeta.rootPath, prevMeta.relPath, prevMeta.size, null)
                        recordFileEvent(ev)
                    }
                }
                previous = current
            }
        }, "bydmax-lab-filewatcher").apply { isDaemon = true }
        watcherThread = thread
        thread.start()
    }

    private fun startPeriodicSampler() {
        val thread = Thread({
            // Primeira amostra imediata
            if (running.get()) collectSample("periodic")
            while (running.get()) {
                if (checkLimitsExceeded()) break
                try {
                    Thread.sleep(sampleIntervalMs.coerceAtLeast(300L))
                } catch (_: InterruptedException) {
                    break
                }
                if (!running.get()) break
                collectSample("periodic")
            }
        }, "bydmax-lab-sampler").apply { isDaemon = true }
        samplerThread = thread
        thread.start()
    }

    private fun collectSample(trigger: String) {
        if (checkLimitsExceeded()) return
        try {
            val now = clockMs()
            val (displays, windows) = probes.inspectDisplaysAndWindows()
            val displayIds = displays.map { it.displayId }.filter { it != 0 }.toSet()
            val activities = probes.inspectActivityTopForDisplays(displayIds)
            val sfLayers = probes.inspectSurfaceFlingerClusterLayers()
            val newCh8 = passiveBuffer.since(lastChannel8Seq)
            if (newCh8.isNotEmpty()) {
                lastChannel8Seq = newCh8.last().seq
                totalChannel8Captured.addAndGet(newCh8.size.toLong())
                addHighlight("Canal 8: +${newCh8.size} evento(s) passivo(s)")
            }
            val sample = RecorderPeriodicSample(
                timestampMs = now,
                trigger = trigger,
                displays = displays,
                clusterWindows = windows,
                activityStacks = activities,
                surfaceFlingerLayers = sfLayers,
                newChannel8Events = newCh8,
            )
            periodicSamples.add(sample)
            estimatedBytes.addAndGet(1024L + (windows.size * 120L) + (sfLayers.size * 64L) + (newCh8.size * 256L))
            if (trigger == "manual") {
                addHighlight("Amostra manual: ${displays.size} display(s), ${windows.size} janela(s), ${sfLayers.size} layer(s)")
            }
        } catch (_: Throwable) {
        }
    }

    private fun recordFileEvent(ev: RecorderFileEvent) {
        fileEvents.add(ev)
        estimatedBytes.addAndGet(300L)
        val hdrSuffix = if (!ev.headerAscii.isNullOrEmpty()) " hdr=${ev.headerAscii}" else ""
        addHighlight("[FS ${ev.changeType}] ${ev.rootPath}/${ev.relativePath} (${ev.sizeBytes} B)$hdrSuffix")
    }

    private fun addHighlight(msg: String) {
        highlights.add("${clockMs()} $msg")
        while (highlights.size > 40) {
            try { highlights.removeAt(0) } catch (_: Throwable) { break }
        }
    }

    private fun checkLimitsExceeded(): Boolean {
        val elapsed = (clockMs() - startedAtMs).coerceAtLeast(0L)
        if (elapsed >= maxDurationMs) {
            Thread({ stop("max_duration_reached") }, "bydmax-lab-autostop").start()
            return true
        }
        if (estimatedBytes.get() >= maxSizeBytes) {
            Thread({ stop("max_size_reached") }, "bydmax-lab-autostop").start()
            return true
        }
        return false
    }

    private fun persistBundleLocked() {
        if (sessionId.isEmpty()) return
        try {
            if (!storageDir.exists()) storageDir.mkdirs()
            val jsonFile = File(storageDir, "$sessionId.json")
            val payload = linkedMapOf<String, Any?>(
                "schemaVersion" to 1,
                "phase" to "0.7.4-phase1-session-recorder",
                "sessionId" to sessionId,
                "startedAtMs" to startedAtMs,
                "endedAtMs" to clockMs(),
                "stopReason" to stopReason,
                "logcatFile" to savedLogcatPath,
                "logcatLines" to logcatLines.get(),
                "estimatedBytes" to estimatedBytes.get(),
                "logcatTags" to LOGCAT_TAGS,
                "fileEvents" to fileEvents.map { it.toMap() },
                "periodicSamples" to periodicSamples.map { it.toMap() },
            )
            jsonFile.writeText(LabJson.encodePretty(payload), StandardCharsets.UTF_8)
            savedJsonPath = jsonFile.absolutePath
        } catch (_: Throwable) {
        }
    }

    private data class WatchMeta(
        val file: File,
        val rootPath: String,
        val relPath: String,
        val size: Long,
        val mtime: Long,
    )

    private fun snapshotWatchTree(): Map<String, WatchMeta> {
        val out = LinkedHashMap<String, WatchMeta>()
        for (root in watchRoots) {
            if (!root.exists() || !root.isDirectory) continue
            val rootPath = root.path.replace('\\', '/')
            val rootPrefix = root.absolutePath.trimEnd('/', '\\')
            walkWatchDir(root, rootPath, rootPrefix, 0, out)
        }
        return out
    }

    private fun walkWatchDir(
        dir: File,
        rootPath: String,
        rootPrefix: String,
        depth: Int,
        out: MutableMap<String, WatchMeta>,
    ) {
        if (depth > 12) return
        val children = try { dir.listFiles() } catch (_: Throwable) { null } ?: return
        for (child in children) {
            val symlink = try { Files.isSymbolicLink(child.toPath()) } catch (_: Throwable) { false }
            if (symlink) continue
            if (child.isDirectory) {
                walkWatchDir(child, rootPath, rootPrefix, depth + 1, out)
            } else if (child.isFile) {
                val rel = child.absolutePath.removePrefix(rootPrefix).trimStart('/', '\\').replace('\\', '/')
                out["$rootPath/$rel"] = WatchMeta(
                    file = child,
                    rootPath = rootPath,
                    relPath = rel,
                    size = runCatching { child.length() }.getOrDefault(0L),
                    mtime = runCatching { child.lastModified() }.getOrDefault(0L),
                )
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_DURATION_MS = 5L * 60L * 1000L // 5 min
        const val DEFAULT_MAX_SIZE_BYTES = 10L * 1024L * 1024L // 10 MB
        const val DEFAULT_FILE_WATCH_INTERVAL_MS = 300L
        const val DEFAULT_SAMPLE_INTERVAL_MS = 1_500L
        const val HEADER_READ_BYTES = 16

        /**
         * Lê de forma segura os primeiros [maxBytes] (padrão: 16) de [file] para identificar
         * assinaturas binárias (ex.: magic Qt `qres` de `.rcc`). Retorna `(null, null)` se o arquivo
         * sumir ou falhar durante a leitura.
         */
        fun readFileHeader(file: File, maxBytes: Int = HEADER_READ_BYTES): Pair<String?, String?> {
            return try {
                if (!file.exists() || !file.isFile) return null to null
                val buf = ByteArray(maxBytes.coerceAtLeast(1))
                val read = FileInputStream(file).use { input ->
                    var offset = 0
                    while (offset < buf.size) {
                        val n = input.read(buf, offset, buf.size - offset)
                        if (n <= 0) break
                        offset += n
                    }
                    offset
                }
                if (read <= 0) return null to null
                val hex = StringBuilder(read * 2)
                val ascii = StringBuilder(read)
                for (i in 0 until read) {
                    val b = buf[i].toInt() and 0xFF
                    hex.append(String.format("%02X", b))
                    ascii.append(if (b in 0x20..0x7E) b.toChar() else '.')
                }
                hex.toString() to ascii.toString()
            } catch (_: Throwable) {
                null to null
            }
        }

        val LOGCAT_TAGS: List<String> = listOf(
            "AutoContainer",
            "AutoContainerService",
            "AutoContainerNative",
            "ContainerService",
            "Fission",
            "IntercomSdk",
            "DisplayManagerService",
            "ActivityTaskManager",
            "WindowManager",
            "byd_cota",
            "byd_theme",
        )

        fun buildLogcatCommand(): List<String> = buildList {
            add("logcat")
            add("-v")
            add("threadtime")
            add("-T")
            add("1")
            add("-s")
            for (tag in LOGCAT_TAGS) {
                add("$tag:*")
            }
        }
    }
}
