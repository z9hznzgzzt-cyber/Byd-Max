package com.bydmax.app.ui.wallpaper

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import com.bydmax.app.R
import com.bydmax.app.ui.theme.BydUiSpecColors

/**
 * Papéis de parede globais da v0.8.1:
 * - 4 artes reais em `drawable-nodpi` (`Aurora`, `Costa`, `Estúdio`, `Praia`)
 * - 1 opção sólida em código (`Puro` — Dia `#F2F4F7` / Noite `#000000`)
 */
enum class BydWallpaperPreset(
    val id: String,
    val label: String,
    val description: String,
    @DrawableRes val drawableRes: Int?,
) {
    AURORA("AURORA", "Aurora", "Ondas metálicas suaves", R.drawable.wp_aurora),
    COSTA("COSTA", "Costa", "Estrada costeira ao entardecer", R.drawable.wp_costa),
    ESTUDIO("ESTUDIO", "Estúdio", "Arquitetura clara minimalista", R.drawable.wp_estudio),
    PRAIA("PRAIA", "Praia", "Pôr do sol à beira-mar", R.drawable.wp_praia),
    PURO("PURO", "Puro", "Cor limpa sem textura", null);

    val hasDrawable: Boolean get() = drawableRes != null

    companion object {
        val DEFAULT: BydWallpaperPreset = ESTUDIO

        fun fromId(raw: String?): BydWallpaperPreset =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

enum class BydWallpaperSourceType(val id: String) {
    PRESET("PRESET"),
    CUSTOM_IMAGE("CUSTOM_IMAGE");

    companion object {
        fun fromId(raw: String?): BydWallpaperSourceType =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: PRESET
    }
}

@Immutable
data class BydWallpaperState(
    val preset: BydWallpaperPreset = BydWallpaperPreset.DEFAULT,
    val sourceType: BydWallpaperSourceType = BydWallpaperSourceType.PRESET,
    val blurInnerScreens: Boolean = true,
    val hasCustomImage: Boolean = false,
    val busy: Boolean = false,
    val lastError: String? = null,
    val revision: Int = 0,
) {
    val isCustomActive: Boolean
        get() = sourceType == BydWallpaperSourceType.CUSTOM_IMAGE && hasCustomImage
}

@Immutable
data class BydWallpaperBitmaps(
    val homeBlur: ImageBitmap? = null,
    val deepBlur: ImageBitmap? = null,
    val original: ImageBitmap? = null,
    val cacheKey: String? = null,
)

/**
 * Fallback leve em gradiente apenas quando o drawable não estiver disponível em runtime/teste.
 * `PURO` retorna `null` para usar o canvas sólido (`#F2F4F7` / `#000000`).
 */
fun presetWallpaperColors(preset: BydWallpaperPreset, darkTheme: Boolean): List<Color>? = when (preset) {
    BydWallpaperPreset.AURORA -> if (darkTheme) {
        listOf(Color(0xFF071A24), Color(0xFF0B2E38), Color(0xFF13203B))
    } else {
        listOf(Color(0xFFD5F2EE), Color(0xFFE0ECF8), Color(0xFFDDD8F8))
    }
    BydWallpaperPreset.COSTA -> if (darkTheme) {
        listOf(Color(0xFF0A2433), Color(0xFF184A5E), Color(0xFF3E3124))
    } else {
        listOf(Color(0xFFBDDFF0), Color(0xFFD8ECFA), Color(0xFFF0DFC6))
    }
    BydWallpaperPreset.ESTUDIO -> if (darkTheme) {
        listOf(Color(0xFF181C22), Color(0xFF10141A), Color(0xFF05070A))
    } else {
        listOf(Color(0xFFE7EBEF), Color(0xFFF2F4F7), Color(0xFFDCE2E8))
    }
    BydWallpaperPreset.PRAIA -> if (darkTheme) {
        listOf(Color(0xFF2B1C24), Color(0xFF5A3128), Color(0xFF13333D))
    } else {
        listOf(Color(0xFFFFD8BA), Color(0xFFF7B89C), Color(0xFFB5DFE3))
    }
    BydWallpaperPreset.PURO -> null
}

/** Cores de apoio para prévia de `Puro` e fallback sem drawable. */
fun presetPreviewColors(preset: BydWallpaperPreset, darkTheme: Boolean): List<Color> =
    presetWallpaperColors(preset, darkTheme) ?: if (darkTheme) {
        listOf(BydUiSpecColors.DarkCanvas, Color(0xFF0A0D12))
    } else {
        listOf(BydUiSpecColors.LightCanvas, Color(0xFFFFFFFF))
    }

/**
 * Define o estado seguro caso uma imagem importada seja removida, corrompida ou falhe ao abrir.
 * Nunca mantém `CUSTOM_IMAGE` ativo sem bitmap válido (evita tela preta).
 */
fun resolveWallpaperAfterLoadFailure(current: BydWallpaperState): BydWallpaperState = current.copy(
    preset = BydWallpaperPreset.DEFAULT,
    sourceType = BydWallpaperSourceType.PRESET,
    hasCustomImage = false,
    busy = false,
    lastError = "A imagem anterior não está mais disponível. Papel padrão restaurado.",
    revision = current.revision + 1,
)

/**
 * Resolve se uma tela interna (`Configurações`, `Cluster`, `CarPlay`, `Bem-vindo`)
 * deve aplicar o véu de desfoque reforçado (`deepBlurVeil`).
 */
fun shouldApplyInnerScreenBlur(
    isInnerScreen: Boolean,
    blurInnerScreens: Boolean,
): Boolean = isInnerScreen && blurInnerScreens
