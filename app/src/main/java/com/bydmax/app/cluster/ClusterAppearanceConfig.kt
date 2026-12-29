package com.bydmax.app.cluster

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/** Temas disponíveis para o cluster secundário (`640×240 dp` / `960×360 dp`). */
enum class ClusterSkinId(val id: String, val label: String, val shortLabel: String) {
    MINIMAL("MINIMAL", "Minimalista", "Minimal"),
    CLASSIC_ARC("CLASSIC_ARC", "Clássico Digital", "Clássico"),
    DUAL("DUAL", "Dual", "Dual"),
    CARPLAY_HYBRID("CARPLAY_HYBRID", "Híbrido", "Híbrido"),
    CARPLAY_FULL("CARPLAY_FULL", "CarPlay", "CarPlay");

    val usesCarPlayBackground: Boolean
        get() = this == CARPLAY_HYBRID || this == CARPLAY_FULL || this == DUAL

    companion object {
        fun fromId(raw: String?): ClusterSkinId =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: MINIMAL
    }
}

/** Tema de luminância da superfície do cluster. */
enum class ClusterThemeMode(val id: String, val label: String) {
    DARK("DARK", "Escuro"),
    LIGHT("LIGHT", "Claro"),
    AUTO("AUTO", "Automático");

    companion object {
        fun fromId(raw: String?): ClusterThemeMode =
            entries.firstOrNull { it.id == raw } ?: DARK
    }
}

/** Estilo de cor aplicado às skins do cluster. */
enum class ClusterColorStyle(val id: String, val label: String) {
    FOLLOW_THEME("FOLLOW_THEME", "Seguir Tema"),
    MULTICOLOR("MULTICOLOR", "Multicolorido"),
    MONOCHROME("MONOCHROME", "Monocromático");

    companion object {
        fun fromId(raw: String?): ClusterColorStyle =
            entries.firstOrNull { it.id == raw } ?: MULTICOLOR
    }
}

/** Páginas intercambiáveis do widget central (`ClusterCenterWidget`). */
enum class ClusterCenterPage(val id: String, val label: String, val header: String) {
    RANGE("RANGE", "Autonomias", "AUTONOMIAS"),
    AVG_CONSUMPTION("AVG_CONSUMPTION", "Cons. Médio", "CONSUMO MÉDIO"),
    INSTANT_CONSUMPTION("INSTANT_CONSUMPTION", "Instantâneo", "INSTANTÂNEO"),
    TRIP_AB("TRIP_AB", "Trip A / B", "TRIP A / B"),
    TPMS("TPMS", "Pneus (TPMS)", "PRESSÃO PNEUS");

    companion object {
        fun fromId(raw: String?): ClusterCenterPage =
            entries.firstOrNull { it.id == raw } ?: RANGE
    }
}

/**
 * Páginas do Computador de Bordo integrado ao card esquerdo do tema `Híbrido`,
 * alternáveis em tempo real pelos botões do volante:
 * - `OVERVIEW`: velocidade grande, energia e autonomia no card; barra superior enxuta.
 * - Demais páginas (`1..6`): velocidade, bateria, gasolina e autonomia sobem automaticamente para a barra superior.
 */
enum class HybridCardPage(val id: String, val label: String) {
    OVERVIEW("OVERVIEW", "Principal"),
    CONSUMPTION_FUEL("CONSUMPTION_FUEL", "Consumo Gasolina"),
    CONSUMPTION_ELECTRIC("CONSUMPTION_ELECTRIC", "Consumo Elétrico"),
    CONSUMPTION_COMBINED("CONSUMPTION_COMBINED", "Consumo Combinado"),
    MEDIA("MEDIA", "Mídia"),
    CONSUMPTION_GRAPH_50KM("CONSUMPTION_GRAPH_50KM", "Gráfico 50 km"),
    CUSTOM_INFO("CUSTOM_INFO", "Informações");

    val promotesSummaryToTopBar: Boolean
        get() = this != OVERVIEW

