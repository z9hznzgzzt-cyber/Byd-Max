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
import android.os.SystemClock
import android.provider.Settings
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
import com.bydmax.app.cluster.ClusterDiagnosticLog
import com.bydmax.app.cluster.ClusterDisplayMode
import com.bydmax.app.cluster.ClusterKartEngine
import com.bydmax.app.cluster.ClusterPreferencesRepository
import com.bydmax.app.cluster.SecondaryDisplayInfo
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
 * Host Compose de produção para displays secundários (`Presentation` na Main Thread):
 * - Reaproveita o renderer/composable existente `ClusterSkinHost`.
 * - Contador monotônico de geração (`AtomicLong`) descarta callbacks obsoletos.
 * - `DisplayListener` no `displayId` alvo + escuta `ACTION_CLOSE_CLUSTER` e emite `ACTION_CLUSTER_CLOSED`.
 */
class ClusterPresentationHost(
    context: Context,
    private val onClosed: (displayId: Int, reason: String) -> Unit = { _, _ -> },
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val displayManager = appContext.getSystemService(DisplayManager::class.java)
    private val preferences = ClusterPreferencesRepository.shared(appContext)
    private val telemetryBridge = ClusterTelemetryBridge.shared(appContext)
    private val kartEngine = ClusterKartEngine.shared
    private val generation = AtomicLong(0L)
    private val closeReceiverRegistered = AtomicBoolean(false)

    private val _displayMode = MutableStateFlow(ClusterDisplayMode.FULL_16)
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
        _displayMode.value = ClusterDisplayMode.fromClusterMode(mode.toLegacyMode())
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
            latch.await(3, TimeUnit.SECONDS)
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
                display = display,
                preferences = preferences,
                telemetryBridge = telemetryBridge,
                displayModeFlow = _displayMode,
                displayInfoFlow = _displayInfo,
                kartEngine = kartEngine,
                onDismissCallback = {
                    handleStaleGuardedClose(myGen, display.displayId, "presentation_dismissed")
                },
            )
            created.show()
            presentation = created
            activeDisplayId = display.displayId
            activeGeneration = myGen
            _showing.value = true
            displayManager?.registerDisplayListener(displayListener, mainHandler)
            ClusterDiagnosticLog.shared.append("[PRESENTATION-HOST] Ativa gen=$myGen ${info.summary()}")
            true
        } catch (t: Throwable) {
            ClusterDiagnosticLog.shared.append("[PRESENTATION-HOST] Falha ao abrir Presentation: ${t.message}")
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
        try { displayManager?.unregisterDisplayListener(displayListener) } catch (_: Throwable) {}
        if (oldPresentation != null) {
            try { oldPresentation.dismissInternal() } catch (_: Throwable) {}
            telemetryBridge.releaseClusterFeed()
            if (emitClosed) {
                emitClusterClosed(oldDisplayId, reason)
            }
        }
    }

    private fun handleStaleGuardedClose(callbackGen: Long, displayId: Int, reason: String) {
        // Descarta callbacks obsoletos de gerações anteriores
        if (callbackGen != activeGeneration) return
        activeGeneration = -1L
        activeDisplayId = -1
        _showing.value = false
        val old = presentation
        presentation = null
        if (old != null) {
            telemetryBridge.releaseClusterFeed()
        }
        try { displayManager?.unregisterDisplayListener(displayListener) } catch (_: Throwable) {}
        emitClusterClosed(displayId, reason)
    }

    private fun emitClusterClosed(displayId: Int, reason: String) {
        val intent = Intent(ClusterEngineIntents.ACTION_CLUSTER_CLOSED)
            .setPackage(appContext.packageName)
            .putExtra(ClusterEngineIntents.EXTRA_DISPLAY_ID, displayId)
            .putExtra(ClusterEngineIntents.EXTRA_REASON, reason)
        try { appContext.sendBroadcast(intent) } catch (_: Throwable) {}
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

    private class EngineClusterPresentation(
        outerContext: Context,
        display: Display,
        private val preferences: ClusterPreferencesRepository,
        private val telemetryBridge: ClusterTelemetryBridge,
        private val displayModeFlow: StateFlow<ClusterDisplayMode>,
        private val displayInfoFlow: StateFlow<SecondaryDisplayInfo>,
        private val kartEngine: ClusterKartEngine,
        private val onDismissCallback: () -> Unit,
    ) : Presentation(outerContext, display), LifecycleOwner, SavedStateRegistryOwner {

        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateRegistryController = SavedStateRegistryController.create(this)
        private var savedStateAttached = false
        private val suppressingCallback = AtomicBoolean(false)

        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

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
                setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                decorView.setViewTreeLifecycleOwner(this@EngineClusterPresentation)
                decorView.setViewTreeSavedStateRegistryOwner(this@EngineClusterPresentation)
            }

            val composeView = ComposeView(context).apply {
                setViewTreeLifecycleOwner(this@EngineClusterPresentation)
                setViewTreeSavedStateRegistryOwner(this@EngineClusterPresentation)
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
            setOnDismissListener {
                if (!suppressingCallback.get()) {
                    onDismissCallback()
                }
            }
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
}
