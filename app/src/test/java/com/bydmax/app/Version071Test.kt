package com.bydmax.app

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.bydmax.app.cluster.AdbShellCommandResult
import com.bydmax.app.cluster.AndroidSecondaryDisplayInspector
import com.bydmax.app.cluster.AutoContainerCallResult
import com.bydmax.app.cluster.AutoContainerController
import com.bydmax.app.cluster.AutoContainerTransport
import com.bydmax.app.cluster.ClusterAdbExecutor
import com.bydmax.app.cluster.ClusterDaemonControllerClient
import com.bydmax.app.cluster.ClusterDaemonLauncher
import com.bydmax.app.cluster.ClusterDaemonStatus
import com.bydmax.app.cluster.ClusterIpcClient
import com.bydmax.app.cluster.ClusterIpcProtocol
import com.bydmax.app.cluster.ClusterIpcRequest
import com.bydmax.app.cluster.ClusterIpcResponse
import com.bydmax.app.cluster.ClusterIpcServer
import com.bydmax.app.cluster.ClusterMode
import com.bydmax.app.cluster.ClusterWatchdog
import com.bydmax.app.cluster.EphemeralTokenGenerator
import com.bydmax.app.cluster.SecondaryDisplayInfo
import com.bydmax.app.cluster.SecondaryDisplayInspector
import java.io.IOException
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Version071Test {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ValetManager.resetShared()
        context.deleteDatabase("bydmax.db")
        context.getSharedPreferences("bydmax_valet", Context.MODE_PRIVATE).edit().clear().commit()
        VehicleCommandController.shared.demo = false
    }

    @Test
    fun versionMetadataIsAtLeast072Code41AndSqliteV6() {
        assertTrue(BuildConfig.VERSION_CODE >= 41)
        assertNotNull(BuildConfig.VERSION_NAME)
        BydMaxDatabase(context).use { helper ->
            assertEquals(6, helper.readableDatabase.version)
        }
    }

    @Test
    fun valetAccuracyFilterAcceptsUpTo50mRejectsAbove50mAndStaleAnchorWaitsForFirstValidFix() {
        BydMaxDatabase(context).use { db ->
            val valet = ValetManager(context, db)
            valet.setSafeZoneRadiusKm(1)
            assertTrue(valet.setPin("1234"))

            val nowMs = 10_000_000L

            // lastKnown antigo (> 60 s) não pode ser usado como âncora
            val staleLoc = makeLocation(-23.5505, -46.6333, accuracy = 15f, timeMs = nowMs - 61_000L)
            assertFalse(ValetManager.isValidAnchorLocation(staleLoc, nowMs))

            // lastKnown com acurácia > 50 m não pode ser usado como âncora
            val impreciseLoc = makeLocation(-23.5505, -46.6333, accuracy = 55f, timeMs = nowMs - 5_000L)
            assertFalse(ValetManager.isValidAnchorLocation(impreciseLoc, nowMs))

            // lastKnown sem acurácia não pode ser usado
            val noAccuracyLoc = Location(LocationManager.GPS_PROVIDER).apply {
                latitude = -23.5505
                longitude = -46.6333
                time = nowMs - 1_000L
            }
            assertFalse(ValetManager.isValidFix(noAccuracyLoc))

            // Ativa com lastKnown inválido -> permanece aguardando fix <= 50 m
            valet.activateWithLocation(nowMs, 1000.0, staleLoc)
            assertTrue(valet.isActive())
            assertFalse("Não deve gravar âncora com lastKnown antigo", valet.hasAnchor())

            // Leitura com > 50 m deve ser descartada
            assertFalse(valet.recordLocation(impreciseLoc, emptyList()))
            assertFalse(valet.hasAnchor())

            // Leitura sem acurácia deve ser descartada
            assertFalse(valet.recordLocation(noAccuracyLoc, emptyList()))
            assertFalse(valet.hasAnchor())

            // Primeiro fix válido (<= 50 m) grava a âncora automaticamente
            val validAnchorFix = makeLocation(-23.5505, -46.6333, accuracy = 50f, timeMs = nowMs + 2_000L)
            assertTrue(valet.recordLocation(validAnchorFix, emptyList()))
            assertTrue("Deve gravar âncora no primeiro fix <= 50 m", valet.hasAnchor())

            // Leitura imprecisa distante (> 50 m) NÃO deve disparar violação da Safe Zone
            val noisyFarFix = makeLocation(-23.5000, -46.6333, accuracy = 80f, timeMs = nowMs + 4_000L)
            assertFalse(valet.recordLocation(noisyFarFix, emptyList()))

            // Leitura válida (<= 50 m) fora do raio de 1 km dispara violação
            val validFarFix = makeLocation(-23.5300, -46.6333, accuracy = 12f, timeMs = nowMs + 6_000L)
            assertTrue(valet.recordLocation(validFarFix, emptyList()))

            val summary = valet.deactivate("1234", nowMs + 60_000L, 1002.5)
            assertNotNull(summary)
            assertTrue(summary!!.leftSafeZone)
        }
    }

    @Test
    fun valetBlocksActivationWithoutPermissionOrWithGpsDisabled() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = Shadows.shadowOf(app)
        val lm = context.getSystemService(LocationManager::class.java)!!
        val shadowLm = Shadows.shadowOf(lm)

        val valet = ValetManager.shared(context)
        assertTrue(valet.setPin("4321"))

        // 1. Sem permissão ACCESS_FINE_LOCATION -> bloqueia
        shadowApp.denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        assertEquals(
            ValetManager.LocationPrerequisite.MISSING_PERMISSION,
            ValetManager.checkLocationPrerequisite(context),
        )

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse(ValetUi.tryActivate(activity, valet))
                assertFalse(valet.isActive())
            }
        }

        // 2. Com permissão, mas GPS desligado -> bloqueia
        shadowApp.grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, false)
        assertEquals(
            ValetManager.LocationPrerequisite.GPS_DISABLED,
            ValetManager.checkLocationPrerequisite(context),
        )

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse(ValetUi.tryActivate(activity, valet))
                assertFalse(valet.isActive())
            }
        }

        // 3. Com permissão + GPS ativo -> ativa normalmente
        shadowLm.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        assertEquals(
            ValetManager.LocationPrerequisite.READY,
            ValetManager.checkLocationPrerequisite(context),
        )

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertTrue(ValetUi.tryActivate(activity, valet))
                assertTrue(valet.isActive())
                valet.deactivate("4321", System.currentTimeMillis(), 100.0)
                activity.refreshValetBanner()
                assertFalse(valet.isActive())
            }
        }
    }

    @Test
    fun valetActiveScreenShowsOverspeedBannerAboveLimitAndHidesAtOrBelowLimit() {
        BydMaxDatabase(context).use { db ->
            val valet = ValetManager(context, db)
            valet.setSpeedLimitKmh(60)
            assertTrue(valet.setPin("5678"))
            valet.activate(1_000_000L, 500.0)

            val screen = ValetUi.ActiveScreen(context) {}
            screen.bind(valet)
            screen.applyTheme(ThemeManager(context).resolve(0))

            // Inicialmente oculto
            assertFalse(screen.isSpeedAlertVisible())
            assertEquals(View.GONE, screen.speedAlertBanner.visibility)

            // Igual ao limite (60 km/h) -> oculto
            screen.updateSpeed(60.0, valet.speedLimitKmh)
            assertFalse(screen.isSpeedAlertVisible())

            // Acima do limite (72 km/h) -> banner visível com velocidade e limite
            valet.recordTelemetry(72.0, 501.0)
            screen.updateSpeed(72.0, valet.speedLimitKmh)
            assertTrue(screen.isSpeedAlertVisible())
            assertEquals(View.VISIBLE, screen.speedAlertBanner.visibility)
            val bannerText = screen.speedAlertBanner.text.toString()
            assertTrue(bannerText, bannerText.contains("72"))
            assertTrue(bannerText, bannerText.contains("60"))

            // Volta para <= limite (55 km/h) -> banner desaparece
            valet.recordTelemetry(55.0, 502.0)
            screen.updateSpeed(55.0, valet.speedLimitKmh)
            assertFalse(screen.isSpeedAlertVisible())

            // Resumo de saída por PIN preserva violação e velocidade máxima
            val summary = valet.deactivate("5678", 1_060_000L, 502.0)
            assertNotNull(summary)
            assertEquals(72.0, summary!!.maxSpeedKmh, 0.001)
            assertEquals(1, summary.speedExceedCount)
            assertEquals(12.0, summary.maxSpeedExcessKmh, 0.001)
        }
    }

    @Test
    fun autoContainerWhitelistBlocksCmd1AndUnknownCommands() {
        val fake = FakeAutoContainerTransport()
        val controller = AutoContainerController(fake, FakeDisplayInspector(), sleeper = {})

        // Comando 1 explicitamente proibido (desconecta Qt e destrói display)
        assertFalse(AutoContainerController.isCommandAllowed(1))
        val r1 = controller.sendRawCommand(1)
        assertFalse(r1.success)
        assertTrue(r1.detail ?: "", (r1.detail ?: "").contains("bloqueado", ignoreCase = true))

        // Outros comandos fora da whitelist
        for (bad in listOf(-1, 2, 15, 19, 34, 36, 99)) {
            assertFalse(AutoContainerController.isCommandAllowed(bad))
            assertFalse(controller.sendRawCommand(bad).success)
        }
        assertTrue("Nenhum comando não autorizado deve chegar ao transporte", fake.sentCommands.isEmpty())

        // Comandos permitidos na whitelist: {16, 17, 18, 0, 35, 29} (1 e 30 bloqueados permanentemente)
        assertFalse(AutoContainerController.isCommandAllowed(1))
        assertFalse(AutoContainerController.isCommandAllowed(30))
        for (ok in listOf(16, 17, 18, 0, 35, 29)) {
            assertTrue(AutoContainerController.isCommandAllowed(ok))
            assertTrue(controller.sendRawCommand(ok).success)
        }
        assertEquals(listOf(16, 17, 18, 0, 35, 29), fake.sentCommands)
    }

    @Test
    fun autoContainerSequences18To17Sends16FirstRestore18Sends18And0AndIsIdempotent() {
        val fake = FakeAutoContainerTransport()
        val sleeps = mutableListOf<Long>()
        val controller = AutoContainerController(
            transport = fake,
            displayInspector = FakeDisplayInspector(),
            sleeper = { sleeps.add(it) },
        )

        // Inicia em 18 (Original BYD) -> envia 18 + 0
        val to18 = controller.setMode(ClusterMode.ORIGINAL_BYD)
        assertTrue(to18.success)
        assertEquals(ClusterMode.ORIGINAL_BYD, to18.mode)
        assertEquals(listOf(18, 0), to18.sentCommands)

        // Idempotência: pedir 18 novamente sem force -> no-op
        val to18Again = controller.setMode(ClusterMode.ORIGINAL_BYD)
        assertTrue(to18Again.success)
        assertTrue(to18Again.sentCommands.isEmpty())

        // Transição 18 -> 17: deve enviar 16, aguardar ~1,08 s, depois enviar 17
        fake.sentCommands.clear()
        sleeps.clear()
        val to17 = controller.setMode(ClusterMode.SPLIT_SCREEN)
        assertTrue(to17.success)
        assertEquals(ClusterMode.SPLIT_SCREEN, to17.mode)
        assertEquals(listOf(16, 17), to17.sentCommands)
        assertEquals(listOf(AutoContainerController.QUIRK_16_TO_17_DELAY_MS), sleeps)

        // Idempotência: pedir 17 novamente -> no-op
        val to17Again = controller.setMode(ClusterMode.SPLIT_SCREEN)
        assertTrue(to17Again.success)
        assertTrue(to17Again.sentCommands.isEmpty())

        // Modo 16 com perfil opcional 8.8" (29) quando display já existe -> 29, 1100 ms, 16
        fake.sentCommands.clear()
        sleeps.clear()
        val to16Profile29 = controller.setMode(ClusterMode.FULLSCREEN, enableProfile29 = true)
        assertTrue(to16Profile29.success)
        assertEquals(ClusterMode.FULLSCREEN, to16Profile29.mode)
        assertEquals(listOf(29, 16), to16Profile29.sentCommands)
        assertEquals(listOf(AutoContainerController.WAKE_INTERVAL_MS), sleeps)

        // Idempotência: pedir 16 novamente -> no-op
        val to16Again = controller.setMode(ClusterMode.FULLSCREEN)
        assertTrue(to16Again.success)
        assertTrue(to16Again.sentCommands.isEmpty())

        // Restauração 18 após 16 -> envia 18 + 0
        fake.sentCommands.clear()
        val restore = controller.restoreOriginal(force = true)
        assertTrue(restore.success)
        assertEquals(ClusterMode.ORIGINAL_BYD, restore.mode)
        assertEquals(listOf(18, 0), restore.sentCommands)
    }

    @Test
    fun ipcServerAuthenticatesWithEphemeralTokenAndRejectsInvalidOrBlockedCommands() {
        val token = EphemeralTokenGenerator.generate()
        val otherToken = EphemeralTokenGenerator.generate()
        assertEquals(64, token.length)
        assertNotEquals(token, otherToken)

        val fake = FakeAutoContainerTransport()
        val controller = AutoContainerController(fake, FakeDisplayInspector(), sleeper = {})
        val watchdog = ClusterWatchdog(timeoutMs = ClusterWatchdog.DEFAULT_TIMEOUT_MS, onTimeout = {})

        val server = ClusterIpcServer(
            port = 0, // porta livre efêmera em 127.0.0.1
            sessionToken = token,
            controller = controller,
            watchdog = watchdog,
            onShutdownRequested = {},
        )
        server.start()
        try {
            val boundPort = server.boundPort()
            assertTrue(boundPort > 0)

            // Token inválido -> rejeitado
            val badClient = ClusterIpcClient(port = boundPort, token = otherToken)
            val unauth = badClient.heartbeat()
            assertFalse(unauth.ok)
            assertEquals("unauthorized", unauth.error)

            // Token ausente -> rejeitado
            val missingResp = server.processLine("{\"cmd\":\"heartbeat\"}")
            assertFalse(missingResp.ok)
            assertEquals("unauthorized", missingResp.error)

            // Token válido -> aceito
            val goodClient = ClusterIpcClient(port = boundPort, token = token)
            val hb = goodClient.heartbeat()
            assertTrue(hb.ok)
            assertTrue(hb.serviceAvailable)
            assertTrue(hb.displayInfo.available)
            assertEquals("fission_bg_xdjaVirtualSurface", hb.displayInfo.name)

            // Comando proibido (cmd=1) via IPC -> bloqueado pela whitelist
            val blocked = goodClient.send(
                ClusterIpcRequest(token = token, cmd = ClusterIpcProtocol.CMD_RAW_CMD, rawCode = 1),
            )
            assertFalse(blocked.ok)
            assertEquals("blocked_command", blocked.error)
            assertTrue(fake.sentCommands.isEmpty())

            // Modo 17 a partir de UNKNOWN -> envia 16 + 17
            val mode17 = goodClient.setMode(ClusterMode.SPLIT_SCREEN)
            assertTrue(mode17.ok)
            assertEquals(ClusterMode.SPLIT_SCREEN, mode17.mode)
            assertEquals(listOf(16, 17), mode17.sentCommands)
            fake.sentCommands.clear()
            val shutdown = goodClient.shutdown()
            assertTrue(shutdown.ok)
            assertEquals(listOf(18, 0), fake.sentCommands)
            assertEquals(ClusterMode.ORIGINAL_BYD, shutdown.mode)
        } finally {
            server.stop()
        }
    }

    @Test
    fun safetyGateBlocksClusterModes16And17InMotionButNeverBlocksMode18() {
        // Parado (0 km/h), modo Real -> 16, 17, 18 liberados
        assertEquals(SafetyGate.Decision.ALLOWED, SafetyGate.clusterMode(false, 0.0, 16))
        assertEquals(SafetyGate.Decision.ALLOWED, SafetyGate.clusterMode(false, 0.0, 17))
        assertEquals(SafetyGate.Decision.ALLOWED, SafetyGate.clusterMode(false, 0.0, 18))

        // Em movimento (speed > 0) -> 16 e 17 bloqueados, 18 SEMPRE liberado
        assertEquals(SafetyGate.Decision.STOP_REQUIRED, SafetyGate.clusterMode(false, 25.0, 16))
        assertEquals(SafetyGate.Decision.STOP_REQUIRED, SafetyGate.clusterMode(false, 80.0, 17))
        assertEquals(SafetyGate.Decision.ALLOWED, SafetyGate.clusterMode(false, 110.0, 18))

        // Modo Simular -> 16 e 17 bloqueados, 18 NUNCA bloqueado
        assertEquals(SafetyGate.Decision.SIMULATION, SafetyGate.clusterMode(true, 0.0, 16))
        assertEquals(SafetyGate.Decision.SIMULATION, SafetyGate.clusterMode(true, 0.0, 17))
        assertEquals(SafetyGate.Decision.ALLOWED, SafetyGate.clusterMode(true, 50.0, 18))

        // Comando proibido (1) -> DENIED
        assertEquals(SafetyGate.Decision.DENIED, SafetyGate.clusterMode(false, 0.0, 1))

        // Bridge Kotlin/Java confirma modo 18 sempre liberado mesmo em movimento
        assertFalse(AdbSafetyBridge.isClusterModeAllowed(40.0, true, 16))
        assertFalse(AdbSafetyBridge.isClusterModeAllowed(40.0, true, 17))
        assertTrue(AdbSafetyBridge.isClusterModeAllowed(40.0, true, 18))
    }

    @Test
    fun watchdogRestoresOriginalByd18Plus0AfterTimeout() {
        val fake = FakeAutoContainerTransport()
        val controller = AutoContainerController(fake, FakeDisplayInspector(), sleeper = {})
        controller.setMode(ClusterMode.FULLSCREEN)
        fake.sentCommands.clear()

        var nowMs = 1_000L
        var restoredByWatchdog = false
        val watchdog = ClusterWatchdog(
            timeoutMs = ClusterWatchdog.DEFAULT_TIMEOUT_MS,
            clockMs = { nowMs },
            onTimeout = {
                controller.restoreOriginal(force = true)
                restoredByWatchdog = true
            },
        )

        // Heartbeat a cada 1 s mantém watchdog vivo
        assertEquals(1_000L, ClusterWatchdog.HEARTBEAT_INTERVAL_MS)
        nowMs = 2_000L
        assertFalse(watchdog.checkExpired())
        watchdog.touch()

        nowMs = 3_000L
        assertFalse(watchdog.checkExpired())
        watchdog.touch()

        // Sem heartbeat por 2,9 s -> ainda não expirou
        nowMs = 5_900L
        assertFalse(watchdog.checkExpired())
        assertFalse(restoredByWatchdog)

        // Atinge 3 s sem heartbeat -> dispara restauração automática 18 + 0
        nowMs = 6_000L
        assertTrue(watchdog.checkExpired())
        assertTrue(watchdog.isTriggered())
        assertTrue(restoredByWatchdog)
        assertEquals(ClusterMode.ORIGINAL_BYD, controller.currentMode())
        assertEquals(listOf(18, 0), fake.sentCommands)
    }

    @Test
    fun gracefulDegradationWhenAutoContainerAndSecondaryDisplayAbsentAndDumpsysParser() {
        val unavailableTransport = FakeAutoContainerTransport(available = false)
        val absentDisplay = SecondaryDisplayInspector { SecondaryDisplayInfo.unavailable() }
        val controller = AutoContainerController(unavailableTransport, absentDisplay, sleeper = {})

        val res = controller.setMode(ClusterMode.FULLSCREEN)
        assertFalse(res.success)
        assertFalse(res.serviceAvailable)
        assertFalse(res.displayInfo.available)
        assertTrue(res.sentCommands.isEmpty())

        // Parser de dumpsys display detecta fission_bg_xdjaVirtualSurface sem depender de Context
        val sampleDump = """
            DisplayInfo{"Built-in Screen", displayId 0, real 1920 x 1080, density 240}
            DisplayInfo{"fission_bg_xdjaVirtualSurface", displayId 2, real 1920 x 720, density 160}
        """.trimIndent()
        val parsed = AndroidSecondaryDisplayInspector.parseDumpsysDisplay(sampleDump)
        assertNotNull(parsed)
        assertTrue(parsed!!.available)
        assertEquals(2, parsed.displayId)
        assertEquals("fission_bg_xdjaVirtualSurface", parsed.name)
        assertEquals(1920, parsed.width)
        assertEquals(720, parsed.height)
        assertEquals(160, parsed.dpi)

        // Comando de launch do daemon app_process64
        val killCmd = ClusterDaemonLauncher.buildKillPreviousCommand()
        assertTrue(killCmd, killCmd.startsWith("pkill -x bydmax_cluster_daemon"))
        assertFalse("Não deve usar pkill -f", killCmd.contains("pkill -f"))

        val execCmd = ClusterDaemonLauncher.buildExecCommand(
            apkPath = "/data/app/com.bydmax.app/base.apk",
            port = 45718,
            token = "abcdef123456",
            watchdogMs = 6000L,
        )
        assertTrue(execCmd.contains("CLASSPATH=/data/app/com.bydmax.app/base.apk"))
        assertTrue(execCmd.contains("exec /system/bin/app_process64 /system/bin"))
        assertTrue(execCmd.contains("--nice-name=bydmax_cluster_daemon"))
        assertTrue(execCmd.contains("com.bydmax.app.cluster.ClusterDaemonMain"))

        val detachedCmd = ClusterDaemonLauncher.buildDetachedLaunchCommand(
            apkPath = "/data/app/com.bydmax.app/base.apk",
            port = 45718,
            token = "abcdef123456",
            watchdogMs = 6000L,
        )
        assertTrue(detachedCmd, detachedCmd.startsWith("nohup "))
        assertTrue(detachedCmd, detachedCmd.contains(execCmd))
    }

    @Test
    fun valetAnchorToleratesFutureClockSkewUpTo5sAndRejectsBeyond5s() {
        val nowMs = 10_000_000L

        val slightFuture = makeLocation(-23.5505, -46.6333, accuracy = 10f, timeMs = nowMs + 3_000L)
        assertTrue(ValetManager.isValidAnchorLocation(slightFuture, nowMs))

        val exactLimitFuture = makeLocation(-23.5505, -46.6333, accuracy = 10f, timeMs = nowMs + 5_000L)
        assertTrue(ValetManager.isValidAnchorLocation(exactLimitFuture, nowMs))

        val tooFarFuture = makeLocation(-23.5505, -46.6333, accuracy = 10f, timeMs = nowMs + 5_001L)
        assertFalse(ValetManager.isValidAnchorLocation(tooFarFuture, nowMs))

        val validPast = makeLocation(-23.5505, -46.6333, accuracy = 10f, timeMs = nowMs - 60_000L)
        assertTrue(ValetManager.isValidAnchorLocation(validPast, nowMs))

        val stalePast = makeLocation(-23.5505, -46.6333, accuracy = 10f, timeMs = nowMs - 60_001L)
        assertFalse(ValetManager.isValidAnchorLocation(stalePast, nowMs))
    }

    @Test
    fun daemonClientToleratesTwoConsecutiveHeartbeatFailuresAndResetsOnSuccess() {
        assertEquals(6_000, ClusterIpcClient.MODE_TIMEOUT_MS)
        assertTrue(ClusterIpcClient.DEFAULT_TIMEOUT_MS in 2_500..3_000)

        val okResponse = ClusterIpcResponse(
            ok = true,
            mode = ClusterMode.FULLSCREEN,
            serviceAvailable = true,
            displayInfo = SecondaryDisplayInfo(available = true, displayId = 2, name = "fission_bg_xdjaVirtualSurface"),
        )
        var shouldFailHeartbeat = false
        val fakeClient = object : ClusterIpcClient(port = 45718, token = "tok") {
            override fun heartbeat(): ClusterIpcResponse {
                if (shouldFailHeartbeat) throw IOException("socket busy during setMode(17)")
                return okResponse
            }

            override fun setMode(mode: ClusterMode, profile29: Boolean, force: Boolean): ClusterIpcResponse {
                return okResponse.copy(mode = mode)
            }

            override fun shutdown(): ClusterIpcResponse = okResponse.copy(mode = ClusterMode.ORIGINAL_BYD)
        }
        val fakeAdb = object : ClusterAdbExecutor {
            override fun runShell(command: String, timeoutMs: Int): AdbShellCommandResult =
                AdbShellCommandResult(success = true)
        }
        val scheduler = Executors.newSingleThreadScheduledExecutor()
        try {
            val manager = ClusterDaemonControllerClient(
                apkPathProvider = { "/data/app/com.bydmax.app/base.apk" },
                adbExecutor = fakeAdb,
                clientFactory = { _, _ -> fakeClient },
                tokenGenerator = { "tok" },
                heartbeatIntervalMs = 60_000L, // controle manual via sendHeartbeatTick()
                sleeper = {},
                scheduler = scheduler,
            )

            manager.startDaemonBlocking()
            assertEquals(ClusterDaemonStatus.ACTIVE, manager.snapshot().status)

            // 2 falhas consecutivas são toleradas mantendo status ACTIVE
            shouldFailHeartbeat = true
            manager.sendHeartbeatTick()
            assertEquals(ClusterDaemonStatus.ACTIVE, manager.snapshot().status)
            manager.sendHeartbeatTick()
            assertEquals(ClusterDaemonStatus.ACTIVE, manager.snapshot().status)

            // Uma resposta IPC bem-sucedida (ex.: setMode) zera o contador de falhas
            manager.requestModeBlocking(ClusterMode.SPLIT_SCREEN)
            assertEquals(ClusterDaemonStatus.ACTIVE, manager.snapshot().status)
            assertEquals(ClusterMode.SPLIT_SCREEN, manager.snapshot().currentMode)

            // Mais 2 falhas consecutivas ainda são toleradas após o reset
            manager.sendHeartbeatTick()
            assertEquals(ClusterDaemonStatus.ACTIVE, manager.snapshot().status)
            manager.sendHeartbeatTick()
            assertEquals(ClusterDaemonStatus.ACTIVE, manager.snapshot().status)

            // 3ª falha consecutiva dispara handleLostConnection -> ERROR
            manager.sendHeartbeatTick()
            assertEquals(ClusterDaemonStatus.ERROR, manager.snapshot().status)
            assertNotNull(manager.snapshot().lastError)
        } finally {
            scheduler.shutdownNow()
        }
    }

    private fun makeLocation(lat: Double, lng: Double, accuracy: Float, timeMs: Long): Location {
        return Location(LocationManager.GPS_PROVIDER).apply {
            latitude = lat
            longitude = lng
            this.accuracy = accuracy
            time = timeMs
        }
    }

    private class FakeAutoContainerTransport(
        private val available: Boolean = true,
    ) : AutoContainerTransport {
        val sentCommands = mutableListOf<Int>()

        override fun isServiceAvailable(): Boolean = available

        override fun sendInfo(type: Int, infoInt: Int, infoStr: String): AutoContainerCallResult {
            if (!available) return AutoContainerCallResult(false, detail = "Indisponível")
            assertEquals(AutoContainerController.SEND_INFO_TYPE, type)
            sentCommands.add(infoInt)
            return AutoContainerCallResult(true)
        }
    }

    private class FakeDisplayInspector : SecondaryDisplayInspector {
        override fun inspect(): SecondaryDisplayInfo = SecondaryDisplayInfo(
            available = true,
            displayId = 2,
            name = "fission_bg_xdjaVirtualSurface",
            width = 1920,
            height = 720,
            dpi = 160,
        )
    }
}
