package com.bydmax.app

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.location.LocationManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.KeyEvent
import android.view.View
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.bydmax.app.VehicleCapabilities.Operation
import com.bydmax.app.carplay.CarPlayBridgeScreen
import com.bydmax.app.carplay.CarPlayProviderManager
import com.bydmax.app.ui.shell.HomeShellScreen
import com.bydmax.app.ui.shell.HomeShellUiState
import com.bydmax.app.ui.shell.ShellRoute
import com.bydmax.app.ui.shell.resolveCombinedRange
import com.bydmax.app.ui.shell.resolveDriveModeLabel
import com.bydmax.app.ui.shell.resolveGearLabel
import com.bydmax.app.ui.theme.DashboardTheme
import com.bydmax.app.ui.theme.LocalBydDarkTheme
import com.bydmax.app.ui.wallpaper.rememberGlobalWallpaperBackdrop
import com.bydmax.app.ui.welcome.ReleaseNotesCatalog
import com.bydmax.app.ui.welcome.WelcomeScreen
import java.util.Date
import kotlin.math.roundToInt

/**
 * Ponte Android do novo shell v0.8.0 (`Início` limpa + Barra superior + Barra inferior em 3 cápsulas
 * + slot de `CarPlay`), reutilizando os controladores compartilhados sem polling duplicado.
 */
