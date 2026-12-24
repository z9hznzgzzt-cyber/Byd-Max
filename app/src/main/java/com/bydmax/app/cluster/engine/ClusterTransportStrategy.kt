package com.bydmax.app.cluster.engine

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import com.bydmax.app.cluster.AutoContainerController
import com.bydmax.app.cluster.ClusterDaemonManager
import com.bydmax.app.cluster.ClusterDaemonStatus
import com.bydmax.app.cluster.ClusterDiagnosticLog
import com.bydmax.app.cluster.SecondaryDisplayInfo

/** Contrato comum das estratégias multi-multimídia de projeção no cluster. */
interface ClusterTransportStrategy {
    val id: String
    val label: String
    val supportsSplitScreen: Boolean
    val requiresPreExistingDisplay: Boolean get() = true

    fun isAvailable(): Boolean
    fun selectionReason(): String = id
    fun start(mode: ClusterMode): TransportResult
    fun switchMode(mode: ClusterMode): TransportResult
    fun stop(reason: String): TransportResult
    fun onWatchdogTick(): Unit = Unit
}

/**
 * 1) `QtFissionTransport` — DiLink 3.0 Dual-OS / `fission_single_os=0` (ex.: Song Pro DM-i `1280×480`):
 * - `FULL_SCREEN`: salva `INSTRUMENT_NAVI_TYPE` -> `16 -> 1100 ms -> 35` -> poll `DisplayManager` (250 ms, 8 s)
 *   -> `ClusterPresentationHost.show(...)` (fallback `SecondaryClusterActivity` apenas se `Presentation` falhar).
 * - `SPLIT_SCREEN`: salva `INSTRUMENT_NAVI_TYPE` -> `17` -> poll `DisplayManager` -> `ClusterPresentationHost.show(...)`.
 * - `stop`: fecha host -> `18 -> 1100 ms -> 0` -> restaura `INSTRUMENT_NAVI_TYPE` via `autoservice 1007` se alterado.
 */
