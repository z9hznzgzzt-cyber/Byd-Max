package com.bydmax.app.ui.welcome

import androidx.compose.runtime.Immutable
import com.bydmax.app.BuildConfig

@Immutable
data class ReleaseNotesEntry(
    val versionCode: Int,
    val versionName: String,
    val headline: String,
    val newsItems: List<String>,
    val testItems: List<String>,
)

/**
 * Fonte única de novidades exibidas na tela cheia "Bem-vindo ao BYD Max".
 * Atualize esta entrada ao fechar cada versão usando sempre português claro de motorista.
 */
object ReleaseNotesCatalog {
    val current: ReleaseNotesEntry = ReleaseNotesEntry(
        versionCode = BuildConfig.VERSION_CODE,
        versionName = BuildConfig.VERSION_NAME,
        headline = "Bem-vindo ao BYD Max",
        newsItems = listOf(
            "Temas Automático, Dia e Noite com acabamento Padrão ou Vidro em todo o app.",
            "4 papéis de parede reais (Aurora, Costa, Estúdio e Praia) + Puro ou foto da galeria, com desfoque suave nas telas internas.",
            "Nova tela de Configurações em duas colunas com botões diferenciados por função.",
            "Telas de CarPlay (miniaturas de largura de tela) e Cluster (mini-prévias visuais dos 4 mostradores) redesenhadas preservando a barra de tarefas do carro.",
        ),
        testItems = listOf(
            "Em Configurações → Aparência, alterne entre Automático, Dia, Noite e acabamento Padrão ou Vidro.",
            "Troque entre Aurora, Costa, Estúdio, Praia e Puro, e teste o desfoque nas telas internas.",
            "Confira as novas telas de CarPlay (larguras e lado da barra) e Cluster (4 mostradores e tema ao vivo).",
            "Verifique que a barra inferior do DiLink continua sempre visível sem cortar nenhum cartão.",
        ),
    )

    @JvmStatic
    fun currentVersionCode(): Int = current.versionCode

    @JvmStatic
    fun subtitle(): String = "Versão ${current.versionName}"
}