internal class HomeShellBridge(
    private val activity: MainActivity,
    private val theme: ThemeManager,
    private val onOpenApps: Runnable,
    private val onOpenClimate: Runnable,
    private val onOpenControls: Runnable,
    private val onOpenSettings: Runnable,
    private val onRouteChanged: java.util.function.Consumer<ShellRoute>,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val commands = VehicleCommandController.shared
    private val units = UnitManager(activity)
    private val sessions: MediaSessionManager? = activity.getSystemService(MediaSessionManager::class.java)
    private val carPlayManager = CarPlayProviderManager.shared(activity)

    private var uiState by mutableStateOf(HomeShellUiState())
    private var wallpaperBitmap by mutableStateOf<ImageBitmap?>(null)
    private var lastRawWallpaper: Bitmap? = null
    private var gradientColors by mutableStateOf<List<Color>?>(null)
    private var isDarkTheme by mutableStateOf(true)
    private var active = false
    private var mediaListening = false
    private var currentMedia: MediaController? = null
    private var lastSpeedKmh: Int? = null
    private var latestSnapshot: VehicleSnapshot? = null
    private var demoMode = false

    private val commandListener = Runnable { refreshState() }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = refreshState()
        override fun onMetadataChanged(metadata: MediaMetadata?) = refreshState()
        override fun onSessionDestroyed() {
            if (mediaListening) startMediaListener()
        }
    }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        selectMediaController(list)
    }

    private val clockTick = object : Runnable {
        override fun run() {
            if (!active) return
            refreshState()
            val delayMs = (60_000L - System.currentTimeMillis() % 60_000L).coerceIn(2_000L, 10_000L)
            handler.postDelayed(this, delayMs)
        }
    }

    val view: ComposeView = ComposeView(activity).apply {
        id = View.generateViewId()
        isClickable = true
        isFocusable = true
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            DashboardTheme {
                val darkTheme = LocalBydDarkTheme.current
                val isCarPlayRoute = uiState.activeRoute == ShellRoute.CARPLAY
                val globalBackdrop = rememberGlobalWallpaperBackdrop(
                    isInnerScreen = isCarPlayRoute,
                    darkTheme = darkTheme,
                )
                val carPlayState by carPlayManager.uiState.collectAsState()
                val carPlayDevice = carPlayState.companionSession.phoneName.trim().takeIf {
                    it.isNotEmpty() && (carPlayState.companionSession.isConnected || carPlayState.appleCarPlayModeActive)
                }
                val resolvedDevice = carPlayDevice ?: uiState.connectedDeviceName
                val mergedState = uiState.copy(
                    connectedDeviceName = resolvedDevice,
                    connectedViaCarPlay = carPlayDevice != null,
                )
                val fallbackPainter = if (globalBackdrop.bitmap == null) {
                    globalBackdrop.fallbackDrawableRes?.let { painterResource(it) }
                } else {
                    null
                }
                HomeShellScreen(
                    state = mergedState,
                    wallpaperBitmap = globalBackdrop.bitmap,
                    wallpaperPainter = fallbackPainter,
                    gradientColors = if (globalBackdrop.bitmap == null && fallbackPainter == null) {
                        globalBackdrop.gradientColors
                    } else {
                        null
                    },
                    darkTheme = darkTheme,
                    onSelectHome = { setRoute(ShellRoute.HOME) },
                    onSelectCarPlay = {
                        carPlayManager.refresh()
                        setRoute(ShellRoute.CARPLAY)
                    },
                    onOpenApps = { onOpenApps.run() },
                    onOpenClimate = { onOpenClimate.run() },
                    onDriverTempStep = { delta -> stepTemp(Operation.DRIVER, delta) },
                    onPassengerTempStep = { delta -> stepTemp(Operation.PASSENGER, delta) },
                    onToggleAc = ::toggleAc,
                    onToggleDefrost = ::toggleDefrost,
                    onToggleRecirculate = ::toggleRecirculate,
                    onTogglePlayPause = ::dispatchPlayPause,
                    onOpenMediaApp = ::openMediaApp,
                    onOpenControls = { onOpenControls.run() },
                    onOpenSettings = { onOpenSettings.run() },
                    carPlayContent = {
                        CarPlayBridgeScreen(
                            state = carPlayState,
                            onBack = { setRoute(ShellRoute.HOME) },
                            onRefresh = { carPlayManager.refresh() },
                            onSelectProvider = { carPlayManager.onSelectProvider(it) },
                            onSelectOtherApp = { carPlayManager.onSelectOtherApp(it) },
                            onRequestHideNative = { carPlayManager.onRequestHideNativeOriginal() },
                            onConfirmHideNativeFromSwitch = { carPlayManager.onConfirmHideNativeFromDialog() },
                            onCancelHideNativeFromSwitch = { carPlayManager.onCancelHideNativeFromDialog() },
                            onConfirmHideNativeExplain = { carPlayManager.onConfirmHideNativeExplain() },
                            onConfirmRestoreNativeOnSwitch = { carPlayManager.onConfirmRestoreNativeOnSwitch() },
                            onDismissDialog = { carPlayManager.onDismissDialog() },
                            onOpenCarPlay = { carPlayManager.openSelectedCarPlay() },
                            onToggleConnection = { carPlayManager.toggleCompanionConnection() },
                            onApplyConfig = { carPlayManager.applyCompanionConfig(it) },
                            onReconnectSession = { carPlayManager.reconnectCompanionSession() },
                            onRestoreOriginalCarPlay = { carPlayManager.restoreOriginalCarPlayAsync() },
                        )
                    },
                )
            }
        }
    }

    val route: ShellRoute get() = uiState.activeRoute

    fun setVisible(visible: Boolean) {
        view.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible) {
            refreshState()
        }
    }

    fun setRoute(next: ShellRoute) {
        if (uiState.activeRoute == next) return
        uiState = uiState.copy(activeRoute = next)
        onRouteChanged.accept(next)
    }

    fun updateBackdrop(palette: ThemeManager.Palette, rawWallpaper: Bitmap?) {
        isDarkTheme = !palette.light
        gradientColors = when (theme.background()) {
            ThemeManager.Background.OCEAN -> if (palette.light) {
                listOf(Color(0xFFB3E4EF), Color(palette.base), Color(0xFFC9D6FB))
            } else {
                listOf(Color(0xFF084858), Color(palette.base), Color(0xFF172550))
            }
            ThemeManager.Background.DUSK -> if (palette.light) {
                listOf(Color(0xFFF9D8C1), Color(palette.base), Color(0xFFC9D6FB))
            } else {
                listOf(Color(0xFF573044), Color(palette.base), Color(0xFF172550))
            }
            else -> null
        }
        if (theme.background() == ThemeManager.Background.IMAGE && rawWallpaper != null) {
            if (lastRawWallpaper !== rawWallpaper) {
                lastRawWallpaper = rawWallpaper
                wallpaperBitmap = preBlurLightweight(rawWallpaper).asImageBitmap()
            }
        } else {
            lastRawWallpaper = null
            wallpaperBitmap = null
        }
    }

    fun updateTelemetry(snapshot: VehicleSnapshot?, speedKmh: Int?, demo: Boolean) {
        latestSnapshot = snapshot
        lastSpeedKmh = speedKmh
        demoMode = demo
        refreshState()
    }

    fun start() {
        if (active) {
            refreshState()
            return
        }
        active = true
        commands.listen(commandListener)
        startMediaListener()
        handler.removeCallbacks(clockTick)
        clockTick.run()
    }

    fun stop() {
        active = false
        handler.removeCallbacks(clockTick)
        commands.remove(commandListener)
        stopMediaListener()
    }

    private fun startMediaListener() {
        stopMediaListener()
        val mgr = sessions ?: return
        val component = ComponentName(activity, MediaAccess::class.java)
        try {
            mgr.addOnActiveSessionsChangedListener(sessionsChanged, component)
            mediaListening = true
            selectMediaController(mgr.getActiveSessions(component))
        } catch (_: RuntimeException) {
            stopMediaListener()
        }
    }

    private fun stopMediaListener() {
        if (mediaListening) {
            mediaListening = false
            try {
                sessions?.removeOnActiveSessionsChangedListener(sessionsChanged)
            } catch (_: RuntimeException) {
                // Acesso de notificação revogado.
            }
        }
        try {
            currentMedia?.unregisterCallback(mediaCallback)
        } catch (_: RuntimeException) {
            // Ignora callback já liberado.
        }
        currentMedia = null
    }

    private fun selectMediaController(list: List<MediaController>?) {
        if (!mediaListening) return
        try {
            currentMedia?.unregisterCallback(mediaCallback)
        } catch (_: RuntimeException) {
            // Ignora.
        }
        currentMedia = null
        try {
            if (list != null) {
                for (candidate in list) {
                    if (currentMedia == null) currentMedia = candidate
                    if (isPlaying(candidate.playbackState)) {
                        currentMedia = candidate
                        break
                    }
                }
            }
            currentMedia?.registerCallback(mediaCallback)
        } catch (_: RuntimeException) {
            currentMedia = null
        }
        refreshState()
    }

    private fun isPlaying(state: PlaybackState?): Boolean =
        state != null && state.state == PlaybackState.STATE_PLAYING

    private fun stepTemp(op: Operation, delta: Int) {
        val fan = commands.get(Operation.FAN)
        if (fan == 0) {
            sendCommand(Operation.FAN, 8)
            return
        }
        val current = commands.get(op)
        val next = (current + delta).coerceIn(commands.min, commands.max)
        sendCommand(op, next)
    }

    private fun toggleAc() {
        val fan = commands.get(Operation.FAN)
        sendCommand(Operation.FAN, if (fan == 0) 8 else 0)
    }

    private fun toggleDefrost() {
        val on = commands.on(Operation.FRONT) || commands.on(Operation.REAR)
        sendCommand(Operation.FRONT, if (on) 0 else 1)
    }

    private fun toggleRecirculate() {
        val inside = commands.on(Operation.RECIRCULATE)
        sendCommand(Operation.RECIRCULATE, if (inside) 0 else 1)
    }

    private fun sendCommand(op: Operation, value: Int) {
        if (commands.command(op, value) == CommandResult.BLOCKED && commands.message.isNotEmpty()) {
            Toast.makeText(activity, commands.message, Toast.LENGTH_SHORT).show()
        }
        refreshState()
    }

    private fun openMediaApp() {
        val ctrl = currentMedia
        if (ctrl != null) {
            try {
                val pending = ctrl.sessionActivity
                if (pending != null) {
                    pending.send()
                    return
                }
            } catch (_: Exception) {
                // Fallback para launch intent do pacote do player.
            }
            val pkg = runCatching { ctrl.packageName }.getOrNull()
            if (!pkg.isNullOrBlank() && launchPackage(pkg)) return
        }
        if (!launchPackage("com.byd.mediacenter")) {
            Toast.makeText(activity, "Nenhum app de música aberto", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchPackage(packageName: String): Boolean = try {
        val intent = activity.packageManager.getLaunchIntentForPackage(packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent != null) {
            activity.startActivity(intent)
            true
        } else {
            false
        }
    } catch (_: RuntimeException) {
        false
    }

    private fun dispatchPlayPause() {
        try {
            val down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            val up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            val ctrl = currentMedia
            if (ctrl != null && ctrl.dispatchMediaButtonEvent(down)) {
                ctrl.dispatchMediaButtonEvent(up)
            } else {
                val audio = activity.getSystemService(AudioManager::class.java)
                audio?.dispatchMediaKeyEvent(down)
                audio?.dispatchMediaKeyEvent(up)
            }
        } catch (_: RuntimeException) {
            Toast.makeText(activity, "Mídia indisponível", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshState() {
        val snap = latestSnapshot ?: commands.current
        val clock = DriverRail.clock(Date(), theme.clock())
        val gearLabel = when {
            demoMode && (lastSpeedKmh ?: 0) > 0 -> "D"
            demoMode -> "P"
            snap?.gear != null -> resolveGearLabel(snap.gear)
            else -> "P"
        }
        val modeLabel = when {
            demoMode -> if ((lastSpeedKmh ?: 0) > 50) "HEV" else "EV"
            snap != null -> resolveDriveModeLabel(snap.dmi?.modeBadgeLabel(), snap.energy)
            else -> ""
        }
        val speedVal = when {
            demoMode -> lastSpeedKmh?.takeIf { it >= 0 }?.let { units.distance(it.toDouble()).roundToInt() }
            snap?.speed != null && snap.speed.isFinite() -> units.distance(snap.speed).roundToInt().coerceAtLeast(0)
            else -> lastSpeedKmh?.takeIf { it >= 0 }?.let { units.distance(it.toDouble()).roundToInt() }
        }
        val external = if (demoMode) null else snap?.value(VehicleSignalCatalog.OUTSIDE)
        val outsideText = external?.let { units.temperature(it) } ?: "—"
        val batteryPct = if (demoMode) {
            78
        } else {
            snap?.battery?.takeIf { it.isFinite() }?.roundToInt()?.coerceIn(0, 100)
        }
        val isHybrid = if (demoMode) {
            false
        } else {
            val hasFuelRange = snap?.fuelRange?.let { it.isFinite() && it >= 0.0 } == true
            val hasFuelPct = snap?.fuel?.let { it.isFinite() && it >= 0.0 } == true
            hasFuelRange || hasFuelPct || modeLabel == "HEV"
        }
        val combinedRange = if (isHybrid) {
            val rawKm = resolveCombinedRange(snap?.electricRange, snap?.fuelRange)
            rawKm?.let { units.distance(it).roundToInt().coerceAtLeast(0) }
        } else {
            null
        }
        val isCharging = if (demoMode) {
            false
        } else {
            snap?.dmi?.acCharging == true || snap?.charging == 1.0
        }
        val btConnectedName = if (demoMode) "iPhone 15 Pro" else readConnectedBluetoothDeviceName()

        val (wifi, cell) = readNetworkFlags()
        val wifiLevel = if (demoMode) 3 else if (wifi) readWifiSignalLevel() else 0
        val cellLevel = if (demoMode) 4 else if (cell) readCellSignalLevel() else 0
        val bt = readBluetoothEnabled()
        val gps = readGpsEnabled()
        val airplane = readAirplaneMode()

        var title = ""
        var playing = false
        try {
            val ctrl = currentMedia
            if (ctrl != null) {
                title = ctrl.metadata?.description?.title?.toString().orEmpty()
                playing = isPlaying(ctrl.playbackState)
            }
        } catch (_: RuntimeException) {
            title = ""
            playing = false
        }

        val dualZone = commands.visible(Operation.PASSENGER) && commands.visible(Operation.DRIVER)
        val fan = commands.get(Operation.FAN)

        uiState = uiState.copy(
            clockText = clock,
            gearLabel = gearLabel,
            driveModeLabel = modeLabel,
            speedKmh = speedVal,
            speedUnitLabel = if (units.miles()) "mph" else "km/h",
            distanceUnitLabel = units.length(),
            connectedDeviceName = btConnectedName,
            connectedViaCarPlay = false,
            outsideTempText = outsideText,
            isHybrid = isHybrid,
            batteryPercent = batteryPct,
            combinedRange = combinedRange,
            isCharging = isCharging,
            wifiConnected = wifi,
            wifiSignalLevel = wifiLevel,
            bluetoothEnabled = if (demoMode && !airplane) true else bt,
            gpsEnabled = gps,
            cellConnected = cell,
            cellSignalLevel = cellLevel,
            airplaneMode = airplane,
            valetActive = ValetManager.shared(activity).isActive,
            dualZone = dualZone,
            climateKnown = commands.known(Operation.DRIVER),
            fanLevel = fan,
            driverTemp = commands.get(Operation.DRIVER).takeIf { it > 0 } ?: 22,
            passengerTemp = commands.get(Operation.PASSENGER).takeIf { it > 0 } ?: 22,
            tempUnitFahrenheit = units.fahrenheit(),
            acOn = fan > 0,
            defrostOn = commands.on(Operation.FRONT) || commands.on(Operation.REAR),
            recirculateOn = commands.on(Operation.RECIRCULATE),
            mediaTitle = title,
            mediaPlaying = playing,
        )
    }

    private fun readNetworkFlags(): Pair<Boolean, Boolean> = try {
        val cm = activity.getSystemService(ConnectivityManager::class.java)
        var wifi = false
        var cell = false
        cm?.allNetworks?.forEach { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@forEach
            wifi = wifi || caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            cell = cell || caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        }
        wifi to cell
    } catch (_: RuntimeException) {
        false to false
    }

    private fun readWifiSignalLevel(): Int = try {
        val wm = activity.applicationContext.getSystemService(WifiManager::class.java)
        @Suppress("DEPRECATION")
        val rssi = wm?.connectionInfo?.rssi ?: return 3
        when {
            rssi >= -55 -> 3
            rssi >= -68 -> 2
            rssi >= -82 -> 1
            else -> 0
        }
    } catch (_: RuntimeException) {
        3
    }

    private fun readCellSignalLevel(): Int = try {
        if (Build.VERSION.SDK_INT >= 28) {
            val tm = activity.getSystemService(TelephonyManager::class.java)
            tm?.signalStrength?.level?.coerceIn(0, 4) ?: 4
        } else {
            4
        }
    } catch (_: RuntimeException) {
        4
    }

    private fun readBluetoothEnabled(): Boolean = try {
        val mgr = activity.getSystemService(BluetoothManager::class.java)
        val adapter: BluetoothAdapter? = mgr?.adapter
        if (adapter != null && (
                Build.VERSION.SDK_INT < 31 ||
                    activity.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                )
        ) {
            adapter.isEnabled
        } else {
            false
        }
    } catch (_: RuntimeException) {
        false
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun readConnectedBluetoothDeviceName(): String? = try {
        if (Build.VERSION.SDK_INT >= 31 &&
            activity.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            null
        } else {
            val mgr = activity.getSystemService(BluetoothManager::class.java)
            val adapter = mgr?.adapter
            if (adapter == null || !adapter.isEnabled) {
                null
            } else {
                // 1) Verifica perfis padrão via BluetoothManager (GATT / GATT_SERVER).
                val direct = listOf(BluetoothProfile.GATT, BluetoothProfile.GATT_SERVER)
                    .asSequence()
                    .flatMap { profile ->
                        runCatching { mgr.getConnectedDevices(profile) }.getOrDefault(emptyList()).asSequence()
                    }
                    .mapNotNull { dev -> dev.name?.trim()?.takeIf { it.isNotEmpty() } }
                    .firstOrNull()
                if (direct != null) {
                    direct
                } else {
                    // 2) Fallback seguro em dispositivos pareados verificando `isConnected()` (A2DP/HFP).
                    adapter.bondedDevices?.firstOrNull { device ->
                        runCatching {
                            device.javaClass.getMethod("isConnected").invoke(device) == true
                        }.getOrDefault(false) && !device.name.isNullOrBlank()
                    }?.name?.trim()
                }
            }
        }
    } catch (_: RuntimeException) {
        null
    }

    private fun readGpsEnabled(): Boolean = try {
        activity.getSystemService(LocationManager::class.java)
            ?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
    } catch (_: RuntimeException) {
        false
    }

    private fun readAirplaneMode(): Boolean = try {
        Settings.Global.getInt(activity.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
    } catch (_: RuntimeException) {
        false
    }

    private fun preBlurLightweight(source: Bitmap): Bitmap {
        // Cache único leve (downscale + upscale suave) para efeito fosco contínuo a 60 fps.
        val maxSide = 96
        val longest = maxOf(source.width, source.height).coerceAtLeast(1)
        val scale = (maxSide.toFloat() / longest.toFloat()).coerceAtMost(1f)
        val targetW = (source.width * scale).roundToInt().coerceAtLeast(1)
        val targetH = (source.height * scale).roundToInt().coerceAtLeast(1)
        val tiny = Bitmap.createScaledBitmap(source, targetW, targetH, true)
        return tiny
    }

    companion object {
        @JvmStatic
        fun createWelcomeOverlay(
            context: Context,
            onContinue: Runnable,
        ): ComposeView = ComposeView(context).apply {
            id = View.generateViewId()
            isClickable = true
            isFocusable = true
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                DashboardTheme {
                    val darkTheme = LocalBydDarkTheme.current
                    val backdrop = rememberGlobalWallpaperBackdrop(
                        isInnerScreen = true,
                        darkTheme = darkTheme,
                    )
                    val fallbackPainter = if (backdrop.bitmap == null) {
                        backdrop.fallbackDrawableRes?.let { painterResource(it) }
                    } else {
                        null
                    }
                    WelcomeScreen(
                        entry = ReleaseNotesCatalog.current,
                        wallpaperBitmap = backdrop.bitmap,
                        wallpaperPainter = fallbackPainter,
                        gradientColors = if (backdrop.bitmap == null && fallbackPainter == null) {
                            backdrop.gradientColors
                        } else {
                            null
                        },
                        darkTheme = darkTheme,
                        onContinue = { onContinue.run() },
                    )
                }
            }
        }
    }
}
