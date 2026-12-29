package com.bydmax.app.carplay

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle

/**
 * Provedores de Apple CarPlay suportados pelo BYD Max 0.7.7.
 *
 * - [NATIVE]: CarPlay original de fábrica (`com.byd.carplay.ui`).
 * - [UPDATED]: CarPlay Atualizado integrado via IPC `ICarPlayBridgeV1` (`com.bydmax.carplay`).
 * - [OTHER]: App externo por handoff simples (`com.shihab.diplay` ou outro app instalado).
 */
enum class CarPlayProviderType(val label: String) {
    NATIVE("CarPlay Nativo"),
    UPDATED("CarPlay Alternativo"),
    OTHER("Outro"),
}

/** Modo de largura física (tamanho de ícones) do Apple CarPlay na central. */
enum class CarPlayPhysicalWidthMode(val id: String, val label: String) {
    AUTO("AUTO", "Automático"),
    LARGE("LARGE", "Grande"),
    BALANCED("BALANCED", "Equilibrado"),
    COMPACT("COMPACT", "Compacto"),
    CUSTOM("CUSTOM", "Personalizado");

    companion object {
        fun fromId(raw: String?): CarPlayPhysicalWidthMode =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

/** Lado do dock do CarPlay (`Esquerda` padrão BR / `Direita`). */
enum class CarPlayDockPosition(val id: String, val label: String) {
    LEFT("LEFT", "Esquerda"),
    RIGHT("RIGHT", "Direita");

    companion object {
        fun fromId(raw: String?): CarPlayDockPosition =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: LEFT
    }
}

/**
 * Mapeamento determinístico de largura física (`mm`) por tamanho de tela BYD (`10,1"`, `12,8"`, `15,6"`),
 * presets fixos (`250 / 320 / 360 mm`) e limites do slider personalizado (`200..400 mm`, passo `5 mm`).
 */
object CarPlayPhysicalWidthMapper {
    const val WIDTH_10_1_MM = 250
    const val WIDTH_12_8_MM = 320
    const val WIDTH_15_6_MM = 360
    const val SLIDER_MIN_MM = 200
    const val SLIDER_MAX_MM = 400
    const val SLIDER_STEP_MM = 5
    const val DEFAULT_SCREEN_INCHES = 12.8

    fun widthMmForScreenInches(screenInches: Double): Int = when {
        screenInches < 11.5 -> WIDTH_10_1_MM
        screenInches <= 14.2 -> WIDTH_12_8_MM
        else -> WIDTH_15_6_MM
    }

    fun screenProfileLabel(screenInches: Double): String = when {
        screenInches < 11.5 -> "10,1\""
        screenInches <= 14.2 -> "12,8\""
        else -> "15,6\""
    }

    fun snapCustomWidthMm(rawMm: Int): Int {
        val clamped = rawMm.coerceIn(SLIDER_MIN_MM, SLIDER_MAX_MM)
        val steps = ((clamped - SLIDER_MIN_MM) + SLIDER_STEP_MM / 2) / SLIDER_STEP_MM
        return (SLIDER_MIN_MM + steps * SLIDER_STEP_MM).coerceIn(SLIDER_MIN_MM, SLIDER_MAX_MM)
    }

    fun resolveWidthMm(
        mode: CarPlayPhysicalWidthMode,
        customMm: Int,
        screenInches: Double = DEFAULT_SCREEN_INCHES,
    ): Int = when (mode) {
        CarPlayPhysicalWidthMode.AUTO -> widthMmForScreenInches(screenInches)
        CarPlayPhysicalWidthMode.LARGE -> WIDTH_10_1_MM
        CarPlayPhysicalWidthMode.BALANCED -> WIDTH_12_8_MM
        CarPlayPhysicalWidthMode.COMPACT -> WIDTH_15_6_MM
        CarPlayPhysicalWidthMode.CUSTOM -> snapCustomWidthMm(customMm)
    }

    fun detectScreenInches(context: Context): Double {
        val dm = context.resources.displayMetrics
        if (dm.xdpi <= 40f || dm.ydpi <= 40f) return DEFAULT_SCREEN_INCHES
        val wIn = dm.widthPixels / dm.xdpi.toDouble()
        val hIn = dm.heightPixels / dm.ydpi.toDouble()
        val diag = kotlin.math.hypot(wIn, hIn)
        return if (diag in 7.0..18.5) diag else DEFAULT_SCREEN_INCHES
    }
}

/** Política de alterações pendentes de vídeo/tela (sem queda automática) e resumo compacto para UI. */
object CarPlayReconnectHelper {
    fun changedVideoFields(active: CompanionConfig, updated: CompanionConfig): List<String> = buildList {
        if (active.widthMode != updated.widthMode || active.displayWidthPhysicalMm != updated.displayWidthPhysicalMm) {
            add("Largura física")
        }
        if (active.displayScalePercent != updated.displayScalePercent) add("Resolução")
        if (active.displayFps != updated.displayFps) add("FPS")
        if (active.hevcEnabled != updated.hevcEnabled) add("HEVC")
        if (active.lowLatencyDecoderEnabled != updated.lowLatencyDecoderEnabled) add("Decodificação")
        if (active.dockPosition != updated.dockPosition) add("Posição do Dock")
        if (active.blackCornersDp != updated.blackCornersDp) add("Cantos pretos")
        if (active.weakDeviceMode != updated.weakDeviceMode) add("Perfil de vídeo")
    }

    fun requiresReconnect(active: CompanionConfig, updated: CompanionConfig): Boolean =
        changedVideoFields(active, updated).isNotEmpty()

    fun formatCompactSummary(config: CompanionConfig, screenInches: Double = CarPlayPhysicalWidthMapper.DEFAULT_SCREEN_INCHES): String {
        val widthMm = CarPlayPhysicalWidthMapper.resolveWidthMm(
            mode = CarPlayPhysicalWidthMode.fromId(config.widthMode),
            customMm = config.displayWidthPhysicalMm,
            screenInches = screenInches,
        )
        val conn = when (config.transportMode) {
            "USB" -> "USB"
            "WIFI_DIRECT" -> "Wi-Fi Direct"
            "SAME_LAN" -> "Mesma rede"
            else -> "Sem fio"
        }
        return "$widthMm mm · ${config.displayFps} fps · $conn"
    }
}

/** Modo de integração ativo para o provedor selecionado. */
enum class CarPlayIntegrationMode(val label: String) {
    NATIVE("Nativo"),
    INTEGRATED("Integrado"),
    EXTERNAL_HANDOFF("App externo"),
}

/** Metadados de um app instalado elegível para seleção em `Outros` (ou `CarPlay Atualizado`). */
data class InstalledCarPlayApp(
    val packageName: String,
    val label: String,
    val versionName: String? = null,
    val versionCode: Long? = null,
    val isDiPlay: Boolean = packageName == CarPlayProviders.DIPLAY_PACKAGE,
) {
    fun displayLabel(): String {
        val ver = versionName?.takeIf { it.isNotBlank() }
        return if (ver != null) "$label · $ver" else label
    }
}

/** Seleção persistida do provedor CarPlay atual. */
data class CarPlayProviderSelection(
    val type: CarPlayProviderType = CarPlayProviderType.NATIVE,
    val otherPackage: String = CarPlayProviders.DIPLAY_PACKAGE,
    val otherLabel: String = "DiPlay",
) {
    fun resolvedPackage(): String = when (type) {
        CarPlayProviderType.NATIVE -> CarPlayProviders.STOCK_CARPLAY_PACKAGE
        CarPlayProviderType.UPDATED -> CarPlayProviders.UPDATED_CARPLAY_PACKAGE
        CarPlayProviderType.OTHER -> otherPackage.ifBlank { CarPlayProviders.DIPLAY_PACKAGE }
    }

    fun resolvedLabel(): String = when (type) {
        CarPlayProviderType.NATIVE -> CarPlayProviderType.NATIVE.label
        CarPlayProviderType.UPDATED -> CarPlayProviderType.UPDATED.label
        CarPlayProviderType.OTHER -> otherLabel.ifBlank { resolvedPackage() }
    }
}

/** Persistência local das escolhas e flags de estado do fluxo multi-provedor. */
interface CarPlayProviderPreferencesStore {
    fun loadSelection(): CarPlayProviderSelection
    fun saveSelection(selection: CarPlayProviderSelection)

    /** Verdadeiro se o usuário já trocou para um provedor alternativo e ainda não restaurou o original. */
    fun hasSwitchedFromNative(): Boolean
    fun setHasSwitchedFromNative(value: Boolean)

    /** Verdadeiro se o usuário já conectou/abriu algum provedor alternativo neste ciclo. */
    fun hasConnectedAlternative(): Boolean
    fun setHasConnectedAlternative(value: Boolean)

    /** Verdadeiro se o CarPlay nativo foi ocultado/pausado pelo app. */
    fun hasHiddenNative(): Boolean
    fun setHasHiddenNative(value: Boolean)

    /** Verdadeiro se o usuário recusou o pop-up de ocultar o nativo, exibindo o botão dedicado. */
    fun hideNativeOfferDismissed(): Boolean
    fun setHideNativeOfferDismissed(value: Boolean)

    fun resetToNativeOriginal() {
        saveSelection(CarPlayProviderSelection(type = CarPlayProviderType.NATIVE))
        setHasSwitchedFromNative(false)
        setHasConnectedAlternative(false)
        setHasHiddenNative(false)
        setHideNativeOfferDismissed(false)
    }
}

class InMemoryCarPlayProviderPreferencesStore(
    initialSelection: CarPlayProviderSelection = CarPlayProviderSelection(),
) : CarPlayProviderPreferencesStore {
    private var selection: CarPlayProviderSelection = initialSelection
    private var switched: Boolean = initialSelection.type != CarPlayProviderType.NATIVE
    private var connectedAlt: Boolean = false
    private var hiddenNative: Boolean = false
    private var dismissedHideOffer: Boolean = false

    override fun loadSelection(): CarPlayProviderSelection = selection
    override fun saveSelection(selection: CarPlayProviderSelection) {
        this.selection = selection
    }

    override fun hasSwitchedFromNative(): Boolean = switched
    override fun setHasSwitchedFromNative(value: Boolean) {
        switched = value
    }

    override fun hasConnectedAlternative(): Boolean = connectedAlt
    override fun setHasConnectedAlternative(value: Boolean) {
        connectedAlt = value
    }

    override fun hasHiddenNative(): Boolean = hiddenNative
    override fun setHasHiddenNative(value: Boolean) {
        hiddenNative = value
    }

    override fun hideNativeOfferDismissed(): Boolean = dismissedHideOffer
    override fun setHideNativeOfferDismissed(value: Boolean) {
        dismissedHideOffer = value
    }
}

class PrefsCarPlayProviderPreferencesStore(context: Context) : CarPlayProviderPreferencesStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadSelection(): CarPlayProviderSelection {
        val typeRaw = prefs.getString(KEY_PROVIDER_TYPE, null)
        val type = runCatching { typeRaw?.let { CarPlayProviderType.valueOf(it) } }.getOrNull()
            ?: CarPlayProviderType.NATIVE
        val otherPkg = prefs.getString(KEY_OTHER_PACKAGE, CarPlayProviders.DIPLAY_PACKAGE)
            ?.takeIf { it.isNotBlank() } ?: CarPlayProviders.DIPLAY_PACKAGE
        val otherLabel = prefs.getString(KEY_OTHER_LABEL, "DiPlay")
            ?.takeIf { it.isNotBlank() } ?: "DiPlay"
        return CarPlayProviderSelection(type = type, otherPackage = otherPkg, otherLabel = otherLabel)
    }

    override fun saveSelection(selection: CarPlayProviderSelection) {
        prefs.edit()
            .putString(KEY_PROVIDER_TYPE, selection.type.name)
            .putString(KEY_OTHER_PACKAGE, selection.otherPackage)
            .putString(KEY_OTHER_LABEL, selection.otherLabel)
            .apply()
    }

    override fun hasSwitchedFromNative(): Boolean = prefs.getBoolean(KEY_HAS_SWITCHED, false)
    override fun setHasSwitchedFromNative(value: Boolean) {
        prefs.edit().putBoolean(KEY_HAS_SWITCHED, value).apply()
    }

    override fun hasConnectedAlternative(): Boolean = prefs.getBoolean(KEY_HAS_CONNECTED_ALT, false)
    override fun setHasConnectedAlternative(value: Boolean) {
        prefs.edit().putBoolean(KEY_HAS_CONNECTED_ALT, value).apply()
    }

    override fun hasHiddenNative(): Boolean = prefs.getBoolean(KEY_HAS_HIDDEN_NATIVE, false)
    override fun setHasHiddenNative(value: Boolean) {
        prefs.edit().putBoolean(KEY_HAS_HIDDEN_NATIVE, value).apply()
    }

    override fun hideNativeOfferDismissed(): Boolean = prefs.getBoolean(KEY_HIDE_OFFER_DISMISSED, false)
    override fun setHideNativeOfferDismissed(value: Boolean) {
        prefs.edit().putBoolean(KEY_HIDE_OFFER_DISMISSED, value).apply()
    }

    companion object {
        private const val PREFS_NAME = "bydmax_carplay_provider_prefs"
        private const val KEY_PROVIDER_TYPE = "provider_type"
        private const val KEY_OTHER_PACKAGE = "other_package"
        private const val KEY_OTHER_LABEL = "other_label"
        private const val KEY_HAS_SWITCHED = "has_switched_from_native"
        private const val KEY_HAS_CONNECTED_ALT = "has_connected_alternative"
        private const val KEY_HAS_HIDDEN_NATIVE = "has_hidden_native"
        private const val KEY_HIDE_OFFER_DISMISSED = "hide_native_offer_dismissed"
    }
}

/** Constantes e descoberta local de pacotes dos provedores CarPlay. */
object CarPlayProviders {
    const val STOCK_CARPLAY_PACKAGE = StockCarPlayManager.STOCK_CARPLAY_PACKAGE
    const val UPDATED_CARPLAY_PACKAGE = "com.bydmax.carplay"
    const val DIPLAY_PACKAGE = StockCarPlayManager.DIPLAY_PACKAGE

