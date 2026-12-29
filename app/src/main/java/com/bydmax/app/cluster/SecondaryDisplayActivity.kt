package com.bydmax.app.cluster

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.bydmax.app.cluster.engine.ClusterEngineRuntime
import com.bydmax.app.cluster.engine.ClusterMode as EngineClusterMode
import com.bydmax.app.ui.theme.DashboardTheme

/**
 * Activity de controle da Tela Secundária / Cluster (`SecondaryDisplayScreen`).
 * Ajustes de Apple CarPlay vivem na seção própria `Apple CarPlay` (`CarPlayBridgeActivity`).
 */
class SecondaryDisplayActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val runtime = ClusterEngineRuntime.shared(this)
        val daemonController = ClusterDaemonManager.controller(this)
        val clusterPrefs = ClusterPreferencesRepository.shared(this)
        runtime.refreshMetadata()
        runtime.refreshRccCandidatesLocal()

        setContent {
            DashboardTheme {
                val state by runtime.orchestrator.state.collectAsState()
                val appearanceConfig by clusterPrefs.config.collectAsState()
                val effectiveThemeMode = clusterPrefs.resolveEffectiveThemeMode(appearanceConfig)
                var selectedMode by remember {
                    mutableStateOf(
                        runtime.prefs.selectedMode.takeIf {
                            it == EngineClusterMode.FULL_SCREEN || it == EngineClusterMode.SPLIT_SCREEN
                        } ?: EngineClusterMode.FULL_SCREEN,
                    )
                }

                DisposableEffect(daemonController) {
                    val listener: (ClusterDaemonSnapshot) -> Unit = {
                        runOnUiThread { runtime.refreshMetadata() }
                    }
                    daemonController.addListener(listener)
                    onDispose { daemonController.removeListener(listener) }
                }

                SecondaryDisplayScreen(
                    state = state,
                    selectedMode = if (state.isActive()) state.mode else selectedMode,
                    appearanceConfig = appearanceConfig,
                    effectiveThemeMode = effectiveThemeMode,
                    onBack = { finish() },
                    onStartCluster = {
                        runtime.startAsync(selectedMode, interactive = true, reason = "user-started")
                    },
                    onStopCluster = {
                        runtime.stopManualAsync("user-stopped")
                    },
                    onSelectMode = { mode ->
                        selectedMode = mode
                        runtime.prefs.selectedMode = mode
                        if (state.isActive()) {
                            runtime.switchModeAsync(mode, reason = "user-mode-${mode.name}")
                        }
                    },
                    onSelectSkin = { skinId ->
                        clusterPrefs.setSkin(skinId)
                    },
                    onSelectThemeMode = { themeMode ->
                        clusterPrefs.setThemeMode(themeMode)
                    },
                    onSelectColorStyle = { colorStyle ->
                        clusterPrefs.setColorStyle(colorStyle)
                    },
                    onSetMinimalHideBottomBar = { hidden ->
                        clusterPrefs.setMinimalHideBottomBar(hidden)
                    },
                    onToggleHybridEnabledPage = { page ->
                        clusterPrefs.toggleHybridEnabledPage(page)
                    },
                    onToggleDualEnabledPage = { page ->
                        clusterPrefs.toggleDualEnabledPage(page)
                    },
                    onSetDualCompactMode = { compact ->
                        clusterPrefs.setDualCompactMode(compact)
                    },
                    onSelectHybridGraphMetric = { metric ->
                        clusterPrefs.setHybridGraphMetric(metric)
                    },
                    onToggleHybridCustomMetric = { metric ->
                        clusterPrefs.toggleHybridCustomMetric(metric)
                    },
                    onSetWheelPageControlEnabled = { enabled ->
                        clusterPrefs.setTripComputerWheelControlEnabled(enabled)
                    },
                    onSelectCenterPage = { page ->
                        clusterPrefs.setCenterPage(page)
                    },
                    onSelectAutoCycleSec = { sec ->
                        clusterPrefs.setCenterAutoCycleSec(sec)
                    },
                    onSelectCalibrationGrid = { gridMode ->
                        clusterPrefs.setCalibrationGridMode(gridMode)
                    },
                    onUpdateSafeArea = { insets ->
                        clusterPrefs.setSafeAreaInsets(insets)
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
