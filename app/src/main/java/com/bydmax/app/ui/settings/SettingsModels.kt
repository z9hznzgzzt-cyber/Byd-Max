package com.bydmax.app.ui.settings

import androidx.compose.runtime.Immutable
import com.bydmax.app.BuildConfig
import com.bydmax.app.carplay.CarPlayDockPosition
import com.bydmax.app.carplay.CarPlayPhysicalWidthMapper
import com.bydmax.app.carplay.CarPlayPhysicalWidthMode
import com.bydmax.app.carplay.CarPlayProviderType
import com.bydmax.app.cluster.ClusterSkinId
import com.bydmax.app.cluster.ClusterThemeMode
import com.bydmax.app.cluster.engine.ClusterMode
import com.bydmax.app.ui.theme.BydGlassLevel
import com.bydmax.app.ui.theme.BydThemeMode
import com.bydmax.app.ui.wallpaper.BydWallpaperPreset
import com.bydmax.app.ui.wallpaper.BydWallpaperState

/**
 * Categorias exclusivas da tela de Configurações (v0.8.1 — 2 colunas Master-Detail).
 * - Controles de veículo, travas e climatização pertencem exclusivamente à área **Controles**.
 * - Configurações da antiga barra de tarefas foram permanentemente removidas.
 */
enum class SettingsCategory(
    val id: String,
    val title: String,
    val subtitle: String,
    val isFooter: Boolean = false,
) {
    APPEARANCE("appearance", "Aparência", "Tema e papel de parede"),
    DISPLAY("display", "Tela e Interface", "Exibição e rotação"),
    CLUSTER("cluster", "Cluster", "Painel secundário"),
    CARPLAY("carplay", "CarPlay", "Largura e conexão"),
    ABOUT("about", "Sobre", "Versão e novidades"),
    ADVANCED("advanced", "Avançado", "Diagnósticos e reparo", isFooter = true),
}

/**
 * Presets calibrados de largura física do CarPlay (`250 / 320 / 360 mm`) + modo personalizado (`200–400 mm`).
 */
enum class CarPlayWidthPreset(
    val mode: CarPlayPhysicalWidthMode,
    val label: String,
    val shortLabel: String,
    val widthMm: Int?,
) {
    INCH_10_1(CarPlayPhysicalWidthMode.LARGE, "10,1\" · 250 mm", "250 mm", CarPlayPhysicalWidthMapper.WIDTH_10_1_MM),
    INCH_12_8(CarPlayPhysicalWidthMode.BALANCED, "12,8\" · 320 mm", "320 mm", CarPlayPhysicalWidthMapper.WIDTH_12_8_MM),
    INCH_15_6(CarPlayPhysicalWidthMode.COMPACT, "15,6\" · 360 mm", "360 mm", CarPlayPhysicalWidthMapper.WIDTH_15_6_MM),
    CUSTOM(CarPlayPhysicalWidthMode.CUSTOM, "Personalizada", "Ajustar", null);

    companion object {
        fun fromMode(mode: CarPlayPhysicalWidthMode): CarPlayWidthPreset = when (mode) {
            CarPlayPhysicalWidthMode.LARGE -> INCH_10_1
            CarPlayPhysicalWidthMode.BALANCED, CarPlayPhysicalWidthMode.AUTO -> INCH_12_8
            CarPlayPhysicalWidthMode.COMPACT -> INCH_15_6
            CarPlayPhysicalWidthMode.CUSTOM -> CUSTOM
        }
    }
}

/**
 * Detecta se o veículo suporta projeção em cluster secundário (`>= 8,8"`).
 * Clusters `5"` (Dolphin, Yuan Plus orig.) e `7"` (Dolphin Mini) não possuem projeção —
 * nesses casos a categoria `Cluster` é ocultada automaticamente.
 */
fun isClusterProjectionSupported(
    hasSecondaryDisplay: Boolean,
    secondaryWidthPx: Int? = null,
    secondaryHeightPx: Int? = null,
    clusterDiagonalInches: Double? = null,
): Boolean {
    if (clusterDiagonalInches != null && clusterDiagonalInches > 0.0 && clusterDiagonalInches < 8.0) {
        return false
    }
    if (hasSecondaryDisplay) {
        if (secondaryWidthPx != null && secondaryHeightPx != null) {
            return secondaryWidthPx >= 960 && secondaryHeightPx >= 360
        }
        return true
    }
    return false
}

/** Retorna as categorias visíveis respeitando a presença do cluster projetável. */
fun visibleSettingsCategories(hasClusterProjection: Boolean): List<SettingsCategory> =
    SettingsCategory.entries.filter { category ->
        if (category == SettingsCategory.CLUSTER) hasClusterProjection else true
    }

/** Garante que a categoria selecionada exista na lista visível (fallback para `Aparência`). */
fun resolveSelectedCategory(
    requested: SettingsCategory,
    visibleCategories: List<SettingsCategory>,
): SettingsCategory =
    if (requested in visibleCategories) requested else SettingsCategory.APPEARANCE

