package com.bydmax.app.ui.apps

import android.graphics.Bitmap

data class DashboardAppItem(
    val id: String,
    val label: String,
    val icon: Bitmap? = null,
    val pinned: Boolean = false,
    val system: Boolean = true,
)

data class DashboardAppsUiState(
    val title: String = "Seus apps",
    val items: List<DashboardAppItem> = emptyList(),
    val loading: Boolean = false,
    val error: Boolean = false,
) {
    val hint: String get() = when {
        error -> "Não foi possível consultar os aplicativos. Toque para tentar novamente."
        loading -> "Carregando aplicativos…"
        items.isEmpty() -> "Nenhum aplicativo disponível. Toque para atualizar."
        else -> "Segure um ícone para organizar ou ocultar"
    }
}
