package com.bydmax.app.cluster.engine

import android.content.Context
import android.content.SharedPreferences
import com.bydmax.app.cluster.ClusterDaemonStatus
import com.bydmax.app.cluster.ClusterMode as LegacyClusterMode

/** Eventos internos unificados de ciclo de vida entre host (`Presentation`/`Activity`) e orquestrador. */
object ClusterEngineIntents {
    const val ACTION_CLOSE_CLUSTER = "com.bydmax.app.cluster.ACTION_CLOSE_CLUSTER"
    const val ACTION_CLUSTER_CLOSED = "com.bydmax.app.cluster.ACTION_CLUSTER_CLOSED"
    const val EXTRA_REASON = "reason"
    const val EXTRA_DISPLAY_ID = "display_id"
    const val EXTRA_GENERATION = "generation"

    // Intents de energia/ACC suportadas pelas multimídias BYD
    const val ACTION_BYD_ACC_ON = "com.byd.action.ACC_ON"
    const val ACTION_BYD_ACC_OFF = "com.byd.action.ACC_OFF"
    const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"
    const val ACTION_QUICKBOOT_POWEROFF = "android.intent.action.QUICKBOOT_POWEROFF"
}

/** Modos públicos unificados do motor de projeção no cluster. */
enum class ClusterMode(val label: String) {
    OFF("Desligado"),
    SPLIT_SCREEN("Meia Tela"),
    FULL_SCREEN("Tela Cheia"),
    APPLE_CARPLAY("Apple CarPlay");

    fun toLegacyMode(): LegacyClusterMode = when (this) {
        OFF, APPLE_CARPLAY -> LegacyClusterMode.ORIGINAL_BYD
        SPLIT_SCREEN -> LegacyClusterMode.SPLIT_SCREEN
        FULL_SCREEN -> LegacyClusterMode.FULLSCREEN
    }

    companion object {
        fun fromName(raw: String?): ClusterMode =
            entries.firstOrNull { it.name == raw } ?: OFF

        fun fromLegacyMode(legacy: LegacyClusterMode): ClusterMode = when (legacy) {
            LegacyClusterMode.FULLSCREEN -> FULL_SCREEN
            LegacyClusterMode.SPLIT_SCREEN -> SPLIT_SCREEN
            LegacyClusterMode.ORIGINAL_BYD, LegacyClusterMode.UNKNOWN -> OFF
        }
    }
}

/** Classificação determinística em 3 estados ao receber `ACTION_CLUSTER_CLOSED`. */
enum class CloseClassification(val code: Int, val label: String) {
    EXPECTED_TRANSITION(0, "EXPECTED_TRANSITION"),
    INTENTIONAL_STOP(1, "INTENTIONAL_STOP"),
    UNEXPECTED_CLOSE(2, "UNEXPECTED_CLOSE"),
}

/** Estado imutável publicado para a tela única `ClusterControlScreen`. */
data class ClusterEngineState(
    val mode: ClusterMode = ClusterMode.OFF,
    val transitioning: Boolean = false,
    val displayId: Int = -1,
    val displaySummary: String = "Nenhum painel secundário detectado",
    val transportId: String = "auto",
    val transportLabel: String = "Detecção automática",
    val transportReason: String = "",
    val supportsSplitScreen: Boolean = false,
    val daemonStatus: ClusterDaemonStatus = ClusterDaemonStatus.STOPPED,
    val clusterEnabled: Boolean = false,
    val autoStartEnabled: Boolean = false,
    val sleepResident: Boolean = false,
    val crashCount: Int = 0,
    val circuitBreakerUntilMs: Long = 0L,
    val lastTransitionLabel: String = "Nenhuma",
    val lastError: String? = null,
    val rccStatusText: String = "Não consultado",
    val rccBusy: Boolean = false,
    val rccCandidates: List<String> = emptyList(),
    val overlayTriggerActive: Boolean = false,
) {
    fun statusLabel(): String = when {
        transitioning -> "Iniciando…"
        mode == ClusterMode.FULL_SCREEN -> "Ativo · Tela Cheia"
        mode == ClusterMode.SPLIT_SCREEN -> "Ativo · Meia Tela"
        mode == ClusterMode.APPLE_CARPLAY -> "Apple CarPlay (DiPlay)"
        else -> "Desligado"
    }

    fun isActive(): Boolean = mode == ClusterMode.FULL_SCREEN || mode == ClusterMode.SPLIT_SCREEN
}

