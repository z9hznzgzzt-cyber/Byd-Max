package com.bydmax.app;

import android.hardware.IBYDAutoListener;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static com.bydmax.app.SignalValue.Source.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class Version066Test {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @SuppressWarnings("unused")
    public static class DeadGetterDevice {
        int value = 65535;
        public int getTemprature(int area) { return value; }
        public int getGearboxManualModeLevel() { return value; }
        public int getACAutoWindLevel() { return value; }
        public int getFuelAccelerateDeepness() { return 0; }
        public int getVolume() { return 10; }
        public int getDoorLockStatus(int area) { return 1; }
        public int getWindowOpenPercent(int area) { return 0; }
        public int getAcWindMode() { return 1; }
        public int getCurrentSpeed() { return 0; }
        public int getGearboxAutoModeType() { return 1; }
    }

    @SuppressWarnings("unused")
    public static class PreciseSocDevice {
        Integer remaining;
        Integer fallbackSoc;
        int engineSpeed = 8191;
        public int getRemainingBatteryPower() { return remaining == null ? 65535 : remaining; }
        public int getSOCBatteryPercentage() { return fallbackSoc == null ? 65535 : fallbackSoc; }
        public int getEngineSpeed() { return engineSpeed; }
    }

    @Test
    public void evRpmSentinel8191NormalizesToZeroWithoutFailure() {
        assertEquals(SongProSignalCatalog.Availability.DISPONIVEL,
                SongProSignalCatalog.availability("engine.getEngineSpeed()", "8191", 100, 30000));
        assertTrue(SongProSignalCatalog.isEvRpmSentinel("engine.getEngineSpeed()", "8191"));
        assertEquals("0 (EV)", SongProSignalCatalog.lookup("engine.getEngineSpeed()").format("8191"));
        assertEquals(0.0, SongProSignalCatalog.normalizeEngineSpeed(8191.0), 0.0);
        assertEquals(1850.0, SongProSignalCatalog.normalizeEngineSpeed(1850.0), 0.0);

        EngineeringSession session = new EngineeringSession();
        session.record(100, "engine.getEngineSpeed()", "8191", 2);
        EngineeringSession.Signal sig = Objects.requireNonNull(session.signals.get("engine.getEngineSpeed()"));
        assertEquals(0, sig.failures);
        assertEquals(0.0, sig.min, 0.0);
        assertEquals(0.0, sig.max, 0.0);

        VehicleReadings readings = new VehicleReadings();
        assertTrue(readings.accept(VehicleSignalCatalog.RPM, 8191.0, POLL, 1000L, 2000L, 0L, false));
        VehicleSnapshot snap = readings.snapshot(3000L);
        assertEquals(0.0, Objects.requireNonNull(snap.value(VehicleSignalCatalog.RPM)), 0.0);
        assertTrue(snap.evRpmMode);
        assertEquals(SignalValue.Status.VALID, Objects.requireNonNull(snap.readings.get(VehicleSignalCatalog.RPM)).status);

        assertTrue(readings.accept(VehicleSignalCatalog.RPM, 1600.0, POLL, 4000L, 5000L, 0L, false));
        VehicleSnapshot hevSnap = readings.snapshot(6000L);
        assertEquals(1600.0, Objects.requireNonNull(hevSnap.value(VehicleSignalCatalog.RPM)), 0.0);
        assertFalse(hevSnap.evRpmMode);
    }

    @Test
    public void deadGettersAutoSuspendAfterThreeConsecutiveSentinels() throws Exception {
        DeadGetterDevice dev = new DeadGetterDevice();
        int[] sentinels = {65535, -10011, -10013};
        for (int sentinel : sentinels) {
            dev.value = sentinel;
            EngineeringCollector.Reader reader = new EngineeringCollector.Reader(
                    "ac", dev, DeadGetterDevice.class.getMethod("getTemprature", int.class), 3);
            assertEquals(String.valueOf(sentinel), reader.read());
            assertNull(reader.quarantine);
            assertEquals(String.valueOf(sentinel), reader.read());
            assertNull(reader.quarantine);
            assertEquals(String.valueOf(sentinel), reader.read());
            assertNotNull("Expected quarantine after 3 failures for " + sentinel, reader.quarantine);
        }

        // Leitura válida antes da 3ª falha reinicia o contador.
        dev.value = 65535;
        EngineeringCollector.Reader resetReader = new EngineeringCollector.Reader(
                "setting", dev, DeadGetterDevice.class.getMethod("getACAutoWindLevel"), null);
        resetReader.read();
        resetReader.read();
        assertNull(resetReader.quarantine);
        dev.value = 2;
        assertEquals("2", resetReader.read());
        assertNull(resetReader.quarantine);
        dev.value = -10011;
        resetReader.read();
        resetReader.read();
        assertNull(resetReader.quarantine);
        resetReader.read();
        assertNotNull(resetReader.quarantine);

        // speed.getFuelAccelerateDeepness() removido do polling.
        assertFalse(EngineeringCollector.eligible(
                DeadGetterDevice.class.getMethod("getFuelAccelerateDeepness")));

        // Rebalanceamento de polling <= 0.5 Hz (>= 2000 ms) para getters cobertos por push/estáticos.
        assertTrue(new EngineeringCollector.Reader("audio", dev,
                DeadGetterDevice.class.getMethod("getVolume"), null).period() >= 2000);
        assertTrue(new EngineeringCollector.Reader("doorlock", dev,
                DeadGetterDevice.class.getMethod("getDoorLockStatus", int.class), 1).period() >= 2000);
        assertTrue(new EngineeringCollector.Reader("bodywork", dev,
                DeadGetterDevice.class.getMethod("getWindowOpenPercent", int.class), 1).period() >= 2000);
        assertTrue(new EngineeringCollector.Reader("ac", dev,
                DeadGetterDevice.class.getMethod("getAcWindMode"), null).period() >= 2000);
        // SafetyGate/LocalAutomationEngine permanecem rápidos.
        assertEquals(250, new EngineeringCollector.Reader("speed", dev,
                DeadGetterDevice.class.getMethod("getCurrentSpeed"), null).period());
        assertEquals(250, new EngineeringCollector.Reader("gearbox", dev,
                DeadGetterDevice.class.getMethod("getGearboxAutoModeType"), null).period());
    }

    @Test
    public void singleListenerByDefaultSelectiveIdsAndHotPushCoalescing() throws Exception {
        // Fluxo padrão ignora onDataChanged e processa apenas onDataEventChanged.
        EngineeringSession session = new EngineeringSession();
        EngineeringEvents events = new EngineeringEvents();
        assertFalse(events.dualCallbackAudit);
        Engineering511Test.Device device = new Engineering511Test.Device();
        assertTrue(events.attach("light", device,
                Engineering511Test.Device.class.getMethod("registerListener", IBYDAutoListener.class), session));
        device.listener.onDataChanged(new Engineering511Test.Event());
        device.listener.onDataEventChanged(950009866, 1);
        events.close();
        events.drain(session, 100);
        assertEquals(0, session.audit.legacy.get());
        assertEquals(1, session.audit.modern.get());
        assertEquals(1, session.events.size());

        // Assinatura seletiva exclui -1728052840 e 1267728400 e inclui os 4 TPMS.
        int[] settingIds = VehicleSignalCatalog.selectiveFeatureIds("setting");
        for (int id : settingIds) {
            assertNotEquals(HotPushFilter.TIMESTAMP_FEATURE_ID, id);
            assertNotEquals(1267728400, id);
        }
        int[] tyreIds = VehicleSignalCatalog.selectiveFeatureIds("tyre");
        assertEquals(4, tyreIds.length);

        // Coalescing / deadband pré-fila nos 3 pushes de alta taxa.
        HotPushFilter filter = new HotPushFilter();
        long t0 = 1_000_000_000L;
        // 300941320: Δ >= 1.0° e teto 10 Hz (100 ms)
        assertTrue(filter.shouldEnqueue("bodywork.push.300941320", 10.0, t0));
        assertFalse(filter.shouldEnqueue("bodywork.push.300941320", 10.8, t0 + 200_000_000L)); // Δ < 1.0
        assertFalse(filter.shouldEnqueue("bodywork.push.300941320", 15.0, t0 + 50_000_000L));  // < 100 ms (10 Hz)
        assertTrue(filter.shouldEnqueue("bodywork.push.300941320", 11.0, t0 + 100_000_000L));  // Δ = 1.0 e >= 100 ms

        // 300941336: Δ >= 4 e teto 10 Hz
        assertTrue(filter.shouldEnqueue("bodywork.push.300941336", 0.0, t0));
        assertFalse(filter.shouldEnqueue("bodywork.push.300941336", 3.9, t0 + 200_000_000L));  // Δ < 4
        assertFalse(filter.shouldEnqueue("bodywork.push.300941336", 10.0, t0 + 40_000_000L));  // < 100 ms
        assertTrue(filter.shouldEnqueue("bodywork.push.300941336", 4.0, t0 + 100_000_000L));   // Δ = 4 e >= 100 ms

        // 1145045016: Δ >= 1.0 A e teto 10 Hz
        assertTrue(filter.shouldEnqueue("charging.push.1145045016", 20.0, t0));
        assertFalse(filter.shouldEnqueue("charging.push.1145045016", 20.9, t0 + 200_000_000L)); // Δ < 1.0
        assertFalse(filter.shouldEnqueue("charging.push.1145045016", 30.0, t0 + 99_000_000L));  // < 100 ms
        assertTrue(filter.shouldEnqueue("charging.push.1145045016", 21.0, t0 + 100_000_000L));  // Δ = 1.0 e >= 100 ms
    }

    @Test
    public void eventDrivenSignalsDoNotExpireAsStale() {
        String[] eventDrivenKeys = {
                "tyre.push.-1728052956", "tyre.push.-1728052952", "tyre.push.-1728052948", "tyre.push.-1728052944",
                "light.push.950009866", "audio.push.1108344840", "ac.push.1077936144",
                "gearbox.push.692060194", "setting.push.606076973",
                "energy.push.555745294", "energy.push.874512420", "energy.push.874512424"
        };
        for (String key : eventDrivenKeys) {
            assertTrue(key + " should be eventDriven", SongProSignalCatalog.isEventDriven(key));
            assertTrue(key + " definition.eventDriven", SongProSignalCatalog.lookup(key).eventDriven);
            assertEquals(key + " should stay DISPONIVEL after 10 min",
                    SongProSignalCatalog.Availability.DISPONIVEL,
                    SongProSignalCatalog.availability(key, "1", 600_000L, 30_000L));
        }
        // Polling comum continua expirando normalmente.
        assertFalse(SongProSignalCatalog.isEventDriven("speed.getCurrentSpeed()"));
        assertEquals(SongProSignalCatalog.Availability.DESATUALIZADO,
                SongProSignalCatalog.availability("speed.getCurrentSpeed()", "40", 60_000L, 30_000L));
    }

    @Test
    public void catalogPromotionsPreciseBatteryAndTpmsFormatting() {
        String[] confirmedOrHigh = {
                "speed.getCurrentSpeed()", "engine.getEnginePower()", "engine.getEngineSpeed()",
                "energy.push.873463832", "energy.getEnergyState()", "sensor.getSlope()",
                "statistic.getRemainingBatteryPower()", "statistic.getElecPercentageValue()",
                "statistic.getInstantFuelConValue()", "charging.push.1145045000",
                "charging.push.1145045016", "charging.push.1186988040",
                "tyre.push.-1728052956", "tyre.push.-1728052952",
                "tyre.push.-1728052948", "tyre.push.-1728052944"
        };
        for (String key : confirmedOrHigh) {
            SongProSignalCatalog.Confidence c = SongProSignalCatalog.lookup(key).confidence;
            assertTrue(key + " was " + c,
                    c == SongProSignalCatalog.Confidence.CONFIRMADO || c == SongProSignalCatalog.Confidence.ALTA_CONFIANCA);
        }
        assertEquals(SongProSignalCatalog.Confidence.EXPERIMENTAL,
                SongProSignalCatalog.lookup("setting.push.877658160").confidence);
        assertEquals(SongProSignalCatalog.Confidence.EXPERIMENTAL,
                SongProSignalCatalog.lookup("energy.push.874512424").confidence);

        // Bateria precisa (valor / 10.0) com fallback para getSOCBatteryPercentage().
        PreciseSocDevice dev = new PreciseSocDevice();
        dev.remaining = 953;
        dev.fallbackSoc = 95;
        BydVehicleRepository repo = new BydVehicleRepository(RuntimeEnvironment.getApplication());
        VehicleSnapshot preciseSnap = repo.read(name -> dev);
        assertEquals(95.3, Objects.requireNonNull(preciseSnap.battery), 0.001);
        assertEquals("95,3%", preciseSnap.signals.format(new UnitManager(RuntimeEnvironment.getApplication()), 0, false));
        assertTrue(preciseSnap.evRpmMode);
        assertEquals(0.0, Objects.requireNonNull(preciseSnap.signals.values[5]), 0.0);

        dev.remaining = null;
        VehicleSnapshot fallbackSnap = repo.read(name -> dev);
        assertEquals(95.0, Objects.requireNonNull(fallbackSnap.battery), 0.001);

        // TPMS kPa <-> PSI (kPa * 0.145038).
        assertEquals("240 kPa", DashboardView.formatTpmsPressure(240.0, false));
        assertEquals("34,8 PSI", DashboardView.formatTpmsPressure(240.0, true));
    }

    @Test
    public void dmiPowertrainMapperModesDebounceAndPowerSplit() {
        DmiPowertrainMapper mapper = new DmiPowertrainMapper();

        // Todos os códigos mapeados para o enum de UI.
        assertEquals("EV", DmiPowertrainMapper.Mode.fromCode(2).label);
        assertEquals("Regen EV", DmiPowertrainMapper.Mode.fromCode(5).label);
        assertEquals("HEV Série", DmiPowertrainMapper.Mode.fromCode(30).label);
        assertEquals("Regen HEV", DmiPowertrainMapper.Mode.fromCode(15).label);
        assertEquals("HEV Paralelo", DmiPowertrainMapper.Mode.fromCode(8).label);
        assertEquals("HEV Direto + Carga", DmiPowertrainMapper.Mode.fromCode(12).label);
        assertEquals("Transição", DmiPowertrainMapper.Mode.fromCode(32).label);

        // Primeiro estado assume imediatamente: EV (2)
        DmiPowertrainMapper.State ev = mapper.evaluate(2, 20.0, 400.0, 50.0, 8191.0, 40.0, false, 1000L);
        assertEquals(DmiPowertrainMapper.Mode.EV, ev.mode);
        assertEquals(20.0, Objects.requireNonNull(ev.batteryPowerKw), 0.01);
        assertEquals(0.0, Objects.requireNonNull(ev.iceWheelPowerKw), 0.01);
        assertFalse(ev.clutchCoupled);
        assertTrue(ev.evRpmMode);
        assertEquals(0.0, Objects.requireNonNull(ev.engineRpm), 0.0);

        // Debounce de 750 ms: transição em t=1100, t=1849 ainda mantém EV; em t=1850 troca para HEV Paralelo (8).
        DmiPowertrainMapper.State pending = mapper.evaluate(8, 50.0, 400.0, 50.0, 1900.0, 80.0, false, 1100L);
        assertEquals(DmiPowertrainMapper.Mode.EV, pending.mode);
        assertTrue(pending.clutchCoupled);
        assertTrue(pending.clutchCrossValidated); // 1900 / 80 = 23.75 in [22.5, 25.0]
        assertEquals(30.0, Objects.requireNonNull(pending.iceWheelPowerKw), 0.01);

        DmiPowertrainMapper.State beforeDebounce = mapper.evaluate(8, 50.0, 400.0, 50.0, 1900.0, 80.0, false, 1849L);
        assertEquals(DmiPowertrainMapper.Mode.EV, beforeDebounce.mode);

        DmiPowertrainMapper.State afterDebounce = mapper.evaluate(8, 50.0, 400.0, 50.0, 1900.0, 80.0, false, 1850L);
        assertEquals(DmiPowertrainMapper.Mode.HEV_PARALLEL, afterDebounce.mode);

        // Flicker rápido para 32 e volta para 8 antes de 750 ms não troca o badge.
        assertEquals(DmiPowertrainMapper.Mode.HEV_PARALLEL,
                mapper.evaluate(32, 45.0, 400.0, 25.0, 1900.0, 80.0, false, 2000L).mode);
        assertEquals(DmiPowertrainMapper.Mode.HEV_PARALLEL,
                mapper.evaluate(8, 45.0, 400.0, 25.0, 1900.0, 80.0, false, 2400L).mode);

        // Janela de suavização de ~1 s para batteryPowerKw + HEV Direto + Carga (12) com regen/carga negativa.
        mapper.reset();
        mapper.recordBatterySample(400.0, 10.0, 5000L);   // +4 kW (expira em 6100)
        mapper.recordBatterySample(400.0, -25.0, 5600L);  // -10 kW
        mapper.recordBatterySample(400.0, -50.0, 6200L);  // -20 kW (média da janela [5200..6200] = -15 kW)
        DmiPowertrainMapper.State directCharge = mapper.evaluate(12, 25.0, null, null, 2400.0, 100.0, false, 6200L);
        assertEquals(DmiPowertrainMapper.Mode.HEV_DIRECT_CHARGE, directCharge.mode);
        assertEquals(-15.0, Objects.requireNonNull(directCharge.batteryPowerKw), 0.01);
        assertEquals(40.0, Objects.requireNonNull(directCharge.iceWheelPowerKw), 0.01); // 25 - (-15) = 40 kW
        assertTrue(directCharge.clutchCrossValidated); // 2400 / 100 = 24.0 in [22.5, 25.0]
    }

    @Test
    public void engineeringZipHasNonZeroCsvsAndValidCallbacksJsonInDigest() throws Exception {
        File root = tmp.getRoot();
        EngineeringSession session = new EngineeringSession();
        session.journal = new EngineeringJournal(root, session.start);
        session.record(10, "speed.getCurrentSpeed()", "0", 1);
        session.record(20, "ac.getTemprature(3)", "65535", 1);
        // Popula muitos sinais no CallbackAudit para forçar compactação do JSON de callbacks.
        for (int i = 0; i < 400; i++) {
            session.audit.modern.incrementAndGet();
            session.audit.observe(new CallbackAudit.Sample(
                    "setting", "setting.push." + (100000 + i), String.valueOf(i),
                    "onDataEventChanged", "", i * 1_000_000L, i + 1));
        }
        session.audit.finish();

        // Exporta garantindo flush/sync mesmo antes de finish().
        File zipFile = session.save(root, "BYD Max 0.6.6 (37)");
        session.finish();

        try (ZipFile zip = new ZipFile(zipFile)) {
            assertEquals(8, zip.size());
            ZipEntry signalsEntry = zip.getEntry("sinais.csv");
            ZipEntry faultsEntry = zip.getEntry("falhas.csv");
            assertNotNull(signalsEntry);
            assertNotNull(faultsEntry);
            assertTrue("sinais.csv must be > 0 bytes", signalsEntry.getSize() > 0);
            assertTrue("falhas.csv must be > 0 bytes", faultsEntry.getSize() > 0);

            String signalsCsv = readEntry(zip, "sinais.csv");
            String faultsCsv = readEntry(zip, "falhas.csv");
            assertTrue(signalsCsv.contains("speed.getCurrentSpeed();0"));
            assertTrue(faultsCsv.contains("ac.getTemprature(3);65535"));
        }

        // Gera resumo-ia.txt e verifica JSON de callbacks 100% válido e sem corte no meio de linhas.
        EngineeringDigest.save(RuntimeEnvironment.getApplication(), zipFile);
        File digestFile = new File(zipFile.getParentFile(), "resumo-ia.txt");
        assertTrue(digestFile.isFile());
        String digestText = new String(Files.readAllBytes(digestFile.toPath()), StandardCharsets.UTF_8);
        assertTrue(digestText.getBytes(StandardCharsets.UTF_8).length <= 15500);

        String callbacksJsonLine = null;
        for (String line : digestText.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("{")) {
                callbacksJsonLine = trimmed;
                assertTrue("JSON line must not be truncated mid-object: " + trimmed, trimmed.endsWith("}"));
            }
        }
        assertNotNull("Expected valid callbacks JSON in resumo-ia.txt", callbacksJsonLine);
        JSONObject parsed = new JSONObject(callbacksJsonLine);
        assertEquals(400L, parsed.getLong("recebidosOnDataEventChanged"));
    }

    private static String readEntry(ZipFile zip, String name) throws IOException {
        try (Scanner sc = new Scanner(zip.getInputStream(zip.getEntry(name)), StandardCharsets.UTF_8.name()).useDelimiter("\\A")) {
            return sc.hasNext() ? sc.next() : "";
        }
    }
}
