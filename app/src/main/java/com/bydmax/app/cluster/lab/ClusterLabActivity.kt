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
import com.bydmax.app.cluster.ClusterDaemonManager
import com.bydmax.app.cluster.ClusterDaemonSnapshot
import com.bydmax.app.ui.theme.DashboardTheme

/**
 * Activity 100% isolada do Laboratório de Engenharia do Cluster (Versão 0.7.4 · Fase 1).
 * Removível na Fase 3 sem impacto nas telas produtivas do BYD Max.
 */
class ClusterLabActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val daemonController = ClusterDaemonManager.controller(this)
        val labClient = ClusterLabClient(this, daemonController)
        labClient.refreshLocalSnapshots()

        setContent {
            DashboardTheme {
                var daemonSnapshot by remember { mutableStateOf(daemonController.snapshot()) }
                val uiState by labClient.state.collectAsState()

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
                )
            }
        }
    }
}