class QtFissionTransport(
    private val context: Context,
    private val displayTracker: ClusterDisplayTracker,
    private val host: ClusterPresentationHost,
    private val prefs: ClusterEnginePrefs,
    private val propReader: (String) -> String = ::defaultReadSystemProp,
    private val deviceNameProvider: () -> String = { "${Build.DEVICE} ${Build.MODEL} ${Build.DISPLAY}".trim() },
    private val packageInstalledChecker: (String) -> Boolean = { pkg ->
        try {
            context.packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: Throwable) {
            false
        }
    },
    private val daemonAutoContainerChecker: () -> Boolean = {
        ClusterDaemonManager.controller(context).snapshot().autoContainerAvailable
    },
) : ClusterTransportStrategy {

    override val id: String = "qt_fission"
    override val label: String = "Qt Fission (AutoContainer)"
    override val supportsSplitScreen: Boolean = true
    override val requiresPreExistingDisplay: Boolean = false

    private data class StaticProbeCache(
        val fissionSingleOs: String,
        val inswver: String,
        val deviceInfo: String,
        val hasContainerServicePkg: Boolean,
    )

    @Volatile
    private var staticProbeCache: StaticProbeCache? = null

    @Volatile
    private var cachedAvailability: Boolean? = null

    @Volatile
    private var lastDaemonAvailable: Boolean = false

    @Volatile
    private var lastSelectionReason: String = "não avaliado"

    private val evalLock = Any()

    override fun selectionReason(): String = lastSelectionReason

    override fun isAvailable(): Boolean {
        val daemonAvail = daemonAutoContainerChecker()
        val existing = cachedAvailability
        val hadDaemon = lastDaemonAvailable
        // Reavalia apenas na primeira chamada ou quando daemon.autoContainerAvailable muda de false -> true
        if (existing != null && !(daemonAvail && !hadDaemon)) {
            return existing
        }
        return synchronized(evalLock) {
            val recheck = cachedAvailability
            if (recheck != null && !(daemonAvail && !lastDaemonAvailable)) {
                return@synchronized recheck
            }
            val probe = staticProbeCache ?: StaticProbeCache(
                fissionSingleOs = propReader("ro.build.system.fission_single_os"),
                inswver = propReader("apps.setting.product.inswver"),
                deviceInfo = "${propReader("ro.product.device")} ${propReader("ro.build.display.id")} ${deviceNameProvider()}",
                hasContainerServicePkg = packageInstalledChecker(CONTAINER_SERVICE_PKG),
            ).also { staticProbeCache = it }

            val (available, reason) = evaluateAvailability(
                fissionSingleOs = probe.fissionSingleOs,
                inswver = probe.inswver,
                deviceInfo = probe.deviceInfo,
                daemonAutoContainerAvailable = daemonAvail,
                externalDisplayNames = displayTracker.currentExternalDisplays().mapNotNull { it.name },
                hasContainerServicePkg = probe.hasContainerServicePkg,
            )
            lastDaemonAvailable = daemonAvail
            cachedAvailability = available
            lastSelectionReason = reason
            available
        }
    }

    override fun start(mode: ClusterMode): TransportResult {
        val daemon = ClusterDaemonManager.controller(context)
        if (daemon.snapshot().status != ClusterDaemonStatus.ACTIVE) {
            daemon.startDaemonBlocking()
        }
        val snap = daemon.snapshot()
        if (snap.status != ClusterDaemonStatus.ACTIVE || !snap.autoContainerAvailable) {
            val msg = "Daemon AutoContainer indisponível (status=${snap.status.name}, available=${snap.autoContainerAvailable}, err=${snap.lastError.orEmpty()})"
            logWarn(msg)
            return TransportResult(ok = false, detail = msg)
        }

        // Mantém a sequência validada da 0.7.3 (ClusterMountStateMachine):
        // STEP_02 registerCallback + queryProjectionDisplayInfo antes da sequência de abertura
        val cbRes = daemon.registerCallbackBlocking()
        val cbSummary = "cb=${cbRes.returnCode ?: -1}"
        if (!cbRes.success) {
            logWarn("registerCallback avisou falha (prosseguindo): rc=${cbRes.returnCode} detail=${cbRes.detail.orEmpty()}")
        }
        val projRes = daemon.queryProjectionDisplayInfoBlocking()
        val projSummary = "proj=${projRes.returnCode ?: -1}:${projRes.detail.orEmpty().take(80)}"
        if (!projRes.success) {
            logWarn("queryProjectionDisplayInfo avisou falha (prosseguindo): $projSummary")
        }

        // Salva INSTRUMENT_NAVI_TYPE (device 1007) antes de alterar o painel
        daemon.readNaviTypeBlocking()?.let { prev ->
            if (prev in 1..4) prefs.savedNaviType = prev
        }

        val alreadyExists = resolveAnyClusterDisplay(daemon) != null
        val wakeCommands = buildQtWakeSequence(mode = mode, displayAlreadyExists = alreadyExists)
        val sentSummary = mutableListOf<String>()

        for ((index, cmd) in wakeCommands.withIndex()) {
            val res = daemon.sendWhitelistedRawBlocking(cmd)
            sentSummary.add("$cmd(rc=${res.returnCode ?: -1})")
            if (!res.success) {
                val msg = "send($cmd) falhou (rc=${res.returnCode}): ${res.detail.orEmpty()} [$cbSummary, $projSummary, sent=$sentSummary]"
                logWarn(msg)
                return TransportResult(ok = false, detail = msg)
            }
            if (index + 1 < wakeCommands.size) {
                try { Thread.sleep(AutoContainerController.WAKE_INTERVAL_MS) } catch (_: InterruptedException) {}
            }
        }

        var resolved = pollDisplay(daemon, timeoutMs = DISPLAY_POLL_TIMEOUT_MS, intervalMs = DISPLAY_POLL_INTERVAL_MS)

        // Fallback seguro (somente whitelist {16, 17, 18, 0, 35}, >= 1100 ms):
        // Se 16->35 não criou o display virtual a partir de displays=[0], tenta ordem 35->16 (preparar VD antes de standby)
        if (resolved == null && !alreadyExists) {
            logWarn("29→16→35 não expôs display secundário (displays=${describeCurrentDisplays()}); tentando fallback 29→35→16")
            try { Thread.sleep(AutoContainerController.WAKE_INTERVAL_MS) } catch (_: InterruptedException) {}
            val fbCommands = if (mode == ClusterMode.SPLIT_SCREEN) {
                listOf(
                    AutoContainerController.CMD_PROFILE_8_8,
                    AutoContainerController.CMD_CREATE_VIRTUAL_DISPLAY,
                    AutoContainerController.CMD_FULLSCREEN,
                    AutoContainerController.CMD_SPLIT_SCREEN,
                )
            } else {
                FALLBACK_DISPLAY_WAKE_SEQUENCE
            }
            for ((index, cmd) in fbCommands.withIndex()) {
                val res = daemon.sendWhitelistedRawBlocking(cmd)
                sentSummary.add("fb:$cmd(rc=${res.returnCode ?: -1})")
                if (!res.success) {
                    val msg = "fallback send($cmd) falhou (rc=${res.returnCode}): ${res.detail.orEmpty()} [$cbSummary, $projSummary, sent=$sentSummary]"
                    logWarn(msg)
                    return TransportResult(ok = false, detail = msg)
                }
                if (index + 1 < fbCommands.size) {
                    try { Thread.sleep(AutoContainerController.WAKE_INTERVAL_MS) } catch (_: InterruptedException) {}
                }
            }
            resolved = pollDisplay(daemon, timeoutMs = DISPLAY_POLL_TIMEOUT_MS, intervalMs = DISPLAY_POLL_INTERVAL_MS)
        }

        if (resolved == null) {
            val visibleIds = describeCurrentDisplays()
            val daemonDisplay = daemon.snapshot().displayInfo
            val msg = "waitForDisplay timeout ${DISPLAY_POLL_TIMEOUT_MS}ms (displays=$visibleIds, daemonDisplay=${daemonDisplay.displayId ?: "none"}/${daemonDisplay.name ?: "-"}, $cbSummary, $projSummary, sent=$sentSummary)"
            logWarn(msg)
            return TransportResult(
                ok = false,
                terminalError = ClusterRetryEngine.TERMINAL_NO_CLUSTER_DISPLAY,
                detail = msg,
            )
        }

        val shown = host.show(resolved.first, resolved.second, mode)
        if (!shown) {
            val fallbackOk = launchFallbackActivity(context, resolved.second.displayId ?: -1, mode)
            if (!fallbackOk) {
                val msg = "Presentation falhou em ${resolved.second.summary()} e Activity fallback também falhou"
                logWarn(msg)
                return TransportResult(ok = false, detail = msg)
            }
        }
        return TransportResult(
            ok = true,
            displayId = resolved.second.displayId ?: -1,
            detail = "Qt Fission ativo em ${resolved.second.summary()}",
        )
    }

    override fun switchMode(mode: ClusterMode): TransportResult {
        val daemon = ClusterDaemonManager.controller(context)
        if (daemon.snapshot().status != ClusterDaemonStatus.ACTIVE) {
            return start(mode)
        }
        val cmd = if (mode == ClusterMode.SPLIT_SCREEN) {
            AutoContainerController.CMD_SPLIT_SCREEN
        } else {
            AutoContainerController.CMD_FULLSCREEN
        }
        val res = daemon.sendWhitelistedRawBlocking(cmd)
        if (!res.success) {
            return TransportResult(ok = false, detail = "Falha ao alternar modo Qt ($cmd): ${res.detail}")
        }
        host.updateDisplayMode(mode)
        val id = host.currentDisplayId().takeIf { it > 0 }
            ?: displayTracker.resolveBestExternalDisplay()?.second?.displayId
            ?: -1
        return TransportResult(ok = true, displayId = id, detail = "Modo alternado para ${mode.label}")
    }

    override fun stop(reason: String): TransportResult {
        host.dismiss(emitClosed = false, reason = reason)
        val daemon = ClusterDaemonManager.controller(context)
        val restored = daemon.restorePanelBydBlocking()
        val prevNavi = prefs.savedNaviType
        if (prevNavi != null && prevNavi in 1..4) {
            val resNavi = daemon.restoreNaviTypeBlocking(prevNavi)
            if (resNavi.success) prefs.savedNaviType = null
        }
        return TransportResult(
            ok = restored,
            displayId = -1,
            detail = if (restored) "Painel BYD restaurado (18 → 0)" else "Falha parcial ao restaurar 18 → 0",
        )
    }

    override fun onWatchdogTick() {
        if (prefs.clusterEnabled && !host.isShowing() && !SecondaryClusterActivity.isActive.get()) {
            val resolved = displayTracker.resolveBestExternalDisplay() ?: return
            host.show(resolved.first, resolved.second, prefs.selectedMode)
        }
    }

    private fun resolveAnyClusterDisplay(
        daemon: com.bydmax.app.cluster.ClusterDaemonControllerClient,
    ): Pair<Display, SecondaryDisplayInfo>? {
        val dm = context.getSystemService(DisplayManager::class.java)
        displayTracker.resolveBestExternalDisplay()?.let { return it }
        com.bydmax.app.cluster.ClusterDisplayResolver.resolveDisplay(dm)?.let { return it }
        val daemonInfo = daemon.snapshot().displayInfo
        val daemonId = daemonInfo.displayId
        if (daemonInfo.available && daemonId != null && daemonId > Display.DEFAULT_DISPLAY && dm != null) {
            val found = runCatching { dm.getDisplay(daemonId) }.getOrNull()
            if (found != null) return found to daemonInfo
        }
        return null
    }

    private fun pollDisplay(
        daemon: com.bydmax.app.cluster.ClusterDaemonControllerClient,
        timeoutMs: Long,
        intervalMs: Long,
    ): Pair<Display, SecondaryDisplayInfo>? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            val candidate = resolveAnyClusterDisplay(daemon)
            if (candidate != null) return candidate
            try { Thread.sleep(intervalMs) } catch (_: InterruptedException) { break }
        }
        return resolveAnyClusterDisplay(daemon)
    }

    private fun describeCurrentDisplays(): String {
        val dm = context.getSystemService(DisplayManager::class.java) ?: return "[DisplayManager=null]"
        val ids = runCatching { dm.displays.map { it.displayId } }.getOrDefault(emptyList())
        return ids.toString()
    }

    private fun logWarn(msg: String) {
        ClusterDiagnosticLog.shared.append("[QT-FISSION] $msg")
        try { android.util.Log.w("ClusterEngine", msg) } catch (_: Throwable) {}
    }

    companion object {
        const val DISPLAY_POLL_TIMEOUT_MS = 8_000L
        const val DISPLAY_POLL_INTERVAL_MS = 250L
        const val CONTAINER_SERVICE_PKG = "com.byd.containerservice"

        /**
         * Ordem alternativa estritamente whitelisted (`29 -> 35 -> 16`, >= 1100 ms):
         * seleciona perfil 8.8" (`29`), cria o `VirtualDisplay` (`35`) e entra em standby (`16`).
         * Nunca inclui `30` (12.3" / 1920x720) nem `31` (10.25"), que seguem bloqueados.
         */
        val FALLBACK_DISPLAY_WAKE_SEQUENCE: List<Int> = listOf(
            AutoContainerController.CMD_PROFILE_8_8,
            AutoContainerController.CMD_CREATE_VIRTUAL_DISPLAY,
            AutoContainerController.CMD_FULLSCREEN,
        )

        /** Sequência limpa com perfil `SCREEN_8_8` (`29`) quando `displays=[0]`. */
        internal fun buildQtWakeSequence(
            mode: ClusterMode,
            displayAlreadyExists: Boolean,
        ): List<Int> = if (!displayAlreadyExists) {
            if (mode == ClusterMode.SPLIT_SCREEN) {
                listOf(
                    AutoContainerController.CMD_PROFILE_8_8,
                    AutoContainerController.CMD_FULLSCREEN,
                    AutoContainerController.CMD_CREATE_VIRTUAL_DISPLAY,
                    AutoContainerController.CMD_SPLIT_SCREEN,
                )
            } else {
                listOf(
                    AutoContainerController.CMD_PROFILE_8_8,
                    AutoContainerController.CMD_FULLSCREEN,
                    AutoContainerController.CMD_CREATE_VIRTUAL_DISPLAY,
                )
            }
        } else {
            if (mode == ClusterMode.SPLIT_SCREEN) {
                listOf(
                    AutoContainerController.CMD_FULLSCREEN,
                    AutoContainerController.CMD_SPLIT_SCREEN,
                )
            } else {
                listOf(AutoContainerController.CMD_FULLSCREEN)
            }
        }

        private val DUAL_OS_TOKENS = listOf("6125f", "di3.0", "di4.0", "dilink3", "dilink4")

        /**
         * Avalia se a central atual é compatível com `QtFissionTransport` **sem exigir** display
         * secundário previamente ativo (no DiLink 3.0 Dual-OS o próprio `16->35`/`17` cria o display).
         */
        internal fun evaluateAvailability(
            fissionSingleOs: String,
            inswver: String,
            deviceInfo: String,
            daemonAutoContainerAvailable: Boolean,
            externalDisplayNames: List<String>,
            hasContainerServicePkg: Boolean,
        ): Pair<Boolean, String> {
            val singleOs = fissionSingleOs.trim()
            val ver = inswver.trim()
            val dev = deviceInfo.trim()
            val diagSuffix = "fission_single_os=${singleOs.ifEmpty { "n/d" }}, inswver=${ver.ifEmpty { "n/d" }}, device=${dev.take(40).ifEmpty { "n/d" }}"

            if (daemonAutoContainerAvailable) {
                return true to "daemon:AutoContainer ($diagSuffix)"
            }
            if (singleOs == "0") {
                return true to "fission_single_os=0 ($diagSuffix)"
            }
            if (externalDisplayNames.any { it.contains("fission_", ignoreCase = true) }) {
                return true to "display:fission_* ($diagSuffix)"
            }
            val verLower = ver.lowercase()
            if (DUAL_OS_TOKENS.any { verLower.contains(it) }) {
                return true to "inswver=$ver ($diagSuffix)"
            }
            val devLower = dev.lowercase()
            if (DUAL_OS_TOKENS.any { devLower.contains(it) }) {
                return true to "device_match ($diagSuffix)"
            }
            // Se explicitamente Single-OS (fission_single_os=1), não assume Qt Dual-OS apenas pelo pacote
            if (singleOs != "1" && hasContainerServicePkg) {
                return true to "pkg:$CONTAINER_SERVICE_PKG ($diagSuffix)"
            }
            return false to "indisponível ($diagSuffix)"
        }

        fun defaultReadSystemProp(key: String): String = try {
            val sp = Class.forName("android.os.SystemProperties")
            val get = sp.getMethod("get", String::class.java, String::class.java)
            (get.invoke(null, key, "") as? String).orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }
}

