package com.bydmax.app.carplay

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.bydmax.app.ui.theme.DashboardTheme

/**
 * Seção própria de Apple CarPlay em Kotlin + Jetpack Compose (`UI_SPEC.md`, fluxo em 2 telas).
 * Acessível diretamente em `Configurações → Apple CarPlay`.
 */
class CarPlayBridgeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = CarPlayProviderManager.shared(this)
        manager.refresh()

        val openSettings = intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true

        setContent {
            DashboardTheme {
                val state by manager.uiState.collectAsState()
                CarPlayBridgeScreen(
                    state = state,
                    initialOpenSettings = openSettings,
                    onBack = { finish() },
                    onRefresh = { manager.refresh() },
                    onSelectProvider = { manager.onSelectProvider(it) },
                    onSelectOtherApp = { manager.onSelectOtherApp(it) },
                    onRequestHideNative = { manager.onRequestHideNativeOriginal() },
                    onConfirmHideNativeFromSwitch = { manager.onConfirmHideNativeFromDialog() },
                    onCancelHideNativeFromSwitch = { manager.onCancelHideNativeFromDialog() },
                    onConfirmHideNativeExplain = { manager.onConfirmHideNativeExplain() },
                    onConfirmRestoreNativeOnSwitch = { manager.onConfirmRestoreNativeOnSwitch() },
                    onDismissDialog = { manager.onDismissDialog() },
                    onOpenCarPlay = { manager.openSelectedCarPlay() },
                    onToggleConnection = { manager.toggleCompanionConnection() },
                    onApplyConfig = { manager.applyCompanionConfig(it) },
                    onReconnectSession = { manager.reconnectCompanionSession() },
                    onRestoreOriginalCarPlay = { manager.restoreOriginalCarPlayAsync() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        CarPlayProviderManager.shared(this).refresh()
    }

    companion object {
        const val EXTRA_OPEN_SETTINGS = "open_carplay_settings"
    }
}
