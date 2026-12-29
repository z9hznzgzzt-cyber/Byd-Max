package com.bydmax.app.cluster.engine

import android.app.Presentation
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.bydmax.app.carplay.CarPlayProviderManager
import com.bydmax.app.cluster.ClusterDiagnosticLog
import com.bydmax.app.cluster.ClusterDisplayMode
import com.bydmax.app.cluster.ClusterExperienceStateMachine
import com.bydmax.app.cluster.ClusterKartEngine
import com.bydmax.app.cluster.ClusterPreferencesRepository
import com.bydmax.app.cluster.ClusterSkinId
import com.bydmax.app.cluster.ClusterVehicleSignalEnricher
import com.bydmax.app.cluster.DualCardPage
import com.bydmax.app.cluster.HybridCardPage
import com.bydmax.app.cluster.SteeringProbeManager
import com.bydmax.app.cluster.SecondaryDisplayInfo
import com.bydmax.app.cluster.ui.CarPlayClusterBackgroundSurface
import com.bydmax.app.cluster.ui.ClusterSkinHost
import com.bydmax.app.ui.theme.DashboardTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Host Compose limpo para displays secundários (`Presentation` na Main Thread):
 * - Renderiza o tema único leve `SimpleClusterProjection`.
 * - Aplica fullscreen/imersivo real (`0x780` + `0x1706` + `getRealMetrics` `TOP|LEFT 0,0 w×h`) ANTES e DEPOIS de `show()`.
 * - Contador monotônico de geração (`AtomicLong`) descarta callbacks obsoletos.
 */