    companion object {
        fun fromId(raw: String?): HybridCardPage =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: OVERVIEW

        fun availablePages(
            isBevOnly: Boolean,
            enabledPages: List<HybridCardPage> = entries.toList(),
        ): List<HybridCardPage> {
            val vehicleAllowed = if (isBevOnly) {
                listOf(OVERVIEW, CONSUMPTION_ELECTRIC, MEDIA, CONSUMPTION_GRAPH_50KM, CUSTOM_INFO)
            } else {
                entries.toList()
            }
            val enabledSet = enabledPages.toSet()
            val filtered = vehicleAllowed.filter { it in enabledSet }
            return filtered.ifEmpty { listOf(vehicleAllowed.first()) }
        }

        fun parseList(raw: String?): List<HybridCardPage> {
            if (raw.isNullOrBlank()) return entries.toList()
            val parsed = raw.split(',').mapNotNull { token ->
                entries.firstOrNull { it.id.equals(token.trim(), ignoreCase = true) }
            }.distinct()
            return parsed.ifEmpty { listOf(OVERVIEW) }
        }

        fun serializeList(pages: List<HybridCardPage>): String =
            pages.distinct().ifEmpty { listOf(OVERVIEW) }.joinToString(",") { it.id }
    }
}

/**
 * Páginas do Computador de Bordo central do tema `Dual`:
 * mesmas telas do tema `Híbrido` acrescidas do card **Mapa CarPlay** (`CARPLAY_MAP`).
 */
enum class DualCardPage(val id: String, val label: String) {
    CARPLAY_MAP("CARPLAY_MAP", "Mapa CarPlay"),
    OVERVIEW("OVERVIEW", "Energia"),
    CONSUMPTION_FUEL("CONSUMPTION_FUEL", "Consumo Gasolina"),
    CONSUMPTION_ELECTRIC("CONSUMPTION_ELECTRIC", "Consumo Elétrico"),
    CONSUMPTION_COMBINED("CONSUMPTION_COMBINED", "Consumo Combinado"),
    MEDIA("MEDIA", "Mídia"),
    CONSUMPTION_GRAPH_50KM("CONSUMPTION_GRAPH_50KM", "Gráfico 50 km"),
    CUSTOM_INFO("CUSTOM_INFO", "Informações");

    companion object {
        fun fromId(raw: String?): DualCardPage =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: CARPLAY_MAP

        fun availablePages(
            isBevOnly: Boolean,
            enabledPages: List<DualCardPage> = entries.toList(),
        ): List<DualCardPage> {
            val vehicleAllowed = if (isBevOnly) {
                listOf(CARPLAY_MAP, OVERVIEW, CONSUMPTION_ELECTRIC, MEDIA, CONSUMPTION_GRAPH_50KM, CUSTOM_INFO)
            } else {
                entries.toList()
            }
            val enabledSet = enabledPages.toSet()
            val filtered = vehicleAllowed.filter { it in enabledSet }
            return filtered.ifEmpty { listOf(vehicleAllowed.first()) }
        }

        fun parseList(raw: String?): List<DualCardPage> {
            if (raw.isNullOrBlank()) return entries.toList()
            val parsed = raw.split(',').mapNotNull { token ->
                entries.firstOrNull { it.id.equals(token.trim(), ignoreCase = true) }
            }.distinct()
            return parsed.ifEmpty { listOf(CARPLAY_MAP) }
        }

        fun serializeList(pages: List<DualCardPage>): String =
            pages.distinct().ifEmpty { listOf(CARPLAY_MAP) }.joinToString(",") { it.id }
    }
}

/** Métrica escolhida pelo motorista para o gráfico de consumo dos últimos 50 km no tema `Híbrido`. */
enum class HybridGraphMetric(val id: String, val label: String, val unit: String) {
    ELECTRIC("ELECTRIC", "Energia", "kWh/100km"),
    FUEL("FUEL", "Gasolina", "km/L");

    companion object {
        fun fromId(raw: String?): HybridGraphMetric =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: ELECTRIC
    }
}

/** Métricas configuráveis pelo usuário para a página `Informações` do Computador de Bordo no tema `Híbrido`. */
enum class HybridCustomMetric(val id: String, val label: String, val shortLabel: String) {
    ENGINE_TEMP("ENGINE_TEMP", "Temperatura do motor", "MOTOR"),
    INSTANT_CONSUMPTION("INSTANT_CONSUMPTION", "Consumo instantâneo", "INSTANT."),
    TIRE_PRESSURE("TIRE_PRESSURE", "Pressão dos pneus", "PNEUS"),
    ENGINE_RPM("ENGINE_RPM", "Rotação do motor", "RPM"),
    BATTERY_TEMP("BATTERY_TEMP", "Temp. da bateria", "BATERIA"),
    TRIP_DISTANCE("TRIP_DISTANCE", "Distância da viagem", "VIAGEM");