    private val EXCLUDED_OTHER_PACKAGES = setOf(
        STOCK_CARPLAY_PACKAGE,
        UPDATED_CARPLAY_PACKAGE,
        "com.bydmax.app",
    )

    @Suppress("DEPRECATION")
    fun detectPackage(context: Context, packageName: String, fallbackLabel: String = packageName): InstalledCarPlayApp? {
        return try {
            val pm = context.packageManager
            val info = pm.getPackageInfo(packageName, 0)
            val appInfo = info.applicationInfo
            val label = appInfo?.let { pm.getApplicationLabel(it).toString() }
                ?.takeIf { it.isNotBlank() } ?: fallbackLabel
            val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
            InstalledCarPlayApp(
                packageName = packageName,
                label = label,
                versionName = info.versionName,
                versionCode = code,
            )
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    /** Lista apps iniciáveis instalados para o seletor `Outros`, sempre colocando DiPlay primeiro. */
    fun listOtherCandidateApps(context: Context): List<InstalledCarPlayApp> {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val byPackage = LinkedHashMap<String, InstalledCarPlayApp>()

        detectPackage(context, DIPLAY_PACKAGE, fallbackLabel = "DiPlay")?.let {
            byPackage[it.packageName] = it.copy(isDiPlay = true)
        }

        val resolved = runCatching {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }.getOrDefault(emptyList())

        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg in EXCLUDED_OTHER_PACKAGES || byPackage.containsKey(pkg)) continue
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: pkg
            val pkgInfo = detectPackage(context, pkg, fallbackLabel = label)
            byPackage[pkg] = pkgInfo ?: InstalledCarPlayApp(packageName = pkg, label = label)
        }

        return byPackage.values.sortedWith(
            compareByDescending<InstalledCarPlayApp> { it.isDiPlay }
                .thenBy { it.label.lowercase() },
        )
    }
}

/**
 * Espelho clean-room das chaves `Bundle`, ações e permissões do contrato congelado
 * `ICarPlayBridgeV1` para comunicação IPC com `com.bydmax.carplay`.
 */
object CarPlayBridgeContract {
    const val PROTOCOL_VERSION: Int = 1
    const val BIND_ACTION: String = "com.bydmax.carplay.action.BIND_BRIDGE_V1"
    const val PERMISSION_NAME: String = "com.bydmax.permission.CARPLAY_BRIDGE"
    const val MAX_ARTWORK_BYTES: Int = 64 * 1024

