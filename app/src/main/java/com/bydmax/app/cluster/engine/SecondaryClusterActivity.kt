package com.bydmax.app.cluster.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.bydmax.app.cluster.SecondaryDisplayInfo
import com.bydmax.app.cluster.SteeringProbeManager
import com.bydmax.app.cluster.ui.CarPlayClusterBackgroundSurface
import com.bydmax.app.cluster.ui.ClusterSkinHost
import com.bydmax.app.ui.theme.DashboardTheme
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fallback leve de `Activity` para display secundário:
 * - Aplica flags `0x680` (`FLAG_FULLSCREEN | FLAG_LAYOUT_NO_LIMITS | FLAG_KEEP_SCREEN_ON`) + `0x1706` no `onCreate()`.
 * - Renderiza o tema único leve `SimpleClusterProjection`.
 * - Ouve `ACTION_CLOSE_CLUSTER` e emite `ACTION_CLUSTER_CLOSED` em `onDestroy()`.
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

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isActive.set(true)
        activeDisplayId = if (Build.VERSION.SDK_INT >= 30) {
            runCatching { display?.displayId }.getOrNull() ?: Display.DEFAULT_DISPLAY
        } else {
            windowManager?.defaultDisplay?.displayId ?: Display.DEFAULT_DISPLAY
        }
        window.addFlags(FALLBACK_WINDOW_FLAGS)
        window.decorView.systemUiVisibility = ClusterPresentationHost.IMMERSIVE_SYSTEM_UI_FLAGS

        val filter = IntentFilter(ClusterEngineIntents.ACTION_CLOSE_CLUSTER)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(closeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(closeReceiver, filter)
        }

        telemetryBridge = ClusterTelemetryBridge.shared(this)
        val preferences = ClusterPreferencesRepository.shared(this)
        val carPlayManager = CarPlayProviderManager.shared(this)
        val kartEngine = ClusterKartEngine.shared
        val clusterMode = ClusterMode.fromName(intent.getStringExtra(EXTRA_CLUSTER_MODE))

        setContent {
            DashboardTheme {
                val rawTelemetry by telemetryBridge.telemetry.collectAsState()
                val config by preferences.config.collectAsState()
                val carPlayState by carPlayManager.uiState.collectAsState()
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

                LaunchedEffect(config.skinId) {
                    if (config.skinId.usesCarPlayBackground) {
                        carPlayManager.refresh()
                    }
                }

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
                    SteeringProbeManager.setBroadcastListening(this@SecondaryClusterActivity, shouldListen)
                    onDispose {
                        SteeringProbeManager.setBroadcastListening(this@SecondaryClusterActivity, false)
                    }
                }

                ClusterSkinHost(
                    telemetry = telemetry,
                    config = effectiveConfig,
                    activeDisplayMode = ClusterDisplayMode.fromClusterMode(clusterMode.toLegacyMode()),
                    kartState = kart,
                    displayInfo = SecondaryDisplayInfo(available = true, displayId = activeDisplayId),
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
                            dpi = resources.displayMetrics.densityDpi,
                            onSurfaceAvailable = { surface, w, h, dpi ->
                                val cur = preferences.current()
                                val safeInsets = ClusterExperienceStateMachine.safeAreaForSkin(
                                    skin = cur.skinId,
                                    dualCompactMode = cur.dualCompactMode,
                                )
                                if (safeInsets != null) {
                                    carPlayManager.setClusterTarget(
                                        safeInsets.toClusterTarget(w, h, activeDisplayId),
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
        try {
            unregisterReceiver(closeReceiver)
        } catch (t: Throwable) {
            logWarn("Erro ao desregistrar closeReceiver: ${t.javaClass.simpleName}: ${t.message}")
        }
        val closed = Intent(ClusterEngineIntents.ACTION_CLUSTER_CLOSED)
            .setPackage(packageName)
            .putExtra(ClusterEngineIntents.EXTRA_DISPLAY_ID, closedDisplayId)
            .putExtra(ClusterEngineIntents.EXTRA_REASON, "activity_destroyed")
        try {
            sendBroadcast(closed)
        } catch (t: Throwable) {
            logWarn("Erro ao enviar ACTION_CLUSTER_CLOSED: ${t.javaClass.simpleName}: ${t.message}")
        }
        ClusterEngineRuntime.shared(applicationContext).orchestrator.onClusterClosed()
        super.onDestroy()
    }

    private fun logWarn(msg: String) {
        ClusterDiagnosticLog.shared.append("[SECONDARY-ACTIVITY] $msg")
        try { Log.w("ClusterEngine", msg) } catch (_: Throwable) {}
    }

    companion object {
        const val EXTRA_CLUSTER_MODE = "cluster_mode"
        /** `FLAG_FULLSCREEN (0x400) | FLAG_LAYOUT_NO_LIMITS (0x200) | FLAG_KEEP_SCREEN_ON (0x80) = 0x680`. */
        const val FALLBACK_WINDOW_FLAGS = 0x680
        val isActive = AtomicBoolean(false)

        @Volatile
        var activeDisplayId: Int = -1
    }
}