    companion object {
        val DEFAULT_SELECTION: List<HybridCustomMetric> = listOf(
            ENGINE_TEMP,
            INSTANT_CONSUMPTION,
            TIRE_PRESSURE,
            ENGINE_RPM,
        )
        const val MAX_SELECTED = 4

        fun fromId(raw: String?): HybridCustomMetric? =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) }

        fun parseList(raw: String?): List<HybridCustomMetric> {
            if (raw.isNullOrBlank()) return DEFAULT_SELECTION
            val parsed = raw.split(',').mapNotNull { fromId(it) }.distinct().take(MAX_SELECTED)
            return if (parsed.isEmpty()) DEFAULT_SELECTION else parsed
        }

        fun serializeList(metrics: List<HybridCustomMetric>): String =
            metrics.distinct().take(MAX_SELECTED).joinToString(",") { it.id }
    }
}

/** Modo de exibição da Grade de Calibração sobre o cluster secundário. */
enum class CalibrationGridMode(val id: String, val label: String) {
    OFF("OFF", "Desligada"),
    OVERLAY_TRANSPARENT("OVERLAY_TRANSPARENT", "Sobre a Skin"),
    SOLID_BLACK("SOLID_BLACK", "Fundo Preto");

    companion object {
        fun fromId(raw: String?): CalibrationGridMode =
            entries.firstOrNull { it.id == raw } ?: OFF
    }
}

/** Modo de display ativo para layout responsivo das skins. */
enum class ClusterDisplayMode(val code: Int, val label: String) {
    FULL_16(16, "Modo 16"),
    HALF_17(17, "Modo 17");

    companion object {
        fun fromClusterMode(mode: ClusterMode): ClusterDisplayMode = when (mode) {
            ClusterMode.SPLIT_SCREEN -> HALF_17
            else -> FULL_16
        }
    }
}

/** Métricas calculadas do viewport útil do cluster (`640×240 dp` vs `640×360 dp`). */
data class ClusterViewportMetrics(
    val totalWidthDp: Int,
    val totalHeightDp: Int,
    val usableWidthDp: Int,
    val usableHeightDp: Int,
    val compactHeight: Boolean,
) {
    companion object {
        const val COMPACT_HEIGHT_THRESHOLD_DP = 255

        fun fromDisplay(
            widthPx: Int,
            heightPx: Int,
            dpi: Int,
            safeArea: SafeAreaInsetsDp = SafeAreaInsetsDp.ZERO,
        ): ClusterViewportMetrics {
            val scale = (dpi.coerceAtLeast(120) / 160f)
            val totalW = (widthPx / scale).roundToInt().coerceAtLeast(320)
            val totalH = (heightPx / scale).roundToInt().coerceAtLeast(160)
            return fromDp(totalW, totalH, safeArea)
        }

        fun fromDp(
            totalWidthDp: Int,
            totalHeightDp: Int,
            safeArea: SafeAreaInsetsDp = SafeAreaInsetsDp.ZERO,
        ): ClusterViewportMetrics {
            val clamped = safeArea.clamped()
            // Quando o display nativo já tem altura <= 255 dp (ex: 640x240 dp), aplica apenas safe area
            // se não reduzir a área útil abaixo de 160 dp.
            val effectiveTop = if (totalHeightDp - clamped.top - clamped.bottom < 160) 0 else clamped.top
            val effectiveBottom = if (totalHeightDp - clamped.top - clamped.bottom < 160) 0 else clamped.bottom
            val usableW = (totalWidthDp - clamped.left - clamped.right).coerceAtLeast(240)
            val usableH = (totalHeightDp - effectiveTop - effectiveBottom).coerceAtLeast(160)
            return ClusterViewportMetrics(
                totalWidthDp = totalWidthDp,
                totalHeightDp = totalHeightDp,
                usableWidthDp = usableW,
                usableHeightDp = usableH,
                compactHeight = usableH <= COMPACT_HEIGHT_THRESHOLD_DP,
            )
        }
    }
}