    // Capabilities
    const val KEY_PROTOCOL_VERSION = "protocol_version"
    const val KEY_GENERATION = "byd_generation"
    const val KEY_DETECTION_SOURCE = "detection_source"
    const val KEY_ALLOWED_ROUTES = "allowed_routes"
    const val KEY_CAPABILITIES = "capabilities"
    const val KEY_SUPPORTS_CLUSTER_TARGET = "supports_cluster_target"
    const val KEY_SUPPORTS_CLUSTER_SURFACE = "supports_cluster_surface"
    const val KEY_SUPPORTS_SAFE_RECONNECT = "supports_safe_reconnect"
    const val KEY_SUPPORTS_SAFE_INSETS = "supports_safe_insets"
    const val KEY_AUTOCONTAINER_MIN_DELAY_MS = "autocontainer_min_delay_ms"

    // Session state
    const val KEY_SESSION_STATE = "state"
    const val KEY_SESSION_STATE_CODE = "state_code"
    const val KEY_TRANSPORT_MODE = "transport_mode"
    const val KEY_TRANSPORT_MODE_CODE = "transport_mode_code"
    const val KEY_PHONE_NAME = "phone_name"
    const val KEY_MAIN_DISPLAY_ACTIVE = "main_display_active"
    const val KEY_CLUSTER_ACTIVE = "cluster_active"
    const val KEY_CLUSTER_SURFACE_ATTACHED = "cluster_surface_attached"
    const val KEY_CLUSTER_STREAM_ACTIVE = "cluster_stream_active"
    const val KEY_PENDING_RECONNECT = "pending_reconnect_changes"
    const val KEY_PENDING_RECONNECT_FIELDS = "pending_reconnect_fields"
    const val KEY_STATUS_DETAIL = "status_detail"
    const val KEY_ERROR_MESSAGE = "error_message"
    const val KEY_UPDATED_AT_MS = "updated_at_ms"

    // Cluster target (0.7.8+)
    const val KEY_TARGET_DISPLAY_ID = "display_id"
    const val KEY_TARGET_WIDTH_PX = "width_px"
    const val KEY_TARGET_HEIGHT_PX = "height_px"
    const val KEY_FULL_SCREEN_RCC_ACTIVE = "full_screen_rcc_active"
    const val KEY_SAFE_LEFT_PX = "safe_left_px"
    const val KEY_SAFE_TOP_PX = "safe_top_px"
    const val KEY_SAFE_RIGHT_PX = "safe_right_px"
    const val KEY_SAFE_BOTTOM_PX = "safe_bottom_px"
    const val KEY_TARGET_ROUTE = "route"

    // Turn metadata
    const val KEY_TURN_ACTIVE = "active"
    const val KEY_TURN_MANEUVER_CODE = "maneuver_code"
    const val KEY_TURN_ROUNDABOUT_EXIT = "roundabout_exit"
    const val KEY_TURN_CURRENT_ROAD = "current_road"
    const val KEY_TURN_NEXT_ROAD = "next_road"
    const val KEY_TURN_DISTANCE_METERS = "distance_meters"
    const val KEY_TURN_ETA_EPOCH_SECONDS = "eta_epoch_seconds"
    const val KEY_TURN_REMAINING_SECONDS = "remaining_seconds"
    const val KEY_TURN_REMAINING_METERS = "remaining_meters"

