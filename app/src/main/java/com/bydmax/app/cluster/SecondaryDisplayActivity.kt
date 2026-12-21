package com.bydmax.app.cluster

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.bydmax.app.ClusterTelemetryBridge
import com.bydmax.app.ui.theme.DashboardTheme

/**
 * Tela dedicada da categoria "Display Secundário" no menu principal (Kotlin + Jetpack Compose).
 */
class SecondaryDisplayActivity : ComponentActivity() {
    private lateinit var clusterPrefs: ClusterPreferencesRepository
    private lateinit var telemetryBridge: ClusterTelemetryBridge

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clusterController = ClusterDaemonManager.controller(this)
        clusterPrefs = ClusterPreferencesRepository.shared(this)
        telemetryBridge = ClusterTelemetryBridge.shared(this)
        val presentationManager = ClusterPresentationManager.shared(this)
        val kartEngine = ClusterKartEngine.shared
        clusterController.setProfile29Enabled(clusterPrefs.current().enableProfile29)
        presentationManager.attach()

        setContent {
            DashboardTheme {
                var daemonSnapshot by remember { mutableStateOf(clusterController.snapshot()) }
                val mountState by presentationManager.mountState.collectAsState()
                val appearanceConfig by clusterPrefs.config.collectAsState()
                val telemetry by telemetryBridge.telemetry.collectAsState()
                val kartState by kartEngine.state.collectAsState()
                val presentationShowing by presentationManager.presentationShowing.collectAsState()
                val detectedDisplayInfo by presentationManager.displayInfo.collectAsState()
                val steeringEvents by SteeringProbeManager.events.collectAsState()
                val diagnosticLogs by ClusterDiagnosticLog.shared.entries.collectAsState()

                DisposableEffect(clusterController) {
                    val listener: (ClusterDaemonSnapshot) -> Unit = { next ->
                        runOnUiThread { daemonSnapshot = next }
                    }
                    clusterController.addListener(listener)
                    onDispose { clusterController.removeListener(listener) }
                }

                val effectiveDisplayInfo = if (detectedDisplayInfo.available) {
                    detectedDisplayInfo
                } else {
                    daemonSnapshot.displayInfo
                }

                SecondaryDisplayScreen(
                    daemonSnapshot = daemonSnapshot,
                    mountState = mountState,
                    config = appearanceConfig,
                    telemetry = telemetry,
                    kartState = kartState,
                    displayInfo = effectiveDisplayInfo,
                    presentationShowing = presentationShowing,
                    steeringEvents = steeringEvents,
                    diagnosticLogs = diagnosticLogs,
                    onBack = { finish() },
                    onStartDaemon = { clusterController.startDaemon() },
                    onStopDaemon = { clusterController.stopDaemon() },
                    onMountCluster = { mode -> presentationManager.startMountSequence(mode) },
                    onRestorePanelByd = { presentationManager.closeAndRestoreByd() },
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
                    onSelectCalibrationGrid = { clusterPrefs.setCalibrationGridMode(it) },
                    onUpdateSafeArea = { clusterPrefs.setSafeAreaInsets(it) },
                    onResetSafeArea = { clusterPrefs.resetSafeArea() },
                    onApplyDefaultBydSafeArea = { clusterPrefs.applyDefaultBydBarsSafeArea() },
                    onToggleHideDuplicateBars = { clusterPrefs.setHideNativeDuplicateBars(it) },
                    onToggleRealFullscreenHideBydBars = { clusterPrefs.setRealFullscreenHideBydBars(it) },
                    onToggleProfile29 = { enabled ->
                        clusterPrefs.setEnableProfile29(enabled)
                        clusterController.setProfile29Enabled(enabled)
                    },
                    onToggleActivityHost = { clusterPrefs.setActivityHostEnabled(it) },
                    onToggleWheelPageControl = { clusterPrefs.setWheelPageControlEnabled(it) },
                    onToggleSteeringProbe = { clusterPrefs.setSteeringProbeEnabled(it) },
                    onClearSteeringEvents = { SteeringProbeManager.clear() },
                    onCopyCalibrationSummary = { text -> copyToClipboard("BYD Max Calibração Cluster", text) },
                    onCopyDiagnosticLog = { text -> copyToClipboard("BYD Max Log Display Secundário", text) },
                    onClearDiagnosticLog = { ClusterDiagnosticLog.shared.clear() },
                )
            }
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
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
        ClusterPresentationManager.shared(this).refreshDetectedDisplayInfo()
        ClusterTelemetryBridge.shared(this).refreshFromCurrentState()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (::clusterPrefs.isInitialized && clusterPrefs.current().steeringProbeEnabled) {
            SteeringProbeManager.onKeyEvent(event, enabled = true)
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (::clusterPrefs.isInitialized) {
            val cfg = clusterPrefs.current()
            if (cfg.steeringProbeEnabled) {
                SteeringProbeManager.onKeyEvent(event, enabled = true)
            }
            if (cfg.wheelPageControlEnabled && ::telemetryBridge.isInitialized) {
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