/**
 * Margens internas de Safe Area em `dp`.
 * Padrão calibrado no Song Pro DM-i 2025 (modo `16` sobre 640×360 dp com barras BYD):
 * `top = 60 dp`, `bottom = 70 dp`, `left = 0 dp`, `right = 0 dp`.
 */
data class SafeAreaInsetsDp(
    val top: Int = DEFAULT_TOP,
    val right: Int = DEFAULT_RIGHT,
    val bottom: Int = DEFAULT_BOTTOM,
    val left: Int = DEFAULT_LEFT,
) {
    fun clamped(): SafeAreaInsetsDp = SafeAreaInsetsDp(
        top = top.coerceIn(0, MAX_VERTICAL_DP),
        right = right.coerceIn(0, MAX_HORIZONTAL_DP),
        bottom = bottom.coerceIn(0, MAX_VERTICAL_DP),
        left = left.coerceIn(0, MAX_HORIZONTAL_DP),
    )

    fun compactLabel(): String = "$top/$right/$bottom/$left dp"

    companion object {
        const val DEFAULT_TOP = 60
        const val DEFAULT_RIGHT = 0
        const val DEFAULT_BOTTOM = 70
        const val DEFAULT_LEFT = 0
        const val MAX_VERTICAL_DP = 100
        const val MAX_HORIZONTAL_DP = 80

        val DEFAULT = SafeAreaInsetsDp()
        val ZERO = SafeAreaInsetsDp(0, 0, 0, 0)
    }
}

/** Configuração completa e persistente de aparência e calibração do cluster secundário. */
data class ClusterAppearanceConfig(
    val skinId: ClusterSkinId = ClusterSkinId.MINIMAL,
    val themeMode: ClusterThemeMode = ClusterThemeMode.DARK,
    val colorStyle: ClusterColorStyle = ClusterColorStyle.MULTICOLOR,
    val centerPage: ClusterCenterPage = ClusterCenterPage.RANGE,
    val centerAutoCycleSec: Int = 0,
    val calibrationGridMode: CalibrationGridMode = CalibrationGridMode.OFF,
    val safeAreaInsetsDp: SafeAreaInsetsDp = SafeAreaInsetsDp.DEFAULT,
    val steeringProbeEnabled: Boolean = false,
    val hideNativeDuplicateBars: Boolean = true,
    val wheelPageControlEnabled: Boolean = false,
    val tripComputerWheelControlEnabled: Boolean = true,
    val minimalHideBottomBar: Boolean = false,
    val hybridCardPage: HybridCardPage = HybridCardPage.OVERVIEW,
    val hybridEnabledPages: List<HybridCardPage> = HybridCardPage.entries.toList(),
    val hybridGraphMetric: HybridGraphMetric = HybridGraphMetric.ELECTRIC,
    val hybridCustomMetrics: List<HybridCustomMetric> = HybridCustomMetric.DEFAULT_SELECTION,
    val dualCardPage: DualCardPage = DualCardPage.CARPLAY_MAP,
    val dualEnabledPages: List<DualCardPage> = DualCardPage.entries.toList(),
    val dualCompactMode: Boolean = false,
) {
    fun normalized(): ClusterAppearanceConfig {
        val cleanHybridPages = hybridEnabledPages.distinct().ifEmpty { listOf(HybridCardPage.OVERVIEW) }
        val cleanHybridCurrent = if (hybridCardPage in cleanHybridPages) hybridCardPage else cleanHybridPages.first()
        val cleanDualPages = dualEnabledPages.distinct().ifEmpty { listOf(DualCardPage.CARPLAY_MAP) }
        val cleanDualCurrent = if (dualCardPage in cleanDualPages) dualCardPage else cleanDualPages.first()
        return copy(
            centerAutoCycleSec = if (centerAutoCycleSec in ALLOWED_AUTO_CYCLE_SEC) centerAutoCycleSec else 0,
            safeAreaInsetsDp = safeAreaInsetsDp.clamped(),
            hybridEnabledPages = cleanHybridPages,
            hybridCardPage = cleanHybridCurrent,
            dualEnabledPages = cleanDualPages,
            dualCardPage = cleanDualCurrent,
            hybridCustomMetrics = hybridCustomMetrics
                .distinct()
                .take(HybridCustomMetric.MAX_SELECTED)
                .ifEmpty { HybridCustomMetric.DEFAULT_SELECTION },
        )
    }

    fun formatCalibrationSummary(
        displayMode: ClusterDisplayMode,
        displayInfo: SecondaryDisplayInfo = SecondaryDisplayInfo.unavailable(),
    ): String {
        val displayLine = if (displayInfo.available) {
            displayInfo.summary()
        } else {
            "Display secundário não detectado"
        }
        return buildString {
            appendLine("BYD Max 0.7.3 — Resumo de Calibração do Cluster")
            appendLine("Display: $displayLine")
            appendLine("Modo ativo: ${displayMode.label} (${displayMode.code})")
            appendLine("Skin: ${skinId.label} (${skinId.id})")
            appendLine("Tema: ${themeMode.label} · Cores: ${colorStyle.label}")
            appendLine("Tela central: ${centerPage.label} · Auto-ciclo: ${if (centerAutoCycleSec == 0) "Desligado" else "${centerAutoCycleSec}s"}")
            appendLine("Grade: ${calibrationGridMode.label}")
            appendLine("Safe Area (T/R/B/L): ${safeAreaInsetsDp.top}/${safeAreaInsetsDp.right}/${safeAreaInsetsDp.bottom}/${safeAreaInsetsDp.left} dp")
            appendLine("Ocultar barras duplicadas (BYD Max): ${if (hideNativeDuplicateBars) "Sim" else "Não"}")
            appendLine("Volante troca Tela Central (Prev/Next): ${if (wheelPageControlEnabled) "Ativo" else "Inativo"}")
            append("Sonda volante: ${if (steeringProbeEnabled) "Ativa" else "Inativa"}")
        }
    }

    companion object {
        val ALLOWED_AUTO_CYCLE_SEC = listOf(0, 8, 15)
    }
}