    // Now Playing
    const val KEY_MEDIA_TITLE = "title"
    const val KEY_MEDIA_ARTIST = "artist"
    const val KEY_MEDIA_ALBUM = "album"
    const val KEY_MEDIA_DURATION_MS = "duration_ms"
    const val KEY_MEDIA_POSITION_MS = "position_ms"
    const val KEY_MEDIA_IS_PLAYING = "is_playing"
    const val KEY_MEDIA_ARTWORK_JPEG = "artwork_jpeg"
    const val KEY_MEDIA_ARTWORK_TRUNCATED = "artwork_truncated"

    // Health warning
    const val KEY_WARNING_CODE = "code"
    const val KEY_WARNING_MESSAGE = "message"
    const val KEY_WARNING_TIMESTAMP_MS = "timestamp_ms"

    // Config
    const val KEY_CFG_INITIAL_SETUP_COMPLETED = "initial_setup_completed"
    const val KEY_CFG_TRANSPORT_MODE = "transport_mode"
    const val KEY_CFG_HOTSPOT_SSID = "hotspot_ssid"
    const val KEY_CFG_HOTSPOT_PASSPHRASE = "hotspot_passphrase"
    const val KEY_CFG_HOTSPOT_INTERFACE = "hotspot_interface"
    const val KEY_CFG_SAME_LAN_HOST = "same_lan_host"
    const val KEY_CFG_TARGET_BT_MAC = "target_bt_mac"
    const val KEY_CFG_TARGET_BT_NAME = "target_bt_name"
    const val KEY_CFG_ASK_WHICH_DEVICE = "ask_which_device"
    const val KEY_CFG_THEME_MODE = "theme_mode"
    const val KEY_CFG_AUTO_START = "auto_start"
    const val KEY_CFG_AUTO_CONNECT_ON_OPEN = "auto_connect_on_open"
    const val KEY_CFG_WIDTH_MODE = "width_mode"
    const val KEY_CFG_DISPLAY_SCALE = "display_scale_percent"
    const val KEY_CFG_DISPLAY_FPS = "display_fps"
    const val KEY_CFG_WIDTH_MM = "display_width_physical_mm"
    const val KEY_CFG_DOCK_POSITION = "dock_position"
    const val KEY_CFG_HIDE_SYSTEM_BARS = "hide_system_bars"
    const val KEY_CFG_BLACK_CORNERS_DP = "black_corners_dp"
    const val KEY_CFG_WEAK_DEVICE = "weak_device_mode"
    const val KEY_CFG_AUDIO_FOCUS = "audio_focus_enabled"
    const val KEY_CFG_BUFFERED_AUDIO = "buffered_audio_enabled"
    const val KEY_CFG_MIC_ENABLED = "microphone_enabled"
    const val KEY_CFG_MIC_OPUS = "microphone_opus_enabled"
    const val KEY_CFG_SUSPEND_BT = "suspend_car_bt"
    const val KEY_CFG_CLUSTER_SHAPE = "cluster_projection_shape"
    const val KEY_CFG_CLUSTER_ROUTE = "selected_cluster_route"
    const val KEY_CFG_WHEEL_CALLS = "steering_wheel_calls_enabled"
    const val KEY_CFG_WHEEL_SIRI = "steering_wheel_siri_enabled"
    const val KEY_CFG_CAR_BUTTON_BYDMAX = "car_button_returns_to_bydmax"
    const val KEY_CFG_HEVC_ENABLED = "hevc_enabled"
    const val KEY_CFG_LOW_LATENCY_DECODER = "low_latency_decoder_enabled"

    // Transport mode wire codes
    const val TRANSPORT_AUTO = 0
    const val TRANSPORT_USB = 1
    const val TRANSPORT_WIFI_DIRECT = 2
    const val TRANSPORT_CAR_HOTSPOT = 3
    const val TRANSPORT_SAME_LAN = 4

    fun transportLabel(name: String): String = when (name) {
        "AUTO" -> "Automático"
        "USB" -> "USB (Cabo)"
        "WIFI_DIRECT" -> "Wi-Fi Direct"
        "CAR_HOTSPOT" -> "Hotspot do carro"
        "SAME_LAN" -> "Mesma LAN"
        else -> name
    }

    fun transportCode(name: String): Int = when (name) {
        "USB" -> TRANSPORT_USB
        "WIFI_DIRECT" -> TRANSPORT_WIFI_DIRECT
        "CAR_HOTSPOT" -> TRANSPORT_CAR_HOTSPOT
        "SAME_LAN" -> TRANSPORT_SAME_LAN
        else -> TRANSPORT_AUTO
    }

    fun generationLabel(name: String): String = when (name) {
        "DILINK_3" -> "DiLink 3.0"
        "DILINK_4" -> "DiLink 4.0"
        "PLATFORM_21" -> "Plataforma 21"
        "DILINK_5" -> "DiLink 5.0/5.1"
        "GENERIC" -> "Genérico"
        else -> name.ifBlank { "Não detectado" }
    }

    fun clusterRouteLabel(name: String): String = when (name) {
        "NONE" -> "Desativado"
        "DILINK3_AUTOCONTAINER" -> "DiLink 3 · AutoContainer"
        "DILINK3_AMAP_SIMPLE_NAVI" -> "DiLink 3 · AMap Navi"
        "DILINK4_XDJA_ADB" -> "DiLink 4 · XDJA ADB"
        "PLATFORM21_ADB" -> "Plataforma 21 · ADB"
        "DILINK5_FISSION" -> "DiLink 5 · Fission"
        "DILINK5_STANDALONE_HUD" -> "DiLink 5 · HUD dedicado"
        else -> name
    }

    fun sessionStateLabel(name: String): String = when (name) {
        "IDLE" -> "Desconectado"
        "WAITING_AUTH" -> "Aguardando autorização"
        "CONNECTING" -> "Conectando…"
        "CONNECTED" -> "Conectado"
        "RECONNECTING" -> "Reconectando…"
        "ERROR" -> "Erro"
        else -> name
    }

    fun bundleToMap(bundle: Bundle?): Map<String, Any?> {
        if (bundle == null) return emptyMap()
        val map = LinkedHashMap<String, Any?>()
        for (key in bundle.keySet()) {
            @Suppress("DEPRECATION")
            map[key] = bundle.get(key)
        }
        return map
    }