/**
 * 2) `NativePresentationTransport` — displays secundários com `FLAG_PRESENTATION` sem depender de `AutoContainer` Qt.
 */
class NativePresentationTransport(
    private val context: Context,
    private val displayTracker: ClusterDisplayTracker,
    private val host: ClusterPresentationHost,
    private val prefs: ClusterEnginePrefs,
) : ClusterTransportStrategy {

    override val id: String = "native_presentation"
    override val label: String = "Presentation Nativa"
    override val supportsSplitScreen: Boolean = false

    override fun isAvailable(): Boolean {
        val dm = context.getSystemService(DisplayManager::class.java) ?: return false
        return dm.displays.any {
            displayTracker.isTrackedSecondaryDisplay(it.displayId) &&
                (it.flags and Display.FLAG_PRESENTATION) != 0
        }
    }

    override fun start(mode: ClusterMode): TransportResult {
        val resolved = displayTracker.resolveBestExternalDisplay()
            ?: return TransportResult(
                ok = false,
                terminalError = ClusterRetryEngine.TERMINAL_NO_CLUSTER_DISPLAY,
                detail = "Nenhum display com FLAG_PRESENTATION disponível",
            )
        val daemon = ClusterDaemonManager.controller(context)
        if (daemon.snapshot().status == ClusterDaemonStatus.ACTIVE) {
            daemon.readNaviTypeBlocking()?.let { prev -> if (prev in 1..4) prefs.savedNaviType = prev }
        }
        val ok = host.show(resolved.first, resolved.second, ClusterMode.FULL_SCREEN)
        return if (ok) {
            TransportResult(ok = true, displayId = resolved.second.displayId ?: -1, detail = "Presentation nativa ativa")
        } else {
            TransportResult(ok = false, detail = "Falha ao abrir Presentation nativa")
        }
    }

    override fun switchMode(mode: ClusterMode): TransportResult = start(mode)

    override fun stop(reason: String): TransportResult {
        host.dismiss(emitClosed = false, reason = reason)
        val prevNavi = prefs.savedNaviType
        if (prevNavi != null && prevNavi in 1..4) {
            val res = ClusterDaemonManager.controller(context).restoreNaviTypeBlocking(prevNavi)
            if (res.success) prefs.savedNaviType = null
        }
        return TransportResult(ok = true, displayId = -1, detail = "Presentation nativa encerrada")
    }

    override fun onWatchdogTick() {
        if (prefs.clusterEnabled && !host.isShowing()) {
            val resolved = displayTracker.resolveBestExternalDisplay() ?: return
            host.show(resolved.first, resolved.second, ClusterMode.FULL_SCREEN)
        }
    }
}

