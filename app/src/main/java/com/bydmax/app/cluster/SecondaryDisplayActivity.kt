package com.bydmax.app.cluster

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.bydmax.app.cluster.engine.ClusterControlScreen
import com.bydmax.app.cluster.engine.ClusterEngineRuntime
import com.bydmax.app.cluster.engine.ClusterMode as EngineClusterMode
import com.bydmax.app.ui.theme.DashboardTheme

/**
 * Activity única da experiência de cluster do BYD Max (exibe `ClusterControlScreen`).
 */
class SecondaryDisplayActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runtime = ClusterEngineRuntime.shared(this)
        val daemonController = ClusterDaemonManager.controller(this)
        runtime.refreshMetadata()

        setContent {
            DashboardTheme {
                val state by runtime.orchestrator.state.collectAsState()

                DisposableEffect(daemonController) {
                    val listener: (ClusterDaemonSnapshot) -> Unit = {
                        runOnUiThread { runtime.refreshMetadata() }
                    }
                    daemonController.addListener(listener)
                    onDispose { daemonController.removeListener(listener) }
                }

                ClusterControlScreen(
                    state = state,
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
                    onRestoreOriginalEmergency = {
                        runtime.restoreOriginalEmergencyAsync()
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ClusterDaemonManager.controller(this).refreshSafetyStatus()
        ClusterEngineRuntime.shared(this).refreshMetadata()
    }
}
