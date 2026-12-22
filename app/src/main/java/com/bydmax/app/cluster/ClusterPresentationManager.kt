package com.bydmax.app.cluster

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.bydmax.app.ClusterTelemetryBridge
import com.bydmax.app.cluster.ui.ClusterSkinHost
import com.bydmax.app.ui.theme.DashboardTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * `Presentation` Compose vinculada dinamicamente ao display secundário do cluster.
 *
 * Mantém uma única superfície viva enquanto o modo for `16` ou `17`: todas as alterações de skin,
 * tema, estilo de cor, página central, grade de calibração e Safe Area propagam via `StateFlow`
 * sem recriar a janela, sem piscar e sem reiniciar o daemon `app_process64`.
 */
private class ClusterPresentation(
    outerContext: Context,
    display: Display,
    private val preferences: ClusterPreferencesRepository,
    private val telemetryBridge: ClusterTelemetryBridge,
    private val displayModeFlow: StateFlow<ClusterDisplayMode>,
    private val displayInfoFlow: StateFlow<SecondaryDisplayInfo>,
    private val kartEngine: ClusterKartEngine,
) : Presentation(outerContext, display), LifecycleOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private var savedStateAttached = false

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    override fun onCreate(savedInstanceState: Bundle?) {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        super.onCreate(savedInstanceState)
        if (!savedStateAttached) {
            savedStateRegistryController.performAttach()
            savedStateAttached = true
        }
        savedStateRegistryController.performRestore(savedInstanceState)

        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.BLACK))
            setFormat(PixelFormat.OPAQUE)
            addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            )
            if (Settings.canDrawOverlays(context)) {
                setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            }
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
            )
            decorView.setViewTreeLifecycleOwner(this@ClusterPresentation)
            decorView.setViewTreeSavedStateRegistryOwner(this@ClusterPresentation)
        }

        val composeView = ComposeView(context).apply {
            setViewTreeLifecycleOwner(this@ClusterPresentation)
            setViewTreeSavedStateRegistryOwner(this@ClusterPresentation)
            setContent {
                DashboardTheme {
                    val config by preferences.config.collectAsState()
                    val telemetry by telemetryBridge.telemetry.collectAsState()
                    val mode by displayModeFlow.collectAsState()
                    val info by displayInfoFlow.collectAsState()
                    val kart by kartEngine.state.collectAsState()

                    LaunchedEffect(kart.lapRunning) {
                        while (kart.lapRunning) {
                            kartEngine.tick(SystemClock.elapsedRealtime())
                            delay(40L)
                        }
                    }

                    ClusterSkinHost(
                        telemetry = telemetry,
                        config = config,
                        activeDisplayMode = mode,
                        kartState = kart,
                        displayInfo = info,
                        onAutoCycleAdvance = {
                            preferences.stepCenterPage(+1, telemetry.availableCenterPages())
                        },
                    )
                }
            }
        }
        if (lifecycleRegistry.currentState == Lifecycle.State.INITIALIZED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        }
        setContentView(composeView)
    }

    override fun onStart() {
        super.onStart()
        if (lifecycleRegistry.currentState == Lifecycle.State.CREATED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        }
        if (lifecycleRegistry.currentState == Lifecycle.State.STARTED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
    }

    override fun onStop() {
        if (lifecycleRegistry.currentState == Lifecycle.State.RESUMED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
        if (lifecycleRegistry.currentState == Lifecycle.State.STARTED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        super.onStop()
    }

    override fun dismiss() {
        when (lifecycleRegistry.currentState) {
            Lifecycle.State.RESUMED -> {
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            }
            Lifecycle.State.STARTED -> {
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            }
            Lifecycle.State.CREATED -> {
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            }
            Lifecycle.State.INITIALIZED,
            Lifecycle.State.DESTROYED,
            -> Unit
        }
        super.dismiss()
    }
}

/**
 * Resolve dinamicamente o display do cluster procurando por qualquer display virtual com prefixo
 * `fission_` (ex.: `fission_bg_xdjaVirtualSurface`, `fission_magicsentry`) ou fallback
 * `FLAG_PRESENTATION` não-primário. Nunca usa `displayId` fixo.
 */
object ClusterDisplayResolver {
    const val FISSION_PREFIX = "fission_"

    data class DisplayCandidate(
        val displayId: Int,
        val name: String?,
        val flags: Int,
        val width: Int,
        val height: Int,
        val dpi: Int,
    )

    fun selectCandidate(candidates: List<DisplayCandidate>): DisplayCandidate? {
        val secondary = candidates.filter { it.displayId != Display.DEFAULT_DISPLAY }
        if (secondary.isEmpty()) return null
        secondary.firstOrNull {
            val n = it.name ?: return@firstOrNull false
            n.startsWith(FISSION_PREFIX, ignoreCase = true) || n.contains(FISSION_PREFIX, ignoreCase = true)
        }?.let { return it }
        secondary.firstOrNull { (it.flags and Display.FLAG_PRESENTATION) != 0 }?.let { return it }
        return secondary.first()
    }

    fun resolveDisplay(displayManager: DisplayManager?): Pair<Display, SecondaryDisplayInfo>? {
        val displays = displayManager?.displays ?: return null
        val mapped = displays.map { d ->
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            d.getRealMetrics(metrics)
            d to DisplayCandidate(
                displayId = d.displayId,
                name = d.name,
                flags = d.flags,
                width = metrics.widthPixels,
                height = metrics.heightPixels,
                dpi = metrics.densityDpi,
            )
        }
        val selected = selectCandidate(mapped.map { it.second }) ?: return null
        val display = mapped.first { it.second.displayId == selected.displayId }.first
        val info = SecondaryDisplayInfo(
            available = true,
            displayId = selected.displayId,
            name = selected.name,
            width = selected.width,
            height = selected.height,
            dpi = selected.dpi,
        )
        return display to info
    }
}

/**
 * Coordena o ciclo de vida da `ClusterPresentation` no display secundário do cluster
 * em sincronia com o `ClusterDaemonControllerClient` sem interferir no protocolo `AutoContainer`.
 */
class ClusterPresentationManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val displayManager = appContext.getSystemService(DisplayManager::class.java)
    private val preferences = ClusterPreferencesRepository.shared(appContext)
    private val telemetryBridge = ClusterTelemetryBridge.shared(appContext)
    private val kartEngine = ClusterKartEngine.shared
    private val gForceProvider = ClusterGForceProvider(appContext, kartEngine)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val manualRestoreMutex = AtomicBoolean(false)

    private val _activeDisplayMode = MutableStateFlow(ClusterDisplayMode.FULL_16)
    val activeDisplayMode: StateFlow<ClusterDisplayMode> = _activeDisplayMode.asStateFlow()

    private val _displayInfo = MutableStateFlow(SecondaryDisplayInfo.unavailable())
    val displayInfo: StateFlow<SecondaryDisplayInfo> = _displayInfo.asStateFlow()

    private val _presentationShowing = MutableStateFlow(false)
    val presentationShowing: StateFlow<Boolean> = _presentationShowing.asStateFlow()

    private val mountStateMachine: ClusterMountStateMachine = ClusterMountStateMachine(
        actions = object : ClusterMountActions {
            override fun checkCapability(): Pair<Boolean, String> {
                val ctrl = ClusterDaemonManager.controller(appContext)
                val snap = ctrl.snapshot()
                if (snap.status != ClusterDaemonStatus.ACTIVE) {
                    return false to "Daemon app_process64 inativo (inicie o daemon antes de montar)"
                }
                if (!snap.autoContainerAvailable) {
                    return false to "Serviço AutoContainer indisponível neste veículo"
                }
                return true to "AutoContainer disponível no daemon uid 2000"
            }

            override fun dumpInterfaceSignatures(): List<String> {
                val sigs = ClusterDaemonManager.controller(appContext).dumpSignaturesBlocking()
                if (sigs.isNotEmpty()) {
                    ClusterDiagnosticLog.shared.append("[IAutoContainer] Assinaturas: ${sigs.joinToString(" | ")}")
                }
                return sigs
            }

            override fun registerCallback(): AutoContainerCallResult =
                ClusterDaemonManager.controller(appContext).registerCallbackBlocking()

            override fun queryProjectionDisplayInfo(): AutoContainerCallResult =
                ClusterDaemonManager.controller(appContext).queryProjectionDisplayInfoBlocking()

            override fun sendWhitelistedCommand(cmd: Int): AutoContainerCallResult =
                ClusterDaemonManager.controller(appContext).sendWhitelistedRawBlocking(cmd)

            override fun pollVirtualDisplay(): SecondaryDisplayInfo {
                val local = ClusterDisplayResolver.resolveDisplay(displayManager)?.second
                if (local != null && local.available && local.displayId != null) {
                    _displayInfo.value = local
                    return local
                }
                val fromDaemon = ClusterDaemonManager.controller(appContext).snapshot().displayInfo
                if (fromDaemon.available && fromDaemon.displayId != null) {
                    _displayInfo.value = fromDaemon
                    return fromDaemon
                }
                return SecondaryDisplayInfo.unavailable("Aguardando display virtual")
            }

            override fun launchHostOnDisplay(
                displayId: Int,
                displayInfo: SecondaryDisplayInfo,
            ): Pair<Boolean, String> {
                val resolved = ClusterDisplayResolver.resolveDisplay(displayManager)
                val targetDisplay = resolved?.first
                    ?: return false to "Display $displayId indisponível no DisplayManager"
                var opened = false
                val latch = java.util.concurrent.CountDownLatch(1)
                mainHandler.post {
                    opened = openPresentationOnDisplay(targetDisplay, displayInfo)
                    latch.countDown()
                }
                latch.await(3, java.util.concurrent.TimeUnit.SECONDS)
                return opened to if (opened) "ClusterPresentation anexada" else "Falha ao abrir ClusterPresentation"
            }

            override fun verifyFullscreenAttached(displayId: Int): Pair<Boolean, SecondaryDisplayInfo> {
                val info = ClusterDisplayResolver.resolveDisplay(displayManager)?.second ?: _displayInfo.value
                val attachedOk = presentation?.isShowing == true && boundDisplayId == displayId
                return attachedOk to info
            }

            override fun closeLocalHost() {
                boundDisplayId = null
                mainHandler.post { dismissPresentation() }
            }
        },
        log = ClusterDiagnosticLog.shared,
    )

    val mountState: StateFlow<ClusterMountState> = mountStateMachine.state

    private var presentation: ClusterPresentation? = null
    private var boundDisplayId: Int? = null
    private var attached = false
    private var telemetryJob: Job? = null
    private var configJob: Job? = null

    private val daemonListener: (ClusterDaemonSnapshot) -> Unit = { snap ->
        mainHandler.post { syncWithDaemon(snap) }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) {
                mainHandler.post {
                    refreshDetectedDisplayInfo()
                    syncWithDaemon(ClusterDaemonManager.controller(appContext).snapshot())
                }
            }
        }

        override fun onDisplayRemoved(displayId: Int) {
            if (displayId == boundDisplayId) {
                boundDisplayId = null
                mainHandler.post { dismissPresentation() }
                scope.launch { mountStateMachine.onVirtualDisplayLost() }
            }
        }

        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) {
                mainHandler.post { refreshDetectedDisplayInfo() }
            }
        }
    }

    fun attach() {
        if (attached) return
        attached = true
        refreshDetectedDisplayInfo()
        ClusterDaemonManager.controller(appContext).addListener(daemonListener)
        displayManager?.registerDisplayListener(displayListener, mainHandler)

        telemetryJob = scope.launch {
            telemetryBridge.telemetry.collect { tel ->
                kartEngine.onTelemetrySample(tel.speedKmh, tel.powerKw, SystemClock.elapsedRealtime())
            }
        }
        configJob = scope.launch {
            preferences.config.collect { cfg ->
                SteeringProbeManager.configureWheelControl(
                    probeEnabled = cfg.steeringProbeEnabled,
                    wheelPageControlEnabled = cfg.wheelPageControlEnabled,
                    onStepPage = { delta ->
                        preferences.stepCenterPage(delta, telemetryBridge.telemetry.value.availableCenterPages())
                    },
                )
                SteeringProbeManager.setBroadcastListening(
                    appContext,
                    cfg.steeringProbeEnabled || cfg.wheelPageControlEnabled,
                )
                if (cfg.skinId == ClusterSkinId.KART) {
                    gForceProvider.start()
                } else {
                    gForceProvider.stop()
                }
            }
        }
    }

    fun detachAndDismiss() {
        if (!attached) return
        attached = false
        ClusterDaemonManager.controller(appContext).removeListener(daemonListener)
        displayManager?.unregisterDisplayListener(displayListener)
        telemetryJob?.cancel()
        configJob?.cancel()
        SteeringProbeManager.setBroadcastListening(appContext, false)
        gForceProvider.stop()
        boundDisplayId = null
        mainHandler.post { dismissPresentation() }
    }

    fun refreshDetectedDisplayInfo(): SecondaryDisplayInfo {
        val resolved = ClusterDisplayResolver.resolveDisplay(displayManager)?.second
        if (resolved != null) {
            _displayInfo.value = resolved
            Log.i(TAG, "Cluster display detectado dinamicamente: ${resolved.summary()}")
            return resolved
        }
        return _displayInfo.value
    }

    /** Executa a máquina de estados determinística (`STEP_01 -> STEP_07 -> CLUSTER_ACTIVE`) em background. */
    fun startMountSequence(mode: ClusterMode = ClusterMode.FULLSCREEN) {
        _activeDisplayMode.value = ClusterDisplayMode.fromClusterMode(mode)
        scope.launch {
            mountStateMachine.mount(mode = mode)
        }
    }

    /** Fecha a `ClusterPresentation` e envia exatamente uma restauração `18 -> (~1,1 s) -> 0` via daemon uid 2000. */
    fun closeAndRestoreByd() {
        boundDisplayId = null
        mainHandler.post { dismissPresentation() }
        scope.launch {
            if (mountStateMachine.isClosing()) return@launch
            when (mountStateMachine.current().step) {
                ClusterMountStep.STEP_80_CLOSE_SEQUENCE,
                ClusterMountStep.STEP_90_FALLBACK_RESTORE -> return@launch
                ClusterMountStep.CLUSTER_ACTIVE -> {
                    mountStateMachine.closeOrdered()
                }
                else -> {
                    if (!manualRestoreMutex.compareAndSet(false, true)) return@launch
                    try {
                        ClusterDaemonManager.controller(appContext).restorePanelBydBlocking()
                        ClusterDiagnosticLog.shared.appendStep(
                            stepId = ClusterMountStep.STEP_90_FALLBACK_RESTORE.name,
                            elapsedMs = 0L,
                            dtMs = 0L,
                            displayInfo = _displayInfo.value,
                            rc = 0,
                            msg = "Restauração manual 18→0 executada",
                        )
                    } finally {
                        manualRestoreMutex.set(false)
                    }
                }
            }
        }
    }

    private fun openPresentationOnDisplay(targetDisplay: Display, effectiveInfo: SecondaryDisplayInfo): Boolean {
        val existing = presentation
        if (existing != null && existing.isShowing && boundDisplayId == targetDisplay.displayId) {
            return true
        }
        dismissPresentationOnly()
        return try {
            telemetryBridge.acquireClusterFeed()
            val created = ClusterPresentation(
                outerContext = appContext,
                display = targetDisplay,
                preferences = preferences,
                telemetryBridge = telemetryBridge,
                displayModeFlow = _activeDisplayMode,
                displayInfoFlow = _displayInfo,
                kartEngine = kartEngine,
            )
            created.show()
            presentation = created
            boundDisplayId = targetDisplay.displayId
            _presentationShowing.value = true
            Log.i(TAG, "ClusterPresentation ativa em ${effectiveInfo.summary()}")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Falha ao abrir ClusterPresentation: ${t.message}")
            dismissPresentationOnly()
            false
        }
    }

    private fun syncWithDaemon(snap: ClusterDaemonSnapshot) {
        val resolved = ClusterDisplayResolver.resolveDisplay(displayManager)
        val effectiveInfo = resolved?.second ?: snap.displayInfo
        if (effectiveInfo.available) {
            _displayInfo.value = effectiveInfo
        }

        val mountStep = mountStateMachine.current().step
        val externallyRestored = snap.status == ClusterDaemonStatus.STOPPED || snap.currentMode == ClusterMode.ORIGINAL_BYD
        if (externallyRestored) {
            mountStateMachine.resetToIdleExternally()
        }

        val shouldShow = snap.status == ClusterDaemonStatus.ACTIVE && (
            snap.currentMode == ClusterMode.FULLSCREEN ||
                snap.currentMode == ClusterMode.SPLIT_SCREEN ||
                mountStep == ClusterMountStep.CLUSTER_ACTIVE ||
                mountStep == ClusterMountStep.STEP_06_LAUNCH_HOST_ACTIVITY ||
                mountStep == ClusterMountStep.STEP_07_VERIFY_FULLSCREEN
            )

        if (!shouldShow) {
            dismissPresentation()
            return
        }

        // Atualiza modo ativo reativamente (sem recriar a superfície ao alternar 16 <-> 17!)
        if (snap.currentMode == ClusterMode.FULLSCREEN || snap.currentMode == ClusterMode.SPLIT_SCREEN) {
            _activeDisplayMode.value = ClusterDisplayMode.fromClusterMode(snap.currentMode)
        }

        val targetDisplay = resolved?.first
        if (targetDisplay == null) {
            dismissPresentation()
            return
        }

        openPresentationOnDisplay(targetDisplay, effectiveInfo)
    }

    // [CLUSTER-LAB-0.7.4] Abre a Presentation do BYD Max no display secundário (fission_* / displayId=1) para validação na Aba 5
    fun openLabPresentationOnSecondaryDisplay(
        timeoutMs: Long = 3_000L,
        pollIntervalMs: Long = 200L,
    ): Pair<Boolean, String> {
        attach()
        val deadline = SystemClock.elapsedRealtime() + timeoutMs.coerceAtLeast(200L)
        var resolved = ClusterDisplayResolver.resolveDisplay(displayManager)
        while (resolved == null && SystemClock.elapsedRealtime() < deadline) {
            try {
                Thread.sleep(pollIntervalMs.coerceAtLeast(50L))
            } catch (_: InterruptedException) {
                break
            }
            resolved = ClusterDisplayResolver.resolveDisplay(displayManager)
        }
        val target = resolved
            ?: return false to "Display secundário (fission_* / displayId=1) ausente no DisplayManager"
        _activeDisplayMode.value = ClusterDisplayMode.FULL_16
        _displayInfo.value = target.second
        var opened = false
        val latch = java.util.concurrent.CountDownLatch(1)
        mainHandler.post {
            opened = openPresentationOnDisplay(target.first, target.second)
            latch.countDown()
        }
        latch.await(3, java.util.concurrent.TimeUnit.SECONDS)
        return opened to if (opened) {
            "Presentation BYD Max ativa em ${target.second.summary()}"
        } else {
            "Falha ao abrir Presentation em ${target.second.summary()}"
        }
    }

    // [CLUSTER-LAB-0.7.4] Fecha/dispensa a Presentation do display secundário de forma limpa (Aba 5 / Dead-Man Switch)
    fun dismissLabPresentation() {
        mainHandler.post { dismissPresentation() }
    }

    private fun dismissPresentationOnly() {
        val hadPresentation = presentation != null
        try {
            presentation?.dismiss()
        } catch (_: Throwable) {
        }
        presentation = null
        if (hadPresentation) {
            telemetryBridge.releaseClusterFeed()
        }
    }

    private fun dismissPresentation() {
        dismissPresentationOnly()
        boundDisplayId = null
        _presentationShowing.value = false
    }

    companion object {
        private const val TAG = "BydMaxCluster"
        private val lock = Any()

        @Volatile
        private var instance: ClusterPresentationManager? = null

        @JvmStatic
        fun shared(context: Context): ClusterPresentationManager {
            val existing = instance
            if (existing != null) return existing
            return synchronized(lock) {
                instance ?: ClusterPresentationManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
