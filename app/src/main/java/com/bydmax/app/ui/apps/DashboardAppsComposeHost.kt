package com.bydmax.app.ui.apps

import android.content.Context
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.bydmax.app.R
import com.bydmax.app.ui.theme.DashboardTheme

object DashboardAppsComposeHost {
    @JvmStatic
    fun createComposeView(context: Context, launcher: AppLauncher) = ComposeView(context).apply {
        id = R.id.page_apps_compose
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            DashboardTheme {
                val state = launcher.state
                DashboardAppsCard(
                    state,
                    onAppClick = { launcher.click(state.items[it]) },
                    showTip = launcher.showTip,
                    dismissTip = launcher::dismissTip,
                    move = launcher::move,
                    editing = launcher.editing,
                    done = launcher::finishEditing,
                    onEdit = launcher::edit,
                    retry = launcher::reload,
                )
            }
        }
    }
}