/**
 * Repositório reativo (`StateFlow`) persistido em `SharedPreferences` para hot-swap instantâneo
 * de skins, temas, páginas centrais, grade de calibração e Safe Area sem reiniciar o daemon.
 */
class ClusterPreferencesRepository(private val prefs: SharedPreferences) {
    private val _config = MutableStateFlow(loadFromPrefs())
    val config: StateFlow<ClusterAppearanceConfig> = _config.asStateFlow()

    fun current(): ClusterAppearanceConfig = _config.value

    /** Verdadeiro se o usuário salvou explicitamente um tema próprio para o cluster. */
    fun hasExplicitThemeMode(): Boolean = prefs.contains(KEY_THEME_MODE)

    /**
     * Resolve o modo de tema efetivo para renderização no cluster:
     * segue o tema do app (`AUTO`) enquanto não houver sobrescrita manual do cluster.
     */
    fun resolveEffectiveThemeMode(cfg: ClusterAppearanceConfig = _config.value): ClusterThemeMode =
        if (prefs.contains(KEY_THEME_MODE)) cfg.themeMode else ClusterThemeMode.AUTO

    fun update(transform: (ClusterAppearanceConfig) -> ClusterAppearanceConfig) {
        val next = transform(_config.value).normalized()
        if (next == _config.value) return
        saveToPrefs(next)
        _config.value = next
    }

    fun setSkin(skinId: ClusterSkinId) = update { it.copy(skinId = skinId) }

    fun setThemeMode(themeMode: ClusterThemeMode) = update { it.copy(themeMode = themeMode) }

    fun setColorStyle(colorStyle: ClusterColorStyle) = update { it.copy(colorStyle = colorStyle) }

    fun setCenterPage(page: ClusterCenterPage) = update { it.copy(centerPage = page) }

    fun stepCenterPage(delta: Int, availablePages: List<ClusterCenterPage>) {
        if (availablePages.isEmpty()) return
        val currentIdx = availablePages.indexOf(_config.value.centerPage).let { if (it < 0) 0 else it }
        val nextIdx = ((currentIdx + delta) % availablePages.size + availablePages.size) % availablePages.size
        setCenterPage(availablePages[nextIdx])
    }

    fun setCenterAutoCycleSec(seconds: Int) = update {
        it.copy(centerAutoCycleSec = if (seconds in ClusterAppearanceConfig.ALLOWED_AUTO_CYCLE_SEC) seconds else 0)
    }

