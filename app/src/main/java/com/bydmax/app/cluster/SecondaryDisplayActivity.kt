package com.bydmax.app.cluster

import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.bydmax.app.ClusterTelemetryBridge
import com.bydmax.app.cluster.engine.ClusterControlScreen
import com.bydmax.app.cluster.engine.ClusterEngineRuntime
import com.bydmax.app.cluster.engine.ClusterMode as EngineClusterMode
import com.bydmax.app.ui.theme.DashboardTheme

/**
 * Activity única da experiência de cluster do BYD Max (exibe `ClusterControlScreen`).
 */
class SecondaryDisplayActivity : ComponentActivity() {
    private lateinit var clusterPrefs: ClusterPreferencesRepository
    private lateinit var telemetryBridge: ClusterTelemetryBridge

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runtime = ClusterEngineRuntime.shared(this)
        val daemonController = ClusterDaemonManager.controller(this)
        clusterPrefs = ClusterPreferencesRepository.shared(this)
        telemetryBridge = ClusterTelemetryBridge.shared(this)
        val kartEngine = ClusterKartEngine.shared
        runtime.refreshMetadata()

        setContent {
            DashboardTheme {
                val state by runtime.orchestrator.state.collectAsState()
                val appearanceConfig by clusterPrefs.config.collectAsState()
                val telemetry by telemetryBridge.telemetry.collectAsState()
                val kartState by kartEngine.state.collectAsState()

                DisposableEffect(daemonController) {
                    val listener: (ClusterDaemonSnapshot) -> Unit = {
                        runOnUiThread { runtime.refreshMetadata() }
                    }
                    daemonController.addListener(listener)
                    onDispose { daemonController.removeListener(listener) }
                }

                val displayInfo = runtime.displayTracker.resolveBestExternalDisplay()?.second
                    ?: daemonController.snapshot().displayInfo

                ClusterControlScreen(
                    state = state,
                    config = appearanceConfig,
                    telemetry = telemetry,
                    kartState = kartState,
                    displayInfo = displayInfo,
                    onBack = { finish() },
                    onPrimaryAction = {
                        if (state.isActive()) {
                            runtime.stopManualAsync("user-stopped")
                        } else {
                            val target = runtime.prefs.selectedMode.takeIf { it != EngineClusterMode.OFF }
                                ?: EngineClusterMode.FULL_SCREEN
                            runtime.startAsync(target, interactive = true, reason = "user-started")
                        }
                    },
                    onSelectMode = { mode ->
                        if (mode == EngineClusterMode.OFF) {
                            runtime.stopManualAsync("user-stopped")
                        } else {
                            runtime.switchModeAsync(mode, reason = "user-mode-${mode.name}")
                        }
                    },
                    onToggleAutoStart = { enabled ->
                        runtime.orchestrator.setAutoStartEnabled(enabled)
                    },
                    onSelectSkin = { clusterPrefs.setSkin(it) },
                    onSelectTheme = { clusterPrefs.setThemeMode(it) },
                    onSelectColorStyle = { clusterPrefs.setColorStyle(it) },
                    onSelectCenterPage = { clusterPrefs.setCenterPage(it) },
                    onStepCenterPage = { delta ->
                        clusterPrefs.stepCenterPage(delta, telemetry.availableCenterPages())
                    },
                    onSelectAutoCycleSec = { clusterPrefs.setCenterAutoCycleSec(it) },
                    onResetTripA = { telemetryBridge.resetTripA() },
                    onResetTripB = { telemetryBridge.resetTripB() },
                    onKartToggleLap = { kartEngine.toggleLapRunning(SystemClock.elapsedRealtime()) },
                    onKartRecordLap = { kartEngine.recordLap(SystemClock.elapsedRealtime()) },
                    onKartReset = { kartEngine.resetSession() },
                    onToggleWheelPageControl = { clusterPrefs.setWheelPageControlEnabled(it) },
                    onToggleHideDuplicateBars = { clusterPrefs.setHideNativeDuplicateBars(it) },
                    onSelectCalibrationGrid = { clusterPrefs.setCalibrationGridMode(it) },
                    onUpdateSafeArea = { clusterPrefs.setSafeAreaInsets(it) },
                    onResetSafeArea = { clusterPrefs.resetSafeArea() },
                    onApplyDefaultBydSafeArea = { clusterPrefs.applyDefaultBydBarsSafeArea() },
                    onRestoreOriginalEmergency = {
                        runtime.restoreOriginalEmergencyAsync()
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

    override fun onResume() {
        super.onResume()
        ClusterDaemonManager.controller(this).refreshSafetyStatus()
        ClusterEngineRuntime.shared(this).refreshMetadata()
        if (::telemetryBridge.isInitialized) telemetryBridge.refreshFromCurrentState()
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (::clusterPrefs.isInitialized && ::telemetryBridge.isInitialized) {
            val cfg = clusterPrefs.current()
            if (cfg.wheelPageControlEnabled) {
                val handled = SteeringProbeManager.handleWheelPageKeyEvent(
                    event = event,
                    wheelPageControlEnabled = true,
                ) { delta ->
                    clusterPrefs.stepCenterPage(delta, telemetryBridge.telemetry.value.availableCenterPages())
                }
                if (handled) return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }
}
