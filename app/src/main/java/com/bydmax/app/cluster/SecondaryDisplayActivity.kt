package com.bydmax.app.cluster

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.bydmax.app.carplay.CarPlayBridgeActivity
import com.bydmax.app.cluster.engine.ClusterControlScreen
import com.bydmax.app.cluster.engine.ClusterEngineRuntime
import com.bydmax.app.cluster.engine.ClusterMode as EngineClusterMode
import com.bydmax.app.ui.theme.DashboardTheme

/**
 * Activity mínima de controle do Cluster (`ClusterControlScreen`).
 */
class SecondaryDisplayActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runtime = ClusterEngineRuntime.shared(this)
        val daemonController = ClusterDaemonManager.controller(this)
        runtime.refreshMetadata()
        runtime.refreshRccCandidatesLocal()

        setContent {
            DashboardTheme {
                val state by runtime.orchestrator.state.collectAsState()
                var selectedMode by remember {
                    mutableStateOf(
                        runtime.prefs.selectedMode.takeIf { it != EngineClusterMode.OFF }
                            ?: EngineClusterMode.FULL_SCREEN,
                    )
                }

                DisposableEffect(daemonController) {
                    val listener: (ClusterDaemonSnapshot) -> Unit = {
                        runOnUiThread { runtime.refreshMetadata() }
                    }
                    daemonController.addListener(listener)
                    onDispose { daemonController.removeListener(listener) }
                }

                ClusterControlScreen(
                    state = state,
                    selectedMode = if (state.isActive()) state.mode else selectedMode,
                    onBack = { finish() },
                    onPrimaryAction = {
                        if (state.isActive()) {
                            runtime.stopManualAsync("user-stopped")
                        } else {
                            runtime.startAsync(selectedMode, interactive = true, reason = "user-started")
                        }
                    },
                    onSelectMode = { mode ->
                        selectedMode = mode
                        runtime.prefs.selectedMode = mode
                        if (mode == EngineClusterMode.APPLE_CARPLAY) {
                            runtime.yieldForAppleCarPlayAsync("apple_carplay_handoff")
                            startActivity(Intent(this, CarPlayBridgeActivity::class.java))
                        } else if (state.isActive()) {
                            runtime.switchModeAsync(mode, reason = "user-mode-${mode.name}")
                        }
                    },
                    onOpenCarPlayBridge = {
                        startActivity(Intent(this, CarPlayBridgeActivity::class.java))
                    },
                    onRestoreOriginal = {
                        runtime.restoreOriginalEmergencyAsync()
                    },
                    onQueryRccStatus = {
                        runtime.queryRccStatusAsync()
                    },
                    onInstallRcc = { fileName ->
                        runtime.installRccAsync(fileName = fileName, manualConfirmed = true)
                    },
                    onRollbackRccOem = { installOemRccIfPresent ->
                        runtime.rollbackRccOemAsync(
                            installOemRccIfPresent = installOemRccIfPresent,
                            manualConfirmed = true,
                        )
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ClusterDaemonManager.controller(this).refreshSafetyStatus()
        ClusterEngineRuntime.shared(this).refreshMetadata()
        ClusterEngineRuntime.shared(this).refreshRccCandidatesLocal()
    }
}
