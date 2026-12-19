package com.bydmax.app.cluster

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/** Skins disponíveis para o cluster secundário (`640×240 dp` / `640×360 dp`). */
enum class ClusterSkinId(val id: String, val label: String, val shortLabel: String) {
    MINIMAL("MINIMAL", "Minimalista", "Minimal"),
    SPORT("SPORT", "Sport Dual-Dial", "Sport"),
    TELEMETRY("TELEMETRY", "Telemetria Clean", "Telemetria"),
    KART("KART", "Modo Kart", "Kart");

    companion object {
        fun fromId(raw: String?): ClusterSkinId =
            entries.firstOrNull { it.id == raw } ?: MINIMAL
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

/** Presets de sequência de abertura (`STEP_03_WAKE_SEQUENCE`) estritamente dentro da whitelist `{16, 17, 18, 0, 29}`. */
enum class ClusterWakeSequence(
    val id: String,
    val label: String,
    val commands: List<Int>,
) {
    WAKE_16_16_16("WAKE_16_16_16", "16 → 16 → 16", listOf(16, 16, 16)),
    WAKE_18_0_16("WAKE_18_0_16", "18 → 0 → 16", listOf(18, 0, 16)),
    WAKE_29_16_16("WAKE_29_16_16", "29 → 16 → 16", listOf(29, 16, 16)),
    WAKE_18_16_16("WAKE_18_16_16", "18 → 16 → 16", listOf(18, 16, 16));

    companion object {
        fun fromId(raw: String?): ClusterWakeSequence =
            entries.firstOrNull { it.id == raw } ?: WAKE_16_16_16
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
    val enableProfile29: Boolean = false,
    val activityHostEnabled: Boolean = false,
    val wheelPageControlEnabled: Boolean = false,
    val wakeSequence: ClusterWakeSequence = ClusterWakeSequence.WAKE_16_16_16,
) {
    fun normalized(): ClusterAppearanceConfig = copy(
        centerAutoCycleSec = if (centerAutoCycleSec in ALLOWED_AUTO_CYCLE_SEC) centerAutoCycleSec else 0,
        safeAreaInsetsDp = safeAreaInsetsDp.clamped(),
    )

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
            appendLine("Perfil 8.8\" (29): ${if (enableProfile29) "Ativo" else "Inativo"}")
            appendLine("Sequência de abertura: ${wakeSequence.label}")
            appendLine("Activity no display do cluster: ${if (activityHostEnabled) "Ativo" else "Inativo"}")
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

    fun setEnableProfile29(enabled: Boolean) = update {
        it.copy(enableProfile29 = enabled)
    }

    fun setActivityHostEnabled(enabled: Boolean) = update {
        it.copy(activityHostEnabled = enabled)
    }

    fun setWheelPageControlEnabled(enabled: Boolean) = update {
        it.copy(wheelPageControlEnabled = enabled)
    }

    fun setWakeSequence(sequence: ClusterWakeSequence) = update {
        it.copy(wakeSequence = sequence)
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
        val prof29 = prefs.getBoolean(KEY_ENABLE_PROFILE_29, false)
        val actHost = prefs.getBoolean(KEY_ACTIVITY_HOST_ENABLED, false)
        val wheelCtrl = prefs.getBoolean(KEY_WHEEL_PAGE_CONTROL, false)
        val wakeSeq = ClusterWakeSequence.fromId(prefs.getString(KEY_WAKE_SEQUENCE, ClusterWakeSequence.WAKE_16_16_16.id))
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
            enableProfile29 = prof29,
            activityHostEnabled = actHost,
            wheelPageControlEnabled = wheelCtrl,
            wakeSequence = wakeSeq,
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
            .putBoolean(KEY_ENABLE_PROFILE_29, cfg.enableProfile29)
            .putBoolean(KEY_ACTIVITY_HOST_ENABLED, cfg.activityHostEnabled)
            .putBoolean(KEY_WHEEL_PAGE_CONTROL, cfg.wheelPageControlEnabled)
            .putString(KEY_WAKE_SEQUENCE, cfg.wakeSequence.id)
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
        private const val KEY_ENABLE_PROFILE_29 = "enable_profile_29"
        private const val KEY_ACTIVITY_HOST_ENABLED = "activity_host_enabled"
        private const val KEY_WHEEL_PAGE_CONTROL = "wheel_page_control_enabled"
        private const val KEY_WAKE_SEQUENCE = "wake_sequence"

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