/** Exibe ajuste de rotação apenas quando `EXIST_ROTATION != 0`. */
fun shouldShowRotationOption(supportsRotation: Boolean): Boolean = supportsRotation

@Immutable
data class SettingsUiState(
    val selectedCategory: SettingsCategory = SettingsCategory.APPEARANCE,
    val themeMode: BydThemeMode = BydThemeMode.AUTO,
    val glassLevel: BydGlassLevel = BydGlassLevel.DEFAULT,
    val wallpaper: BydWallpaperState = BydWallpaperState(),
    // Tela e Interface
    val supportsRotation: Boolean = true,
    val fullscreenEnabled: Boolean = true,
    val clock24h: Boolean = true,
    val autoRotateEnabled: Boolean = true,
    // Cluster (Tela Secundária)
    val hasClusterProjection: Boolean = true,
    val clusterActive: Boolean = false,
    val clusterAutoStart: Boolean = false,
    val clusterMode: ClusterMode = ClusterMode.FULL_SCREEN,
    val clusterSkin: ClusterSkinId = ClusterSkinId.MINIMAL,
    val clusterThemeMode: ClusterThemeMode = ClusterThemeMode.AUTO,
    val clusterStatusLabel: String = "Desligado",
    // CarPlay
    val carPlayProvider: CarPlayProviderType = CarPlayProviderType.NATIVE,
    val carPlayWidthMode: CarPlayPhysicalWidthMode = CarPlayPhysicalWidthMode.BALANCED,
    val carPlayCustomWidthMm: Int = CarPlayPhysicalWidthMapper.WIDTH_12_8_MM,
    val carPlayDockPosition: CarPlayDockPosition = CarPlayDockPosition.LEFT,
    val carPlayStatusLabel: String = "Desconectado",
    val carPlayRestoreEnabled: Boolean = false,
    val carPlayBusy: Boolean = false,
    // Sobre
    val appVersionName: String = BuildConfig.VERSION_NAME,
    val appVersionCode: Int = BuildConfig.VERSION_CODE,
    val isHomeLauncherEnabled: Boolean = false,
    // Avançado (único local permitido para jargão técnico)
    val adbConnected: Boolean = false,
    val adbStatusLabel: String = "Desconectado",
    val adbPort: Int = 5555,
    val clusterRccStatusText: String = "Não consultado",
    val clusterRccBusy: Boolean = false,
    val clusterRccCandidates: List<String> = emptyList(),
    val clusterOverlayTriggerActive: Boolean = false,
) {
    val visibleCategories: List<SettingsCategory>
        get() = visibleSettingsCategories(hasClusterProjection)

    val effectiveCategory: SettingsCategory
        get() = resolveSelectedCategory(selectedCategory, visibleCategories)

    val activeCarPlayWidthPreset: CarPlayWidthPreset
        get() = CarPlayWidthPreset.fromMode(carPlayWidthMode)

    val resolvedCarPlayWidthMm: Int
        get() = CarPlayPhysicalWidthMapper.resolveWidthMm(
            mode = carPlayWidthMode,
            customMm = carPlayCustomWidthMm,
        )
}

fun sampleSettingsState(
    category: SettingsCategory = SettingsCategory.APPEARANCE,
    themeMode: BydThemeMode = BydThemeMode.AUTO,
    glassLevel: BydGlassLevel = BydGlassLevel.DEFAULT,
    preset: BydWallpaperPreset = BydWallpaperPreset.AURORA,
    supportsRotation: Boolean = true,
    hasClusterProjection: Boolean = true,
): SettingsUiState = SettingsUiState(
    selectedCategory = category,
    themeMode = themeMode,
    glassLevel = glassLevel,
    wallpaper = BydWallpaperState(preset = preset, blurInnerScreens = true),
    supportsRotation = supportsRotation,
    fullscreenEnabled = true,
    clock24h = true,
    autoRotateEnabled = true,
    hasClusterProjection = hasClusterProjection,
    clusterActive = false,
    clusterAutoStart = true,
    clusterMode = ClusterMode.FULL_SCREEN,
    clusterSkin = ClusterSkinId.MINIMAL,
    clusterThemeMode = ClusterThemeMode.AUTO,
    clusterStatusLabel = "Pronto para iniciar",
    carPlayProvider = CarPlayProviderType.UPDATED,
    carPlayWidthMode = CarPlayPhysicalWidthMode.BALANCED,
    carPlayCustomWidthMm = 320,
    carPlayDockPosition = CarPlayDockPosition.LEFT,
    carPlayStatusLabel = "Pronto para conectar",
    carPlayRestoreEnabled = true,
    adbConnected = true,
    adbStatusLabel = "Conectado",
    adbPort = 5555,
    clusterRccStatusText = "uiVersion compatível · pronto",
    clusterRccCandidates = listOf("BYDMax07.rcc", "OEMRestore01.rcc"),
)