    fun setCalibrationGridMode(mode: CalibrationGridMode) = update {
        it.copy(calibrationGridMode = mode)
    }

    fun setSafeAreaInsets(insets: SafeAreaInsetsDp) = update {
        it.copy(safeAreaInsetsDp = insets.clamped())
    }

    fun resetSafeArea() = setSafeAreaInsets(SafeAreaInsetsDp.ZERO)

    fun applyDefaultBydBarsSafeArea() = setSafeAreaInsets(SafeAreaInsetsDp.DEFAULT)

    fun setSteeringProbeEnabled(enabled: Boolean) = update {
        it.copy(steeringProbeEnabled = enabled)
    }

    fun setHideNativeDuplicateBars(hidden: Boolean) = update {
        it.copy(hideNativeDuplicateBars = hidden)
    }

    fun setWheelPageControlEnabled(enabled: Boolean) = update {
        it.copy(wheelPageControlEnabled = enabled)
    }

    fun setTripComputerWheelControlEnabled(enabled: Boolean) = update {
        it.copy(tripComputerWheelControlEnabled = enabled)
    }

    fun setMinimalHideBottomBar(hidden: Boolean) = update {
        it.copy(minimalHideBottomBar = hidden)
    }

    fun setHybridCardPage(page: HybridCardPage) = update {
        it.copy(hybridCardPage = page)
    }

    fun toggleHybridEnabledPage(page: HybridCardPage) = update { cfg ->
        val current = cfg.hybridEnabledPages.toMutableList()
        if (page in current) {
            if (current.size > 1) current.remove(page)
        } else {
            current.add(page)
        }
        val ordered = HybridCardPage.entries.filter { it in current }
        val nextActive = if (cfg.hybridCardPage in ordered) cfg.hybridCardPage else ordered.first()
        cfg.copy(hybridEnabledPages = ordered, hybridCardPage = nextActive)
    }

    fun stepHybridCardPage(delta: Int, availablePages: List<HybridCardPage>) {
        if (availablePages.isEmpty()) return
        val currentIdx = availablePages.indexOf(_config.value.hybridCardPage).let { if (it < 0) 0 else it }
        val nextIdx = ((currentIdx + delta) % availablePages.size + availablePages.size) % availablePages.size
        setHybridCardPage(availablePages[nextIdx])
    }

    fun setDualCardPage(page: DualCardPage) = update {
        it.copy(dualCardPage = page)
    }

    fun toggleDualEnabledPage(page: DualCardPage) = update { cfg ->
        val current = cfg.dualEnabledPages.toMutableList()
        if (page in current) {
            if (current.size > 1) current.remove(page)
        } else {
            current.add(page)
        }
        val ordered = DualCardPage.entries.filter { it in current }
        val nextActive = if (cfg.dualCardPage in ordered) cfg.dualCardPage else ordered.first()
        cfg.copy(dualEnabledPages = ordered, dualCardPage = nextActive)
    }

    fun stepDualCardPage(delta: Int, availablePages: List<DualCardPage>) {
        if (availablePages.isEmpty()) return
        val currentIdx = availablePages.indexOf(_config.value.dualCardPage).let { if (it < 0) 0 else it }
        val nextIdx = ((currentIdx + delta) % availablePages.size + availablePages.size) % availablePages.size
        setDualCardPage(availablePages[nextIdx])
    }

    fun setDualCompactMode(compact: Boolean) = update {
        it.copy(dualCompactMode = compact)
    }

    fun setHybridGraphMetric(metric: HybridGraphMetric) = update {
        it.copy(hybridGraphMetric = metric)
    }

    fun setHybridCustomMetrics(metrics: List<HybridCustomMetric>) = update {
        val clean = metrics.distinct().take(HybridCustomMetric.MAX_SELECTED)
            .ifEmpty { HybridCustomMetric.DEFAULT_SELECTION }
        it.copy(hybridCustomMetrics = clean)
    }

    fun toggleHybridCustomMetric(metric: HybridCustomMetric) = update { cfg ->
        val current = cfg.hybridCustomMetrics.toMutableList()
        if (metric in current) {
            if (current.size > 1) current.remove(metric)
        } else {
            if (current.size >= HybridCustomMetric.MAX_SELECTED) {
                current.removeAt(0)
            }
            current.add(metric)
        }
        cfg.copy(hybridCustomMetrics = current)
    }