class ClusterPresentationHost(
    context: Context,
    private val onClosed: (displayId: Int, reason: String) -> Unit = { _, _ -> },
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val displayManager = appContext.getSystemService(DisplayManager::class.java)
    private val telemetryBridge = ClusterTelemetryBridge.shared(appContext)
    private val generation = AtomicLong(0L)
    private val closeReceiverRegistered = AtomicBoolean(false)

    private val _clusterMode = MutableStateFlow(ClusterMode.FULL_SCREEN)
    private val _displayInfo = MutableStateFlow(SecondaryDisplayInfo.unavailable())
    private val _showing = MutableStateFlow(false)
    val showing: StateFlow<Boolean> = _showing.asStateFlow()

    @Volatile
    private var presentation: EngineClusterPresentation? = null

    @Volatile
    private var activeDisplayId: Int = -1

    @Volatile
    private var activeGeneration: Long = -1L

    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ClusterEngineIntents.ACTION_CLOSE_CLUSTER) {
                val reason = intent.getStringExtra(ClusterEngineIntents.EXTRA_REASON) ?: "broadcast_close"
                dismiss(emitClosed = true, reason = reason)
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) {
            val expectedGen = activeGeneration
            if (displayId == activeDisplayId && expectedGen > 0L) {
                handleStaleGuardedClose(expectedGen, displayId, "display_removed")
            }
        }
    }

    fun isShowing(): Boolean = _showing.value && presentation?.isShowing == true

    fun currentDisplayId(): Int = activeDisplayId

    fun updateDisplayMode(mode: ClusterMode) {
        _clusterMode.value = mode
    }

    fun show(display: Display, info: SecondaryDisplayInfo, mode: ClusterMode): Boolean {
        ensureCloseReceiver()
        updateDisplayMode(mode)
        _displayInfo.value = info
        val myGen = generation.incrementAndGet()
        var opened = false
        val latch = CountDownLatch(1)
        mainHandler.post {
            opened = showOnMainThread(display, info, myGen)
            latch.countDown()
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            val completed = latch.await(3, TimeUnit.SECONDS)
            if (!completed) {
                logWarn("Timeout aguardando show() da Presentation na Main Thread")
            }
        }
        return opened
    }

    private fun showOnMainThread(display: Display, info: SecondaryDisplayInfo, myGen: Long): Boolean {
        if (myGen < generation.get()) return false
        dismissOnMainThread(emitClosed = false, reason = "replaced")
        return try {
            telemetryBridge.acquireClusterFeed()
            val created = EngineClusterPresentation(
                outerContext = appContext,
                targetDisplay = display,
                telemetryBridge = telemetryBridge,
                modeFlow = _clusterMode,
                displayInfoFlow = _displayInfo,
                onDismissCallback = {
                    handleStaleGuardedClose(myGen, display.displayId, "presentation_dismissed")
                },
            )
            // Aplica flags fullscreen/imersivas ANTES (com setType) e DEPOIS de show() (sem setType após show).
            created.applyFullscreenImmersive(display, allowSetType = true)
            created.show()
            created.applyFullscreenImmersive(display, allowSetType = false)
            presentation = created
            activeDisplayId = display.displayId
            activeGeneration = myGen
            _showing.value = true
            displayManager?.registerDisplayListener(displayListener, mainHandler)
            ClusterDiagnosticLog.shared.append("[PRESENTATION-HOST] Ativa gen=$myGen ${info.summary()}")
            true
        } catch (t: Throwable) {
            logWarn("Falha ao abrir Presentation: ${t.javaClass.simpleName}: ${t.message}")
            dismissOnMainThread(emitClosed = false, reason = "show_failed")
            false
        }
    }

    fun dismiss(emitClosed: Boolean = false, reason: String = "dismiss") {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dismissOnMainThread(emitClosed, reason)
        } else {
            mainHandler.post { dismissOnMainThread(emitClosed, reason) }
        }
    }

    private fun dismissOnMainThread(emitClosed: Boolean, reason: String) {
        val oldDisplayId = activeDisplayId
        val oldPresentation = presentation
        presentation = null
        activeDisplayId = -1
        activeGeneration = -1L
        _showing.value = false
        try {
            displayManager?.unregisterDisplayListener(displayListener)
        } catch (t: Throwable) {
            logWarn("Erro ao desregistrar DisplayListener: ${t.javaClass.simpleName}: ${t.message}")
        }
        if (oldPresentation != null) {
            try {
                oldPresentation.dismissInternal()
            } catch (t: Throwable) {
                logWarn("Erro ao fechar Presentation: ${t.javaClass.simpleName}: ${t.message}")
            }
            telemetryBridge.releaseClusterFeed()
            if (emitClosed) {
                emitClusterClosed(oldDisplayId, reason)
            }
        }
    }

    private fun handleStaleGuardedClose(callbackGen: Long, displayId: Int, reason: String) {
        if (callbackGen != activeGeneration) return
        activeGeneration = -1L
        activeDisplayId = -1
        _showing.value = false
        val old = presentation
        presentation = null
        if (old != null) {
            telemetryBridge.releaseClusterFeed()
        }
        try {
            displayManager?.unregisterDisplayListener(displayListener)
        } catch (t: Throwable) {
            logWarn("Erro ao desregistrar DisplayListener no close: ${t.javaClass.simpleName}: ${t.message}")
        }
        emitClusterClosed(displayId, reason)
    }

    private fun emitClusterClosed(displayId: Int, reason: String) {
        val intent = Intent(ClusterEngineIntents.ACTION_CLUSTER_CLOSED)
            .setPackage(appContext.packageName)
            .putExtra(ClusterEngineIntents.EXTRA_DISPLAY_ID, displayId)
            .putExtra(ClusterEngineIntents.EXTRA_REASON, reason)
        try {
            appContext.sendBroadcast(intent)
        } catch (t: Throwable) {
            logWarn("Erro ao enviar ACTION_CLUSTER_CLOSED: ${t.javaClass.simpleName}: ${t.message}")
        }
        onClosed(displayId, reason)
    }

    private fun ensureCloseReceiver() {
        if (!closeReceiverRegistered.compareAndSet(false, true)) return
        val filter = IntentFilter(ClusterEngineIntents.ACTION_CLOSE_CLUSTER)
        if (Build.VERSION.SDK_INT >= 33) {
            appContext.registerReceiver(closeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            appContext.registerReceiver(closeReceiver, filter)
        }
    }

    private fun logWarn(msg: String) {
        ClusterDiagnosticLog.shared.append("[PRESENTATION-HOST] $msg")
        try { Log.w("ClusterEngine", msg) } catch (_: Throwable) {}
    }

    private class EngineClusterPresentation(
        outerContext: Context,
        private val targetDisplay: Display,
        private val telemetryBridge: ClusterTelemetryBridge,
        private val modeFlow: StateFlow<ClusterMode>,
        private val displayInfoFlow: StateFlow<SecondaryDisplayInfo>,
        private val onDismissCallback: () -> Unit,
    ) : Presentation(outerContext, targetDisplay), LifecycleOwner, SavedStateRegistryOwner {

        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateRegistryController = SavedStateRegistryController.create(this)
        private var savedStateAttached = false
        private val suppressingCallback = AtomicBoolean(false)

        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

        @Suppress("DEPRECATION")
        fun applyFullscreenImmersive(display: Display, allowSetType: Boolean = false) {
            val win = window ?: return
            win.setBackgroundDrawable(ColorDrawable(Color.BLACK))
            win.setFormat(PixelFormat.OPAQUE)
            win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            win.addFlags(FULLSCREEN_WINDOW_FLAGS)
            if (allowSetType && Settings.canDrawOverlays(context)) {
                win.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            }
            val metrics = DisplayMetrics()
            display.getRealMetrics(metrics)
            val params = win.attributes
            params.gravity = Gravity.TOP or Gravity.LEFT
            params.x = 0
            params.y = 0
            params.width = metrics.widthPixels
            params.height = metrics.heightPixels
            win.attributes = params
            win.decorView.systemUiVisibility = IMMERSIVE_SYSTEM_UI_FLAGS
        }

        override fun onCreate(savedInstanceState: Bundle?) {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            super.onCreate(savedInstanceState)
            if (!savedStateAttached) {
                savedStateRegistryController.performAttach()
                savedStateAttached = true
            }
            savedStateRegistryController.performRestore(savedInstanceState)

            window?.apply {
                decorView.setViewTreeLifecycleOwner(this@EngineClusterPresentation)
                decorView.setViewTreeSavedStateRegistryOwner(this@EngineClusterPresentation)
            }
            applyFullscreenImmersive(targetDisplay, allowSetType = true)

            val preferences = ClusterPreferencesRepository.shared(context)
            val carPlayManager = CarPlayProviderManager.shared(context)
            val kartEngine = ClusterKartEngine.shared
            val composeView = ComposeView(context).apply {
                setViewTreeLifecycleOwner(this@EngineClusterPresentation)
                setViewTreeSavedStateRegistryOwner(this@EngineClusterPresentation)
                setContent {
                    DashboardTheme {
                        val rawTelemetry by telemetryBridge.telemetry.collectAsState()
                        val config by preferences.config.collectAsState()
                        val carPlayState by carPlayManager.uiState.collectAsState()
                        val mode by modeFlow.collectAsState()
                        val info by displayInfoFlow.collectAsState()
                        val kart by kartEngine.state.collectAsState()
                        var signalTick by remember { mutableIntStateOf(0) }

                        LaunchedEffect(Unit) {
                            while (true) {
                                delay(250L)
                                signalTick++
                            }
                        }

                        val telemetry = remember(rawTelemetry, signalTick) {
                            ClusterVehicleSignalEnricher.enrich(rawTelemetry)
                        }
                        val effectiveConfig = config.copy(
                            themeMode = preferences.resolveEffectiveThemeMode(config),
                        )
                        val cpSession = carPlayState.companionSession
                        val carPlayLive = carPlayState.isIntegrated && cpSession.isConnected
                        val carPlayStreamLive = carPlayLive && (cpSession.clusterStreamActive || cpSession.clusterActive || cpSession.clusterSurfaceAttached)

                        // Garante que a ponte IPC CarPlay4BydMax esteja vinculada mesmo abrindo o cluster direto
                        LaunchedEffect(config.skinId) {
                            if (config.skinId.usesCarPlayBackground) {
                                carPlayManager.refresh()
                            }
                        }

                        // Sincroniza Safe Area real do CarPlay para não exibir rota/marcador atrás dos balões/círculos
                        LaunchedEffect(config.skinId, config.dualCompactMode, info.width, info.height, carPlayLive) {
                            val safeInsets = ClusterExperienceStateMachine.safeAreaForSkin(
                                skin = config.skinId,
                                dualCompactMode = config.dualCompactMode,
                            )
                            if (safeInsets != null && carPlayLive) {
                                val wPx = info.width ?: 1280
                                val hPx = info.height ?: 480
                                carPlayManager.setClusterTarget(
                                    safeInsets.toClusterTarget(wPx, hPx, info.displayId ?: -1),
                                )
                            }
                        }

                        // Botões do volante trocam as telas do Computador de Bordo nos temas Híbrido e Dual
                        DisposableEffect(
                            config.skinId,
                            config.wheelPageControlEnabled,
                            config.tripComputerWheelControlEnabled,
                            config.steeringProbeEnabled,
                            config.hybridEnabledPages,
                            config.dualEnabledPages,
                            telemetry.isBevOnly,
                        ) {
                            val activeWheelControl = when (config.skinId) {
                                ClusterSkinId.CARPLAY_HYBRID,
                                ClusterSkinId.DUAL,
                                -> config.tripComputerWheelControlEnabled
                                else -> config.wheelPageControlEnabled
                            }
                            val shouldListen = activeWheelControl || config.steeringProbeEnabled
                            SteeringProbeManager.configureWheelControl(
                                probeEnabled = config.steeringProbeEnabled,
                                wheelPageControlEnabled = activeWheelControl,
                                onStepPage = { delta ->
                                    val cur = preferences.current()
                                    when (cur.skinId) {
                                        ClusterSkinId.CARPLAY_HYBRID -> preferences.stepHybridCardPage(
                                            delta = delta,
                                            availablePages = HybridCardPage.availablePages(
                                                isBevOnly = telemetry.isBevOnly,
                                                enabledPages = cur.hybridEnabledPages,
                                            ),
                                        )
                                        ClusterSkinId.DUAL -> preferences.stepDualCardPage(
                                            delta = delta,
                                            availablePages = DualCardPage.availablePages(
                                                isBevOnly = telemetry.isBevOnly,
                                                enabledPages = cur.dualEnabledPages,
                                            ),
                                        )
                                        else -> preferences.stepCenterPage(delta, telemetry.availableCenterPages())
                                    }
                                },
                            )
                            SteeringProbeManager.setBroadcastListening(context, shouldListen)
                            onDispose {
                                SteeringProbeManager.setBroadcastListening(context, false)
                            }
                        }

                        ClusterSkinHost(
                            telemetry = telemetry,
                            config = effectiveConfig,
                            activeDisplayMode = ClusterDisplayMode.fromClusterMode(mode.toLegacyMode()),
                            kartState = kart,
                            displayInfo = info,
                            carPlayConnected = carPlayLive,
                            carPlayStreamActive = carPlayStreamLive,
                            turnMetadata = carPlayState.companionTurn,
                            nowPlaying = carPlayState.companionNowPlaying,
                            onAutoCycleAdvance = {
                                val cur = preferences.current()
                                when (cur.skinId) {
                                    ClusterSkinId.CARPLAY_HYBRID -> preferences.stepHybridCardPage(
                                        delta = +1,
                                        availablePages = HybridCardPage.availablePages(
                                            isBevOnly = telemetry.isBevOnly,
                                            enabledPages = cur.hybridEnabledPages,
                                        ),
                                    )
                                    ClusterSkinId.DUAL -> preferences.stepDualCardPage(
                                        delta = +1,
                                        availablePages = DualCardPage.availablePages(
                                            isBevOnly = telemetry.isBevOnly,
                                            enabledPages = cur.dualEnabledPages,
                                        ),
                                    )
                                    else -> preferences.stepCenterPage(+1, telemetry.availableCenterPages())
                                }
                            },
                            backgroundLayer = {
                                CarPlayClusterBackgroundSurface(
                                    dpi = info.dpi ?: 320,
                                    onSurfaceAvailable = { surface, w, h, dpi ->
                                        val cur = preferences.current()
                                        val safeInsets = ClusterExperienceStateMachine.safeAreaForSkin(
                                            skin = cur.skinId,
                                            dualCompactMode = cur.dualCompactMode,
                                        )
                                        if (safeInsets != null) {
                                            carPlayManager.setClusterTarget(
                                                safeInsets.toClusterTarget(w, h, info.displayId ?: -1),
                                            )
                                        }
                                        carPlayManager.attachClusterBackgroundSurface(surface, w, h, dpi)
                                    },
                                    onSurfaceDestroyed = {
                                        carPlayManager.detachClusterBackgroundSurface()
                                    },
                                )
                            },
                        )
                    }
                }
            }
            if (lifecycleRegistry.currentState == Lifecycle.State.INITIALIZED) {
                lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            }
            setContentView(composeView)
            applyFullscreenImmersive(targetDisplay, allowSetType = false)
            setOnDismissListener {
                if (!suppressingCallback.get()) {
                    onDismissCallback()
                }
            }
        }

        override fun onStart() {
            super.onStart()
            applyFullscreenImmersive(targetDisplay, allowSetType = false)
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

        fun dismissInternal() {
            suppressingCallback.set(true)
            dismiss()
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
                Lifecycle.State.CREATED -> lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
                Lifecycle.State.INITIALIZED, Lifecycle.State.DESTROYED -> Unit
            }
            super.dismiss()
        }
    }

    companion object {
        /** `FLAG_FULLSCREEN (0x400) | FLAG_LAYOUT_NO_LIMITS (0x200) | FLAG_LAYOUT_IN_SCREEN (0x100) | FLAG_KEEP_SCREEN_ON (0x80) = 0x780`. */
        const val FULLSCREEN_WINDOW_FLAGS = 0x780

        /** `IMMERSIVE_STICKY | LAYOUT_FULLSCREEN | LAYOUT_HIDE_NAVIGATION | LAYOUT_STABLE | FULLSCREEN | HIDE_NAVIGATION = 0x1706`. */
        const val IMMERSIVE_SYSTEM_UI_FLAGS = 0x1706
    }
}
