package com.bydmax.app.cluster

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.Window
import android.view.WindowManager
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * `Presentation` Compose vinculada ao display secundário (`displayId = 2`).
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
 * Coordena o ciclo de vida da `ClusterPresentation` no `displayId = 2` em sincronia com o
 * `ClusterDaemonControllerClient` sem interferir no protocolo `AutoContainer` (16/17/18).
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

    private val _activeDisplayMode = MutableStateFlow(ClusterDisplayMode.FULL_16)
    val activeDisplayMode: StateFlow<ClusterDisplayMode> = _activeDisplayMode.asStateFlow()

    private val _displayInfo = MutableStateFlow(SecondaryDisplayInfo.unavailable())
    val displayInfo: StateFlow<SecondaryDisplayInfo> = _displayInfo.asStateFlow()

    private val _presentationShowing = MutableStateFlow(false)
    val presentationShowing: StateFlow<Boolean> = _presentationShowing.asStateFlow()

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
                    syncWithDaemon(ClusterDaemonManager.controller(appContext).snapshot())
                }
            }
        }

        override fun onDisplayRemoved(displayId: Int) {
            if (displayId == boundDisplayId) {
                mainHandler.post { dismissPresentation() }
            }
        }

        override fun onDisplayChanged(displayId: Int) = Unit
    }

    fun attach() {
        if (attached) return
        attached = true
        ClusterDaemonManager.controller(appContext).addListener(daemonListener)
        displayManager?.registerDisplayListener(displayListener, mainHandler)

        telemetryJob = scope.launch {
            telemetryBridge.telemetry.collect { tel ->
                kartEngine.onTelemetrySample(tel.speedKmh, tel.powerKw, SystemClock.elapsedRealtime())
            }
        }
        configJob = scope.launch {
            preferences.config.collect { cfg ->
                ClusterDaemonManager.controller(appContext).setProfile30Enabled(cfg.enableProfile30)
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
        mainHandler.post { dismissPresentation() }
    }

    private fun syncWithDaemon(snap: ClusterDaemonSnapshot) {
        _displayInfo.value = snap.displayInfo
        val shouldShow = snap.status == ClusterDaemonStatus.ACTIVE &&
            (snap.currentMode == ClusterMode.FULLSCREEN || snap.currentMode == ClusterMode.SPLIT_SCREEN)

        if (!shouldShow) {
            dismissPresentation()
            return
        }

        // Atualiza modo ativo reativamente (sem recriar a Presentation ao alternar 16 <-> 17!)
        _activeDisplayMode.value = ClusterDisplayMode.fromClusterMode(snap.currentMode)

        val targetDisplay = resolveSecondaryDisplay(snap.displayInfo.displayId) ?: run {
            dismissPresentation()
            return
        }

        val existing = presentation
        if (existing != null && existing.isShowing && boundDisplayId == targetDisplay.displayId) {
            return
        }

        dismissPresentation()
        try {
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
        } catch (_: Throwable) {
            dismissPresentation()
        }
    }

    private fun resolveSecondaryDisplay(preferredId: Int?): Display? {
        val dm = displayManager ?: return null
        val all = dm.displays ?: return null
        if (preferredId != null) {
            all.firstOrNull { it.displayId == preferredId }?.let { return it }
        }
        all.firstOrNull { it.displayId == 2 }?.let { return it }
        return all.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }
    }

    private fun dismissPresentation() {
        try {
            presentation?.dismiss()
        } catch (_: Throwable) {
        }
        presentation = null
        boundDisplayId = null
        _presentationShowing.value = false
    }

    companion object {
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