    private fun loadFromPrefs(): ClusterAppearanceConfig {
        val skin = ClusterSkinId.fromId(prefs.getString(KEY_SKIN_ID, ClusterSkinId.MINIMAL.id))
        val theme = ClusterThemeMode.fromId(prefs.getString(KEY_THEME_MODE, ClusterThemeMode.DARK.id))
        val color = ClusterColorStyle.fromId(prefs.getString(KEY_COLOR_STYLE, ClusterColorStyle.MULTICOLOR.id))
        val page = ClusterCenterPage.fromId(prefs.getString(KEY_CENTER_PAGE, ClusterCenterPage.RANGE.id))
        val cycle = prefs.getInt(KEY_AUTO_CYCLE_SEC, 0)
        val grid = CalibrationGridMode.fromId(prefs.getString(KEY_GRID_MODE, CalibrationGridMode.OFF.id))
        val safe = SafeAreaInsetsDp(
            top = prefs.getInt(KEY_SAFE_TOP, SafeAreaInsetsDp.DEFAULT_TOP),
            right = prefs.getInt(KEY_SAFE_RIGHT, SafeAreaInsetsDp.DEFAULT_RIGHT),
            bottom = prefs.getInt(KEY_SAFE_BOTTOM, SafeAreaInsetsDp.DEFAULT_BOTTOM),
            left = prefs.getInt(KEY_SAFE_LEFT, SafeAreaInsetsDp.DEFAULT_LEFT),
        )
        val probe = prefs.getBoolean(KEY_STEERING_PROBE, false)
        val hideDup = prefs.getBoolean(KEY_HIDE_DUPLICATE_BARS, true)
        val wheelCtrl = prefs.getBoolean(KEY_WHEEL_PAGE_CONTROL, false)
        val tripWheelCtrl = prefs.getBoolean(KEY_TRIP_COMPUTER_WHEEL_CONTROL, true)
        val minimalHideBottom = prefs.getBoolean(KEY_MINIMAL_HIDE_BOTTOM_BAR, false)
        val hybridPage = HybridCardPage.fromId(prefs.getString(KEY_HYBRID_CARD_PAGE, HybridCardPage.OVERVIEW.id))
        val hybridEnabled = HybridCardPage.parseList(prefs.getString(KEY_HYBRID_ENABLED_PAGES, null))
        val hybridGraph = HybridGraphMetric.fromId(prefs.getString(KEY_HYBRID_GRAPH_METRIC, HybridGraphMetric.ELECTRIC.id))
        val hybridMetrics = HybridCustomMetric.parseList(prefs.getString(KEY_HYBRID_CUSTOM_METRICS, null))
        val dualPage = DualCardPage.fromId(prefs.getString(KEY_DUAL_CARD_PAGE, DualCardPage.CARPLAY_MAP.id))
        val dualEnabled = DualCardPage.parseList(prefs.getString(KEY_DUAL_ENABLED_PAGES, null))
        val dualCompact = prefs.getBoolean(KEY_DUAL_COMPACT_MODE, false)
        return ClusterAppearanceConfig(
            skinId = skin,
            themeMode = theme,
            colorStyle = color,
            centerPage = page,
            centerAutoCycleSec = cycle,
            calibrationGridMode = grid,
            safeAreaInsetsDp = safe,
            steeringProbeEnabled = probe,
            hideNativeDuplicateBars = hideDup,
            wheelPageControlEnabled = wheelCtrl,
            tripComputerWheelControlEnabled = tripWheelCtrl,
            minimalHideBottomBar = minimalHideBottom,
            hybridCardPage = hybridPage,
            hybridEnabledPages = hybridEnabled,
            hybridGraphMetric = hybridGraph,
            hybridCustomMetrics = hybridMetrics,
            dualCardPage = dualPage,
            dualEnabledPages = dualEnabled,
            dualCompactMode = dualCompact,
        ).normalized()
    }

