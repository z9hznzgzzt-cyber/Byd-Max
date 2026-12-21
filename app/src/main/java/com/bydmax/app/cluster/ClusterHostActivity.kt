package com.bydmax.app.cluster

import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.bydmax.app.ClusterTelemetryBridge
import com.bydmax.app.cluster.ui.ClusterSkinHost
import com.bydmax.app.ui.theme.DashboardTheme
import kotlinx.coroutines.delay
import java.lang.ref.WeakReference

/**
 * Activity dedicada (opt-in) lançada diretamente no `displayId` do cluster via daemon uid 2000
 * (`am start --display <id> -f 0x18008000 -n com.bydmax.app/.cluster.ClusterHostActivity`).
 *
 * Reutiliza integralmente o mesmo `ClusterSkinHost` e `StateFlow` de preferências/telemetria.
 */
class ClusterHostActivity : ComponentActivity() {
    private lateinit var preferences: ClusterPreferencesRepository
    private lateinit var telemetryBridge: ClusterTelemetryBridge

    override fun onCreate(savedInstanceState: Bundle?) {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        super.onCreate(savedInstanceState)
        activeInstance = WeakReference(this)

        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.BLACK))
            setFormat(PixelFormat.OPAQUE)
            addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                attributes = attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            @Suppress("DEPRECATION")
            decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }

        preferences = ClusterPreferencesRepository.shared(this)
        telemetryBridge = ClusterTelemetryBridge.shared(this)
        val presentationManager = ClusterPresentationManager.shared(this)
        val kartEngine = ClusterKartEngine.shared
        telemetryBridge.acquireClusterFeed()

        val actualDisplay = readCurrentDisplayInfo()
        if (actualDisplay != null) {
            presentationManager.reportObservedDisplayInfo(actualDisplay)
        }

        setContent {
            DashboardTheme {
                val config by preferences.config.collectAsState()
                val telemetry by telemetryBridge.telemetry.collectAsState()
                val mode by presentationManager.activeDisplayMode.collectAsState()
                val info by presentationManager.displayInfo.collectAsState()
                val kart by kartEngine.state.collectAsState()
                val mount by presentationManager.mountState.collectAsState()
                val effectiveConfig = if (config.realFullscreenHideBydBars && mount.realFullscreenActive) {
                    config.copy(safeAreaInsetsDp = SafeAreaInsetsDp.ZERO)
                } else {
                    config
                }

                LaunchedEffect(kart.lapRunning) {
                    while (kart.lapRunning) {
                        kartEngine.tick(SystemClock.elapsedRealtime())
                        delay(40L)
                    }
                }

                ClusterSkinHost(
                    telemetry = telemetry,
                    config = effectiveConfig,
                    activeDisplayMode = mode,
                    kartState = kart,
                    displayInfo = actualDisplay ?: info,
                    onAutoCycleAdvance = {
                        preferences.stepCenterPage(+1, telemetry.availableCenterPages())
                    },
                )
            }
        }
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (::preferences.isInitialized && ::telemetryBridge.isInitialized) {
            val cfg = preferences.current()
            if (cfg.steeringProbeEnabled) {
                SteeringProbeManager.onKeyEvent(event, enabled = true)
            }
            if (cfg.wheelPageControlEnabled) {
                val handled = SteeringProbeManager.handleWheelPageKeyEvent(
                    event = event,
                    wheelPageControlEnabled = true,
                ) { delta ->
                    preferences.stepCenterPage(delta, telemetryBridge.telemetry.value.availableCenterPages())
                }
                if (handled) return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onDestroy() {
        if (activeInstance?.get() === this) {
            activeInstance = null
        }
        if (::telemetryBridge.isInitialized) {
            telemetryBridge.releaseClusterFeed()
        }
        super.onDestroy()
    }

    private fun readCurrentDisplayInfo(): SecondaryDisplayInfo? {
        @Suppress("DEPRECATION")
        val d = windowManager?.defaultDisplay ?: return null
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        d.getRealMetrics(metrics)
        return SecondaryDisplayInfo(
            available = true,
            displayId = d.displayId,
            name = d.name,
            width = metrics.widthPixels,
            height = metrics.heightPixels,
            dpi = metrics.densityDpi,
        )
    }

    companion object {
        @Volatile
        private var activeInstance: WeakReference<ClusterHostActivity>? = null

        fun isRunning(): Boolean = activeInstance?.get()?.let { !it.isFinishing && !it.isDestroyed } == true

        fun finishActiveIfAny() {
            val act = activeInstance?.get() ?: return
            try {
                act.runOnUiThread {
                    if (!act.isFinishing && !act.isDestroyed) {
                        act.finish()
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }
}