    fun mapToBundle(map: Map<String, Any?>): Bundle = Bundle().apply {
        for ((key, value) in map) {
            when (value) {
                null -> Unit
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is String -> putString(key, value)
                is ByteArray -> putByteArray(key, value)
                is List<*> -> putStringArrayList(key, ArrayList(value.filterIsInstance<String>()))
            }
        }
    }
}

/** Estado da ligação Binder com o serviço IPC de `com.bydmax.carplay`. */
enum class CompanionConnectionState(val label: String) {
    UNBOUND("Não vinculado"),
    BINDING("Vinculando…"),
    CONNECTED("Integrado"),
    DEAD("Serviço encerrado"),
    UNAVAILABLE("App não encontrado"),
}

data class CompanionCapabilities(
    val protocolVersion: Int = CarPlayBridgeContract.PROTOCOL_VERSION,
    val generation: String = "GENERIC",
    val detectionSource: String = "NONE",
    val allowedRoutes: List<String> = emptyList(),
    val capabilities: List<String> = emptyList(),
    val supportsClusterTarget: Boolean = false,
    val supportsClusterSurface: Boolean = false,
    val supportsSafeReconnect: Boolean = false,
    val supportsSafeInsets: Boolean = false,
    val autoContainerMinDelayMs: Long = 1_100L,
) {
    val supportsProjectionShapeSwitch: Boolean
        get() = "PROJECTION_SHAPE_SWITCH" in capabilities

    val supportsWheelCalls: Boolean
        get() = capabilities.isEmpty() || "WHEEL_CALL_KEY_BROADCAST" in capabilities

    companion object {
        fun fromMap(map: Map<String, Any?>): CompanionCapabilities {
            val routes = (map[CarPlayBridgeContract.KEY_ALLOWED_ROUTES] as? List<*>)
                ?.filterIsInstance<String>().orEmpty()
            val caps = (map[CarPlayBridgeContract.KEY_CAPABILITIES] as? List<*>)
                ?.filterIsInstance<String>().orEmpty()
            return CompanionCapabilities(
                protocolVersion = (map[CarPlayBridgeContract.KEY_PROTOCOL_VERSION] as? Number)?.toInt()
                    ?: CarPlayBridgeContract.PROTOCOL_VERSION,
                generation = (map[CarPlayBridgeContract.KEY_GENERATION] as? String).orEmpty().ifBlank { "GENERIC" },
                detectionSource = (map[CarPlayBridgeContract.KEY_DETECTION_SOURCE] as? String).orEmpty().ifBlank { "NONE" },
                allowedRoutes = routes,
                capabilities = caps,
                supportsClusterTarget = (map[CarPlayBridgeContract.KEY_SUPPORTS_CLUSTER_TARGET] as? Boolean)
                    ?: routes.any { it != "NONE" },
                supportsClusterSurface = (map[CarPlayBridgeContract.KEY_SUPPORTS_CLUSTER_SURFACE] as? Boolean) ?: false,
                supportsSafeReconnect = (map[CarPlayBridgeContract.KEY_SUPPORTS_SAFE_RECONNECT] as? Boolean) ?: false,
                supportsSafeInsets = (map[CarPlayBridgeContract.KEY_SUPPORTS_SAFE_INSETS] as? Boolean) ?: false,
                autoContainerMinDelayMs = (map[CarPlayBridgeContract.KEY_AUTOCONTAINER_MIN_DELAY_MS] as? Number)?.toLong()
                    ?: 1_100L,
            )
        }
    }
}

data class CompanionSessionState(
    val state: String = "IDLE",
    val stateCode: Int = 0,
    val transportMode: String = "AUTO",
    val transportModeCode: Int = 0,
    val phoneName: String = "",
    val mainDisplayActive: Boolean = false,
    val clusterActive: Boolean = false,
    val clusterSurfaceAttached: Boolean = false,
    val clusterStreamActive: Boolean = false,
    val pendingReconnectChanges: Boolean = false,
    val pendingReconnectFields: List<String> = emptyList(),
    val statusDetail: String = "Desconectado",
    val errorMessage: String? = null,
    val updatedAtMs: Long = 0L,
) {
    val isConnected: Boolean get() = state == "CONNECTED"
    val isTransitioning: Boolean get() = state == "CONNECTING" || state == "RECONNECTING" || state == "WAITING_AUTH"
    val isActiveOrConnecting: Boolean get() = isConnected || isTransitioning

    companion object {
        fun fromMap(map: Map<String, Any?>): CompanionSessionState = CompanionSessionState(
            state = (map[CarPlayBridgeContract.KEY_SESSION_STATE] as? String).orEmpty().ifBlank { "IDLE" },
            stateCode = (map[CarPlayBridgeContract.KEY_SESSION_STATE_CODE] as? Number)?.toInt() ?: 0,
            transportMode = (map[CarPlayBridgeContract.KEY_TRANSPORT_MODE] as? String).orEmpty().ifBlank { "AUTO" },
            transportModeCode = (map[CarPlayBridgeContract.KEY_TRANSPORT_MODE_CODE] as? Number)?.toInt() ?: 0,
            phoneName = (map[CarPlayBridgeContract.KEY_PHONE_NAME] as? String).orEmpty(),
            mainDisplayActive = (map[CarPlayBridgeContract.KEY_MAIN_DISPLAY_ACTIVE] as? Boolean) ?: false,
            clusterActive = (map[CarPlayBridgeContract.KEY_CLUSTER_ACTIVE] as? Boolean) ?: false,
            clusterSurfaceAttached = (map[CarPlayBridgeContract.KEY_CLUSTER_SURFACE_ATTACHED] as? Boolean) ?: false,
            clusterStreamActive = (map[CarPlayBridgeContract.KEY_CLUSTER_STREAM_ACTIVE] as? Boolean) ?: false,
            pendingReconnectChanges = (map[CarPlayBridgeContract.KEY_PENDING_RECONNECT] as? Boolean) ?: false,
            pendingReconnectFields = (map[CarPlayBridgeContract.KEY_PENDING_RECONNECT_FIELDS] as? List<*>)
                ?.filterIsInstance<String>().orEmpty(),
            statusDetail = (map[CarPlayBridgeContract.KEY_STATUS_DETAIL] as? String).orEmpty().ifBlank { "Desconectado" },
            errorMessage = map[CarPlayBridgeContract.KEY_ERROR_MESSAGE] as? String,
            updatedAtMs = (map[CarPlayBridgeContract.KEY_UPDATED_AT_MS] as? Number)?.toLong() ?: 0L,
        )
    }
}

data class CompanionTurnMetadata(
    val active: Boolean = false,
    val maneuverCode: Int = 0,
    val roundaboutExit: Int = 0,
    val currentRoad: String = "",
    val nextRoad: String = "",
    val distanceMeters: Int = -1,
    val etaEpochSeconds: Long = -1L,
    val remainingSeconds: Int = -1,
    val remainingMeters: Int = -1,
) {
    companion object {
        fun fromMap(map: Map<String, Any?>): CompanionTurnMetadata = CompanionTurnMetadata(
            active = (map[CarPlayBridgeContract.KEY_TURN_ACTIVE] as? Boolean) ?: false,
            maneuverCode = (map[CarPlayBridgeContract.KEY_TURN_MANEUVER_CODE] as? Number)?.toInt() ?: 0,
            roundaboutExit = (map[CarPlayBridgeContract.KEY_TURN_ROUNDABOUT_EXIT] as? Number)?.toInt() ?: 0,
            currentRoad = (map[CarPlayBridgeContract.KEY_TURN_CURRENT_ROAD] as? String).orEmpty(),
            nextRoad = (map[CarPlayBridgeContract.KEY_TURN_NEXT_ROAD] as? String).orEmpty(),
            distanceMeters = (map[CarPlayBridgeContract.KEY_TURN_DISTANCE_METERS] as? Number)?.toInt() ?: -1,
            etaEpochSeconds = (map[CarPlayBridgeContract.KEY_TURN_ETA_EPOCH_SECONDS] as? Number)?.toLong() ?: -1L,
            remainingSeconds = (map[CarPlayBridgeContract.KEY_TURN_REMAINING_SECONDS] as? Number)?.toInt() ?: -1,
            remainingMeters = (map[CarPlayBridgeContract.KEY_TURN_REMAINING_METERS] as? Number)?.toInt() ?: -1,
        )
    }
}

data class CompanionNowPlaying(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val isPlaying: Boolean = false,
    val artworkJpeg: ByteArray? = null,
    val artworkTruncated: Boolean = false,
) {
    val hasTrack: Boolean get() = title.isNotBlank() || artist.isNotBlank()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CompanionNowPlaying) return false
        return title == other.title &&
            artist == other.artist &&
            album == other.album &&
            durationMs == other.durationMs &&
            positionMs == other.positionMs &&
            isPlaying == other.isPlaying &&
            artworkTruncated == other.artworkTruncated &&
            ((artworkJpeg == null && other.artworkJpeg == null) ||
                (artworkJpeg != null && other.artworkJpeg != null && artworkJpeg.contentEquals(other.artworkJpeg)))
    }

    override fun hashCode(): Int {
        var result = title.hashCode()
        result = 31 * result + artist.hashCode()
        result = 31 * result + album.hashCode()
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + positionMs.hashCode()
        result = 31 * result + isPlaying.hashCode()
        result = 31 * result + (artworkJpeg?.contentHashCode() ?: 0)
        result = 31 * result + artworkTruncated.hashCode()
        return result
    }

    companion object {
        fun fromMap(map: Map<String, Any?>): CompanionNowPlaying {
            val rawArt = map[CarPlayBridgeContract.KEY_MEDIA_ARTWORK_JPEG] as? ByteArray
            val oversized = rawArt != null && rawArt.size > CarPlayBridgeContract.MAX_ARTWORK_BYTES
            val safeArt = if (rawArt != null && rawArt.isNotEmpty() && !oversized) rawArt.copyOf() else null
            return CompanionNowPlaying(
                title = (map[CarPlayBridgeContract.KEY_MEDIA_TITLE] as? String).orEmpty(),
                artist = (map[CarPlayBridgeContract.KEY_MEDIA_ARTIST] as? String).orEmpty(),
                album = (map[CarPlayBridgeContract.KEY_MEDIA_ALBUM] as? String).orEmpty(),
                durationMs = (map[CarPlayBridgeContract.KEY_MEDIA_DURATION_MS] as? Number)?.toLong() ?: 0L,
                positionMs = (map[CarPlayBridgeContract.KEY_MEDIA_POSITION_MS] as? Number)?.toLong() ?: 0L,
                isPlaying = (map[CarPlayBridgeContract.KEY_MEDIA_IS_PLAYING] as? Boolean) ?: false,
                artworkJpeg = safeArt,
                artworkTruncated = ((map[CarPlayBridgeContract.KEY_MEDIA_ARTWORK_TRUNCATED] as? Boolean) ?: false) || oversized,
            )
        }
    }
}