    private fun saveToPrefs(cfg: ClusterAppearanceConfig) {
        prefs.edit()
            .putString(KEY_SKIN_ID, cfg.skinId.id)
            .putString(KEY_THEME_MODE, cfg.themeMode.id)
            .putString(KEY_COLOR_STYLE, cfg.colorStyle.id)
            .putString(KEY_CENTER_PAGE, cfg.centerPage.id)
            .putInt(KEY_AUTO_CYCLE_SEC, cfg.centerAutoCycleSec)
            .putString(KEY_GRID_MODE, cfg.calibrationGridMode.id)
            .putInt(KEY_SAFE_TOP, cfg.safeAreaInsetsDp.top)
            .putInt(KEY_SAFE_RIGHT, cfg.safeAreaInsetsDp.right)
            .putInt(KEY_SAFE_BOTTOM, cfg.safeAreaInsetsDp.bottom)
            .putInt(KEY_SAFE_LEFT, cfg.safeAreaInsetsDp.left)
            .putBoolean(KEY_STEERING_PROBE, cfg.steeringProbeEnabled)
            .putBoolean(KEY_HIDE_DUPLICATE_BARS, cfg.hideNativeDuplicateBars)
            .putBoolean(KEY_WHEEL_PAGE_CONTROL, cfg.wheelPageControlEnabled)
            .putBoolean(KEY_TRIP_COMPUTER_WHEEL_CONTROL, cfg.tripComputerWheelControlEnabled)
            .putBoolean(KEY_MINIMAL_HIDE_BOTTOM_BAR, cfg.minimalHideBottomBar)
            .putString(KEY_HYBRID_CARD_PAGE, cfg.hybridCardPage.id)
            .putString(KEY_HYBRID_ENABLED_PAGES, HybridCardPage.serializeList(cfg.hybridEnabledPages))
            .putString(KEY_HYBRID_GRAPH_METRIC, cfg.hybridGraphMetric.id)
            .putString(KEY_HYBRID_CUSTOM_METRICS, HybridCustomMetric.serializeList(cfg.hybridCustomMetrics))
            .putString(KEY_DUAL_CARD_PAGE, cfg.dualCardPage.id)
            .putString(KEY_DUAL_ENABLED_PAGES, DualCardPage.serializeList(cfg.dualEnabledPages))
            .putBoolean(KEY_DUAL_COMPACT_MODE, cfg.dualCompactMode)
            .apply()
    }

    companion object {
        const val PREFS_NAME = "bydmax_cluster_prefs"
        private const val KEY_SKIN_ID = "skin_id"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_COLOR_STYLE = "color_style"
        private const val KEY_CENTER_PAGE = "center_page"
        private const val KEY_AUTO_CYCLE_SEC = "center_auto_cycle_sec"
        private const val KEY_GRID_MODE = "calibration_grid_mode"
        private const val KEY_SAFE_TOP = "safe_top_dp"
        private const val KEY_SAFE_RIGHT = "safe_right_dp"
        private const val KEY_SAFE_BOTTOM = "safe_bottom_dp"
        private const val KEY_SAFE_LEFT = "safe_left_dp"
        private const val KEY_STEERING_PROBE = "steering_probe_enabled"
        private const val KEY_HIDE_DUPLICATE_BARS = "hide_native_duplicate_bars"
        private const val KEY_WHEEL_PAGE_CONTROL = "wheel_page_control_enabled"
        private const val KEY_TRIP_COMPUTER_WHEEL_CONTROL = "trip_computer_wheel_control_enabled"
        private const val KEY_MINIMAL_HIDE_BOTTOM_BAR = "minimal_hide_bottom_bar"
        private const val KEY_HYBRID_CARD_PAGE = "hybrid_card_page"
        private const val KEY_HYBRID_ENABLED_PAGES = "hybrid_enabled_pages"
        private const val KEY_HYBRID_GRAPH_METRIC = "hybrid_graph_metric"
        private const val KEY_HYBRID_CUSTOM_METRICS = "hybrid_custom_metrics"
        private const val KEY_DUAL_CARD_PAGE = "dual_card_page"
        private const val KEY_DUAL_ENABLED_PAGES = "dual_enabled_pages"
        private const val KEY_DUAL_COMPACT_MODE = "dual_compact_mode"

        private val lock = Any()

        @Volatile
        private var instance: ClusterPreferencesRepository? = null

        @JvmStatic
        fun shared(context: Context): ClusterPreferencesRepository {
            val existing = instance
            if (existing != null) return existing
            return synchronized(lock) {
                instance ?: ClusterPreferencesRepository(
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
                ).also { instance = it }
            }
        }
    }
}
