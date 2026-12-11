package com.bydmax.app.ui.apps

import android.content.Context
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.bydmax.app.R
import com.bydmax.app.ui.theme.DashboardTheme
import java.util.function.IntConsumer

object DashboardAppsComposeHost {
    @JvmStatic
    fun createComposeView(
        context: Context,
        onAppClick: IntConsumer
    ): ComposeView {
        return ComposeView(context).apply {
            id = R.id.page_apps_compose
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
            )
            setContent {
                DashboardTheme {
                    DashboardAppsCard(
                        uiState = DashboardAppsUiState.default(),
                        onAppClick = { index -> onAppClick.accept(index) }
                    )
                }
            }
        }
    }
}
