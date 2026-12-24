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
 * Tela isolada em Kotlin + Jetpack Compose dedicada exclusivamente à suíte ADB Local
 * (`127.0.0.1:<porta>`), com checklist visual verde/vermelho.
 * Os controles de Display Secundário / Cluster permanecem em `SecondaryDisplayActivity`.
 */
class AdbBootstrapActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = AdbBootstrapManager.repository(this)

        setContent {
            DashboardTheme {
                var snapshot by remember { mutableStateOf(repository.snapshot()) }
                var launchFeedback by remember { mutableStateOf<String?>(null) }

                DisposableEffect(repository) {
                    val adbListener: (AdbBootstrapSnapshot) -> Unit = { next ->
                        runOnUiThread { snapshot = next }
                    }
                    repository.addListener(adbListener)
                    onDispose {
                        repository.removeListener(adbListener)
                    }
                }

                AdbBootstrapScreen(
                    snapshot = snapshot,
                    launchFeedback = launchFeedback,
                    onRunFullChecklist = {
                        launchFeedback = null
                        repository.runFullSetupChecklist()
                    },
                    onTestReconnect = {
                        launchFeedback = null
                        repository.testOrReconnectManual()
                    },
                    onOpenDevTools = {
                        launchFeedback = when (val res = BydDevToolsLauncher.openBydDevTools(this)) {
                            is BydLaunchResult.Opened ->
                                "BYD Development Tools aberto (${res.target}). Habilite \"Wireless adb debug switch\" e \"Debug mode when USB is connected\", depois retorne aqui."
                            BydLaunchResult.FallbackDevSettings ->
                                "BYD Development Tools não encontrado; Opções do Desenvolvedor do Android abertas como fallback."
                            BydLaunchResult.Unavailable ->
                                "BYD Development Tools e Opções do Desenvolvedor não disponíveis neste firmware."
                        }
                    },
                    onOpenAutoStart = {
                        val opened = BydDevToolsLauncher.openAppStartManagement(this)
                        launchFeedback = if (opened) {
                            "Gerenciador de autostart BYD aberto. Libere o BYD Max para execução em background."
                        } else {
                            "Gerenciador de autostart BYD não disponível neste firmware."
                        }
                    },
                    onRegenerateKey = {
                        launchFeedback = null
                        repository.regenerateKeyPair()
                    },
                    onToggleByd100fSuspended = { suspended ->
                        Byd100fRecoveryCoordinator.setSuspended(this, suspended)
                        repository.refreshSafetyStatus()
                    },
                    onBack = { finish() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val repository = AdbBootstrapManager.repository(this)
        repository.refreshSafetyStatus()
        repository.refreshKeyStatus()
    }
}
