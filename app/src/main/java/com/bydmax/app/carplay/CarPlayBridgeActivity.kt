package com.bydmax.app.carplay

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.bydmax.app.ui.theme.DashboardTheme

/**
 * Tela isolada em Kotlin + Jetpack Compose para gerenciamento multi-provedor do Apple CarPlay (v0.7.7).
 */
class CarPlayBridgeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = CarPlayProviderManager.shared(this)
        manager.refresh()

        setContent {
            DashboardTheme {
                val state by manager.uiState.collectAsState()
                CarPlayBridgeScreen(
                    state = state,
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
                    onOpenCompanionSettings = { manager.openCompanionSettings() },
                    onApplyConfig = { manager.applyCompanionConfig(it) },
                    onGrantWriteSettings = { manager.grantDiPlayWriteSettingsAsync() },
                    onRestoreOriginalCarPlay = { manager.restoreOriginalCarPlayAsync() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        CarPlayProviderManager.shared(this).refresh()
    }
}
