package com.bydmax.app

import android.content.Context
import android.content.Intent
import android.view.Display
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import com.bydmax.app.cluster.AdbShellCommandResult
import com.bydmax.app.cluster.AndroidAutoContainerTransport
import com.bydmax.app.cluster.AutoContainerCallResult
import com.bydmax.app.cluster.AutoContainerController
import com.bydmax.app.cluster.AutoContainerTransport
import com.bydmax.app.cluster.CalibrationGridMode
import com.bydmax.app.cluster.ClusterAdbExecutor
import com.bydmax.app.cluster.ClusterAlertSeverity
import com.bydmax.app.cluster.ClusterAppearanceConfig
import com.bydmax.app.cluster.ClusterCenterPage
import com.bydmax.app.cluster.ClusterColorStyle
import com.bydmax.app.cluster.ClusterDaemonControllerClient
import com.bydmax.app.cluster.ClusterDiagnosticLog
import com.bydmax.app.cluster.ClusterDisplayMode
import com.bydmax.app.cluster.ClusterDisplayResolver
import com.bydmax.app.cluster.ClusterIpcProtocol
import com.bydmax.app.cluster.ClusterIpcRequest
import com.bydmax.app.cluster.ClusterIpcServer
import com.bydmax.app.cluster.ClusterKartEngine
import com.bydmax.app.cluster.ClusterMode
import com.bydmax.app.cluster.ClusterMountActions
import com.bydmax.app.cluster.ClusterMountStateMachine
import com.bydmax.app.cluster.ClusterMountStep
import com.bydmax.app.cluster.ClusterPreferencesRepository
import com.bydmax.app.cluster.ClusterSkinId
import com.bydmax.app.cluster.ClusterTelemetrySanitizer
import com.bydmax.app.cluster.ClusterTelemetryState
import com.bydmax.app.cluster.ClusterThemeMode
import com.bydmax.app.cluster.ClusterTimingConfig
import com.bydmax.app.cluster.ClusterTpmsState
import com.bydmax.app.cluster.ClusterViewportMetrics
import com.bydmax.app.cluster.ClusterWatchdog
import com.bydmax.app.cluster.IntercomFlatBufferCodec
import com.bydmax.app.cluster.IntercomMessage
import com.bydmax.app.cluster.KartZeroToHundredPhase
import com.bydmax.app.cluster.SafeAreaInsetsDp
import com.bydmax.app.cluster.SecondaryDisplayInfo
import com.bydmax.app.cluster.SecondaryDisplayInspector
import com.bydmax.app.cluster.SteeringProbeManager
import com.bydmax.app.cluster.ui.computePowerDialArc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Version073ClusterTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(ClusterPreferencesRepository.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun versionMetadataIsAtLeast073Code42AndSqliteRemainsV6() {
        assertNotNull(BuildConfig.VERSION_NAME)
        assertTrue(BuildConfig.VERSION_CODE >= 42)
        BydMaxDatabase(context).use { db ->
            assertEquals(6, db.readableDatabase.version)
        }
    }

    @Test
    fun appearanceConfigDefaultsAndPersistenceRoundTrip() {
        val prefs = context.getSharedPreferences(ClusterPreferencesRepository.PREFS_NAME, Context.MODE_PRIVATE)
        val repo1 = ClusterPreferencesRepository(prefs)

        // Defaults obrigatórios da 0.7.3
        val def = repo1.current()
        assertEquals(ClusterSkinId.MINIMAL, def.skinId)
        assertEquals(ClusterThemeMode.DARK, def.themeMode)
        assertEquals(ClusterColorStyle.MULTICOLOR, def.colorStyle)
        assertEquals(ClusterCenterPage.RANGE, def.centerPage)
        assertEquals(0, def.centerAutoCycleSec)
        assertEquals(CalibrationGridMode.OFF, def.calibrationGridMode)
        assertEquals(SafeAreaInsetsDp(60, 0, 70, 0), def.safeAreaInsetsDp)
        assertFalse(def.steeringProbeEnabled)
        assertTrue(def.hideNativeDuplicateBars)
        assertFalse(def.wheelPageControlEnabled)

        // Atualiza e verifica clamping de Safe Area e valores inválidos de auto-ciclo
        repo1.setSkin(ClusterSkinId.TELEMETRY)
        repo1.setThemeMode(ClusterThemeMode.LIGHT)
        repo1.setColorStyle(ClusterColorStyle.MONOCHROME)
        repo1.setCenterPage(ClusterCenterPage.TRIP_AB)
        repo1.setCenterAutoCycleSec(15)
        repo1.setCalibrationGridMode(CalibrationGridMode.OVERLAY_TRANSPARENT)
        repo1.setSafeAreaInsets(SafeAreaInsetsDp(top = 150, right = 120, bottom = -5, left = 45))
        repo1.setSteeringProbeEnabled(true)
        repo1.setHideNativeDuplicateBars(false)
        repo1.setWheelPageControlEnabled(true)

        val updated = repo1.current()
        assertEquals(SafeAreaInsetsDp(top = 100, right = 80, bottom = 0, left = 45), updated.safeAreaInsetsDp)

        // Recria repositório a partir do mesmo SharedPreferences -> confirma persistência integral
        val repo2 = ClusterPreferencesRepository(prefs)
        assertEquals(updated, repo2.current())

        // Atalhos rápidos: Margem zero (0/0/0/0) e Padrão Song Pro (60/70/0/0)
        repo2.resetSafeArea()
        assertEquals(SafeAreaInsetsDp.ZERO, repo2.current().safeAreaInsetsDp)
        repo2.applyDefaultBydBarsSafeArea()
        assertEquals(SafeAreaInsetsDp(top = 60, right = 0, bottom = 70, left = 0), repo2.current().safeAreaInsetsDp)
        repo2.resetSafeArea()

        // Auto-ciclo fora da lista permitida cai para 0
        repo2.setCenterAutoCycleSec(99)
        assertEquals(0, repo2.current().centerAutoCycleSec)

        // Resumo de calibração contém campos esperados
        val summary = repo2.current().formatCalibrationSummary(ClusterDisplayMode.HALF_17)
        assertTrue(summary.contains("Modo 17"))
        assertTrue(summary.contains("Telemetria Clean"))
        assertTrue(summary.contains("0/0/0/0 dp"))
    }

    @Test
    fun multiVehicleBevVsDmiSanitizationAndTpmsRotationOmission() {
        // Sentinela / NaN / fora de faixa devem ser descartados
        assertNull(ClusterTelemetrySanitizer.sanitize(65535.0, 0.0, 300.0))
        assertNull(ClusterTelemetrySanitizer.sanitize(-10011.0, -200.0, 300.0))
        assertNull(ClusterTelemetrySanitizer.sanitize(-10013.0, -200.0, 300.0))
        assertNull(ClusterTelemetrySanitizer.sanitize(Double.NaN, 0.0, 100.0))
        assertNull(ClusterTelemetrySanitizer.sanitize(Double.POSITIVE_INFINITY, 0.0, 100.0))
        assertNull(ClusterTelemetrySanitizer.sanitize(500.0, 0.0, 300.0))
        assertEquals(88.5, ClusterTelemetrySanitizer.sanitize(88.5, 0.0, 300.0)!!, 0.001)

        // Conversão TPMS kPa / PSI / bar -> PSI (248 kPa ≈ 36 PSI, 2.4 bar ≈ 35 PSI)
        assertEquals(36, ClusterTpmsState.fromRawKpaOrPsi(248.0))
        assertEquals(35, ClusterTpmsState.fromRawKpaOrPsi(35.0))
        assertEquals(35, ClusterTpmsState.fromRawKpaOrPsi(2.4))
        assertNull(ClusterTpmsState.fromRawKpaOrPsi(0.0))
        assertNull(ClusterTpmsState.fromRawKpaOrPsi(65535.0))

        // Veículo BEV sem TPMS: omite TPMS na rotação e usa apenas autonomia elétrica
        val bevNoTpms = ClusterTelemetryState(
            socPercent = 80.0,
            electricRangeKm = 390,
            fuelPercent = null,
            fuelRangeKm = null,
            isBevOnly = true,
            tpms = ClusterTpmsState(),
        )
        val bevPages = bevNoTpms.availableCenterPages()
        assertEquals(4, bevPages.size)
        assertFalse(ClusterCenterPage.TPMS in bevPages)
        assertEquals(390, bevNoTpms.totalRangeKm)
        assertEquals(ClusterCenterPage.RANGE, bevNoTpms.resolveCenterPage(ClusterCenterPage.TPMS))

        // Rotação de páginas pula TPMS automaticamente
        val prefs = context.getSharedPreferences(ClusterPreferencesRepository.PREFS_NAME, Context.MODE_PRIVATE)
        val repo = ClusterPreferencesRepository(prefs)
        repo.setCenterPage(ClusterCenterPage.TRIP_AB)
        repo.stepCenterPage(+1, bevPages)
        assertEquals(ClusterCenterPage.RANGE, repo.current().centerPage)

        // Veículo DM-i com TPMS: 5 páginas disponíveis e autonomia combinada
        val dmiWithTpms = ClusterTelemetryState.demoSample(speedKmh = 72.0, bevOnly = false)
        assertEquals(5, dmiWithTpms.availableCenterPages().size)
        assertTrue(ClusterCenterPage.TPMS in dmiWithTpms.availableCenterPages())
        assertEquals(81 + 608, dmiWithTpms.totalRangeKm)

        // Alertas condicionais: porta aberta > TPMS > SOC crítico > Combustível crítico
        val doorAlert = ClusterTelemetryState.evaluateAlert(
            openDoorLabel = "Motorista",
            socPercent = 50.0,
            fuelPercent = 50.0,
            isBevOnly = false,
            tpms = ClusterTpmsState(36, 36, 35, 35),
        )
        assertNotNull(doorAlert)
        assertEquals(ClusterAlertSeverity.CRITICAL, doorAlert!!.severity)

        val lowFuelBev = ClusterTelemetryState.evaluateAlert(
            openDoorLabel = null,
            socPercent = 50.0,
            fuelPercent = 0.0,
            isBevOnly = true,
            tpms = ClusterTpmsState(),
        )
        assertNull("BEV não deve gerar alerta de combustível baixo", lowFuelBev)
    }

    @Test
    fun kartZeroToHundredStateMachineAutoRearmLapAndPeaks() {
        val engine = ClusterKartEngine()

        // Começa em movimento -> aguarda parada para armar
        engine.onTelemetrySample(speedKmh = 35.0, powerKw = 40.0, nowMs = 1_000L)
        assertEquals(KartZeroToHundredPhase.WAITING_STOP, engine.current().phase)
        assertEquals(35.0, engine.current().peakSpeedKmh, 0.01)
        assertEquals(40.0, engine.current().peakPowerKw, 0.01)

        // Para em 0 km/h -> arma automaticamente
        engine.onTelemetrySample(speedKmh = 0.0, powerKw = 0.0, nowMs = 2_000L)
        assertEquals(KartZeroToHundredPhase.ARMED, engine.current().phase)

        // Arranca (> 1 km/h) -> inicia contagem
        engine.onTelemetrySample(speedKmh = 2.0, powerKw = 85.0, nowMs = 3_000L)
        assertEquals(KartZeroToHundredPhase.RUNNING, engine.current().phase)

        // Passa por 60 km/h em 3.4 s -> registra parcial 0–60
        engine.onTelemetrySample(speedKmh = 61.0, powerKw = 128.0, nowMs = 6_400L)
        assertEquals(KartZeroToHundredPhase.RUNNING, engine.current().phase)
        assertEquals(3_400L, engine.current().lastZeroTo60Ms)

        // Atinge 100 km/h em 7.8 s -> conclui e registra melhor tempo
        engine.onTelemetrySample(speedKmh = 100.5, powerKw = 138.0, nowMs = 10_800L)
        assertEquals(KartZeroToHundredPhase.FINISHED, engine.current().phase)
        assertEquals(7_800L, engine.current().lastZeroTo100Ms)
        assertEquals(7_800L, engine.current().bestZeroTo100Ms)
        assertEquals(100.5, engine.current().peakSpeedKmh, 0.01)
        assertEquals(138.0, engine.current().peakPowerKw, 0.01)

        // Regeneração forte atualiza pico de regen
        engine.onTelemetrySample(speedKmh = 45.0, powerKw = -42.0, nowMs = 13_000L)
        assertEquals(42.0, engine.current().peakRegenKw, 0.01)

        // Para novamente em 0 km/h -> rearma automaticamente preservando último 0–100 e 0–60
        engine.onTelemetrySample(speedKmh = 0.0, powerKw = 0.0, nowMs = 15_000L)
        assertEquals(KartZeroToHundredPhase.ARMED, engine.current().phase)
        assertEquals(7_800L, engine.current().lastZeroTo100Ms)
        assertEquals(3_400L, engine.current().lastZeroTo60Ms)

        // Cronômetro de volta: iniciar, avançar, registrar volta e resetar
        engine.toggleLapRunning(nowMs = 20_000L)
        assertTrue(engine.current().lapRunning)
        engine.onTelemetrySample(speedKmh = 60.0, powerKw = 50.0, nowMs = 32_500L)
        assertEquals(12_500L, engine.current().currentLapElapsedMs)

        engine.recordLap(nowMs = 32_500L)
        assertEquals(1, engine.current().lapCount)
        assertEquals(12_500L, engine.current().lastLapMs)
        assertEquals(0L, engine.current().currentLapElapsedMs)

        // Força G registra pico
        engine.onGForceSample(available = true, lateralG = 0.6f, longitudinalG = 0.8f)
        assertTrue(engine.current().gForceAvailable)
        assertEquals(1.0f, engine.current().peakG, 0.01f)

        // Reset limpa sessão mantendo disponibilidade do sensor G
        engine.resetSession()
        assertEquals(0.0, engine.current().peakSpeedKmh, 0.01)
        assertEquals(0L, engine.current().currentLapElapsedMs)
        assertNull(engine.current().lastZeroTo100Ms)
        assertTrue(engine.current().gForceAvailable)
    }

    @Test
    fun steeringProbeCapturesBydHandleMediaKeyAndCleansUpReceiver() {
        SteeringProbeManager.clear()
        SteeringProbeManager.configureWheelControl(
            probeEnabled = true,
            wheelPageControlEnabled = false,
            onStepPage = null,
        )
        SteeringProbeManager.setBroadcastListening(context, false)

        // Ativa escuta e confirma registro
        SteeringProbeManager.setBroadcastListening(context, true)
        assertTrue(SteeringProbeManager.isListening())

        // Dispara broadcast real do Song Pro: byd.intent.action.HANDLE_MEDIA_KEY com KeyEvent e extra primitivo
        val mediaIntent = Intent(SteeringProbeManager.ACTION_BYD_HANDLE_MEDIA_KEY).apply {
            putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT))
            putExtra("key_code", 87)
        }
        SteeringProbeManager.handleBroadcastIntent(mediaIntent)

        // Dispara broadcast sem extras (não pode lançar exceção)
        SteeringProbeManager.handleBroadcastIntent(Intent(SteeringProbeManager.ACTION_BYD_HANDLE_MEDIA_KEY))

        val events = SteeringProbeManager.events.value
        assertEquals(2, events.size)
        assertTrue(events[0].detail.contains("byd.intent.action.HANDLE_MEDIA_KEY"))
        assertTrue(events[0].detail.contains("extras=nenhum"))
        assertTrue(events[1].detail, events[1].detail.contains("byd.intent.action.HANDLE_MEDIA_KEY"))
        assertTrue(events[1].detail, events[1].detail.contains("keyCode=${KeyEvent.KEYCODE_MEDIA_NEXT}"))
        assertTrue(events[1].detail, events[1].detail.contains("key_code=87"))

        // Cleanup desregistra o receiver
        SteeringProbeManager.setBroadcastListening(context, false)
        assertFalse(SteeringProbeManager.isListening())
        SteeringProbeManager.clear()
    }

    @Test
    fun sportPowerDialArcSweepIsZeroAtZeroKwNegativeInRegenPositiveInPower() {
        val zero = computePowerDialArc(0f)
        assertEquals(0f, zero.sweepAngle, 0.0001f)

        val deadbandPos = computePowerDialArc(0.4f)
        assertEquals(0f, deadbandPos.sweepAngle, 0.0001f)

        val deadbandNeg = computePowerDialArc(-0.4f)
        assertEquals(0f, deadbandNeg.sweepAngle, 0.0001f)

        val regen = computePowerDialArc(-27.5f)
        assertEquals(regen.zeroAngle, regen.startAngle, 0.0001f)
        assertTrue("Regen deve gerar sweep negativo", regen.sweepAngle < 0f)

        val power = computePowerDialArc(72.5f)
        assertEquals(power.zeroAngle, power.startAngle, 0.0001f)
        assertTrue("Potência deve gerar sweep positivo", power.sweepAngle > 0f)
    }

    @Test
    fun autoContainerWhitelistAllowsOnly0_16_17_18_35AndRejectsAllForbiddenIds() {
        val forbiddenOrOutside = listOf(1, 19, 20, 30, 31, 41, 74, 86, 90, 91, 92)
        for (bad in forbiddenOrOutside) {
            assertFalse("Comando $bad deve ser rejeitado pela whitelist", AutoContainerController.isCommandAllowed(bad))
            assertNotNull("validateCommand($bad) deve retornar erro", AutoContainerController.validateCommand(bad))
        }
        for (allowed in listOf(0, 16, 17, 18, 29, 35)) {
            assertTrue("Comando $allowed deve ser permitido", AutoContainerController.isCommandAllowed(allowed))
            assertNull(AutoContainerController.validateCommand(allowed))
        }

        // Transport real também bloqueia IDs fora da whitelist antes de tocar Binder/shell
        var shellInvocations = 0
        val strictTransport = AndroidAutoContainerTransport(
            shellRunner = {
                shellInvocations++
                AndroidAutoContainerTransport.ShellOutput(exitCode = 0, stdout = "", stderr = "")
            },
            logSink = {},
        )
        for (bad in forbiddenOrOutside) {
            val res = strictTransport.sendInfo(AutoContainerController.SEND_INFO_TYPE, bad, "")
            assertFalse("Transport deve rejeitar cmd=$bad", res.success)
        }
        assertEquals("Nenhum comando fora da whitelist pode atingir shell/Binder", 0, shellInvocations)

        val sent = mutableListOf<Int>()
        val sleeps = mutableListOf<Long>()
        var displayBorn = false
        val controller = AutoContainerController(
            transport = object : AutoContainerTransport {
                override fun isServiceAvailable(): Boolean = true
                override fun sendInfo(type: Int, infoInt: Int, infoStr: String): AutoContainerCallResult {
                    sent.add(infoInt)
                    if (infoInt == 35) displayBorn = true
                    return AutoContainerCallResult(success = true, returnCode = 0)
                }
            },
            displayInspector = object : SecondaryDisplayInspector {
                override fun inspect(): SecondaryDisplayInfo =
                    if (displayBorn) {
                        SecondaryDisplayInfo(available = true, displayId = 1, name = "fission_bg_xdjaVirtualSurface", width = 1280, height = 480, dpi = 320)
                    } else {
                        SecondaryDisplayInfo.unavailable()
                    }
            },
            sleeper = { ms -> sleeps.add(ms) },
        )

        // Display ausente no modo 16 -> 16, aguarda 1100 ms, 35
        val open16 = controller.setMode(target = ClusterMode.FULLSCREEN)
        assertTrue(open16.success)
        assertEquals(listOf(16, 35), open16.sentCommands)
        assertEquals(listOf(AutoContainerController.WAKE_INTERVAL_MS), sleeps)

        // Restauração sempre envia 18 -> 1100 ms -> 0
        sleeps.clear()
        val restoreRes = controller.restoreOriginal(force = true)
        assertTrue(restoreRes.success)
        assertEquals(listOf(18, 0), restoreRes.sentCommands)
        assertEquals(listOf(AutoContainerController.RESTORE_18_TO_0_DELAY_MS), sleeps)

        // Todos os IDs proibidos/fora da whitelist falham sem atingir o transporte
        sent.clear()
        for (bad in forbiddenOrOutside) {
            assertFalse(controller.sendRawCommand(bad).success)
        }
        assertTrue(sent.isEmpty())
    }

    @Test
    fun restorePanelBydWorksEvenWithoutActiveDaemonSession() {
        val shellCommands = mutableListOf<String>()
        val sleeps = mutableListOf<Long>()
        val adb = object : ClusterAdbExecutor {
            override fun runShell(command: String, timeoutMs: Int): AdbShellCommandResult {
                shellCommands.add(command)
                return AdbShellCommandResult(success = true, stdout = "Result: Parcel(00000000 '....')")
            }
        }
        val manager = ClusterDaemonControllerClient(
            apkPathProvider = { "/data/app/base.apk" },
            adbExecutor = adb,
            sleeper = { ms -> sleeps.add(ms) },
        )

        // Mesmo com o daemon STOPPED (sem projeção ativa), restorePanelBydBlocking envia 18 -> 1100ms -> 0 via uid 2000
        assertTrue(manager.restorePanelBydBlocking())
        assertEquals(2, shellCommands.size)
        assertTrue(shellCommands[0].contains("i32 18"))
        assertTrue(shellCommands[1].contains("i32 0"))
        assertEquals(listOf(AutoContainerController.RESTORE_18_TO_0_DELAY_MS), sleeps)
        assertEquals(ClusterMode.ORIGINAL_BYD, manager.snapshot().currentMode)
    }

    @Test
    fun dynamicDisplayResolverAndResponsiveMetrics640x240And640x360() {
        val selectedSongPro = ClusterDisplayResolver.selectCandidate(
            listOf(
                ClusterDisplayResolver.DisplayCandidate(0, "Built-in Screen", 0, 1920, 1080, 320),
                ClusterDisplayResolver.DisplayCandidate(2, "OtherDisplay", Display.FLAG_PRESENTATION, 1280, 720, 320),
                ClusterDisplayResolver.DisplayCandidate(1, "fission_bg_xdjaVirtualSurface", Display.FLAG_PRESENTATION, 1280, 480, 320),
            ),
        )
        assertNotNull(selectedSongPro)
        assertEquals(1, selectedSongPro!!.displayId)
        assertEquals("fission_bg_xdjaVirtualSurface", selectedSongPro.name)

        // Também descobre fission_magicsentry dinamicamente em outros modelos/firmwares BYD
        val selectedMagicSentry = ClusterDisplayResolver.selectCandidate(
            listOf(
                ClusterDisplayResolver.DisplayCandidate(0, "Built-in Screen", 0, 1920, 1080, 320),
                ClusterDisplayResolver.DisplayCandidate(3, "fission_magicsentry", Display.FLAG_PRESENTATION, 1280, 480, 320),
            ),
        )
        assertNotNull(selectedMagicSentry)
        assertEquals(3, selectedMagicSentry!!.displayId)
        assertEquals("fission_magicsentry", selectedMagicSentry.name)

        // 1280×480 @ 320 dpi -> 640×240 dp (compactHeight = true)
        val metrics240 = ClusterViewportMetrics.fromDisplay(1280, 480, 320, SafeAreaInsetsDp.ZERO)
        assertEquals(640, metrics240.totalWidthDp)
        assertEquals(240, metrics240.totalHeightDp)
        assertTrue(metrics240.compactHeight)

        // 1280×720 @ 320 dpi com Safe Area 0 -> 640×360 dp (compactHeight = false)
        val metrics360Full = ClusterViewportMetrics.fromDisplay(1280, 720, 320, SafeAreaInsetsDp.ZERO)
        assertEquals(640, metrics360Full.totalWidthDp)
        assertEquals(360, metrics360Full.totalHeightDp)
        assertFalse(metrics360Full.compactHeight)

        // 1280×720 @ 320 dpi com Safe Area padrão BYD (top=60, bottom=70) -> 230 dp úteis (compactHeight = true)
        val metrics360BydBars = ClusterViewportMetrics.fromDisplay(1280, 720, 320, SafeAreaInsetsDp.DEFAULT)
        assertEquals(230, metrics360BydBars.usableHeightDp)
        assertTrue(metrics360BydBars.compactHeight)
    }

    @Test
    fun kartStopwatchAdvancesContinuouslyViaTickAndPreservesPauseResumeReset() {
        val engine = ClusterKartEngine()
        engine.toggleLapRunning(nowMs = 10_000L)
        assertTrue(engine.current().lapRunning)

        // Avança continuamente via tick sem depender de nova amostra de telemetria
        engine.tick(nowMs = 10_050L)
        assertEquals(50L, engine.current().currentLapElapsedMs)
        engine.tick(nowMs = 11_250L)
        assertEquals(1_250L, engine.current().currentLapElapsedMs)

        // Pausa preserva tempo exato e ignora ticks subsequentes
        engine.toggleLapRunning(nowMs = 11_500L)
        assertFalse(engine.current().lapRunning)
        assertEquals(1_500L, engine.current().currentLapElapsedMs)
        engine.tick(nowMs = 15_000L)
        assertEquals(1_500L, engine.current().currentLapElapsedMs)

        // Retoma acumulando a partir do tempo pausado
        engine.toggleLapRunning(nowMs = 20_000L)
        engine.tick(nowMs = 20_400L)
        assertEquals(1_900L, engine.current().currentLapElapsedMs)

        // Reset zera cronômetro
        engine.resetSession()
        assertFalse(engine.current().lapRunning)
        assertEquals(0L, engine.current().currentLapElapsedMs)
    }

    @Test
    fun wheelPrevNextChangesCenterPageOnlyOnActionUpWithDebounceWhenEnabled() {
        SteeringProbeManager.resetWheelDebounce()
        val prefs = context.getSharedPreferences(ClusterPreferencesRepository.PREFS_NAME, Context.MODE_PRIVATE)
        val repo = ClusterPreferencesRepository(prefs)
        val pages = listOf(
            ClusterCenterPage.RANGE,
            ClusterCenterPage.AVG_CONSUMPTION,
            ClusterCenterPage.INSTANT_CONSUMPTION,
            ClusterCenterPage.TRIP_AB,
        )
        assertEquals(ClusterCenterPage.RANGE, repo.current().centerPage)

        // Desabilitado -> ignora completamente
        val ignoredWhenOff = SteeringProbeManager.handleWheelPageKeyEvent(
            event = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT),
            wheelPageControlEnabled = false,
            nowElapsedMs = 1_000L,
        ) { delta -> repo.stepCenterPage(delta, pages) }
        assertFalse(ignoredWhenOff)
        assertEquals(ClusterCenterPage.RANGE, repo.current().centerPage)

        // ACTION_DOWN -> nunca dispara
        val ignoredDown = SteeringProbeManager.handleWheelPageKeyEvent(
            event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT),
            wheelPageControlEnabled = true,
            nowElapsedMs = 1_000L,
        ) { delta -> repo.stepCenterPage(delta, pages) }
        assertFalse(ignoredDown)
        assertEquals(ClusterCenterPage.RANGE, repo.current().centerPage)

        // ACTION_UP NEXT -> avança 1 página
        val nextAccepted = SteeringProbeManager.handleWheelPageKeyEvent(
            event = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT),
            wheelPageControlEnabled = true,
            nowElapsedMs = 1_000L,
        ) { delta -> repo.stepCenterPage(delta, pages) }
        assertTrue(nextAccepted)
        assertEquals(ClusterCenterPage.AVG_CONSUMPTION, repo.current().centerPage)

        // Repique dentro de 250 ms -> bloqueado pelo debounce
        val debounced = SteeringProbeManager.handleWheelPageKeyEvent(
            event = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT),
            wheelPageControlEnabled = true,
            nowElapsedMs = 1_180L,
        ) { delta -> repo.stepCenterPage(delta, pages) }
        assertFalse(debounced)
        assertEquals(ClusterCenterPage.AVG_CONSUMPTION, repo.current().centerPage)

        // Após 250 ms, ACTION_UP PREVIOUS -> volta 1 página
        val prevAccepted = SteeringProbeManager.handleWheelPageKeyEvent(
            event = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PREVIOUS),
            wheelPageControlEnabled = true,
            nowElapsedMs = 1_300L,
        ) { delta -> repo.stepCenterPage(delta, pages) }
        assertTrue(prevAccepted)
        assertEquals(ClusterCenterPage.RANGE, repo.current().centerPage)
    }

    @Test
    fun mountStateMachineValidFlowAbsentDisplaySends16Then35AndExistingDisplaySendsOnly16() {
        val log = ClusterDiagnosticLog(maxEntries = 100, mirrorToLogcat = false)
        var nowMs = 1_000L
        val sent = mutableListOf<Int>()
        val sleeps = mutableListOf<Long>()
        var closedHost = 0
        var displayCreated = false
        val display = SecondaryDisplayInfo(
            available = true,
            displayId = 1,
            name = "fission_bg_xdjaVirtualSurface",
            width = 1280,
            height = 480,
            dpi = 320,
        )
        val machine = ClusterMountStateMachine(
            actions = object : ClusterMountActions {
                override fun checkCapability(): Pair<Boolean, String> = true to "AutoContainer OK"
                override fun registerCallback(): AutoContainerCallResult =
                    AutoContainerCallResult(success = true, detail = "cb ok", returnCode = 0)
                override fun sendWhitelistedCommand(cmd: Int): AutoContainerCallResult {
                    sent.add(cmd)
                    if (cmd == 35) displayCreated = true
                    return AutoContainerCallResult(success = true, detail = "ok", returnCode = 0)
                }
                override fun pollVirtualDisplay(): SecondaryDisplayInfo =
                    if (displayCreated) display else SecondaryDisplayInfo.unavailable()
                override fun launchHostOnDisplay(displayId: Int, displayInfo: SecondaryDisplayInfo): Pair<Boolean, String> =
                    true to "launched"
                override fun verifyFullscreenAttached(displayId: Int): Pair<Boolean, SecondaryDisplayInfo> =
                    true to display
                override fun closeLocalHost() {
                    closedHost++
                }
            },
            log = log,
            clockMs = { nowMs },
            sleeper = { ms ->
                sleeps.add(ms)
                nowMs += ms
            },
        )

        // 1. Display ausente -> envia 16 -> 1100 ms -> 35, settle 300 ms -> CLUSTER_ACTIVE
        assertTrue(machine.mount(mode = ClusterMode.FULLSCREEN))
        assertEquals(ClusterMountStep.CLUSTER_ACTIVE, machine.current().step)
        assertEquals(listOf(16, 35), sent)
        assertTrue(sleeps.contains(ClusterTimingConfig.WAKE_SEND_INTERVAL_MS))
        assertTrue(sleeps.contains(ClusterTimingConfig.SETTLE_DISPLAY_DELAY_MS))
        assertEquals(1, machine.current().displayInfo.displayId)

        val entries = log.snapshot()
        assertTrue(entries.any { it.contains("[STEP_01_CHECK_CAPABILITY]") && it.contains("dtMs=") })
        assertTrue(entries.any { it.contains("[STEP_02_REGISTER_CALLBACK]") })
        assertTrue(entries.any { it.contains("[STEP_03_WAKE_SEQUENCE]") && it.contains("16 → 35") })
        assertTrue(entries.any { it.contains("[STEP_04_WAIT_VIRTUAL_DISPLAY]") })
        assertTrue(entries.any { it.contains("[STEP_05_SETTLE_DISPLAY]") })
        assertTrue(entries.any { it.contains("[STEP_06_LAUNCH_HOST_ACTIVITY]") })
        assertTrue(entries.any { it.contains("[STEP_07_VERIFY_FULLSCREEN]") })
        assertTrue(entries.any { it.contains("[CLUSTER_ACTIVE]") && it.contains("res=1280x480@320") })

        // 2. Display já existente -> envia apenas 16 (sem 35 desnecessário)
        sent.clear()
        sleeps.clear()
        assertTrue(machine.mount(mode = ClusterMode.FULLSCREEN))
        assertEquals(listOf(16), sent)

        // 3. Se o display virtual cair durante CLUSTER_ACTIVE, restaura 18 -> 1100 ms -> 0 uma única vez
        sent.clear()
        sleeps.clear()
        assertTrue(machine.onVirtualDisplayLost())
        assertFalse("Segunda chamada onVirtualDisplayLost deve ser no-op", machine.onVirtualDisplayLost())
        assertEquals(ClusterMountStep.CLUSTER_IDLE, machine.current().step)
        assertEquals(listOf(18, 0), sent)
        assertEquals(listOf(ClusterTimingConfig.CLOSE_SEND_INTERVAL_MS), sleeps)
        assertEquals(1, closedHost)
    }

    @Test
    fun mountStateMachineTimeoutInStep04TriggersFallback18Then0AndAborts() {
        val log = ClusterDiagnosticLog(maxEntries = 100, mirrorToLogcat = false)
        var nowMs = 0L
        val sent = mutableListOf<Int>()
        val machine = ClusterMountStateMachine(
            actions = object : ClusterMountActions {
                override fun checkCapability(): Pair<Boolean, String> = true to "ok"
                override fun registerCallback(): AutoContainerCallResult =
                    AutoContainerCallResult(success = true, returnCode = 0)
                override fun sendWhitelistedCommand(cmd: Int): AutoContainerCallResult {
                    sent.add(cmd)
                    return AutoContainerCallResult(success = true, returnCode = 0)
                }
                override fun pollVirtualDisplay(): SecondaryDisplayInfo =
                    SecondaryDisplayInfo.unavailable("sem display")
                override fun launchHostOnDisplay(displayId: Int, displayInfo: SecondaryDisplayInfo): Pair<Boolean, String> =
                    false to "n/a"
                override fun verifyFullscreenAttached(displayId: Int): Pair<Boolean, SecondaryDisplayInfo> =
                    false to SecondaryDisplayInfo.unavailable()
                override fun closeLocalHost() = Unit
            },
            log = log,
            clockMs = { nowMs },
            sleeper = { ms -> nowMs += ms },
        )

        val ok = machine.mount(mode = ClusterMode.FULLSCREEN)
        assertFalse(ok)
        assertEquals(ClusterMountStep.STEP_99_ABORTED_ERROR, machine.current().step)
        assertEquals(ClusterMountStep.STEP_04_WAIT_VIRTUAL_DISPLAY, machine.current().failedStepId)
        // Como houve envio prévio (16, 35), STEP_90_FALLBACK_RESTORE deve disparar 18 -> 0
        assertEquals(listOf(16, 35, 18, 0), sent)
        assertTrue(log.snapshot().any { it.contains("[STEP_90_FALLBACK_RESTORE]") })
        assertTrue(nowMs >= ClusterTimingConfig.DISPLAY_WAIT_TIMEOUT_MS)
    }

    @Test
    fun mountStateMachineUnsupportedVehicleStopsAtStep01WithoutSendingRestore() {
        val log = ClusterDiagnosticLog(maxEntries = 100, mirrorToLogcat = false)
        val sent = mutableListOf<Int>()
        val machine = ClusterMountStateMachine(
            actions = object : ClusterMountActions {
                override fun checkCapability(): Pair<Boolean, String> =
                    false to "AutoContainer indisponível neste veículo"
                override fun registerCallback(): AutoContainerCallResult =
                    AutoContainerCallResult(success = false, returnCode = -1)
                override fun sendWhitelistedCommand(cmd: Int): AutoContainerCallResult {
                    sent.add(cmd)
                    return AutoContainerCallResult(success = true, returnCode = 0)
                }
                override fun pollVirtualDisplay(): SecondaryDisplayInfo = SecondaryDisplayInfo.unavailable()
                override fun launchHostOnDisplay(displayId: Int, displayInfo: SecondaryDisplayInfo): Pair<Boolean, String> =
                    false to "n/a"
                override fun verifyFullscreenAttached(displayId: Int): Pair<Boolean, SecondaryDisplayInfo> =
                    false to SecondaryDisplayInfo.unavailable()
                override fun closeLocalHost() = Unit
            },
            log = log,
            sleeper = {},
        )

        val ok = machine.mount(mode = ClusterMode.FULLSCREEN)
        assertFalse(ok)
        assertEquals(ClusterMountStep.STEP_99_ABORTED_ERROR, machine.current().step)
        assertEquals(ClusterMountStep.STEP_01_CHECK_CAPABILITY, machine.current().failedStepId)
        assertEquals(false, machine.current().capabilitySupported)
        // Nenhum comando (nem 18 -> 0) pode ser enviado em carro sem AutoContainer
        assertTrue(sent.isEmpty())
        assertFalse(log.snapshot().any { it.contains("[STEP_90_FALLBACK_RESTORE]") })
    }

    @Test
    fun mountStateMachinePreventsConcurrentRunsAndBuildsCleanMode16And17Plans() {
        val log = ClusterDiagnosticLog(maxEntries = 50, mirrorToLogcat = false)
        val startedLatch = java.util.concurrent.CountDownLatch(1)
        val releaseLatch = java.util.concurrent.CountDownLatch(1)

        val machine = ClusterMountStateMachine(
            actions = object : ClusterMountActions {
                override fun checkCapability(): Pair<Boolean, String> {
                    startedLatch.countDown()
                    releaseLatch.await(2, java.util.concurrent.TimeUnit.SECONDS)
                    return true to "ok"
                }
                override fun registerCallback(): AutoContainerCallResult =
                    AutoContainerCallResult(success = true, returnCode = 0)
                override fun sendWhitelistedCommand(cmd: Int): AutoContainerCallResult =
                    AutoContainerCallResult(success = true, returnCode = 0)
                override fun pollVirtualDisplay(): SecondaryDisplayInfo =
                    SecondaryDisplayInfo(available = true, displayId = 1, width = 1280, height = 480, dpi = 320)
                override fun launchHostOnDisplay(displayId: Int, displayInfo: SecondaryDisplayInfo): Pair<Boolean, String> =
                    true to "ok"
                override fun verifyFullscreenAttached(displayId: Int): Pair<Boolean, SecondaryDisplayInfo> =
                    true to SecondaryDisplayInfo(available = true, displayId = 1, width = 1280, height = 480, dpi = 320)
                override fun closeLocalHost() = Unit
            },
            log = log,
            sleeper = {},
        )

        // Mutex impede dois ciclos concorrentes
        val t1 = Thread { machine.mount(mode = ClusterMode.FULLSCREEN) }
        t1.start()
        assertTrue(startedLatch.await(2, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(machine.isBusy())
        assertFalse("Segunda montagem concorrente deve ser bloqueada pelo mutex", machine.mount(mode = ClusterMode.FULLSCREEN))
        releaseLatch.countDown()
        t1.join(2_000L)
        assertFalse(machine.isBusy())

        // Planos determinísticos: Modo 16 (ausente) = 16->35; Modo 16 (existente) = 16; Modo 17 (ausente) = 16->35->17; Modo 17 (existente) = 16->17
        assertEquals(
            listOf(16 to 1_100L, 35 to 0L),
            ClusterMountStateMachine.buildWakePlan(ClusterMode.FULLSCREEN, displayAlreadyExists = false),
        )
        assertEquals(
            listOf(16 to 0L),
            ClusterMountStateMachine.buildWakePlan(ClusterMode.FULLSCREEN, displayAlreadyExists = true),
        )
        assertEquals(
            listOf(16 to 1_100L, 35 to 1_000L, 17 to 0L),
            ClusterMountStateMachine.buildWakePlan(ClusterMode.SPLIT_SCREEN, displayAlreadyExists = false),
        )
        assertEquals(
            listOf(16 to 1_000L, 17 to 0L),
            ClusterMountStateMachine.buildWakePlan(ClusterMode.SPLIT_SCREEN, displayAlreadyExists = true),
        )
    }

    @Test
    fun diagnosticLogRingBufferRespectsLimitAndChronologicalOrder() {
        val log = ClusterDiagnosticLog(maxEntries = 3, mirrorToLogcat = false)
        log.append("L1")
        log.append("L2")
        log.append("L3")
        log.append("L4")
        val snap = log.snapshot()
        assertEquals(3, snap.size)
        assertTrue(snap[0].endsWith("L2"))
        assertTrue(snap[1].endsWith("L3"))
        assertTrue(snap[2].endsWith("L4"))
        log.clear()
        assertTrue(log.snapshot().isEmpty())
    }

    @Test
    fun closeSequenceIsIdempotentAndSendsExactlyOne18FollowedByZero() {
        val log = ClusterDiagnosticLog(maxEntries = 100, mirrorToLogcat = false)
        val sent = mutableListOf<Int>()
        val sleeps = mutableListOf<Long>()
        val display = SecondaryDisplayInfo(
            available = true,
            displayId = 1,
            name = "fission_bg_xdjaVirtualSurface",
            width = 1280,
            height = 480,
            dpi = 320,
        )
        var triggerReentrantOnSleep = false
        lateinit var machine: ClusterMountStateMachine
        machine = ClusterMountStateMachine(
            actions = object : ClusterMountActions {
                override fun checkCapability(): Pair<Boolean, String> = true to "ok"
                override fun registerCallback(): AutoContainerCallResult =
                    AutoContainerCallResult(success = true, returnCode = 0)
                override fun sendWhitelistedCommand(cmd: Int): AutoContainerCallResult {
                    sent.add(cmd)
                    return AutoContainerCallResult(success = true, returnCode = 0)
                }
                override fun pollVirtualDisplay(): SecondaryDisplayInfo = display
                override fun launchHostOnDisplay(displayId: Int, displayInfo: SecondaryDisplayInfo): Pair<Boolean, String> =
                    true to "ok"
                override fun verifyFullscreenAttached(displayId: Int): Pair<Boolean, SecondaryDisplayInfo> =
                    true to display
                override fun closeLocalHost() = Unit
            },
            log = log,
            sleeper = { ms ->
                sleeps.add(ms)
                if (triggerReentrantOnSleep && ms == ClusterTimingConfig.CLOSE_SEND_INTERVAL_MS) {
                    // Simula queda do display virtual e clique duplicado durante a pausa 18 -> 0
                    assertFalse(machine.onVirtualDisplayLost())
                    assertFalse(machine.closeOrdered())
                }
            },
        )

        assertTrue(machine.mount(mode = ClusterMode.FULLSCREEN))
        assertEquals(ClusterMountStep.CLUSTER_ACTIVE, machine.current().step)

        // Fecha com chamadas reentrantes/simultâneas -> deve emitir EXATAMENTE [18, 0]
        sent.clear()
        sleeps.clear()
        triggerReentrantOnSleep = true
        assertTrue(machine.closeOrdered())
        assertEquals(ClusterMountStep.CLUSTER_IDLE, machine.current().step)
        assertEquals("Fechamento nunca pode duplicar cmd=18", listOf(18, 0), sent)
        assertEquals(listOf(ClusterTimingConfig.CLOSE_SEND_INTERVAL_MS), sleeps)

        // Fechamento repetido após já estar IDLE é no-op
        sent.clear()
        assertFalse(machine.closeOrdered())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun intercomFlatBufferCodecMatchesIntercomSdkV20250425AndGenericSendInfo2PlumbingWorks() {
        // Verifica constantes oficiais da IntercomSdk v20250425
        assertEquals(1, IntercomFlatBufferCodec.CMD_QUERY)
        assertEquals(2, IntercomFlatBufferCodec.CMD_SET_SKIN)
        assertEquals(3, IntercomFlatBufferCodec.CMD_SET_CARBODY)
        assertEquals(4, IntercomFlatBufferCodec.CMD_SET_NFC)
        assertEquals(5, IntercomFlatBufferCodec.CMD_SET_TRANSLATE)
        assertEquals(1001, IntercomFlatBufferCodec.CMD_QUERY_RESPOND)
        assertEquals(1002, IntercomFlatBufferCodec.CMD_SET_SKIN_RESPOND)
        assertEquals(1003, IntercomFlatBufferCodec.CMD_SET_CARBODY_RESPOND)
        assertEquals(1004, IntercomFlatBufferCodec.CMD_SET_NFC_RESPOND)
        assertEquals(1005, IntercomFlatBufferCodec.CMD_SET_TRANSLATE_RESPOND)
        assertEquals(0, IntercomFlatBufferCodec.SUBID_QUERY_SKIN_CARBODY)
        assertEquals(1, IntercomFlatBufferCodec.SUBID_QUERY_SKIN)
        assertEquals(2, IntercomFlatBufferCodec.SUBID_QUERY_CARBODY)
        assertEquals(3, IntercomFlatBufferCodec.SUBID_QUERY_NFC)
        assertEquals(4, IntercomFlatBufferCodec.SUBID_QUERY_TRANSLATE)

        // Round-trip de CMD_QUERY (cmdId=1) para subId=1..4
        for (subId in listOf(
            IntercomFlatBufferCodec.SUBID_QUERY_SKIN,
            IntercomFlatBufferCodec.SUBID_QUERY_CARBODY,
            IntercomFlatBufferCodec.SUBID_QUERY_NFC,
            IntercomFlatBufferCodec.SUBID_QUERY_TRANSLATE,
        )) {
            val encoded = IntercomFlatBufferCodec.encode(
                IntercomMessage(cmdId = IntercomFlatBufferCodec.CMD_QUERY, subId = subId),
            )
            assertEquals(24, encoded.size)
            val decoded = IntercomFlatBufferCodec.decode(encoded)
            assertNotNull(decoded)
            assertEquals(IntercomFlatBufferCodec.CMD_QUERY, decoded!!.cmdId)
            assertEquals(subId, decoded.subId)
            assertEquals(0, decoded.intParam1)
        }

        // Round-trip de CMD_QUERY_RESPOND (cmdId=1001) com parâmetros extras
        val respondBytes = IntercomFlatBufferCodec.encode(
            IntercomMessage(
                cmdId = IntercomFlatBufferCodec.CMD_QUERY_RESPOND,
                subId = IntercomFlatBufferCodec.SUBID_QUERY_TRANSLATE,
                intParam1 = 12,
                intParam3 = 99,
            ),
        )
        val decodedResp = IntercomFlatBufferCodec.decode(respondBytes)
        assertNotNull(decodedResp)
        assertEquals(IntercomFlatBufferCodec.CMD_QUERY_RESPOND, decodedResp!!.cmdId)
        assertEquals(IntercomFlatBufferCodec.SUBID_QUERY_TRANSLATE, decodedResp.subId)
        assertEquals(12, decodedResp.intParam1)
        assertEquals(0, decodedResp.intParam2)
        assertEquals(99, decodedResp.intParam3)

        // Encanamento genérico sendInfo2 via ClusterIpcServer -> AutoContainerController -> Transport (infraestrutura para 0.7.4)
        val receivedInfo2 = mutableListOf<Pair<Int, ByteArray>>()
        val fakeTransport = object : AutoContainerTransport {
            override fun isServiceAvailable(): Boolean = true
            override fun sendInfo(type: Int, infoInt: Int, infoStr: String): AutoContainerCallResult =
                AutoContainerCallResult(success = true, returnCode = 0)
            override fun sendInfo2(type: Int, payload: ByteArray): AutoContainerCallResult {
                receivedInfo2.add(type to payload)
                return AutoContainerCallResult(success = true, detail = "ok", returnCode = 0)
            }
        }
        val controller = AutoContainerController(
            transport = fakeTransport,
            displayInspector = SecondaryDisplayInspector { SecondaryDisplayInfo.unavailable() },
            sleeper = {},
        )
        val server = ClusterIpcServer(
            port = 0,
            sessionToken = "tok123",
            controller = controller,
            watchdog = ClusterWatchdog(onTimeout = {}),
            onShutdownRequested = {},
        )
        val queryPayload = IntercomFlatBufferCodec.encode(
            IntercomMessage(
                cmdId = IntercomFlatBufferCodec.CMD_QUERY,
                subId = IntercomFlatBufferCodec.SUBID_QUERY_SKIN,
            ),
        )
        val ipcLine = ClusterIpcProtocol.encodeRequest(
            ClusterIpcRequest(
                token = "tok123",
                cmd = ClusterIpcProtocol.CMD_SEND_INFO2,
                mode = IntercomFlatBufferCodec.CHANNEL_INTERCOM,
                payloadHex = IntercomFlatBufferCodec.toHex(queryPayload),
            ),
        )
        val ipcResp = server.processLine(ipcLine)
        assertTrue(ipcResp.ok)
        assertEquals(1, receivedInfo2.size)
        assertEquals(IntercomFlatBufferCodec.CHANNEL_INTERCOM, receivedInfo2[0].first)
        assertEquals(
            IntercomMessage(cmdId = IntercomFlatBufferCodec.CMD_QUERY, subId = IntercomFlatBufferCodec.SUBID_QUERY_SKIN),
            IntercomFlatBufferCodec.decode(receivedInfo2[0].second),
        )
    }
}
