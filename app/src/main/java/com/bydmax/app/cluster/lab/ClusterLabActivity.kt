package com.bydmax.app.cluster.lab

import android.os.Bundle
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
import com.bydmax.app.cluster.ClusterPresentationManager
import com.bydmax.app.ui.theme.DashboardTheme

/**
 * Activity 100% isolada do Laboratório de Engenharia do Cluster (Versão 0.7.4 · Fase 2).
 * Removível na Fase 3 sem impacto nas telas produtivas do BYD Max.
 */
class ClusterLabActivity : ComponentActivity() {
    private lateinit var telemetryBridge: ClusterTelemetryBridge

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val daemonController = ClusterDaemonManager.controller(this)
        val presentationManager = ClusterPresentationManager.shared(this)
        presentationManager.attach()
        telemetryBridge = ClusterTelemetryBridge.shared(this)
        val labClient = ClusterLabClient(this, daemonController, presentationManager)
        labClient.refreshLocalSnapshots()
        labClient.refreshGearState()

        setContent {
            DashboardTheme {
                var daemonSnapshot by remember { mutableStateOf(daemonController.snapshot()) }
                val uiState by labClient.state.collectAsState()
                val presentationShowing by presentationManager.presentationShowing.collectAsState()
                val presentationDisplayInfo by presentationManager.displayInfo.collectAsState()

                DisposableEffect(daemonController) {
                    val listener: (ClusterDaemonSnapshot) -> Unit = { next ->
                        runOnUiThread { daemonSnapshot = next }
                    }
                    daemonController.addListener(listener)
                    onDispose { daemonController.removeListener(listener) }
                }

                ClusterLabScreen(
                    daemonSnapshot = daemonSnapshot,
                    uiState = uiState,
                    onBack = { finish() },
                    onStartDaemon = { daemonController.startDaemon() },
                    onRunFullProbe = { labClient.runFullProbe() },
                    onQueryChannel8Only = { labClient.queryChannel8Only() },
                    onRefreshPassiveBuffer = { labClient.refreshPassiveBuffer(clear = false) },
                    onClearPassiveBuffer = { labClient.refreshPassiveBuffer(clear = true) },
                    onCaptureSnapshot = { label -> labClient.captureSnapshot(label) },
                    onRefreshSnapshots = { labClient.refreshLocalSnapshots() },
                    onSelectSnapshotA = { id -> labClient.selectSnapshotA(id) },
                    onSelectSnapshotB = { id -> labClient.selectSnapshotB(id) },
                    onExportDiff = { labClient.exportCurrentDiff() },
                    onStartRecording = { label -> labClient.startRecording(label) },
                    onStopRecording = { labClient.stopRecording() },
                    onCaptureManualSample = { labClient.captureRecorderManualSample() },
                    onPollRecorderStatus = { labClient.pollRecorderStatusSilent() },
                    onCreateBackup = { labClient.createOneClickBackup() },
                    onRefreshBackupsAndJournal = { labClient.refreshBackupsAndJournal() },
                    onVerifyBackup = { id -> labClient.verifyBackup(id) },
                    onRestoreBackupConfirmed = { id -> labClient.restoreBackupConfirmed(id) },
                    onTestSafeReturn = { labClient.testSafeReturn18To0() },
                    onConfigureDeadMan = { enabled, timeoutMs -> labClient.configureDeadMan(enabled, timeoutMs) },
                    onRefreshPhase2 = { labClient.refreshPhase2Status() },
                    onStartPhase2Projection = { labClient.startPhase2Projection() },
                    onRestorePhase2TwoStage = { labClient.restorePhase2TwoStage() },
                    onSelectPhase2Rcc = { fileName -> labClient.selectPhase2Rcc(fileName) },
                    onInstallPhase2RccConfirmed = { fileName -> labClient.installPhase2RccConfirmed(fileName) },
                    onUpdatePhase2Checklist = { transform -> labClient.updateChecklist(transform) },
                    presentationShowing = presentationShowing,
                    presentationDisplaySummary = if (presentationDisplayInfo.available) presentationDisplayInfo.summary() else "display secundário ausente",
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
}
