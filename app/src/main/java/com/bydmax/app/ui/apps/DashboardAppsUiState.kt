package com.bydmax.app.ui.apps

import androidx.compose.runtime.Immutable

@Immutable
data class DashboardAppItem(
    val id: String,
    val label: String
)

@Immutable
data class DashboardAppsUiState(
    val title: String,
    val items: List<DashboardAppItem>
) {
    companion object {
        @JvmStatic
        fun default(): DashboardAppsUiState = DashboardAppsUiState(
            title = "Seus apps",
            items = listOf(
                DashboardAppItem(id = "app_waze", label = "Waze\nTrânsito e navegação"),
                DashboardAppItem(id = "app_maps", label = "Google Maps\nMapas e destinos"),
                DashboardAppItem(id = "app_abrp", label = "ABRP\nRotas para elétricos"),
                DashboardAppItem(id = "app_spotify", label = "Spotify\nMúsica e podcasts")
            )
        )
    }
}
