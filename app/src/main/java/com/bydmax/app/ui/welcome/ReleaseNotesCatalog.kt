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
            "Novo visual vítreo em Dia claro e Noite OLED com profundidade suave e resposta tátil ao toque.",
            "Barra superior limpa com relógio, marcha, modo EV/HEV, velocidade em D, dispositivo conectado e bateria (ou autonomia combinada no híbrido).",
            "Barra inferior em 3 cápsulas arredondadas — na vertical, tudo em fila única com botão de termômetro.",
            "Início limpa pronta para receber os widgets personalizáveis nas próximas atualizações.",
            "Esta tela de boas-vindas substitui o antigo aviso de novidades e pode ser aberta em Configurações.",
        ),
        testItems = listOf(
            "Alterne entre Início e CarPlay na cápsula da esquerda e abra Apps para conferir o retorno fácil.",
            "Ajuste a temperatura com − azul e + vermelho ou toque no valor/termômetro para abrir o ar-condicionado.",
            "Toque no nome da música para abrir o player, teste o play/pause e o atalho Controles na direita.",
            "Verifique a leitura em modo Dia e Noite OLED e confirme que os botões respondem com toque suave.",
            "Em Configurações → Sobre, reabra esta tela a qualquer momento para rever o resumo da versão.",
        ),
    )

    @JvmStatic
    fun currentVersionCode(): Int = current.versionCode

    @JvmStatic
    fun subtitle(): String = "Versão ${current.versionName}"
}