/**
 * 3) `FreeformDirectTransport` — multimídias com freeform no display secundário + checagem leve a cada 3 s.
 */
class FreeformDirectTransport(
    private val context: Context,
    private val displayTracker: ClusterDisplayTracker,
    private val prefs: ClusterEnginePrefs,
) : ClusterTransportStrategy {

    override val id: String = "freeform_direct"
    override val label: String = "Freeform Direto"
    override val supportsSplitScreen: Boolean = false

    @Volatile
    private var lastCheckElapsedMs: Long = 0L

    override fun isAvailable(): Boolean {
        val hasFreeform = context.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)
        return hasFreeform && displayTracker.currentExternalDisplays().isNotEmpty()
    }

    override fun start(mode: ClusterMode): TransportResult {
        val resolved = displayTracker.resolveBestExternalDisplay()
            ?: return TransportResult(
                ok = false,
                terminalError = ClusterRetryEngine.TERMINAL_NO_CLUSTER_DISPLAY,
                detail = "Display secundário ausente para freeform",
            )
        val targetId = resolved.second.displayId ?: -1
        val ok = launchFallbackActivity(context, targetId, ClusterMode.FULL_SCREEN)
        lastCheckElapsedMs = SystemClock.elapsedRealtime()
        return if (ok) {
            TransportResult(ok = true, displayId = targetId, detail = "Freeform ativo no display $targetId")
        } else {
            TransportResult(ok = false, detail = "Falha ao abrir SecondaryClusterActivity em freeform")
        }
    }

    override fun switchMode(mode: ClusterMode): TransportResult = start(mode)

    override fun stop(reason: String): TransportResult {
        val closeIntent = Intent(ClusterEngineIntents.ACTION_CLOSE_CLUSTER)
            .setPackage(context.packageName)
            .putExtra(ClusterEngineIntents.EXTRA_REASON, reason)
        context.sendBroadcast(closeIntent)
        return TransportResult(ok = true, displayId = -1, detail = "Freeform encerrado")
    }

    /** Verificação leve periódica (a cada 3 s) confirmando que a task permanece no display secundário. */
    override fun onWatchdogTick() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastCheckElapsedMs < FREEFORM_CHECK_INTERVAL_MS) return
        lastCheckElapsedMs = now
        if (!prefs.clusterEnabled) return
        val expectedId = prefs.activeDisplayId
        if (!SecondaryClusterActivity.isActive.get() || SecondaryClusterActivity.activeDisplayId != expectedId) {
            ClusterDiagnosticLog.shared.append("[FREEFORM] Task ausente no display $expectedId -> reabrindo")
            if (expectedId > 0) {
                launchFallbackActivity(context, expectedId, ClusterMode.FULL_SCREEN)
            }
        }
    }

    companion object {
        const val FREEFORM_CHECK_INTERVAL_MS = 3_000L
    }
}

