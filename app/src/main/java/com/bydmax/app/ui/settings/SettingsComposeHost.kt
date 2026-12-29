package com.bydmax.app.ui.settings

import android.content.Intent
import android.content.pm.ActivityInfo
import android.widget.Toast
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import com.bydmax.app.MainActivity
import com.bydmax.app.R
import com.bydmax.app.SettingsPlatformBridge
import com.bydmax.app.ThemeManager
import com.bydmax.app.adb.AdbBootstrapActivity
import com.bydmax.app.adb.AdbBootstrapManager
import com.bydmax.app.adb.AdbBootstrapSnapshot
import com.bydmax.app.adb.AdbBootstrapState
import com.bydmax.app.carplay.CarPlayBridgeActivity
import com.bydmax.app.carplay.CarPlayDockPosition
import com.bydmax.app.carplay.CarPlayPhysicalWidthMode
import com.bydmax.app.carplay.CarPlayProviderManager
import com.bydmax.app.cluster.ClusterPreferencesRepository
import com.bydmax.app.cluster.SecondaryDisplayActivity
import com.bydmax.app.cluster.engine.ClusterDisplayTracker
import com.bydmax.app.cluster.engine.ClusterEngineRuntime
import com.bydmax.app.cluster.engine.ClusterMode
import com.bydmax.app.ui.theme.BydThemeRepository
import com.bydmax.app.ui.theme.DashboardTheme
import com.bydmax.app.ui.theme.LocalBydDarkTheme
import com.bydmax.app.ui.theme.readBydRotationSupport
import com.bydmax.app.ui.wallpaper.BydWallpaperRepository
import com.bydmax.app.ui.wallpaper.rememberGlobalWallpaperBackdrop

/**
 * Hospeda a nova tela **Configurações** (Compose Master-Detail) dentro da `MainActivity`,
 * conectando tema global, papel de parede borrado em cache, Cluster, CarPlay, Sobre e Avançado.
 */