data class CompanionHealthWarning(
    val code: String,
    val message: String,
    val timestampMs: Long = 0L,
) {
    companion object {
        fun fromMap(map: Map<String, Any?>): CompanionHealthWarning? {
            val message = (map[CarPlayBridgeContract.KEY_WARNING_MESSAGE] as? String).orEmpty()
            val code = (map[CarPlayBridgeContract.KEY_WARNING_CODE] as? String).orEmpty()
            if (code.isBlank() && message.isBlank()) return null
            return CompanionHealthWarning(
                code = code.ifBlank { "UNKNOWN" },
                message = message,
                timestampMs = (map[CarPlayBridgeContract.KEY_WARNING_TIMESTAMP_MS] as? Number)?.toLong() ?: 0L,
            )
        }
    }
}

data class CompanionClusterTarget(
    val displayId: Int = -1,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val fullScreenRccActive: Boolean = false,
    val safeLeftPx: Int = 0,
    val safeTopPx: Int = 0,
    val safeRightPx: Int = 0,
    val safeBottomPx: Int = 0,
    val requestedRoute: String? = null,
) {
    fun toMap(): Map<String, Any?> = mapOf(
        CarPlayBridgeContract.KEY_TARGET_DISPLAY_ID to displayId,
        CarPlayBridgeContract.KEY_TARGET_WIDTH_PX to widthPx.coerceAtLeast(0),
        CarPlayBridgeContract.KEY_TARGET_HEIGHT_PX to heightPx.coerceAtLeast(0),
        CarPlayBridgeContract.KEY_FULL_SCREEN_RCC_ACTIVE to fullScreenRccActive,
        CarPlayBridgeContract.KEY_SAFE_LEFT_PX to safeLeftPx.coerceAtLeast(0),
        CarPlayBridgeContract.KEY_SAFE_TOP_PX to safeTopPx.coerceAtLeast(0),
        CarPlayBridgeContract.KEY_SAFE_RIGHT_PX to safeRightPx.coerceAtLeast(0),
        CarPlayBridgeContract.KEY_SAFE_BOTTOM_PX to safeBottomPx.coerceAtLeast(0),
        CarPlayBridgeContract.KEY_TARGET_ROUTE to requestedRoute,
    )

    fun toBundle(): Bundle = CarPlayBridgeContract.mapToBundle(toMap())

    companion object {
        fun fromMap(map: Map<String, Any?>): CompanionClusterTarget = CompanionClusterTarget(
            displayId = (map[CarPlayBridgeContract.KEY_TARGET_DISPLAY_ID] as? Number)?.toInt() ?: -1,
            widthPx = ((map[CarPlayBridgeContract.KEY_TARGET_WIDTH_PX] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
            heightPx = ((map[CarPlayBridgeContract.KEY_TARGET_HEIGHT_PX] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
            fullScreenRccActive = (map[CarPlayBridgeContract.KEY_FULL_SCREEN_RCC_ACTIVE] as? Boolean) ?: false,
            safeLeftPx = ((map[CarPlayBridgeContract.KEY_SAFE_LEFT_PX] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
            safeTopPx = ((map[CarPlayBridgeContract.KEY_SAFE_TOP_PX] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
            safeRightPx = ((map[CarPlayBridgeContract.KEY_SAFE_RIGHT_PX] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
            safeBottomPx = ((map[CarPlayBridgeContract.KEY_SAFE_BOTTOM_PX] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
            requestedRoute = map[CarPlayBridgeContract.KEY_TARGET_ROUTE] as? String,
        )

        fun fromBundle(bundle: Bundle?): CompanionClusterTarget =
            fromMap(CarPlayBridgeContract.bundleToMap(bundle))
    }
}

/** Configurações não secretas sincronizadas via `getConfig()` / `applyConfig()`. */
data class CompanionConfig(
    val initialSetupCompleted: Boolean = false,
    val transportMode: String = "CAR_HOTSPOT",
    val hotspotSsid: String = "",
    val hotspotPassphrase: String = "",
    val hotspotInterface: String = "",
    val sameLanHost: String = "",
    val targetBtMac: String = "",
    val targetBtName: String = "",
    val askWhichDevice: Boolean = false,
    val themeMode: String = "AUTO",
    val autoStart: Boolean = false,
    val autoConnectOnOpen: Boolean = false,
    val widthMode: String = CarPlayPhysicalWidthMode.AUTO.id,
    val displayScalePercent: Int = 100,
    val displayFps: Int = 30,
    val displayWidthPhysicalMm: Int = CarPlayPhysicalWidthMapper.WIDTH_12_8_MM,
    val dockPosition: String = CarPlayDockPosition.LEFT.id,
    val hideSystemBars: Boolean = true,
    val blackCornersDp: Int = 0,
    val weakDeviceMode: Boolean = false,
    val audioFocusEnabled: Boolean = true,
    val mainBufferedAudioEnabled: Boolean = false,
    val microphoneEnabled: Boolean = true,
    val microphoneOpusEnabled: Boolean = true,
    val suspendCarBluetooth: Boolean = false,
    val clusterProjectionShape: String = "half",
    val selectedClusterRoute: String = "NONE",
    val steeringWheelCallsEnabled: Boolean = true,
    val steeringWheelSiriEnabled: Boolean = true,
    val carButtonReturnsToBydMax: Boolean = true,
    val hevcEnabled: Boolean = false,
    val lowLatencyDecoderEnabled: Boolean = false,
) {
    fun normalized(): CompanionConfig = copy(
        widthMode = CarPlayPhysicalWidthMode.fromId(widthMode).id,
        displayScalePercent = displayScalePercent.coerceIn(50, 160),
        displayFps = if (displayFps <= 30) 30 else 60,
        displayWidthPhysicalMm = displayWidthPhysicalMm.coerceIn(100, 500),
        dockPosition = CarPlayDockPosition.fromId(dockPosition).id,
        blackCornersDp = blackCornersDp.coerceIn(0, 32),
        clusterProjectionShape = if (clusterProjectionShape.equals("full", ignoreCase = true)) "full" else "half",
    )

    fun toMap(): Map<String, Any?> = normalized().let { c ->
        mapOf(
            CarPlayBridgeContract.KEY_CFG_INITIAL_SETUP_COMPLETED to c.initialSetupCompleted,
            CarPlayBridgeContract.KEY_CFG_TRANSPORT_MODE to c.transportMode,
            CarPlayBridgeContract.KEY_CFG_HOTSPOT_SSID to c.hotspotSsid,
            CarPlayBridgeContract.KEY_CFG_HOTSPOT_PASSPHRASE to c.hotspotPassphrase,
            CarPlayBridgeContract.KEY_CFG_HOTSPOT_INTERFACE to c.hotspotInterface,
            CarPlayBridgeContract.KEY_CFG_SAME_LAN_HOST to c.sameLanHost,
            CarPlayBridgeContract.KEY_CFG_TARGET_BT_MAC to c.targetBtMac,
            CarPlayBridgeContract.KEY_CFG_TARGET_BT_NAME to c.targetBtName,
            CarPlayBridgeContract.KEY_CFG_ASK_WHICH_DEVICE to c.askWhichDevice,
            CarPlayBridgeContract.KEY_CFG_THEME_MODE to c.themeMode,
            CarPlayBridgeContract.KEY_CFG_AUTO_START to c.autoStart,
            CarPlayBridgeContract.KEY_CFG_AUTO_CONNECT_ON_OPEN to c.autoConnectOnOpen,
            CarPlayBridgeContract.KEY_CFG_WIDTH_MODE to c.widthMode,
            CarPlayBridgeContract.KEY_CFG_DISPLAY_SCALE to c.displayScalePercent,
            CarPlayBridgeContract.KEY_CFG_DISPLAY_FPS to c.displayFps,
            CarPlayBridgeContract.KEY_CFG_WIDTH_MM to c.displayWidthPhysicalMm,
            CarPlayBridgeContract.KEY_CFG_DOCK_POSITION to c.dockPosition,
            CarPlayBridgeContract.KEY_CFG_HIDE_SYSTEM_BARS to c.hideSystemBars,
            CarPlayBridgeContract.KEY_CFG_BLACK_CORNERS_DP to c.blackCornersDp,
            CarPlayBridgeContract.KEY_CFG_WEAK_DEVICE to c.weakDeviceMode,
            CarPlayBridgeContract.KEY_CFG_AUDIO_FOCUS to c.audioFocusEnabled,
            CarPlayBridgeContract.KEY_CFG_BUFFERED_AUDIO to c.mainBufferedAudioEnabled,
            CarPlayBridgeContract.KEY_CFG_MIC_ENABLED to c.microphoneEnabled,
            CarPlayBridgeContract.KEY_CFG_MIC_OPUS to c.microphoneOpusEnabled,
            CarPlayBridgeContract.KEY_CFG_SUSPEND_BT to c.suspendCarBluetooth,
            CarPlayBridgeContract.KEY_CFG_CLUSTER_SHAPE to c.clusterProjectionShape,
            CarPlayBridgeContract.KEY_CFG_CLUSTER_ROUTE to c.selectedClusterRoute,
            CarPlayBridgeContract.KEY_CFG_WHEEL_CALLS to c.steeringWheelCallsEnabled,
            CarPlayBridgeContract.KEY_CFG_WHEEL_SIRI to c.steeringWheelSiriEnabled,
            CarPlayBridgeContract.KEY_CFG_CAR_BUTTON_BYDMAX to c.carButtonReturnsToBydMax,
            CarPlayBridgeContract.KEY_CFG_HEVC_ENABLED to c.hevcEnabled,
            CarPlayBridgeContract.KEY_CFG_LOW_LATENCY_DECODER to c.lowLatencyDecoderEnabled,
        )
    }

    fun toBundle(): Bundle = CarPlayBridgeContract.mapToBundle(toMap())

    companion object {
        fun fromMap(map: Map<String, Any?>, base: CompanionConfig = CompanionConfig()): CompanionConfig = base.copy(
            initialSetupCompleted = (map[CarPlayBridgeContract.KEY_CFG_INITIAL_SETUP_COMPLETED] as? Boolean)
                ?: base.initialSetupCompleted,
            transportMode = (map[CarPlayBridgeContract.KEY_CFG_TRANSPORT_MODE] as? String)
                ?.takeIf { it.isNotBlank() } ?: base.transportMode,
            hotspotSsid = (map[CarPlayBridgeContract.KEY_CFG_HOTSPOT_SSID] as? String) ?: base.hotspotSsid,
            hotspotPassphrase = (map[CarPlayBridgeContract.KEY_CFG_HOTSPOT_PASSPHRASE] as? String)
                ?: base.hotspotPassphrase,
            hotspotInterface = (map[CarPlayBridgeContract.KEY_CFG_HOTSPOT_INTERFACE] as? String)
                ?: base.hotspotInterface,
            sameLanHost = (map[CarPlayBridgeContract.KEY_CFG_SAME_LAN_HOST] as? String) ?: base.sameLanHost,
            targetBtMac = (map[CarPlayBridgeContract.KEY_CFG_TARGET_BT_MAC] as? String) ?: base.targetBtMac,
            targetBtName = (map[CarPlayBridgeContract.KEY_CFG_TARGET_BT_NAME] as? String) ?: base.targetBtName,
            askWhichDevice = (map[CarPlayBridgeContract.KEY_CFG_ASK_WHICH_DEVICE] as? Boolean) ?: base.askWhichDevice,
            themeMode = (map[CarPlayBridgeContract.KEY_CFG_THEME_MODE] as? String)
                ?.takeIf { it.isNotBlank() } ?: base.themeMode,
            autoStart = (map[CarPlayBridgeContract.KEY_CFG_AUTO_START] as? Boolean) ?: base.autoStart,
            autoConnectOnOpen = (map[CarPlayBridgeContract.KEY_CFG_AUTO_CONNECT_ON_OPEN] as? Boolean)
                ?: base.autoConnectOnOpen,
            widthMode = (map[CarPlayBridgeContract.KEY_CFG_WIDTH_MODE] as? String)
                ?.takeIf { it.isNotBlank() } ?: base.widthMode,
            displayScalePercent = (map[CarPlayBridgeContract.KEY_CFG_DISPLAY_SCALE] as? Number)?.toInt()
                ?: base.displayScalePercent,
            displayFps = (map[CarPlayBridgeContract.KEY_CFG_DISPLAY_FPS] as? Number)?.toInt() ?: base.displayFps,
            displayWidthPhysicalMm = (map[CarPlayBridgeContract.KEY_CFG_WIDTH_MM] as? Number)?.toInt()
                ?: base.displayWidthPhysicalMm,
            dockPosition = (map[CarPlayBridgeContract.KEY_CFG_DOCK_POSITION] as? String)
                ?.takeIf { it.isNotBlank() } ?: base.dockPosition,
            hideSystemBars = (map[CarPlayBridgeContract.KEY_CFG_HIDE_SYSTEM_BARS] as? Boolean)
                ?: base.hideSystemBars,
            blackCornersDp = (map[CarPlayBridgeContract.KEY_CFG_BLACK_CORNERS_DP] as? Number)?.toInt()
                ?: base.blackCornersDp,
            weakDeviceMode = (map[CarPlayBridgeContract.KEY_CFG_WEAK_DEVICE] as? Boolean) ?: base.weakDeviceMode,
            audioFocusEnabled = (map[CarPlayBridgeContract.KEY_CFG_AUDIO_FOCUS] as? Boolean) ?: base.audioFocusEnabled,
            mainBufferedAudioEnabled = (map[CarPlayBridgeContract.KEY_CFG_BUFFERED_AUDIO] as? Boolean)
                ?: base.mainBufferedAudioEnabled,
            microphoneEnabled = (map[CarPlayBridgeContract.KEY_CFG_MIC_ENABLED] as? Boolean) ?: base.microphoneEnabled,
            microphoneOpusEnabled = (map[CarPlayBridgeContract.KEY_CFG_MIC_OPUS] as? Boolean)
                ?: base.microphoneOpusEnabled,
            suspendCarBluetooth = (map[CarPlayBridgeContract.KEY_CFG_SUSPEND_BT] as? Boolean)
                ?: base.suspendCarBluetooth,
            clusterProjectionShape = (map[CarPlayBridgeContract.KEY_CFG_CLUSTER_SHAPE] as? String)
                ?.takeIf { it.isNotBlank() } ?: base.clusterProjectionShape,
            selectedClusterRoute = (map[CarPlayBridgeContract.KEY_CFG_CLUSTER_ROUTE] as? String)
                ?.takeIf { it.isNotBlank() } ?: base.selectedClusterRoute,
            steeringWheelCallsEnabled = (map[CarPlayBridgeContract.KEY_CFG_WHEEL_CALLS] as? Boolean)
                ?: base.steeringWheelCallsEnabled,
            steeringWheelSiriEnabled = (map[CarPlayBridgeContract.KEY_CFG_WHEEL_SIRI] as? Boolean)
                ?: base.steeringWheelSiriEnabled,
            carButtonReturnsToBydMax = (map[CarPlayBridgeContract.KEY_CFG_CAR_BUTTON_BYDMAX] as? Boolean)
                ?: base.carButtonReturnsToBydMax,
            hevcEnabled = (map[CarPlayBridgeContract.KEY_CFG_HEVC_ENABLED] as? Boolean) ?: base.hevcEnabled,
            lowLatencyDecoderEnabled = (map[CarPlayBridgeContract.KEY_CFG_LOW_LATENCY_DECODER] as? Boolean)
                ?: base.lowLatencyDecoderEnabled,
        ).normalized()

        fun fromBundle(bundle: Bundle?, base: CompanionConfig = CompanionConfig()): CompanionConfig =
            fromMap(CarPlayBridgeContract.bundleToMap(bundle), base)
    }
}
