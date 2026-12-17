package com.bydmax.app;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class Version065Test {
    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        context.deleteDatabase("bydmax.db");
        context.getSharedPreferences("bydmax_automation", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("bydmax_valet", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @SuppressWarnings("unused")
    public static class EnergySettingDevice {
        int feedback = 2;
        int ePedal = 0;
        boolean ePedalChangesState = false;
        int rotationCalls = 0;

        public int getGearboxAutoModeType() { return 1; }
        public int getCurrentSpeed() { return 0; }
        public int getEnergyFeedback() { return feedback; }
        public int setEnergyFeedback(int v) { feedback = v; return 0; }
        public int getEPedalMode() { return ePedal; }
        public int setEPedalMode(int v) {
            if (ePedalChangesState) ePedal = v;
            return 0;
        }
        public int setPadRotation(int v) { rotationCalls++; return 0; }
    }

    @Test
    public void energyFeedbackActionRangeAndReadablePreview() throws Exception {
        assertEquals(2, BodyPanel.EnergyFeedbackAction.values().length);
        assertEquals("Padrão", BodyPanel.EnergyFeedbackAction.STANDARD.label);
        assertEquals(2, BodyPanel.EnergyFeedbackAction.STANDARD.value);
        assertEquals("Alta", BodyPanel.EnergyFeedbackAction.HIGH.label);
        assertEquals(3, BodyPanel.EnergyFeedbackAction.HIGH.value);

        EnergySettingDevice dev = new EnergySettingDevice();
        VehicleCapabilities caps = new VehicleCapabilities();
        caps.flags.put("CAR_SETTINGS", 1);
        caps.devices.put(VehicleCapabilities.SET, dev);
        caps.discover(null);

        BydCommandPort.BodyCommand regen = null;
        for (BydCommandPort.BodyCommand c : caps.commands) {
            if (c.energyFeedback()) regen = c;
        }
        assertNotNull(regen);
        assertEquals(2, regen.min);
        assertEquals(3, regen.max);
        assertEquals("Padrão", regen.preview);

        BydCommandPort.BodyCommand cmd = new BydCommandPort.BodyCommand(
                name -> dev, "Energia · regeneração", dev, "setEnergyFeedback", dev, "getEnergyFeedback", 0, 1, 2, 3);
        String out = cmd.send(3, () -> true);
        assertTrue(out, out.contains("Padrão → Alta"));
        assertEquals(3, dev.feedback);
        try {
            cmd.send(1, () -> true);
            fail("Faixa deve ser 2–3");
        } catch (BydCommandPort.Blocked expected) {
            assertTrue(expected.getMessage().contains("faixa"));
        }
    }

    @Test
    public void ePedalHiddenInControlsWhenUnsupportedOrUnchangedButKeptInProbe() throws Exception {
        EnergySettingDevice dev = new EnergySettingDevice() {};
        VehicleCapabilities caps = new VehicleCapabilities();
        caps.flags.put("CAR_SETTINGS", 1);
        caps.devices.put(VehicleCapabilities.SET, dev);

        // Leitura negativa/sentinela bloqueia descoberta
        for (int invalid : new int[]{-1, -10011, 65535}) {
            dev.ePedal = invalid;
            caps.discover(null);
            for (BydCommandPort.BodyCommand c : caps.commands) {
                assertFalse("Não deve expor e-Pedal com leitura " + invalid, c.ePedal());
            }
        }

        // Leitura válida 0: descoberto e visível inicialmente
        dev.ePedal = 0;
        dev.ePedalChangesState = false;
        caps.discover(null);
        BydCommandPort.BodyCommand ePedal = null;
        for (BydCommandPort.BodyCommand c : caps.commands) if (c.ePedal()) ePedal = c;
        assertNotNull(ePedal);
        assertFalse(ePedal.hiddenInControls());

        // Envio retorna 0 sem alterar estado -> oculto em Controles (!probe), mantido na Sonda (probe=true)
        BydCommandPort.BodyCommand sendCmd = new BydCommandPort.BodyCommand(
                name -> dev, "Condução · e-Pedal", dev, "setEPedalMode", dev, "getEPedalMode", 0, 1, 0, 2);
        sendCmd.send(1, () -> true);

        assertTrue(ePedal.hiddenInControls());
        List<BydCommandPort.BodyCommand> controlsVisible = BodyPanel.visibleCommands(caps.commands, false);
        for (BydCommandPort.BodyCommand c : controlsVisible) assertFalse(c.ePedal());

        List<BydCommandPort.BodyCommand> probeVisible = BodyPanel.visibleCommands(caps.commands, true);
        boolean foundInProbe = false;
        for (BydCommandPort.BodyCommand c : probeVisible) if (c.ePedal()) foundInProbe = true;
        assertTrue("Sonda deve preservar e-Pedal para diagnóstico multi-veículo", foundInProbe);
    }

    @Test
    public void rotationFeedbackShowsRequestedTargetWithThreeSecondsTransition() throws Exception {
        EnergySettingDevice dev = new EnergySettingDevice();
        BydCommandPort.BodyCommand rot = new BydCommandPort.BodyCommand(
                name -> dev, "Rotação", dev, "setPadRotation", dev, null, 0, 1, 0, 2);
        rot.orientation = () -> "Vertical";

        String toHoriz = rot.send(1, () -> true);
        assertTrue(toHoriz, toHoriz.contains("Vertical → Horizontal (~3 s)"));
        assertFalse(toHoriz, toHoriz.contains("Vertical → Vertical"));

        String toVert = rot.send(2, () -> true);
        assertTrue(toVert, toVert.contains("Vertical → Vertical (~3 s)"));
        assertEquals(2, dev.rotationCalls);
    }

    @Test
    public void sqliteV3ToV4MigrationPreservesExistingV3Data() {
        try (SQLiteDatabase old = context.openOrCreateDatabase("bydmax.db", 0, null)) {
            old.execSQL("CREATE TABLE trips (id INTEGER PRIMARY KEY, started_at INTEGER NOT NULL, "
                    + "ended_at INTEGER NOT NULL, duration_s INTEGER NOT NULL, distance_m REAL NOT NULL, "
                    + "top_speed_kmh INTEGER NOT NULL, pending INTEGER NOT NULL DEFAULT 0, "
                    + "start_soc REAL, end_soc REAL, start_fuel REAL, end_fuel REAL, odometer_delta REAL)");
            old.execSQL("CREATE TABLE legacy_import (done INTEGER NOT NULL)");
            old.execSQL("CREATE TABLE trip_points(id INTEGER PRIMARY KEY AUTOINCREMENT, trip_id INTEGER NOT NULL "
                    + "REFERENCES trips(id) ON DELETE CASCADE, segment INTEGER NOT NULL DEFAULT 0, recorded_at INTEGER NOT NULL,"
                    + "elapsed_ms INTEGER, lat REAL NOT NULL, lng REAL NOT NULL, speed_kmh REAL, accuracy_m REAL, bearing_deg REAL, altitude_m REAL)");
            old.execSQL("CREATE TABLE energy_logs(id INTEGER PRIMARY KEY AUTOINCREMENT, recorded_at INTEGER NOT NULL,"
                    + "created_at INTEGER NOT NULL, kind TEXT NOT NULL, amount REAL NOT NULL,"
                    + "unit_price_micros INTEGER, total_cost_cents INTEGER, odometer_km REAL, note TEXT, "
                    + "source TEXT NOT NULL DEFAULT 'manual', full_tank INTEGER NOT NULL DEFAULT 0, start_soc REAL, end_soc REAL)");
            old.execSQL("CREATE TABLE consumption_markers(kind TEXT PRIMARY KEY, recorded_at INTEGER NOT NULL,"
                    + "odometer_km REAL, energy_log_id INTEGER REFERENCES energy_logs(id) ON DELETE SET NULL)");

            old.execSQL("INSERT INTO legacy_import VALUES (1)");
            old.execSQL("INSERT INTO trips(id,started_at,ended_at,duration_s,distance_m,top_speed_kmh,pending,start_soc) "
                    + "VALUES (42,1000,7000,6,250,45,0,88.5)");
            old.execSQL("INSERT INTO trip_points(trip_id,recorded_at,elapsed_ms,lat,lng) VALUES (42,1000,100,-23.5,-46.6)");
            old.execSQL("INSERT INTO energy_logs(id,recorded_at,created_at,kind,amount) VALUES (9,2000,2000,'charge',18.5)");
            old.setVersion(3);
        }

        try (BydMaxDatabase helper = new BydMaxDatabase(context)) {
            SQLiteDatabase db = helper.getWritableDatabase();
            assertEquals(BydMaxDatabase.DB_VERSION, db.getVersion());

            // Dados antigos da v3 100% preservados
            try (Cursor c = db.rawQuery("SELECT distance_m, start_soc FROM trips WHERE id=42", null)) {
                assertTrue(c.moveToFirst());
                assertEquals(250.0, c.getDouble(0), 0.001);
                assertEquals(88.5, c.getDouble(1), 0.001);
            }
            try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM trip_points WHERE trip_id=42", null)) {
                assertTrue(c.moveToFirst());
                assertEquals(1, c.getInt(0));
            }
            try (Cursor c = db.rawQuery("SELECT amount FROM energy_logs WHERE id=9", null)) {
                assertTrue(c.moveToFirst());
                assertEquals(18.5, c.getDouble(0), 0.001);
            }

            // Novas tabelas da v4 criadas e funcionais
            for (String table : new String[]{"safe_zones", "automation_rules", "automation_log", "valet_sessions"}) {
                try (Cursor c = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name=?", new String[]{table})) {
                    assertTrue("Tabela ausente: " + table, c.moveToFirst());
                }
            }
        }
    }

    @Test
    public void localAutomationEngineGuardrailsSafetyGateHysteresisAndLogs() {
        try (BydMaxDatabase db = new BydMaxDatabase(context)) {
            AutomationStore store = new AutomationStore(context, db);
            assertFalse("Toggle mestre deve iniciar desligado", store.isMasterEnabled());

            AtomicInteger execCalls = new AtomicInteger();
            List<String> executed = new ArrayList<>();
            LocalAutomationEngine engine = new LocalAutomationEngine(store, (action, value) -> {
                execCalls.incrementAndGet();
                executed.add(action.name() + "=" + value);
                return "ok";
            });

            long zoneId = store.saveZone(new AutomationStore.SafeZone(
                    0, "Casa", -23.550500, -46.633300, 100.0, true, 1000L));

            // Regra 1: dry-run por padrão em ENTER_PARK
            long dryRuleId = store.saveRule(new AutomationStore.AutomationRule(
                    0, "Fechar vidros dry-run", LocalAutomationEngine.TriggerType.ENTER_PARK.name(),
                    null, LocalAutomationEngine.ActionType.WINDOWS_CLOSE_ALL.name(), 2,
                    true, true, 30, 0L)); // cooldown 30 deve ser forçado para >= 60

            // Toggle mestre desligado -> nada dispara
            LocalAutomationEngine.TelemetryState parked = new LocalAutomationEngine.TelemetryState(false, 1.0, 0.0, 100_000_000L);
            LocalAutomationEngine.TelemetryState driving = new LocalAutomationEngine.TelemetryState(false, 4.0, 20.0, 100_000_000L);
            engine.onTelemetry(driving, 10_000L);
            assertTrue(engine.onTelemetry(parked, 20_000L).isEmpty());
            assertEquals(0, execCalls.get());
            assertTrue(store.listLogs(10).isEmpty());

            // Liga mestre: dry-run registra no log sem chamar executor
            store.setMasterEnabled(true);
            engine.onTelemetry(driving, 30_000L);
            List<String> dryOut = engine.onTelemetry(parked, 40_000L);
            assertEquals(1, dryOut.size());
            assertTrue(dryOut.get(0).contains("DRY-RUN"));
            assertEquals(0, execCalls.get());
            assertEquals(1, store.listLogs(10).size());

            // Cooldown mínimo de 60 s bloqueia novo disparo em +30 s (70_000L)
            engine.onTelemetry(driving, 60_000L);
            assertTrue(engine.onTelemetry(parked, 70_000L).isEmpty());
            // Após 60 s (105_000L) permite disparar novamente
            engine.onTelemetry(driving, 101_000L);
            assertEquals(1, engine.onTelemetry(parked, 105_000L).size());

            // Desativa dry-run da regra 1 -> testa bloqueio do SafetyGate fora de P e com velocidade > 0
            store.saveRule(new AutomationStore.AutomationRule(
                    dryRuleId, "Fechar vidros real", LocalAutomationEngine.TriggerType.ENTER_PARK.name(),
                    null, LocalAutomationEngine.ActionType.WINDOWS_CLOSE_ALL.name(), 2,
                    false, true, 60, 0L));

            List<String> blockedDrive = engine.evaluateTrigger(
                    LocalAutomationEngine.TriggerType.ENTER_PARK, null, "Teste em D", driving, 200_000L);
            assertEquals(1, blockedDrive.size());
            assertTrue(blockedDrive.get(0).contains("BLOQUEADO"));
            assertEquals(0, execCalls.get());

            LocalAutomationEngine.TelemetryState movingInP = new LocalAutomationEngine.TelemetryState(false, 1.0, 2.5, 100_000_000L);
            List<String> blockedSpeed = engine.evaluateTrigger(
                    LocalAutomationEngine.TriggerType.ENTER_PARK, null, "Teste velocidade > 0", movingInP, 200_000L);
            assertEquals(1, blockedSpeed.size());
            assertTrue(blockedSpeed.get(0).contains("BLOQUEADO"));
            assertEquals(0, execCalls.get());

            // Modo Simular também bloqueado
            LocalAutomationEngine.TelemetryState sim = new LocalAutomationEngine.TelemetryState(true, 1.0, 0.0, 0L);
            List<String> blockedSim = engine.evaluateTrigger(
                    LocalAutomationEngine.TriggerType.ENTER_PARK, null, "Teste simulação", sim, 200_000L);
            assertEquals(1, blockedSim.size());
            assertTrue(blockedSim.get(0).contains("BLOQUEADO"));
            assertEquals(0, execCalls.get());

            // Em P + 0 km/h real -> executa e registra
            List<String> okRun = engine.evaluateTrigger(
                    LocalAutomationEngine.TriggerType.ENTER_PARK, null, "Entrada em P", parked, 200_000L);
            assertEquals(1, okRun.size());
            assertTrue(okRun.get(0).contains("EXECUTADO"));
            assertEquals(1, execCalls.get());
            assertEquals("WINDOWS_CLOSE_ALL=2", executed.get(0));

            // Histerese de safe_zone (raio 100 m -> histerese = max(25, 20) = 25 m -> saída só > 125 m)
            store.saveRule(new AutomationStore.AutomationRule(
                    0, "Sair de Casa", LocalAutomationEngine.TriggerType.EXIT_SAFE_ZONE.name(),
                    zoneId, LocalAutomationEngine.ActionType.ADB_BRIGHTNESS.name(), 200,
                    false, true, 60, 0L));

            // Posição inicial dentro da zona (0 m)
            assertTrue(engine.onGpsFix(-23.550500, -46.633300, parked, 300_000L).isEmpty());
            // Move ~111 m para norte (0.001 deg lat ~= 111 m): fora do raio 100 m, mas dentro da histerese (125 m) -> NÃO dispara saída
            assertTrue(engine.onGpsFix(-23.549500, -46.633300, parked, 310_000L).isEmpty());
            assertEquals(1, execCalls.get());
            // Move ~167 m para norte (0.0015 deg lat ~= 167 m > 125 m) -> dispara EXIT_SAFE_ZONE!
            List<String> exitOut = engine.onGpsFix(-23.549000, -46.633300, parked, 320_000L);
            assertEquals(1, exitOut.size());
            assertTrue(exitOut.get(0).contains("EXECUTADO"));
            assertEquals(2, execCalls.get());
            assertEquals("ADB_BRIGHTNESS=200", executed.get(1));
        }
    }

    @Test
    public void valetManagerPinHashSaltLockingAndSessionMetrics() {
        try (BydMaxDatabase db = new BydMaxDatabase(context)) {
            ValetManager valet = new ValetManager(context, db);
            assertFalse(valet.hasPin());
            assertFalse(valet.isActive());

            assertFalse(valet.setPin("123"));
            assertFalse(valet.setPin("1234567"));
            assertFalse(valet.setPin("abcd"));
            assertTrue(valet.setPin("2468"));
            assertTrue(valet.hasPin());

            // PIN nunca pode ficar em texto puro nas preferências
            SharedPreferences prefs = context.getSharedPreferences("bydmax_valet", Context.MODE_PRIVATE);
            String salt = prefs.getString("pin_salt", "");
            String hash = prefs.getString("pin_hash", "");
            assertFalse(salt.isEmpty());
            assertFalse(hash.isEmpty());
            assertNotEquals("2468", hash);
            assertFalse(hash.contains("2468"));
            assertEquals(64, hash.length());

            assertTrue(valet.verifyPin("2468"));
            assertFalse(valet.verifyPin("9999"));

            // Ativar sessão Valet
            long sessionId = valet.activate(1_000_000L, 12_340.5);
            assertTrue(sessionId > 0);
            assertTrue(valet.isActive());

            // Registra telemetria e saída de zona segura
            valet.recordTelemetry(38.0, 12_342.0);
            valet.recordTelemetry(64.5, 12_345.5);
            valet.recordTelemetry(22.0, 12_346.0);

            List<AutomationStore.SafeZone> zones = new ArrayList<>();
            zones.add(new AutomationStore.SafeZone(1, "Estacionamento", -23.5505, -46.6333, 100.0, true, 1000L));
            valet.recordLocation(-23.5400, -46.6333, zones); // ~1.16 km fora da zona

            // Desativar com PIN incorreto falha e mantém ativo
            assertNull(valet.deactivate("0000", 1_120_000L, 12_346.5));
            assertTrue(valet.isActive());

            // Desativar com PIN correto encerra e retorna métricas completas
            ValetManager.SessionSummary summary = valet.deactivate("2468", 1_180_000L, 12_347.0);
            assertNotNull(summary);
            assertFalse(valet.isActive());
            assertEquals(180_000L, summary.durationMs());
            assertEquals(64.5, summary.maxSpeedKmh, 0.001);
            assertEquals(6.5, summary.distanceKm(), 0.001);
            assertTrue(summary.leftSafeZone);
            assertEquals(1, valet.listSessions(5).size());
        }
    }
}
