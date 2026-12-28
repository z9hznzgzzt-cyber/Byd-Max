package com.bydmax.app.carplay

import com.bydmax.app.adb.AdbEchoResult
import com.bydmax.app.adb.AdbKeyInfo
import com.bydmax.app.adb.AdbSafetyStatus
import com.bydmax.app.adb.AdbSession
import com.bydmax.app.adb.AdbShellResult
import com.bydmax.app.adb.LocalAdbTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Version077CarPlayProviderTest {

    @Test
    fun contractConstantsAndArtworkBoundsMatchBridgeV1() {
        assertEquals(1, CarPlayBridgeContract.PROTOCOL_VERSION)
        assertEquals("com.bydmax.carplay.action.BIND_BRIDGE_V1", CarPlayBridgeContract.BIND_ACTION)
        assertEquals("com.bydmax.permission.CARPLAY_BRIDGE", CarPlayBridgeContract.PERMISSION_NAME)
        assertEquals(64 * 1024, CarPlayBridgeContract.MAX_ARTWORK_BYTES)
        assertEquals("com.bydmax.carplay", CarPlayProviders.UPDATED_CARPLAY_PACKAGE)
        assertEquals("com.shihab.diplay", CarPlayProviders.DIPLAY_PACKAGE)
        assertEquals("com.byd.carplay.ui", CarPlayProviders.STOCK_CARPLAY_PACKAGE)

        val oversized = ByteArray(CarPlayBridgeContract.MAX_ARTWORK_BYTES + 1) { 0x01 }
        val media = CompanionNowPlaying.fromMap(
            mapOf(
                CarPlayBridgeContract.KEY_MEDIA_TITLE to "Track",
                CarPlayBridgeContract.KEY_MEDIA_ARTIST to "Artist",
                CarPlayBridgeContract.KEY_MEDIA_ARTWORK_JPEG to oversized,
            ),
        )
        assertNull(media.artworkJpeg)
        assertTrue(media.artworkTruncated)
    }

    @Test
    fun restoreOriginalButtonDisabledOnIntactNativeAndEnabledAfterSwitchOrHide() {
        val intact = CarPlayProviderUiState(
            selection = CarPlayProviderSelection(CarPlayProviderType.NATIVE),
            stockCarPlayStatus = StockCarPlayStatus.ACTIVE,
            hasSwitchedFromNative = false,
            hasHiddenNative = false,
        )
        assertFalse(intact.isRestoreOriginalEnabled)
        assertFalse(intact.showHideNativeButton)

        val switched = intact.copy(
            selection = CarPlayProviderSelection(CarPlayProviderType.UPDATED),
            hasSwitchedFromNative = true,
        )
        assertTrue(switched.isRestoreOriginalEnabled)
        assertTrue(switched.showHideNativeButton)

        val hiddenNative = intact.copy(
            hasHiddenNative = true,
            stockCarPlayStatus = StockCarPlayStatus.PAUSED,
        )
        assertTrue(hiddenNative.isRestoreOriginalEnabled)
        assertFalse(hiddenNative.showHideNativeButton)

        val dismissedOffer = intact.copy(hideNativeOfferDismissed = true)
        assertTrue(dismissedOffer.showHideNativeButton)
        assertFalse(dismissedOffer.isRestoreOriginalEnabled)
    }

    @Test
    fun switchFromNativeShowsPopupAndCancelKeepsNativeActiveWithHideButton() {
        val env = createTestEnv(stockStatus = StockCarPlayStatus.ACTIVE)
        env.manager.refresh()

        assertEquals(CarPlayProviderType.NATIVE, env.manager.uiState.value.selection.type)
        assertFalse(env.manager.uiState.value.isRestoreOriginalEnabled)
        assertFalse(env.manager.uiState.value.showHideNativeButton)

        // Trocar de Nativo para Atualizado abre pop-up perguntando se deseja ocultar o Nativo
        env.manager.onSelectProvider(CarPlayProviderType.UPDATED)
        val dialog = env.manager.uiState.value.activeDialog
        assertTrue(dialog is CarPlayDialog.ConfirmHideNativeOnSwitch)
        assertEquals(CarPlayProviderType.UPDATED, (dialog as CarPlayDialog.ConfirmHideNativeOnSwitch).targetType)

        // Cancelar mantém o Nativo ativo (zero pause ADB) e passa a exibir "Ocultar CarPlay Original"
        env.manager.onCancelHideNativeFromDialog()
        assertNull(env.manager.uiState.value.activeDialog)
        assertEquals(StockCarPlayStatus.ACTIVE, env.manager.uiState.value.stockCarPlayStatus)
        assertFalse(env.shellTransport.executedCommands.any { it.contains("pm uninstall") })
        assertTrue(env.manager.uiState.value.showHideNativeButton)
        assertTrue(env.manager.uiState.value.isRestoreOriginalEnabled)
        assertEquals(CarPlayProviderType.UPDATED, env.manager.uiState.value.selection.type)
        assertTrue(env.ipcTransport.bindCalls > 0)
    }

    @Test
    fun hideOriginalButtonRequiresExplainPopupBeforePausingNative() {
        val env = createTestEnv(stockStatus = StockCarPlayStatus.ACTIVE)
        env.manager.refresh()

        env.manager.onSelectProvider(CarPlayProviderType.OTHER)
        env.manager.onCancelHideNativeFromDialog()
        assertTrue(env.manager.uiState.value.showHideNativeButton)
        assertFalse(env.shellTransport.executedCommands.any { it.contains("pm uninstall") })

        // Tocar em "Ocultar CarPlay Original" apenas abre o pop-up explicativo
        env.manager.onRequestHideNativeOriginal()
        assertEquals(CarPlayDialog.ConfirmHideNativeExplain, env.manager.uiState.value.activeDialog)
        assertFalse(env.shellTransport.executedCommands.any { it.contains("pm uninstall") })

        // Cancelar o pop-up explicativo não oculta nada
        env.manager.onDismissDialog()
        assertNull(env.manager.uiState.value.activeDialog)
        assertFalse(env.shellTransport.executedCommands.any { it.contains("pm uninstall") })

        // Confirmar ciência executa pauseStockCarPlay
        env.manager.onRequestHideNativeOriginal()
        env.manager.onConfirmHideNativeExplain()
        assertTrue(env.shellTransport.executedCommands.contains("am force-stop com.byd.carplay.ui"))
        assertTrue(env.shellTransport.executedCommands.contains("pm uninstall -k --user 0 com.byd.carplay.ui"))
        assertTrue(env.manager.uiState.value.hasHiddenNative)
        assertTrue(env.manager.uiState.value.isRestoreOriginalEnabled)
    }

    @Test
    fun switchBackToNativeAsksRestoreAndCallsPrepareHandoverBeforeStockRestore() {
        val env = createTestEnv(stockStatus = StockCarPlayStatus.ACTIVE)
        env.manager.refresh()

        // Entra em CarPlay Atualizado confirmando ocultar nativo
        env.manager.onSelectProvider(CarPlayProviderType.UPDATED)
        env.manager.onConfirmHideNativeFromDialog()
        env.stockStatus = StockCarPlayStatus.PAUSED
        env.manager.refresh()

        assertEquals(CarPlayProviderType.UPDATED, env.manager.uiState.value.selection.type)
        assertEquals(CarPlayIntegrationMode.INTEGRATED, env.manager.uiState.value.integrationMode)
        assertTrue(env.ipcTransport.isBound())
        env.shellTransport.executedCommands.clear()
        env.sleeps.clear()
        env.events.clear()

        // Trocar de volta para Nativo abre pop-up perguntando se deseja restaurar o CarPlay Original
        env.manager.onSelectProvider(CarPlayProviderType.NATIVE)
        assertEquals(CarPlayDialog.ConfirmRestoreNativeOnSwitch, env.manager.uiState.value.activeDialog)

        // Cancelar mantém CarPlay Atualizado
        env.manager.onDismissDialog()
        assertEquals(CarPlayProviderType.UPDATED, env.manager.uiState.value.selection.type)

        // Confirmar chama prepareHandoverToStock() ANTES da restauração segura com ciclo BT de 3 s
        env.manager.onSelectProvider(CarPlayProviderType.NATIVE)
        env.stockStatus = StockCarPlayStatus.ACTIVE
        env.manager.onConfirmRestoreNativeOnSwitch()

        assertTrue("prepareHandoverToStock deve ser chamado", env.ipcTransport.prepareHandoverCalls > 0)
        assertEquals("ipc.prepareHandover", env.events.first())
        assertTrue(env.events.indexOf("ipc.prepareHandover") < env.events.indexOfFirst { it.startsWith("adb:") })
        assertEquals(listOf(StockCarPlayManager.BLUETOOTH_CYCLE_DELAY_MS), env.sleeps)
        assertEquals(CarPlayProviderType.NATIVE, env.manager.uiState.value.selection.type)
        assertFalse(env.manager.uiState.value.hasSwitchedFromNative)
        assertFalse(env.manager.uiState.value.hasHiddenNative)
        assertFalse(env.manager.uiState.value.isRestoreOriginalEnabled)
        assertFalse(env.ipcTransport.isBound())
    }

    @Test
    fun otherProviderUsesSimpleHandoffWithoutIpcBind() {
        val customApp = InstalledCarPlayApp(
            packageName = "com.example.carplay",
            label = "CarPlay Alt",
            versionName = "2.0.0",
        )
        val env = createTestEnv(
            stockStatus = StockCarPlayStatus.PAUSED,
            otherApps = listOf(
                InstalledCarPlayApp(CarPlayProviders.DIPLAY_PACKAGE, "DiPlay", "1.2.3", isDiPlay = true),
                customApp,
            ),
        )
        env.manager.refresh()

        env.manager.onSelectProvider(CarPlayProviderType.OTHER)
        assertEquals(CarPlayProviderType.OTHER, env.manager.uiState.value.selection.type)
        assertEquals(CarPlayIntegrationMode.EXTERNAL_HANDOFF, env.manager.uiState.value.integrationMode)
        assertEquals(0, env.ipcTransport.bindCalls)
        assertFalse(env.manager.uiState.value.isIntegrated)

        // Troca para outro app instalado e abre via handoff simples
        env.manager.onSelectOtherApp(customApp)
        assertEquals("com.example.carplay", env.manager.uiState.value.selection.resolvedPackage())
        assertTrue(env.manager.openSelectedCarPlay())
        assertEquals(listOf("com.example.carplay"), env.launchedPackages)
        assertTrue(env.yieldReasons.contains("open_other_carplay"))
        assertEquals(0, env.ipcTransport.bindCalls)
    }

    @Test
    fun configRoundTripClusterTargetAndLiveCallbacksWorkDeterministically() {
        val env = createTestEnv(stockStatus = StockCarPlayStatus.PAUSED)
        env.manager.refresh()
        env.manager.onSelectProvider(CarPlayProviderType.UPDATED)
        assertEquals(CompanionConnectionState.CONNECTED, env.manager.uiState.value.companionConnection)

        // Live callbacks: Now Playing, TURN, HealthWarning e sessão
        env.ipcTransport.emitSession(
            CompanionSessionState(state = "CONNECTED", stateCode = 3, phoneName = "iPhone 16 Pro"),
        )
        env.ipcTransport.emitNowPlaying(
            CompanionNowPlaying(title = "Tempo Perdido", artist = "Legião Urbana", isPlaying = true),
        )
        env.ipcTransport.emitTurn(
            CompanionTurnMetadata(active = true, nextRoad = "Av. Paulista", distanceMeters = 350),
        )
        env.ipcTransport.emitWarning(
            CompanionHealthWarning(code = "WIFI_BUSY", message = "Canal Wi-Fi congestionado"),
        )

        val live = env.manager.uiState.value
        assertTrue(live.companionSession.isConnected)
        assertEquals("iPhone 16 Pro", live.companionSession.phoneName)
        assertEquals("Tempo Perdido", live.companionNowPlaying.title)
        assertTrue(live.companionTurn.active)
        assertEquals("Av. Paulista", live.companionTurn.nextRoad)
        assertEquals("WIFI_BUSY", live.companionWarning?.code)

        // Round-trip getConfig / applyConfig com clamping de limites
        val newConfig = CompanionConfig(
            autoStart = true,
            transportMode = "CAR_HOTSPOT",
            displayScalePercent = 240, // clamped to 160
            displayFps = 25, // clamped to 30
            displayWidthPhysicalMm = 80, // clamped to 100
            weakDeviceMode = true,
            audioFocusEnabled = false,
            mainBufferedAudioEnabled = true,
            microphoneEnabled = true,
            microphoneOpusEnabled = false,
            suspendCarBluetooth = true,
            clusterProjectionShape = "full",
            selectedClusterRoute = "DILINK3_AUTOCONTAINER",
            steeringWheelCallsEnabled = false,
        )
        assertTrue(env.manager.applyCompanionConfig(newConfig))
        val roundTripped = CompanionConfig.fromMap(env.ipcTransport.storedConfig.toMap())
        assertEquals(160, roundTripped.displayScalePercent)
        assertEquals(30, roundTripped.displayFps)
        assertEquals(100, roundTripped.displayWidthPhysicalMm)
        assertTrue(roundTripped.autoStart)
        assertTrue(roundTripped.weakDeviceMode)
        assertEquals("full", roundTripped.clusterProjectionShape)
        assertEquals("DILINK3_AUTOCONTAINER", roundTripped.selectedClusterRoute)
        assertFalse(roundTripped.steeringWheelCallsEnabled)

        // setClusterTarget / releaseClusterTarget (pronto para a 0.7.8)
        val target = CompanionClusterTarget(
            displayId = 1,
            widthPx = 1920,
            heightPx = 720,
            fullScreenRccActive = true,
            safeLeftPx = 120,
            safeTopPx = 40,
            safeRightPx = 120,
            safeBottomPx = 30,
            requestedRoute = "DILINK3_AUTOCONTAINER",
        )
        assertTrue(env.manager.setClusterTarget(target))
        assertEquals(target, env.companionClient.lastClusterTarget.value)
        assertEquals(target, CompanionClusterTarget.fromMap(target.toMap()))
        assertTrue(env.manager.releaseClusterTarget())
        assertNull(env.companionClient.lastClusterTarget.value)

        // DeathRecipient / binder death transition
        env.ipcTransport.simulateBinderDeath()
        assertEquals(CompanionConnectionState.DEAD, env.manager.uiState.value.companionConnection)
        assertNotNull(env.manager.uiState.value.companionSession.errorMessage)
    }

    @Test
    fun firstConnectToAlternativePromptsHideNativeOnceWhenStockIsActive() {
        val prefs = InMemoryCarPlayProviderPreferencesStore(
            initialSelection = CarPlayProviderSelection(CarPlayProviderType.OTHER),
        )
        val env = createTestEnv(stockStatus = StockCarPlayStatus.ACTIVE, prefsStore = prefs)
        env.manager.refresh()

        assertFalse(env.manager.openSelectedCarPlay())
        val dialog = env.manager.uiState.value.activeDialog
        assertTrue(dialog is CarPlayDialog.ConfirmHideNativeOnSwitch)
        assertTrue((dialog as CarPlayDialog.ConfirmHideNativeOnSwitch).isFirstConnect)

        // Cancelar mantém nativo ativo e não insiste novamente na próxima abertura
        env.manager.onCancelHideNativeFromDialog()
        assertTrue(env.manager.uiState.value.showHideNativeButton)
        assertTrue(env.manager.openSelectedCarPlay())
        assertEquals(listOf(CarPlayProviders.DIPLAY_PACKAGE), env.launchedPackages)
    }

    @Test
    fun stockCarPlayManagerOptionalHandoverHookInvokedBeforeRestoreCommands() {
        val order = mutableListOf<String>()
        val transport = RecordingShellTransport(order)
        val manager = StockCarPlayManager(
            sessionProvider = { AdbSession(transport = transport) },
            safetyProvider = { AdbSafetyStatus(moving = false, simulation = false) },
            sleepMs = {},
            prepareHandoverToStock = {
                order.add("hook.prepareHandover")
                true
            },
        )
        val res = manager.restoreStockCarPlay()
        assertTrue(res.success)
        assertEquals("hook.prepareHandover", order.first())
        assertEquals("adb:am force-stop com.shihab.diplay", order[1])
    }

    private data class TestEnv(
        val manager: CarPlayProviderManager,
        val companionClient: CarPlayCompanionClient,
        val ipcTransport: FakeBridgeTransport,
        val shellTransport: RecordingShellTransport,
        val events: MutableList<String>,
        val sleeps: MutableList<Long>,
        val launchedPackages: MutableList<String>,
        val yieldReasons: MutableList<String>,
        var stockStatus: StockCarPlayStatus,
    )

    private fun createTestEnv(
        stockStatus: StockCarPlayStatus,
        otherApps: List<InstalledCarPlayApp> = listOf(
            InstalledCarPlayApp(CarPlayProviders.DIPLAY_PACKAGE, "DiPlay", "1.2.3", isDiPlay = true),
        ),
        prefsStore: CarPlayProviderPreferencesStore = InMemoryCarPlayProviderPreferencesStore(),
    ): TestEnv {
        val events = mutableListOf<String>()
        val sleeps = mutableListOf<Long>()
        val launchedPackages = mutableListOf<String>()
        val yieldReasons = mutableListOf<String>()
        val shellTransport = RecordingShellTransport(events)
        val ipcTransport = FakeBridgeTransport(events)
        val companionClient = CarPlayCompanionClient(ipcTransport)
        val stockManager = StockCarPlayManager(
            sessionProvider = { AdbSession(transport = shellTransport) },
            safetyProvider = { AdbSafetyStatus(moving = false, simulation = false) },
            snapshotStore = InMemoryCarPlayBridgeSnapshotStore(),
            sleepMs = { sleeps.add(it) },
            clockMs = { 1_766_671_200_000L },
        )
        lateinit var env: TestEnv
        val manager = CarPlayProviderManager(
            preferencesStore = prefsStore,
            companionClient = companionClient,
            stockCarPlayManager = stockManager,
            bluetoothInhibitor = CarPlayBluetoothInhibitor(sdkIntProvider = { 29 }),
            stockStatusProvider = { env.stockStatus },
            updatedAppInfoProvider = {
                InstalledCarPlayApp(CarPlayProviders.UPDATED_CARPLAY_PACKAGE, "CarPlay Atualizado", "1.0.0")
            },
            otherAppsProvider = { otherApps },
            adbStatusProvider = { Triple(true, "Conectado", 5555) },
            appleCarPlayModeProvider = { false },
            launchPackageAction = { pkg ->
                launchedPackages.add(pkg)
                true
            },
            yieldClusterAction = { reason -> yieldReasons.add(reason) },
            executor = null,
        )
        env = TestEnv(
            manager = manager,
            companionClient = companionClient,
            ipcTransport = ipcTransport,
            shellTransport = shellTransport,
            events = events,
            sleeps = sleeps,
            launchedPackages = launchedPackages,
            yieldReasons = yieldReasons,
            stockStatus = stockStatus,
        )
        return env
    }

    private class FakeBridgeTransport(
        private val events: MutableList<String>,
    ) : CarPlayBridgeTransport {
        private var bound = false
        private var listener: CarPlayBridgeListener? = null
        var bindCalls = 0
        var prepareHandoverCalls = 0
        var storedConfig = CompanionConfig()
        var currentSession = CompanionSessionState()
        var lastClusterTarget: CompanionClusterTarget? = null
        var capabilitiesValue = CompanionCapabilities(
            protocolVersion = 1,
            generation = "DILINK_3",
            detectionSource = "SYSTEM_VERSION",
            allowedRoutes = listOf("NONE", "DILINK3_AUTOCONTAINER", "DILINK3_AMAP_SIMPLE_NAVI"),
            capabilities = listOf("CLUSTER_AUTOCONTAINER", "PROJECTION_SHAPE_SWITCH", "WHEEL_CALL_KEY_BROADCAST"),
            supportsClusterTarget = true,
            supportsSafeInsets = true,
        )

        override fun bind(listener: CarPlayBridgeListener): Boolean {
            bindCalls++
            this.listener = listener
            bound = true
            listener.onConnected(capabilitiesValue, currentSession, storedConfig)
            return true
        }

        override fun unbind() {
            bound = false
            listener = null
        }

        override fun isBound(): Boolean = bound
        override fun getProtocolVersion(): Int = 1
        override fun getCapabilities(): CompanionCapabilities = capabilitiesValue
        override fun getCurrentSessionState(): CompanionSessionState = currentSession
        override fun getConfig(): CompanionConfig = storedConfig
        override fun applyConfig(config: CompanionConfig): Boolean {
            storedConfig = config.normalized()
            return true
        }
        override fun openMainDisplay(): Boolean = true
        override fun openSettings(): Boolean = true
        override fun connect(transportMode: Int): Boolean {
            currentSession = currentSession.copy(state = "CONNECTING", transportModeCode = transportMode)
            return true
        }
        override fun disconnect(): Boolean {
            currentSession = currentSession.copy(state = "IDLE")
            return true
        }
        override fun prepareHandoverToStock(): Boolean {
            prepareHandoverCalls++
            events.add("ipc.prepareHandover")
            return true
        }
        override fun setClusterTarget(target: CompanionClusterTarget): Boolean {
            lastClusterTarget = target
            return true
        }
        override fun releaseClusterTarget(): Boolean {
            lastClusterTarget = null
            return true
        }

        fun emitSession(state: CompanionSessionState) {
            currentSession = state
            listener?.onSessionStateChanged(state)
        }
        fun emitNowPlaying(media: CompanionNowPlaying) {
            listener?.onNowPlayingChanged(media)
        }
        fun emitTurn(turn: CompanionTurnMetadata) {
            listener?.onTurnMetadata(turn)
        }
        fun emitWarning(warning: CompanionHealthWarning) {
            listener?.onHealthWarning(warning)
        }
        fun simulateBinderDeath() {
            bound = false
            listener?.onDisconnected(died = true, reason = "Binder morreu")
        }
    }

    private class RecordingShellTransport(
        private val events: MutableList<String>,
    ) : LocalAdbTransport {
        val executedCommands = mutableListOf<String>()

        override fun ensureKeyPair() = AdbKeyInfo(ready = true, fingerprint = "AA:BB:CC:DD")
        override fun discoverPort() = 5555
        override fun probePort(host: String, port: Int, timeoutMs: Int) = true
        override fun connectAndEcho(host: String, port: Int, timeoutMs: Int) = AdbEchoResult.Success("ok")
        override fun runShell(host: String, port: Int, command: String, timeoutMs: Int): AdbShellResult {
            executedCommands.add(command)
            events.add("adb:$command")
            return AdbShellResult(exitCode = 0, stdout = "Success")
        }
    }
}
