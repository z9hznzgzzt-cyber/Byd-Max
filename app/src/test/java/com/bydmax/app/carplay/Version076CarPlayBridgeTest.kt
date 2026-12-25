package com.bydmax.app.carplay

import com.bydmax.app.adb.AdbEchoResult
import com.bydmax.app.adb.AdbKeyInfo
import com.bydmax.app.adb.AdbSafetyStatus
import com.bydmax.app.adb.AdbSession
import com.bydmax.app.adb.AdbShellResult
import com.bydmax.app.adb.LocalAdbTransport
import com.bydmax.app.cluster.AutoContainerController
import com.bydmax.app.cluster.engine.CloseClassification
import com.bydmax.app.cluster.engine.ClusterMode
import com.bydmax.app.cluster.engine.ClusterProjectionOrchestrator
import com.bydmax.app.cluster.engine.ClusterTransportStrategy
import com.bydmax.app.cluster.engine.InMemoryClusterEnginePrefs
import com.bydmax.app.cluster.engine.TransportResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Version076CarPlayBridgeTest {

    @Test
    fun adbCommandsMatchContractAndNeverTouchSystemPartition() {
        val forceStopStock = StockCarPlayManager.buildForceStopCommand(StockCarPlayManager.STOCK_CARPLAY_PACKAGE)
        val forceStopDiPlay = StockCarPlayManager.buildForceStopCommand(StockCarPlayManager.DIPLAY_PACKAGE)
        val pause = StockCarPlayManager.buildPauseCommand()
        val restore = StockCarPlayManager.buildRestoreCommand()
        val restoreFallback = StockCarPlayManager.buildRestoreFallbackCommand()
        val enable = StockCarPlayManager.buildEnableCommand()
        val btDisable = StockCarPlayManager.buildBluetoothDisableCommand()
        val btEnable = StockCarPlayManager.buildBluetoothEnableCommand()
        val readWriteSettings = StockCarPlayManager.buildReadWriteSettingsCommand()
        val grantWriteSettings = StockCarPlayManager.buildGrantWriteSettingsCommand()

        assertEquals("am force-stop com.byd.carplay.ui", forceStopStock)
        assertEquals("am force-stop com.shihab.diplay", forceStopDiPlay)
        assertEquals("pm uninstall -k --user 0 com.byd.carplay.ui", pause)
        assertEquals("cmd package install-existing --user 0 com.byd.carplay.ui", restore)
        assertEquals("pm install-existing --user 0 com.byd.carplay.ui", restoreFallback)
        assertEquals("pm enable --user 0 com.byd.carplay.ui", enable)
        assertEquals("svc bluetooth disable", btDisable)
        assertEquals("svc bluetooth enable", btEnable)
        assertEquals("appops get com.shihab.diplay WRITE_SETTINGS", readWriteSettings)
        assertEquals("appops set com.shihab.diplay WRITE_SETTINGS allow", grantWriteSettings)

        for (cmd in listOf(
            forceStopStock, forceStopDiPlay, pause, restore, restoreFallback,
            enable, btDisable, btEnable, readWriteSettings, grantWriteSettings,
        )) {
            assertFalse("Comando não pode tocar em /system: $cmd", cmd.contains("/system"))
            assertFalse("Comando não pode tocar em bluedroid: $cmd", cmd.contains("bluedroid"))
            assertFalse("Comando não pode remover APKs de forma irreversível: $cmd", cmd.contains("rm -"))
        }
    }

    @Test
    fun stockCarPlayManagerExecutesSafePauseRestoreFallbackAndGrantWriteSettings() {
        val transport = FakeShellTransport().apply {
            stdoutBySubstring["appops get"] = "No operations.\nDefault mode: default\n"
        }
        val session = AdbSession(transport = transport)
        val snapshotStore = InMemoryCarPlayBridgeSnapshotStore()
        val sleeps = mutableListOf<Long>()
        val manager = StockCarPlayManager(
            sessionProvider = { session },
            safetyProvider = { AdbSafetyStatus(moving = false, simulation = false) },
            snapshotStore = snapshotStore,
            sleepMs = { sleeps.add(it) },
            clockMs = { 1_766_671_200_000L },
        )

        // Pause: lê appops (snapshot), faz `am force-stop com.byd.carplay.ui` ANTES de `pm uninstall -k --user 0`
        val pauseRes = manager.pauseStockCarPlay(currentStatus = StockCarPlayStatus.ACTIVE)
        assertTrue(pauseRes.success)
        assertEquals("pm uninstall -k --user 0 com.byd.carplay.ui", pauseRes.commandExecuted)
        assertEquals(
            listOf(
                "appops get com.shihab.diplay WRITE_SETTINGS",
                "am force-stop com.byd.carplay.ui",
                "pm uninstall -k --user 0 com.byd.carplay.ui",
            ),
            transport.executedCommands,
        )
        assertTrue(pauseRes.message.contains("carplayserv"))
        val savedAfterPause = snapshotStore.load()
        assertEquals(StockCarPlayStatus.ACTIVE, savedAfterPause?.stockStatusBefore)
        assertEquals("default", savedAfterPause?.diPlayWriteSettingsModeBefore)
        assertEquals("pause_stock_carplay", savedAfterPause?.reason)
        assertEquals(1_766_671_200_000L, savedAfterPause?.capturedAtMs)

        // Restore primário ("Restaurar CarPlay original") com sucesso (sem fallback)
        transport.executedCommands.clear()
        sleeps.clear()
        val restorePrimary = manager.restoreStockCarPlay()
        assertTrue(restorePrimary.success)
        assertFalse(restorePrimary.fallbackExecuted)
        assertEquals(
            listOf(
                "am force-stop com.shihab.diplay",
                "cmd package install-existing --user 0 com.byd.carplay.ui",
                "pm enable --user 0 com.byd.carplay.ui",
                "am force-stop com.byd.carplay.ui",
                "svc bluetooth disable",
                "svc bluetooth enable",
            ),
            transport.executedCommands,
        )
        assertEquals(listOf(StockCarPlayManager.BLUETOOTH_CYCLE_DELAY_MS), sleeps)
        assertTrue(restorePrimary.message.contains("carplayserv"))
        assertTrue(restorePrimary.message.contains("pareamentos mantidos"))

        // Restore com falha no primário e force-stop do DiPlay falhando -> segue normalmente e usa fallback `pm`
        transport.executedCommands.clear()
        sleeps.clear()
        transport.failSubstrings.add("am force-stop com.shihab.diplay")
        transport.failSubstrings.add("cmd package install-existing")
        val restoreFallback = manager.restoreStockCarPlay()
        assertTrue(restoreFallback.success)
        assertTrue(restoreFallback.fallbackExecuted)
        assertEquals(
            listOf(
                "am force-stop com.shihab.diplay",
                "cmd package install-existing --user 0 com.byd.carplay.ui",
                "pm install-existing --user 0 com.byd.carplay.ui",
                "pm enable --user 0 com.byd.carplay.ui",
                "am force-stop com.byd.carplay.ui",
                "svc bluetooth disable",
                "svc bluetooth enable",
            ),
            transport.executedCommands,
        )
        assertEquals(listOf(StockCarPlayManager.BLUETOOTH_CYCLE_DELAY_MS), sleeps)

        // Grant WRITE_SETTINGS ao DiPlay (salva snapshot antes)
        transport.executedCommands.clear()
        transport.failSubstrings.clear()
        transport.stdoutBySubstring["appops get"] = "WRITE_SETTINGS: ignore; time=+1m ago\n"
        val grantRes = manager.grantDiPlayWriteSettings(currentStatus = StockCarPlayStatus.ACTIVE)
        assertTrue(grantRes.success)
        assertEquals("appops set com.shihab.diplay WRITE_SETTINGS allow", grantRes.commandExecuted)
        assertEquals(
            listOf(
                "appops get com.shihab.diplay WRITE_SETTINGS",
                "appops set com.shihab.diplay WRITE_SETTINGS allow",
            ),
            transport.executedCommands,
        )
        assertEquals("ignore", snapshotStore.load()?.diPlayWriteSettingsModeBefore)
        assertEquals("grant_write_settings", snapshotStore.load()?.reason)
    }

    @Test
    fun parseAppOpsModeHandlesRealAndroid10Outputs() {
        assertEquals("default", StockCarPlayManager.parseAppOpsMode("No operations.\nDefault mode: default\n"))
        assertEquals("allow", StockCarPlayManager.parseAppOpsMode("WRITE_SETTINGS: allow; time=+2m54s ago\n"))
        assertEquals("ignore", StockCarPlayManager.parseAppOpsMode("WRITE_SETTINGS: ignore\nDefault mode: default"))
        assertEquals("deny", StockCarPlayManager.parseAppOpsMode("Default mode: deny"))
        assertEquals(null, StockCarPlayManager.parseAppOpsMode(""))
    }

    @Test
    fun stockCarPlayManagerRespectsSafetyGateInMotionAndSimulation() {
        val transport = FakeShellTransport()
        val session = AdbSession(transport = transport)

        val movingManager = StockCarPlayManager(
            sessionProvider = { session },
            safetyProvider = { AdbSafetyStatus(moving = true, simulation = false) },
        )
        assertFalse(movingManager.pauseStockCarPlay().success)
        assertFalse(movingManager.restoreStockCarPlay().success)
        assertFalse(movingManager.grantDiPlayWriteSettings().success)
        assertTrue(transport.executedCommands.isEmpty())

        val simManager = StockCarPlayManager(
            sessionProvider = { session },
            safetyProvider = { AdbSafetyStatus(moving = false, simulation = true) },
        )
        assertFalse(simManager.pauseStockCarPlay().success)
        assertTrue(transport.executedCommands.isEmpty())
    }

    @Test
    fun stockCarPlayStatusParserHandlesActivePausedAndMissing() {
        // Via ApplicationInfo.flags + MATCH_UNINSTALLED_PACKAGES
        assertEquals(
            StockCarPlayStatus.ACTIVE,
            StockCarPlayManager.parseStatusFromPackageFlags(
                foundWithUninstalledFlag = true,
                applicationFlags = StockCarPlayManager.FLAG_INSTALLED,
            ),
        )
        assertEquals(
            StockCarPlayStatus.PAUSED,
            StockCarPlayManager.parseStatusFromPackageFlags(
                foundWithUninstalledFlag = true,
                applicationFlags = 0,
            ),
        )
        assertEquals(
            StockCarPlayStatus.MISSING,
            StockCarPlayManager.parseStatusFromPackageFlags(
                foundWithUninstalledFlag = false,
                applicationFlags = StockCarPlayManager.FLAG_INSTALLED,
            ),
        )

        // Via saída `pm list packages --user 0` / `-u --user 0`
        val listWithStock = "package:com.byd.mediacenter\npackage:com.byd.carplay.ui\n"
        val listWithoutStock = "package:com.byd.mediacenter\n"
        assertEquals(
            StockCarPlayStatus.ACTIVE,
            StockCarPlayManager.parseStatusFromPmList(
                installedPackagesOutput = listWithStock,
                includingUninstalledOutput = listWithStock,
            ),
        )
        assertEquals(
            StockCarPlayStatus.PAUSED,
            StockCarPlayManager.parseStatusFromPmList(
                installedPackagesOutput = listWithoutStock,
                includingUninstalledOutput = listWithStock,
            ),
        )
        assertEquals(
            StockCarPlayStatus.MISSING,
            StockCarPlayManager.parseStatusFromPmList(
                installedPackagesOutput = listWithoutStock,
                includingUninstalledOutput = listWithoutStock,
            ),
        )
    }

    @Test
    fun bluetoothInhibitorGuardsApi29AndAlwaysReleasesInFinallyOnApi31Plus() {
        var bridgeCalled = false
        val api29Inhibitor = CarPlayBluetoothInhibitor(
            sdkIntProvider = { 29 },
            bridgeFactory = {
                bridgeCalled = true
                FakeProjectionBridge()
            },
        )
        val avail29 = api29Inhibitor.checkAvailability()
        assertTrue(avail29 is BluetoothInhibitStatus.UnsupportedApi29)
        assertFalse(bridgeCalled)

        var blockRanOn29 = false
        val inhibit29 = api29Inhibitor.withProfileInhibit(device = Any()) {
            blockRanOn29 = true
        }
        assertTrue(blockRanOn29)
        assertTrue(inhibit29 is BluetoothInhibitStatus.UnsupportedApi29)
        assertFalse(bridgeCalled)

        // API 31+: solicita HFP(16) e A2DP(11) e sempre libera em finally mesmo com exceção
        val fakeBridge = FakeProjectionBridge()
        val api31Inhibitor = CarPlayBluetoothInhibitor(
            sdkIntProvider = { 31 },
            bridgeFactory = { fakeBridge },
        )
        assertTrue(api31Inhibitor.checkAvailability() is BluetoothInhibitStatus.Available)

        val status31 = api31Inhibitor.withProfileInhibit(device = "AA:BB:CC:DD:EE:FF") {
            assertEquals(listOf(16, 11), fakeBridge.requested)
            assertTrue(fakeBridge.released.isEmpty())
        }
        assertTrue(status31 is BluetoothInhibitStatus.Released)
        assertEquals(listOf(11, 16), fakeBridge.released)

        // Mesmo se o bloco lançar exceção, releaseBluetoothProfileInhibit é garantido
        val fakeBridgeThrow = FakeProjectionBridge()
        val api33Inhibitor = CarPlayBluetoothInhibitor(
            sdkIntProvider = { 33 },
            bridgeFactory = { fakeBridgeThrow },
        )
        var caught = false
        try {
            api33Inhibitor.withProfileInhibit(device = "11:22:33:44:55:66") {
                throw IllegalStateException("boom")
            }
        } catch (_: IllegalStateException) {
            caught = true
        }
        assertTrue(caught)
        assertEquals(listOf(16, 11), fakeBridgeThrow.requested)
        assertEquals(listOf(11, 16), fakeBridgeThrow.released)
    }

    @Test
    fun appleCarPlayModeYieldsPresentationWithoutSendingStopOrFightingDisplay1() {
        var nowMs = 1_000L
        val prefs = InMemoryClusterEnginePrefs()
        val events = mutableListOf<String>()
        val fakeTransport = object : ClusterTransportStrategy {
            override val id = "fake_qt"
            override val label = "Fake Qt"
            override val supportsSplitScreen = true
            override fun isAvailable() = true
            override fun start(mode: ClusterMode): TransportResult {
                events.add("transport.start:${mode.name}")
                return TransportResult(ok = true, displayId = 1)
            }
            override fun switchMode(mode: ClusterMode): TransportResult {
                events.add("transport.switch:${mode.name}")
                return TransportResult(ok = true, displayId = 1)
            }
            override fun stop(reason: String): TransportResult {
                events.add("transport.stop:$reason")
                return TransportResult(ok = true, displayId = -1)
            }
        }

        val orchestrator = ClusterProjectionOrchestrator(
            prefs = prefs,
            transportProvider = { fakeTransport },
            sendCloseBroadcast = { reason -> events.add("closeBroadcast:$reason") },
            stopWatchdogService = { events.add("stopWatchdog") },
            cancelPendingRecoveries = { events.add("cancelRetries") },
            setOverlayTrigger = { enabled, _ -> events.add("overlay:$enabled") },
            dismissPresentationOnly = { reason -> events.add("dismissPresentationOnly:$reason") },
            elapsedClockMs = { nowMs },
            logSink = {},
        )

        // Inicia projeção própria no displayId=1
        assertTrue(orchestrator.start(ClusterMode.FULL_SCREEN, interactive = true, reason = "user").ok)
        assertTrue(orchestrator.currentState().isActive())
        assertEquals(1, orchestrator.currentState().displayId)
        events.clear()

        // Ao selecionar APPLE_CARPLAY, cede o cluster SEM chamar transport.stop (sem enviar 18 -> 0)
        nowMs = 5_000L
        val handoff = orchestrator.switchMode(ClusterMode.APPLE_CARPLAY, interactive = true, reason = "apple_carplay_handoff")
        assertTrue(handoff.ok)
        assertFalse("Não pode chamar transport.stop (18 -> 0) durante handoff para DiPlay", events.any { it.startsWith("transport.stop") })
        assertTrue(events.contains("stopWatchdog"))
        assertTrue(events.contains("cancelRetries"))
        assertTrue(events.contains("overlay:false"))
        assertTrue(events.contains("dismissPresentationOnly:apple_carplay_handoff"))
        assertFalse(prefs.clusterEnabled)
        assertFalse(prefs.projectionActive)
        assertEquals(-1, prefs.activeDisplayId)
        assertEquals(ClusterMode.APPLE_CARPLAY, prefs.selectedMode)
        assertEquals(ClusterMode.APPLE_CARPLAY, orchestrator.currentState().mode)
        assertFalse(orchestrator.currentState().isActive())

        // Fechamento da Presentation dentro de 15 s é classificado como INTENTIONAL_STOP (sem retry)
        nowMs = 10_000L
        assertEquals(CloseClassification.INTENTIONAL_STOP, orchestrator.onClusterClosed(nowMs))

        // Retorno à projeção própria volta a iniciar normalmente
        events.clear()
        val resumeOwn = orchestrator.switchMode(ClusterMode.FULL_SCREEN, interactive = true, reason = "back_to_bydmax")
        assertTrue(resumeOwn.ok)
        assertTrue(events.contains("transport.start:FULL_SCREEN"))
    }

    @Test
    fun diPlayBridgeManagerExposesStateAndYieldsClusterBeforeOpeningDiPlay() {
        val transport = FakeShellTransport().apply {
            stdoutBySubstring["appops get"] = "Default mode: default\n"
        }
        val snapshotStore = InMemoryCarPlayBridgeSnapshotStore()
        val stockManager = StockCarPlayManager(
            sessionProvider = { AdbSession(transport = transport) },
            safetyProvider = { AdbSafetyStatus(moving = false, simulation = false) },
            snapshotStore = snapshotStore,
            sleepMs = {},
            clockMs = { 1_766_671_500_000L },
        )
        val btInhibitor = CarPlayBluetoothInhibitor(sdkIntProvider = { 29 })
        var diPlayInfo = DiPlayAppInfo(installed = false)
        var launched = false
        val yieldedReasons = mutableListOf<String>()

        val bridge = DiPlayBridgeManager(
            stockCarPlayManager = stockManager,
            bluetoothInhibitor = btInhibitor,
            diPlayInfoProvider = { diPlayInfo },
            stockStatusProvider = { StockCarPlayStatus.ACTIVE },
            adbStatusProvider = { Triple(true, "Conectado", 5555) },
            appleCarPlayModeProvider = { false },
            launchDiPlayAction = {
                launched = true
                true
            },
            yieldClusterAction = { reason -> yieldedReasons.add(reason) },
            snapshotProvider = { snapshotStore.load() },
            executor = null,
        )

        bridge.refresh()
        assertFalse(bridge.state.value.diPlay.installed)
        assertEquals(StockCarPlayStatus.ACTIVE, bridge.state.value.stockCarPlayStatus)
        assertFalse(bridge.openDiPlay())
        assertFalse(launched)
        assertTrue(yieldedReasons.isEmpty())

        diPlayInfo = DiPlayAppInfo(installed = true, versionName = "1.2.3", versionCode = 123L)
        bridge.refresh()
        assertEquals("Instalado · 1.2.3 (123)", bridge.state.value.diPlay.displayLabel())
        assertTrue(bridge.openDiPlay())
        assertTrue(launched)
        assertEquals(listOf("open_diplay"), yieldedReasons)
        assertTrue(bridge.state.value.appleCarPlayModeActive)

        bridge.grantDiPlayWriteSettingsAsync()
        assertEquals("default", bridge.state.value.lastSnapshot?.diPlayWriteSettingsModeBefore)
        assertEquals(StockCarPlayStatus.ACTIVE, bridge.state.value.lastSnapshot?.stockStatusBefore)
    }

    @Test
    fun version074WhitelistAndBlockedCommandsRemainUnchanged() {
        assertEquals(setOf(0, 16, 17, 18, 29, 35), AutoContainerController.ALLOWED_COMMANDS)
        for (blocked in listOf(1, 30, 31, 41, 86, 90, 91, 92)) {
            assertFalse(AutoContainerController.isCommandAllowed(blocked))
        }
    }

    private class FakeProjectionBridge : CarProjectionBridge {
        val requested = mutableListOf<Int>()
        val released = mutableListOf<Int>()

        override fun requestProfileInhibit(device: Any, profile: Int): Boolean {
            requested.add(profile)
            return true
        }

        override fun releaseProfileInhibit(device: Any, profile: Int): Boolean {
            released.add(profile)
            return true
        }
    }

    private class FakeShellTransport : LocalAdbTransport {
        val executedCommands = mutableListOf<String>()
        val failSubstrings = mutableListOf<String>()
        val stdoutBySubstring = mutableMapOf<String, String>()

        override fun ensureKeyPair() = AdbKeyInfo(ready = true, fingerprint = "AA:BB:CC:DD")
        override fun discoverPort() = 5555
        override fun probePort(host: String, port: Int, timeoutMs: Int) = true
        override fun connectAndEcho(host: String, port: Int, timeoutMs: Int) = AdbEchoResult.Success("ok")
        override fun runShell(host: String, port: Int, command: String, timeoutMs: Int): AdbShellResult {
            executedCommands.add(command)
            return if (failSubstrings.any { command.contains(it) }) {
                AdbShellResult(exitCode = 1, stderr = "Failure")
            } else {
                val customOut = stdoutBySubstring.entries.firstOrNull { command.contains(it.key) }?.value
                AdbShellResult(exitCode = 0, stdout = customOut ?: "Success")
            }
        }
    }
}
