package com.bydmax.app.adb

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.bydmax.app.ui.theme.DashboardTheme

/**
 * Tela isolada em Kotlin + Jetpack Compose para gestão e diagnóstico do ADB Bootstrap Local (`127.0.0.1:5555`).
 */
class AdbBootstrapActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = AdbBootstrapManager.repository(this)
        setContent {
            DashboardTheme {
                var snapshot by remember { mutableStateOf(repository.snapshot()) }
                DisposableEffect(repository) {
                    val listener: (AdbBootstrapSnapshot) -> Unit = { next ->
                        runOnUiThread { snapshot = next }
                    }
                    repository.addListener(listener)
                    onDispose { repository.removeListener(listener) }
                }
                AdbBootstrapScreen(
                    snapshot = snapshot,
                    onTestReconnect = { repository.testOrReconnectManual() },
                    onBack = { finish() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AdbBootstrapManager.repository(this).refreshSafetyStatus()
    }
}
