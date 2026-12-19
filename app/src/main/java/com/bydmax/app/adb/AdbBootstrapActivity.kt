package com.bydmax.app.adb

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
import com.bydmax.app.cluster.ClusterDaemonManager
import com.bydmax.app.cluster.ClusterDaemonSnapshot
import com.bydmax.app.cluster.ClusterDisplayMode
import com.bydmax.app.cluster.ClusterKartEngine
import com.bydmax.app.cluster.ClusterPreferencesRepository
import com.bydmax.app.cluster.ClusterPresentationManager
import com.bydmax.app.cluster.ClusterSkinsControlPanel
import com.bydmax.app.cluster.SteeringProbeManager
import com.bydmax.app.ui.theme.DashboardTheme

/**
 * Tela isolada em Kotlin + Jetpack Compose para gestão e diagnóstico do ADB Bootstrap Local (`127.0.0.1:5555`),
 * do Daemon Privilegiado de Cluster (`app_process64` + `AutoContainer`) e das Skins/Calibração do Cluster (0.7.3).
 */
class AdbBootstrapActivity : ComponentActivity() {
    private lateinit var clusterPrefs: ClusterPreferencesRepository
    private lateinit var telemetryBridge: ClusterTelemetryBridge

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = AdbBootstrapManager.repository(this)
        val clusterController = ClusterDaemonManager.controller(this)
        clusterPrefs = ClusterPreferencesRepository.shared(this)
        telemetryBridge = ClusterTelemetryBridge.shared(this)
        val presentationManager = ClusterPresentationManager.shared(this)
        val kartEngine = ClusterKartEngine.shared
        clusterController.setProfile29Enabled(clusterPrefs.current().enableProfile29)
        presentationManager.attach()

        setContent {
            DashboardTheme {
                var snapshot by remember { mutableStateOf(repository.snapshot()) }
                var clusterSnapshot by remember { mutableStateOf(clusterController.snapshot()) }
                val appearanceConfig by clusterPrefs.config.collectAsState()
                val telemetry by telemetryBridge.telemetry.collectAsState()
                val kartState by kartEngine.state.collectAsState()
                val presentationShowing by presentationManager.presentationShowing.collectAsState()
                val detectedDisplayInfo by presentationManager.displayInfo.collectAsState()
                val steeringEvents by SteeringProbeManager.events.collectAsState()

                DisposableEffect(repository, clusterController) {
                    val adbListener: (AdbBootstrapSnapshot) -> Unit = { next ->
                        runOnUiThread { snapshot = next }
                    }
                    val clusterListener: (ClusterDaemonSnapshot) -> Unit = { next ->
                        runOnUiThread { clusterSnapshot = next }
                    }
                    repository.addListener(adbListener)
                    clusterController.addListener(clusterListener)
                    onDispose {
                        repository.removeListener(adbListener)
                        clusterController.removeListener(clusterListener)
                    }
                }

                DisposableEffect(
                    appearanceConfig.steeringProbeEnabled,
                    appearanceConfig.wheelPageControlEnabled,
                ) {
                    SteeringProbeManager.configureWheelControl(
                        probeEnabled = appearanceConfig.steeringProbeEnabled,
                        wheelPageControlEnabled = appearanceConfig.wheelPageControlEnabled,
                        onStepPage = { delta ->
                            clusterPrefs.stepCenterPage(
                                delta,
                                telemetryBridge.telemetry.value.availableCenterPages(),
                            )
                        },
                    )
                    val listen = appearanceConfig.steeringProbeEnabled || appearanceConfig.wheelPageControlEnabled
                    SteeringProbeManager.setBroadcastListening(this@AdbBootstrapActivity, listen)
                    onDispose {
                        if (!clusterPrefs.current().wheelPageControlEnabled) {
                            SteeringProbeManager.setBroadcastListening(this@AdbBootstrapActivity, false)
                        }
                    }
                }

                AdbBootstrapScreen(
                    snapshot = snapshot,
                    onTestReconnect = { repository.testOrReconnectManual() },
                    onBack = { finish() },
                    clusterSnapshot = clusterSnapshot,
                    onStartClusterDaemon = { clusterController.startDaemon() },
                    onStopClusterDaemon = { clusterController.stopDaemon() },
                    onSelectClusterMode = { mode -> clusterController.requestMode(mode) },
                    onRestorePanelByd = { presentationManager.closeAndRestoreByd() },
                    clusterSkinsSection = {
                        val effectiveDisplayInfo = if (detectedDisplayInfo.available) {
                            detectedDisplayInfo
                        } else {
                            clusterSnapshot.displayInfo
                        }
                        ClusterSkinsControlPanel(
                            config = appearanceConfig,
                            telemetry = telemetry,
                            kartState = kartState,
                            activeDisplayMode = ClusterDisplayMode.fromClusterMode(clusterSnapshot.currentMode),
                            displayInfo = effectiveDisplayInfo,
                            presentationShowing = presentationShowing,
                            steeringEvents = steeringEvents,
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
                            onRestorePanelByd = { presentationManager.closeAndRestoreByd() },
                            onToggleSteeringProbe = { clusterPrefs.setSteeringProbeEnabled(it) },
                            onToggleHideDuplicateBars = { clusterPrefs.setHideNativeDuplicateBars(it) },
                            onToggleProfile29 = { enabled ->
                                clusterPrefs.setEnableProfile29(enabled)
                                clusterController.setProfile29Enabled(enabled)
                            },
                            onToggleActivityHost = { clusterPrefs.setActivityHostEnabled(it) },
                            onToggleWheelPageControl = { clusterPrefs.setWheelPageControlEnabled(it) },
                            onClearSteeringEvents = { SteeringProbeManager.clear() },
                            onCopyCalibrationSummary = { summary ->
                                val cm = getSystemService(ClipboardManager::class.java)
                                cm?.setPrimaryClip(ClipData.newPlainText("BYD Max Calibração Cluster", summary))
                            },
                        )
                    },
                )
            }
        }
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
                    clusterPrefs.stepCenterPage(
                        delta,
                        telemetryBridge.telemetry.value.availableCenterPages(),
                    )
                }
                if (handled) return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onStart() {
        super.onStart()
        if (::telemetryBridge.isInitialized) {
            telemetryBridge.acquireClusterFeed()
        }
    }

    override fun onStop() {
        if (::telemetryBridge.isInitialized) {
            telemetryBridge.releaseClusterFeed()
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        AdbBootstrapManager.repository(this).refreshSafetyStatus()
        ClusterDaemonManager.controller(this).refreshSafetyStatus()
        ClusterPresentationManager.shared(this).refreshDetectedDisplayInfo()
        ClusterTelemetryBridge.shared(this).refreshFromCurrentState()
    }
}