/**
 * 4) `VirtualDisplayTransport` — fallback controlado usando `VirtualDisplay` + `SYSTEM_ALERT_WINDOW`.
 */
class VirtualDisplayTransport(
    private val context: Context,
    private val displayTracker: ClusterDisplayTracker,
    private val host: ClusterPresentationHost,
) : ClusterTransportStrategy {

    override val id: String = "virtual_display"
    override val label: String = "VirtualDisplay (Overlay)"
    override val supportsSplitScreen: Boolean = false
    override val requiresPreExistingDisplay: Boolean = false

    @Volatile
    private var virtualDisplay: VirtualDisplay? = null

    @Volatile
    private var imageReader: ImageReader? = null

    override fun isAvailable(): Boolean = Settings.canDrawOverlays(context)

    override fun start(mode: ClusterMode): TransportResult {
        if (!Settings.canDrawOverlays(context)) {
            return TransportResult(ok = false, detail = "Permissão SYSTEM_ALERT_WINDOW necessária para VirtualDisplay")
        }
        stop("virtual_restart")
        return try {
            val dm = context.getSystemService(DisplayManager::class.java)
                ?: return TransportResult(ok = false, detail = "DisplayManager indisponível")
            val reader = ImageReader.newInstance(1280, 480, PixelFormat.RGBA_8888, 2)
            imageReader = reader
            val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
            val vd = dm.createVirtualDisplay("bydmax_cluster_vd", 1280, 480, 320, reader.surface, flags)
            virtualDisplay = vd
            val display = vd.display
            displayTracker.registerOwnVirtualDisplay(display.displayId)
            val info = SecondaryDisplayInfo(
                available = true,
                displayId = display.displayId,
                name = display.name,
                width = 1280,
                height = 480,
                dpi = 320,
            )
            val ok = host.show(display, info, ClusterMode.FULL_SCREEN)
            if (ok) {
                TransportResult(ok = true, displayId = display.displayId, detail = "VirtualDisplay ativo (ID ${display.displayId})")
            } else {
                stop("virtual_show_failed")
                TransportResult(ok = false, detail = "Falha ao exibir Presentation no VirtualDisplay")
            }
        } catch (t: Throwable) {
            stop("virtual_error")
            TransportResult(ok = false, detail = "Erro VirtualDisplay: ${t.message}")
        }
    }

    override fun switchMode(mode: ClusterMode): TransportResult = start(mode)

    override fun stop(reason: String): TransportResult {
        host.dismiss(emitClosed = false, reason = reason)
        virtualDisplay?.let { vd ->
            try { displayTracker.unregisterOwnVirtualDisplay(vd.display.displayId) } catch (_: Throwable) {}
            try { vd.release() } catch (_: Throwable) {}
        }
        virtualDisplay = null
        try { imageReader?.close() } catch (_: Throwable) {}
        imageReader = null
        return TransportResult(ok = true, displayId = -1, detail = "VirtualDisplay liberado")
    }
}

/** Seletor automático multi-multimídia respeitando a ordem de prioridade. */
class ClusterTransportSelector(
    private val strategies: List<ClusterTransportStrategy>,
) {
    fun select(): ClusterTransportStrategy =
        strategies.firstOrNull { it.isAvailable() } ?: strategies.last()
}

private fun launchFallbackActivity(context: Context, displayId: Int, mode: ClusterMode): Boolean = try {
    val intent = Intent(context, SecondaryClusterActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(SecondaryClusterActivity.EXTRA_CLUSTER_MODE, mode.name)
    if (Build.VERSION.SDK_INT >= 26 && displayId > 0) {
        val opts = ActivityOptions.makeBasic().setLaunchDisplayId(displayId)
        context.startActivity(intent, opts.toBundle())
    } else {
        context.startActivity(intent)
    }
    true
} catch (_: Throwable) {
    false
}
