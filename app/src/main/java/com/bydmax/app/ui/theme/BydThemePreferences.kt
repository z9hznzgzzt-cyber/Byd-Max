package com.bydmax.app.ui.theme

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Modos globais de tema do BYD Max (`UI_SPEC.md` §2.1):
 * - [AUTO]: acompanha faróis / modo noturno do carro (`Configuration.UI_MODE_NIGHT_MASK`).
 * - [DAY]: Dia claro (`#F2F4F7`).
 * - [NIGHT_OLED]: Noite OLED (`#000000`).
 */
enum class BydThemeMode(
    val id: String,
    val label: String,
    val subtitle: String,
) {
    AUTO("AUTO", "Automático", "Acompanha faróis e horário do carro"),
    DAY("DAY", "Dia", "Superfície clara para uso diurno"),
    NIGHT_OLED("NIGHT_OLED", "Noite", "Preto puro para condução noturna");

    /** Mapeamento compatível com `ThemeManager.Mode` legado para manter XMLs em sincronia. */
    fun toLegacyModeName(): String = when (this) {
        AUTO -> "AUTO"
        DAY -> "LIGHT"
        NIGHT_OLED -> "OLED"
    }

    companion object {
        fun fromId(raw: String?): BydThemeMode = when (raw?.trim()?.uppercase()) {
            "DAY", "LIGHT" -> DAY
            "NIGHT_OLED", "OLED", "DARK", "NIGHT" -> NIGHT_OLED
            "AUTO" -> AUTO
            else -> AUTO
        }
    }
}

/**
 * Níveis globais de transparência das superfícies vítreas (`GlassCard`, `GlassCapsule` e véu de fundo):
 * - [STANDARD]: padrão atual com alto contraste e leitura firme.
 * - [GLASS]: versão translúcida ("Vidro") que deixa o papel de parede atravessar mais.
 */
enum class BydGlassLevel(
    val id: String,
    val label: String,
    val subtitle: String,
    val cardAlphaDay: Float,
    val cardAlphaNight: Float,
    val capsuleAlphaDay: Float,
    val capsuleAlphaNight: Float,
    val tileAlphaDay: Float,
    val tileAlphaNight: Float,
    val switchRowAlphaDay: Float,
    val switchRowAlphaNight: Float,
    val homeVeilAlphaDay: Float,
    val homeVeilAlphaNight: Float,
    val deepVeilAlphaDay: Float,
    val deepVeilAlphaNight: Float,
    val specBorderBoost: Float,
) {
    STANDARD(
        id = "STANDARD",
        label = "Padrão",
        subtitle = "Mais contraste e leitura firme",
        cardAlphaDay = 0.88f,
        cardAlphaNight = 0.90f,
        capsuleAlphaDay = 0.82f,
        capsuleAlphaNight = 0.82f,
        tileAlphaDay = 0.96f,
        tileAlphaNight = 0.96f,
        switchRowAlphaDay = 0.94f,
        switchRowAlphaNight = 0.92f,
        homeVeilAlphaDay = 0.42f,
        homeVeilAlphaNight = 0.44f,
        deepVeilAlphaDay = 0.62f,
        deepVeilAlphaNight = 0.66f,
        specBorderBoost = 0f,
    ),
    GLASS(
        id = "GLASS",
        label = "Vidro",
        subtitle = "Mais translúcido sobre o papel de parede",
        cardAlphaDay = 0.62f,
        cardAlphaNight = 0.62f,
        capsuleAlphaDay = 0.60f,
        capsuleAlphaNight = 0.60f,
        tileAlphaDay = 0.92f,
        tileAlphaNight = 0.90f,
        switchRowAlphaDay = 0.90f,
        switchRowAlphaNight = 0.86f,
        homeVeilAlphaDay = 0.24f,
        homeVeilAlphaNight = 0.28f,
        deepVeilAlphaDay = 0.38f,
        deepVeilAlphaNight = 0.42f,
        specBorderBoost = 0.14f,
    );

    companion object {
        val DEFAULT: BydGlassLevel = STANDARD

        fun fromId(raw: String?): BydGlassLevel = when (raw?.trim()?.uppercase()) {
            "GLASS", "VIDRO" -> GLASS
            "STANDARD", "PADRAO", "PADRÃO" -> STANDARD
            else -> DEFAULT
        }
    }
}

/** Resolve se o app deve renderizar em modo escuro dado o modo escolhido e o flag do sistema. */
fun resolveBydDarkTheme(mode: BydThemeMode, systemNight: Boolean): Boolean = when (mode) {
    BydThemeMode.AUTO -> systemNight
    BydThemeMode.DAY -> false
    BydThemeMode.NIGHT_OLED -> true
}

