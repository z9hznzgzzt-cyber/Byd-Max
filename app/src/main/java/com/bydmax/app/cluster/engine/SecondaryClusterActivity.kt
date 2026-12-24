package com.bydmax.app.cluster.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.bydmax.app.ClusterTelemetryBridge
import com.bydmax.app.cluster.ClusterDisplayMode
import com.bydmax.app.cluster.ClusterKartEngine
import com.bydmax.app.cluster.ClusterPreferencesRepository
import com.bydmax.app.cluster.SecondaryDisplayInfo
import com.bydmax.app.cluster.ui.ClusterSkinHost
import com.bydmax.app.ui.theme.DashboardTheme
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fallback leve de `Activity` para display secundário (usada por `FreeformDirectTransport`
 * ou caso `Presentation` falhe no `QtFissionTransport`).
 * Ouve `ACTION_CLOSE_CLUSTER` e emite `ACTION_CLUSTER_CLOSED` em `onDestroy()`.
 */
class SecondaryClusterActivity : ComponentActivity() {
    private lateinit var telemetryBridge: ClusterTelemetryBridge
    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ClusterEngineIntents.ACTION_CLOSE_CLUSTER) {
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isActive.set(true)
        activeDisplayId = if (Build.VERSION.SDK_INT >= 30) {
            runCatching { display?.displayId }.getOrNull() ?: Display.DEFAULT_DISPLAY
        } else {
            @Suppress("DEPRECATION")
            windowManager?.defaultDisplay?.displayId ?: Display.DEFAULT_DISPLAY
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val filter = IntentFilter(ClusterEngineIntents.ACTION_CLOSE_CLUSTER)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(closeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(closeReceiver, filter)
        }

        val prefs = ClusterPreferencesRepository.shared(this)
        telemetryBridge = ClusterTelemetryBridge.shared(this)
        val kartEngine = ClusterKartEngine.shared
        val modeExtra = intent.getStringExtra(EXTRA_CLUSTER_MODE)
        val displayMode = ClusterDisplayMode.fromClusterMode(ClusterMode.fromName(modeExtra).toLegacyMode())

        setContent {
            DashboardTheme {
                val config by prefs.config.collectAsState()
                val telemetry by telemetryBridge.telemetry.collectAsState()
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
                    activeDisplayMode = displayMode,
                    kartState = kart,
                    displayInfo = SecondaryDisplayInfo(available = true, displayId = activeDisplayId),
                    onAutoCycleAdvance = {
                        prefs.stepCenterPage(+1, telemetry.availableCenterPages())
                    },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (::telemetryBridge.isInitialized) telemetryBridge.acquireClusterFeed()
    }

    override fun onStop() {
        if (::telemetryBridge.isInitialized) telemetryBridge.releaseClusterFeed()
        super.onStop()
    }

    override fun onDestroy() {
        isActive.set(false)
        val closedDisplayId = activeDisplayId
        activeDisplayId = -1
        try { unregisterReceiver(closeReceiver) } catch (_: Throwable) {}
        val closed = Intent(ClusterEngineIntents.ACTION_CLUSTER_CLOSED)
            .setPackage(packageName)
            .putExtra(ClusterEngineIntents.EXTRA_DISPLAY_ID, closedDisplayId)
            .putExtra(ClusterEngineIntents.EXTRA_REASON, "activity_destroyed")
        try { sendBroadcast(closed) } catch (_: Throwable) {}
        ClusterEngineRuntime.shared(applicationContext).orchestrator.onClusterClosed()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_CLUSTER_MODE = "cluster_mode"
        val isActive = AtomicBoolean(false)

        @Volatile
        var activeDisplayId: Int = -1
    }
}