object SettingsComposeHost {
    @JvmStatic
    fun createComposeView(
        activity: MainActivity,
        theme: ThemeManager,
        onBack: Runnable,
        onSetFullscreen: java.util.function.Consumer<Boolean>,
        onPickWallpaper: Runnable,
        onThemeChanged: Runnable,
        onOpenDiagnostics: Runnable,
        onOpenEngineering: Runnable,
    ): ComposeView = ComposeView(activity).apply {
        id = R.id.page_settings_compose
        isClickable = true
        isFocusable = true
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            DashboardTheme {
                val darkTheme = LocalBydDarkTheme.current
                val themeRepo = remember(activity) { BydThemeRepository.shared(activity) }
                val wallpaperRepo = remember(activity) { BydWallpaperRepository.shared(activity) }
                val clusterPrefs = remember(activity) { ClusterPreferencesRepository.shared(activity) }
                val clusterRuntime = remember(activity) { ClusterEngineRuntime.shared(activity) }
                val carPlayManager = remember(activity) { CarPlayProviderManager.shared(activity) }
                val adbRepo = remember(activity) { AdbBootstrapManager.repository(activity) }

                val themeMode by themeRepo.mode.collectAsState()
                val glassLevel by themeRepo.glassLevel.collectAsState()
                val wallpaperState by wallpaperRepo.state.collectAsState()
                val clusterEngineState by clusterRuntime.orchestrator.state.collectAsState()
                val clusterAppearance by clusterPrefs.config.collectAsState()
                val carPlayState by carPlayManager.uiState.collectAsState()

                var adbSnapshot by remember { mutableStateOf(adbRepo.snapshot()) }
                DisposableEffect(adbRepo) {
                    val listener: (AdbBootstrapSnapshot) -> Unit = { snap ->
                        activity.runOnUiThread { adbSnapshot = snap }
                    }
                    adbRepo.addListener(listener)
                    onDispose { adbRepo.removeListener(listener) }
                }

                val backdrop = rememberGlobalWallpaperBackdrop(
                    isInnerScreen = true,
                    darkTheme = darkTheme,
                )

                var selectedCategory by remember { mutableStateOf(SettingsCategory.APPEARANCE) }
                var fullscreenEnabled by remember { mutableStateOf(SettingsPlatformBridge.isFullscreen(theme)) }
                var autoRotateEnabled by remember { mutableStateOf(readAutoRotatePref(activity)) }
                var clock24h by remember { mutableStateOf(SettingsPlatformBridge.isClock24h(theme)) }
                var isHomeLauncher by remember { mutableStateOf(SettingsPlatformBridge.isHomeEnabled(activity)) }
                var clusterAutoStart by remember { mutableStateOf(clusterRuntime.prefs.autoStartEnabled) }
                var selectedClusterMode by remember {
                    mutableStateOf(
                        clusterRuntime.prefs.selectedMode.takeIf {
                            it == ClusterMode.FULL_SCREEN || it == ClusterMode.SPLIT_SCREEN
                        } ?: ClusterMode.FULL_SCREEN,
                    )
                }

                val supportsRotation = remember(activity) { readBydRotationSupport(activity) }
                val externalDisplay = remember(clusterEngineState.displayId) {
                    ClusterDisplayTracker.shared.currentExternalDisplays().firstOrNull()
                }
                val hasClusterProjection = remember(externalDisplay, clusterEngineState.displayId) {
                    isClusterProjectionSupported(
                        hasSecondaryDisplay = externalDisplay != null || clusterEngineState.displayId > 0,
                        secondaryWidthPx = externalDisplay?.width,
                        secondaryHeightPx = externalDisplay?.height,
                    )
                }

                LaunchedEffect(selectedCategory) {
                    if (selectedCategory == SettingsCategory.CARPLAY || selectedCategory == SettingsCategory.ADVANCED) {
                        carPlayManager.refresh()
                    }
                    if (selectedCategory == SettingsCategory.ADVANCED) {
                        clusterRuntime.refreshMetadata()
                        clusterRuntime.refreshRccCandidatesLocal()
                    }
                    if (selectedCategory == SettingsCategory.ABOUT) {
                        isHomeLauncher = SettingsPlatformBridge.isHomeEnabled(activity)
                    }
                }

                LaunchedEffect(wallpaperState.lastError) {
                    val err = wallpaperState.lastError
                    if (!err.isNullOrBlank()) {
                        Toast.makeText(activity, err, Toast.LENGTH_LONG).show()
                    }
                }

                val adbLabel = when (adbSnapshot.state) {
                    AdbBootstrapState.CONNECTED -> "Conectado"
                    AdbBootstrapState.PROBING_PORT, AdbBootstrapState.AWAITING_AUTH -> "Conectando…"
                    AdbBootstrapState.NEEDS_MANUAL_ENABLE -> "Aguardando ativação"
                    AdbBootstrapState.ERROR -> "Erro"
                    AdbBootstrapState.IDLE -> "Desconectado"
                }

                val carPlayStatusLabel = when {
                    carPlayState.companionSession.isConnected ->
                        carPlayState.companionSession.phoneName.ifBlank { "Conectado" }
                    carPlayState.appleCarPlayModeActive -> "Ativo na central"
                    carPlayState.busy -> "Processando…"
                    else -> "Pronto para conectar"
                }

                val uiState = SettingsUiState(
                    selectedCategory = selectedCategory,
                    themeMode = themeMode,
                    glassLevel = glassLevel,
                    wallpaper = wallpaperState,
                    supportsRotation = supportsRotation,
                    fullscreenEnabled = fullscreenEnabled,
                    clock24h = clock24h,
                    autoRotateEnabled = autoRotateEnabled,
                    hasClusterProjection = hasClusterProjection,
                    clusterActive = clusterEngineState.isActive(),
                    clusterAutoStart = clusterAutoStart,
                    clusterMode = if (clusterEngineState.isActive()) clusterEngineState.mode else selectedClusterMode,
                    clusterSkin = clusterAppearance.skinId,
                    clusterThemeMode = clusterPrefs.resolveEffectiveThemeMode(clusterAppearance),
                    clusterStatusLabel = clusterEngineState.statusLabel(),
                    carPlayProvider = carPlayState.selection.type,
                    carPlayWidthMode = CarPlayPhysicalWidthMode.fromId(carPlayState.companionConfig.widthMode),
                    carPlayCustomWidthMm = carPlayState.companionConfig.displayWidthPhysicalMm,
                    carPlayDockPosition = CarPlayDockPosition.fromId(carPlayState.companionConfig.dockPosition),
                    carPlayStatusLabel = carPlayStatusLabel,
                    carPlayRestoreEnabled = carPlayState.isRestoreOriginalEnabled,
                    carPlayBusy = carPlayState.busy,
                    isHomeLauncherEnabled = isHomeLauncher,
                    adbConnected = adbSnapshot.state == AdbBootstrapState.CONNECTED,
                    adbStatusLabel = adbLabel,
                    adbPort = adbSnapshot.port,
                    clusterRccStatusText = clusterEngineState.rccStatusText,
                    clusterRccBusy = clusterEngineState.rccBusy,
                    clusterRccCandidates = clusterEngineState.rccCandidates,
                    clusterOverlayTriggerActive = clusterEngineState.overlayTriggerActive,
                )

                fun guardedAdvancedAction(action: () -> Unit) {
                    SettingsPlatformBridge.runGuardedByValet(activity) { action() }
                }

                val fallbackPainter = if (backdrop.bitmap == null) {
                    backdrop.fallbackDrawableRes?.let { painterResource(it) }
                } else {
                    null
                }
                SettingsScreen(
                    state = uiState,
                    wallpaperBitmap = backdrop.bitmap,
                    wallpaperPainter = fallbackPainter,
                    gradientColors = if (backdrop.bitmap == null && fallbackPainter == null) {
                        backdrop.gradientColors
                    } else {
                        null
                    },
                    darkTheme = darkTheme,
                    onBack = { onBack.run() },
                    onSelectCategory = { next -> selectedCategory = next },
                    onSelectThemeMode = { mode ->
                        themeRepo.setMode(mode)
                        onThemeChanged.run()
                    },
                    onSelectGlassLevel = { level ->
                        themeRepo.setGlassLevel(level)
                    },
                    onSelectWallpaperPreset = { preset ->
                        wallpaperRepo.selectPreset(preset, activity)
                        onThemeChanged.run()
                    },
                    onPickCustomWallpaper = { onPickWallpaper.run() },
                    onToggleBlurInnerScreens = { enabled ->
                        wallpaperRepo.setBlurInnerScreens(enabled)
                    },
                    onToggleFullscreen = { enabled ->
                        fullscreenEnabled = enabled
                        onSetFullscreen.accept(enabled)
                    },
                    onToggleAutoRotate = { enabled ->
                        autoRotateEnabled = enabled
                        saveAutoRotatePref(activity, enabled)
                        activity.requestedOrientation = if (enabled) {
                            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        } else {
                            ActivityInfo.SCREEN_ORIENTATION_LOCKED
                        }
                    },
                    onSelectClockFormat = { is24 ->
                        clock24h = is24
                        SettingsPlatformBridge.setClock24h(theme, is24)
                        onThemeChanged.run()
                    },
                    onToggleClusterAutoStart = { enabled ->
                        clusterAutoStart = enabled
                        clusterRuntime.prefs.autoStartEnabled = enabled
                        clusterRuntime.prefs.clusterEnabled = enabled
                    },
                    onSelectClusterMode = { mode ->
                        selectedClusterMode = mode
                        clusterRuntime.prefs.selectedMode = mode
                        if (clusterEngineState.isActive()) {
                            clusterRuntime.switchModeAsync(mode, reason = "settings_switch")
                        }
                    },
                    onSelectClusterSkin = { clusterPrefs.setSkin(it) },
                    onSelectClusterThemeMode = { clusterPrefs.setThemeMode(it) },
                    onStartCluster = {
                        clusterRuntime.startAsync(selectedClusterMode, interactive = true, reason = "settings_start")
                    },
                    onStopCluster = { clusterRuntime.stopManualAsync("settings_stop") },
                    onOpenClusterFullScreen = {
                        guardedAdvancedAction {
                            activity.startActivity(Intent(activity, SecondaryDisplayActivity::class.java))
                        }
                    },
                    onSelectCarPlayProvider = { carPlayManager.onSelectProvider(it) },
                    onSelectCarPlayWidthPreset = { preset ->
                        val nextCfg = carPlayState.companionConfig.copy(
                            widthMode = preset.mode.id,
                            displayWidthPhysicalMm = preset.widthMm ?: carPlayState.companionConfig.displayWidthPhysicalMm,
                        )
                        carPlayManager.applyCompanionConfig(nextCfg)
                    },
                    onChangeCarPlayCustomWidth = { mm ->
                        val nextCfg = carPlayState.companionConfig.copy(
                            widthMode = CarPlayPhysicalWidthMode.CUSTOM.id,
                            displayWidthPhysicalMm = mm,
                        )
                        carPlayManager.applyCompanionConfig(nextCfg)
                    },
                    onSelectCarPlayDockPosition = { dock ->
                        carPlayManager.applyCompanionConfig(
                            carPlayState.companionConfig.copy(dockPosition = dock.id),
                        )
                    },
                    onOpenCarPlay = { carPlayManager.openSelectedCarPlay() },
                    onOpenCarPlayFullSettings = {
                        guardedAdvancedAction {
                            activity.startActivity(
                                Intent(activity, CarPlayBridgeActivity::class.java)
                                    .putExtra(CarPlayBridgeActivity.EXTRA_OPEN_SETTINGS, true),
                            )
                        }
                    },
                    onOpenReleaseNotes = { SettingsPlatformBridge.openReleaseNotes(activity) },
                    onToggleHomeLauncher = { enabled ->
                        isHomeLauncher = SettingsPlatformBridge.setHomeEnabled(activity, enabled)
                    },
                    onChooseSystemHome = { SettingsPlatformBridge.chooseSystemHome(activity) },
                    onOpenAdbManager = {
                        guardedAdvancedAction {
                            activity.startActivity(Intent(activity, AdbBootstrapActivity::class.java))
                        }
                    },
                    onQueryClusterRcc = {
                        guardedAdvancedAction { clusterRuntime.queryRccStatusAsync() }
                    },
                    onInstallClusterRcc = { fileName ->
                        guardedAdvancedAction {
                            clusterRuntime.installRccAsync(fileName = fileName, manualConfirmed = true)
                        }
                    },
                    onRollbackClusterRcc = { installOem ->
                        guardedAdvancedAction {
                            clusterRuntime.rollbackRccOemAsync(
                                installOemRccIfPresent = installOem,
                                manualConfirmed = true,
                            )
                        }
                    },
                    onRestoreOriginalCarPlay = {
                        guardedAdvancedAction { carPlayManager.restoreOriginalCarPlayAsync() }
                    },
                    onOpenDiagnostics = {
                        guardedAdvancedAction { onOpenDiagnostics.run() }
                    },
                    onOpenEngineering = {
                        guardedAdvancedAction { onOpenEngineering.run() }
                    },
                )
            }
        }
    }

    private const val PREFS_DISPLAY = "bydmax_display_prefs"
    private const val KEY_AUTO_ROTATE = "auto_rotate_enabled"

    private fun readAutoRotatePref(activity: MainActivity): Boolean =
        activity.getSharedPreferences(PREFS_DISPLAY, android.content.Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_ROTATE, true)

    private fun saveAutoRotatePref(activity: MainActivity, enabled: Boolean) {
        activity.getSharedPreferences(PREFS_DISPLAY, android.content.Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_ROTATE, enabled)
            .apply()
    }
}
