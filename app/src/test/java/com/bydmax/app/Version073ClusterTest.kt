package com.bydmax.app

import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import com.bydmax.app.cluster.CalibrationGridMode
import com.bydmax.app.cluster.ClusterAlertSeverity
import com.bydmax.app.cluster.ClusterAppearanceConfig
import com.bydmax.app.cluster.ClusterCenterPage
import com.bydmax.app.cluster.ClusterColorStyle
import com.bydmax.app.cluster.ClusterDisplayMode
import com.bydmax.app.cluster.ClusterKartEngine
import com.bydmax.app.cluster.ClusterPreferencesRepository
import com.bydmax.app.cluster.ClusterSkinId
import com.bydmax.app.cluster.ClusterTelemetrySanitizer
import com.bydmax.app.cluster.ClusterTelemetryState
import com.bydmax.app.cluster.ClusterThemeMode
import com.bydmax.app.cluster.ClusterTpmsState
import com.bydmax.app.cluster.KartZeroToHundredPhase
import com.bydmax.app.cluster.SafeAreaInsetsDp
import com.bydmax.app.cluster.SteeringProbeManager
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
    fun versionMetadataIs073Code42AndSqliteRemainsV6() {
        assertEquals("0.7.3", BuildConfig.VERSION_NAME)
        assertEquals(42, BuildConfig.VERSION_CODE)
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
        assertEquals(SafeAreaInsetsDp(8, 12, 8, 12), def.safeAreaInsetsDp)
        assertFalse(def.steeringProbeEnabled)

        // Atualiza e verifica clamping de Safe Area e valores inválidos de auto-ciclo
        repo1.setSkin(ClusterSkinId.TELEMETRY)
        repo1.setThemeMode(ClusterThemeMode.LIGHT)
        repo1.setColorStyle(ClusterColorStyle.MONOCHROME)
        repo1.setCenterPage(ClusterCenterPage.TRIP_AB)
        repo1.setCenterAutoCycleSec(15)
        repo1.setCalibrationGridMode(CalibrationGridMode.OVERLAY_TRANSPARENT)
        repo1.setSafeAreaInsets(SafeAreaInsetsDp(top = 99, right = 120, bottom = -5, left = 45))
        repo1.setSteeringProbeEnabled(true)

        val updated = repo1.current()
        assertEquals(SafeAreaInsetsDp(top = 40, right = 60, bottom = 0, left = 45), updated.safeAreaInsetsDp)

        // Recria repositório a partir do mesmo SharedPreferences -> confirma persistência integral
        val repo2 = ClusterPreferencesRepository(prefs)
        assertEquals(updated, repo2.current())

        // Reset de Safe Area
        repo2.resetSafeArea()
        assertEquals(SafeAreaInsetsDp.ZERO, repo2.current().safeAreaInsetsDp)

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

        // Conversão TPMS kPa -> PSI (248 kPa ≈ 36 PSI)
        assertEquals(36, ClusterTpmsState.fromRawKpaOrPsi(248.0))
        assertEquals(35, ClusterTpmsState.fromRawKpaOrPsi(35.0))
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
}
