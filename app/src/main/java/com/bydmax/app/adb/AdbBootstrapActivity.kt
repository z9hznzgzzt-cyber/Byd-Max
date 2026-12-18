package com.bydmax.app.adb

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.bydmax.app.cluster.ClusterDaemonManager
import com.bydmax.app.cluster.ClusterDaemonSnapshot
import com.bydmax.app.ui.theme.DashboardTheme

/**
 * Tela isolada em Kotlin + Jetpack Compose para gestão e diagnóstico do ADB Bootstrap Local (`127.0.0.1:5555`)
 * e do Daemon Privilegiado de Cluster (`app_process64` + `AutoContainer`).
 */
class AdbBootstrapActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = AdbBootstrapManager.repository(this)
        val clusterController = ClusterDaemonManager.controller(this)
        setContent {
            DashboardTheme {
                var snapshot by remember { mutableStateOf(repository.snapshot()) }
                var clusterSnapshot by remember { mutableStateOf(clusterController.snapshot()) }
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
                AdbBootstrapScreen(
                    snapshot = snapshot,
                    onTestReconnect = { repository.testOrReconnectManual() },
                    onBack = { finish() },
                    clusterSnapshot = clusterSnapshot,
                    onStartClusterDaemon = { clusterController.startDaemon() },
                    onStopClusterDaemon = { clusterController.stopDaemon() },
                    onSelectClusterMode = { mode -> clusterController.requestMode(mode) },
                    onToggleStep35 = { enabled -> clusterController.setStep35Enabled(enabled) },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AdbBootstrapManager.repository(this).refreshSafetyStatus()
        ClusterDaemonManager.controller(this).refreshSafetyStatus()
    }
}