/** Resultado padronizado das operações de transporte e orquestração. */
data class TransportResult(
    val ok: Boolean,
    val displayId: Int = -1,
    val terminalError: String? = null,
    val detail: String = "",
)

/** Contrato persistente do estado do motor (injetável em testes JVM puros). */
interface ClusterEnginePrefs {
    var clusterEnabled: Boolean
    var autoStartEnabled: Boolean
    var selectedMode: ClusterMode
    var projectionActive: Boolean
    var activeDisplayId: Int
    var savedNaviType: Int?
    var lastAccOffElapsedMs: Long
    var sleepResident: Boolean
}

/** Implementação em `SharedPreferences` sem dependências externas. */
class SharedPreferencesClusterEnginePrefs(
    private val prefs: SharedPreferences,
) : ClusterEnginePrefs {

    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    override var clusterEnabled: Boolean
        get() = prefs.getBoolean(KEY_CLUSTER_ENABLED, false)
        set(value) { prefs.edit().putBoolean(KEY_CLUSTER_ENABLED, value).apply() }

    override var autoStartEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_START_ENABLED, false)
        set(value) { prefs.edit().putBoolean(KEY_AUTO_START_ENABLED, value).apply() }

    override var selectedMode: ClusterMode
        get() = ClusterMode.fromName(prefs.getString(KEY_SELECTED_MODE, ClusterMode.FULL_SCREEN.name))
        set(value) { prefs.edit().putString(KEY_SELECTED_MODE, value.name).apply() }

    override var projectionActive: Boolean
        get() = prefs.getBoolean(KEY_PROJECTION_ACTIVE, false)
        set(value) { prefs.edit().putBoolean(KEY_PROJECTION_ACTIVE, value).apply() }

    override var activeDisplayId: Int
        get() = prefs.getInt(KEY_ACTIVE_DISPLAY_ID, -1)
        set(value) { prefs.edit().putInt(KEY_ACTIVE_DISPLAY_ID, value).apply() }

    override var savedNaviType: Int?
        get() = if (prefs.contains(KEY_SAVED_NAVI_TYPE)) prefs.getInt(KEY_SAVED_NAVI_TYPE, -1).takeIf { it in 1..4 } else null
        set(value) {
            val ed = prefs.edit()
            if (value != null && value in 1..4) ed.putInt(KEY_SAVED_NAVI_TYPE, value)
            else ed.remove(KEY_SAVED_NAVI_TYPE)
            ed.apply()
        }

    override var lastAccOffElapsedMs: Long
        get() = prefs.getLong(KEY_LAST_ACC_OFF_ELAPSED_MS, 0L)
        set(value) { prefs.edit().putLong(KEY_LAST_ACC_OFF_ELAPSED_MS, value).apply() }

    override var sleepResident: Boolean
        get() = prefs.getBoolean(KEY_SLEEP_RESIDENT, false)
        set(value) { prefs.edit().putBoolean(KEY_SLEEP_RESIDENT, value).apply() }

    /** Lê e zera `projection_active` atomicamente no boot (stale-restore pós-crash). */
    fun consumeStaleProjectionActive(): Boolean {
        val wasActive = prefs.getBoolean(KEY_PROJECTION_ACTIVE, false)
        if (wasActive) {
            prefs.edit().putBoolean(KEY_PROJECTION_ACTIVE, false).apply()
        }
        return wasActive
    }

    companion object {
        const val PREFS_NAME = "bydmax_cluster_engine"
        private const val KEY_CLUSTER_ENABLED = "cluster_enabled"
        private const val KEY_AUTO_START_ENABLED = "auto_start_enabled"
        private const val KEY_SELECTED_MODE = "selected_mode"
        private const val KEY_PROJECTION_ACTIVE = "projection_active"
        private const val KEY_ACTIVE_DISPLAY_ID = "active_display_id"
        private const val KEY_SAVED_NAVI_TYPE = "saved_navi_type"
        private const val KEY_LAST_ACC_OFF_ELAPSED_MS = "last_acc_off_elapsed_ms"
        private const val KEY_SLEEP_RESIDENT = "sleep_resident"
    }
}

/** Implementação em memória para testes unitários JVM. */
class InMemoryClusterEnginePrefs : ClusterEnginePrefs {
    override var clusterEnabled: Boolean = false
    override var autoStartEnabled: Boolean = false
    override var selectedMode: ClusterMode = ClusterMode.FULL_SCREEN
    override var projectionActive: Boolean = false
    override var activeDisplayId: Int = -1
    override var savedNaviType: Int? = null
    override var lastAccOffElapsedMs: Long = 0L
    override var sleepResident: Boolean = false
}