/** Resolve se o app deve renderizar em modo escuro a partir de `Configuration.uiMode`. */
fun resolveBydDarkThemeFromUiMode(mode: BydThemeMode, uiMode: Int): Boolean {
    val systemNight = (uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    return resolveBydDarkTheme(mode, systemNight)
}

/** Contrato de persistência testável em JVM pura. */
interface BydThemePreferencesStore {
    fun loadMode(): BydThemeMode
    fun saveMode(mode: BydThemeMode)
    fun loadGlassLevel(): BydGlassLevel = BydGlassLevel.DEFAULT
    fun saveGlassLevel(level: BydGlassLevel) {}
}

class InMemoryBydThemePreferencesStore(
    initialMode: BydThemeMode = BydThemeMode.AUTO,
    initialGlassLevel: BydGlassLevel = BydGlassLevel.DEFAULT,
) : BydThemePreferencesStore {
    private var mode: BydThemeMode = initialMode
    private var glassLevel: BydGlassLevel = initialGlassLevel
    override fun loadMode(): BydThemeMode = mode
    override fun saveMode(mode: BydThemeMode) {
        this.mode = mode
    }
    override fun loadGlassLevel(): BydGlassLevel = glassLevel
    override fun saveGlassLevel(level: BydGlassLevel) {
        this.glassLevel = level
    }
}

/**
 * Persiste no mesmo arquivo `dashboard_theme` usado por `ThemeManager`,
 * mantendo as telas XML legadas (`Controles`, `Climatização` e `Apps`) em sincronia imediata.
 */
class SharedPrefsBydThemePreferencesStore(
    private val prefs: SharedPreferences,
) : BydThemePreferencesStore {
    override fun loadMode(): BydThemeMode {
        val explicit = prefs.getString(KEY_GLOBAL_THEME_MODE, null)
        if (!explicit.isNullOrBlank()) return BydThemeMode.fromId(explicit)
        return BydThemeMode.fromId(prefs.getString(KEY_LEGACY_MODE, null))
    }

    override fun saveMode(mode: BydThemeMode) {
        prefs.edit()
            .putString(KEY_GLOBAL_THEME_MODE, mode.id)
            .putString(KEY_LEGACY_MODE, mode.toLegacyModeName())
            .apply()
    }

    override fun loadGlassLevel(): BydGlassLevel =
        BydGlassLevel.fromId(prefs.getString(KEY_GLOBAL_GLASS_LEVEL, null))

    override fun saveGlassLevel(level: BydGlassLevel) {
        prefs.edit()
            .putString(KEY_GLOBAL_GLASS_LEVEL, level.id)
            .apply()
    }

    companion object {
        const val PREFS_NAME = "dashboard_theme"
        const val KEY_GLOBAL_THEME_MODE = "byd_global_theme_mode"
        const val KEY_GLOBAL_GLASS_LEVEL = "byd_global_glass_level"
        const val KEY_LEGACY_MODE = "Mode"
    }
}

/**
 * Repositório reativo único para o tema e nível de vidro globais do BYD Max.
 * Qualquer mudança é refletida ao vivo em todas as telas Compose sem reinício.
 */
class BydThemeRepository(
    private val store: BydThemePreferencesStore,
) {
    private val _mode = MutableStateFlow(store.loadMode())
    val mode: StateFlow<BydThemeMode> = _mode.asStateFlow()

    private val _glassLevel = MutableStateFlow(store.loadGlassLevel())
    val glassLevel: StateFlow<BydGlassLevel> = _glassLevel.asStateFlow()

    fun currentMode(): BydThemeMode = _mode.value

    fun currentGlassLevel(): BydGlassLevel = _glassLevel.value

    fun setMode(mode: BydThemeMode) {
        store.saveMode(mode)
        if (_mode.value != mode) {
            _mode.value = mode
        }
    }

    fun setGlassLevel(level: BydGlassLevel) {
        store.saveGlassLevel(level)
        if (_glassLevel.value != level) {
            _glassLevel.value = level
        }
    }

    fun reload() {
        val loaded = store.loadMode()
        if (_mode.value != loaded) {
            _mode.value = loaded
        }
        val loadedGlass = store.loadGlassLevel()
        if (_glassLevel.value != loadedGlass) {
            _glassLevel.value = loadedGlass
        }
    }

    companion object {
        private val lock = Any()

        @Volatile
        private var instance: BydThemeRepository? = null

        @JvmStatic
        fun shared(context: Context): BydThemeRepository {
            val existing = instance
            if (existing != null) return existing
            return synchronized(lock) {
                val app = context.applicationContext
                val prefs = app.getSharedPreferences(
                    SharedPrefsBydThemePreferencesStore.PREFS_NAME,
                    Context.MODE_PRIVATE,
                )
                instance ?: BydThemeRepository(SharedPrefsBydThemePreferencesStore(prefs)).also {
                    instance = it
                }
            }
        }

        /** Uso exclusivo de testes unitários para isolar estado entre casos. */
        internal fun resetForTests() {
            synchronized(lock) {
                instance = null
            }
        }
    }
}
