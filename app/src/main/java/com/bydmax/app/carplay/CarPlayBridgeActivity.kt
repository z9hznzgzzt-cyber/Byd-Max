package com.bydmax.app.carplay

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.bydmax.app.ui.theme.DashboardTheme

/**
 * Tela isolada em Kotlin + Jetpack Compose para a ponte opcional Apple CarPlay via DiPlay.
 */
class CarPlayBridgeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = DiPlayBridgeManager.shared(this)
        manager.refresh()

        setContent {
            DashboardTheme {
                val state by manager.state.collectAsState()
                CarPlayBridgeScreen(
                    state = state,
                    onBack = { finish() },
                    onRefresh = { manager.refresh() },
                    onPauseStockCarPlay = { manager.pauseStockCarPlayAsync() },
                    onRestoreStockCarPlay = { manager.restoreStockCarPlayAsync() },
                    onGrantWriteSettings = { manager.grantDiPlayWriteSettingsAsync() },
                    onOpenDiPlay = { manager.openDiPlay() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        DiPlayBridgeManager.shared(this).refresh()
    }
}
