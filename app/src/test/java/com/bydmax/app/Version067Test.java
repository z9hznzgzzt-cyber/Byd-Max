package com.bydmax.app;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.res.Configuration;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import java.util.Collections;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class Version067Test {
    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        ValetManager.resetShared();
        context.deleteDatabase("bydmax.db");
        context.getSharedPreferences("bydmax_valet", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("dashboard_theme", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test
    public void safeZoneRadiusRangeClampingAndAlerts() {
        try (BydMaxDatabase db = new BydMaxDatabase(context)) {
            ValetManager valet = new ValetManager(context, db);

            assertEquals(ValetManager.DEFAULT_SAFE_RADIUS_KM, valet.getSafeZoneRadiusKm());

            valet.setSafeZoneRadiusKm(0);
            assertEquals(1, valet.getSafeZoneRadiusKm());
            assertEquals(ValetManager.RadiusAlert.TOO_SMALL, ValetManager.radiusAlert(1));
            assertTrue(ValetManager.radiusAlertMessage(1).toLowerCase().contains("gps"));

            valet.setSafeZoneRadiusKm(2);
            assertEquals(2, valet.getSafeZoneRadiusKm());
            assertEquals(ValetManager.RadiusAlert.TOO_SMALL, ValetManager.radiusAlert(2));

            for (int km = 3; km <= 7; km++) {
                valet.setSafeZoneRadiusKm(km);
                assertEquals(km, valet.getSafeZoneRadiusKm());
                assertEquals(ValetManager.RadiusAlert.BALANCED, ValetManager.radiusAlert(km));
            }

            valet.setSafeZoneRadiusKm(8);
            assertEquals(8, valet.getSafeZoneRadiusKm());
            assertEquals(ValetManager.RadiusAlert.TOO_LARGE, ValetManager.radiusAlert(8));
            assertTrue(ValetManager.radiusAlertMessage(8).toLowerCase().contains("ampla"));

            valet.setSafeZoneRadiusKm(15);
            assertEquals(10, valet.getSafeZoneRadiusKm());
            assertEquals(ValetManager.RadiusAlert.TOO_LARGE, ValetManager.radiusAlert(10));
        }
    }

    @Test
    public void speedLimitRangeDefaultRecommendedAndExceedanceTracking() {
        try (BydMaxDatabase db = new BydMaxDatabase(context)) {
            ValetManager valet = new ValetManager(context, db);

            // Padrão 60 km/h marcado como recomendado
            assertEquals(60, valet.getSpeedLimitKmh());
            assertTrue(ValetManager.isRecommendedSpeedLimit(60));
            assertTrue(ValetManager.speedLimitLabel(60).contains("recomendado"));
            assertFalse(ValetManager.isRecommendedSpeedLimit(70));

            // Clamping 40–80 km/h
            valet.setSpeedLimitKmh(25);
            assertEquals(40, valet.getSpeedLimitKmh());
            valet.setSpeedLimitKmh(120);
            assertEquals(80, valet.getSpeedLimitKmh());

            // Configura sessão com raio 2 km e limite 60 km/h
            valet.setSafeZoneRadiusKm(2);
            valet.setSpeedLimitKmh(60);
            assertTrue(valet.setPin("1357"));
            long id = valet.activate(1_000_000L, 5000.0, -23.5505, -46.6333);
            assertTrue(id > 0);

            // Abaixo do limite -> 0 excedentes
            valet.recordTelemetry(58.0, 5000.5);
            // Episódio 1 de excesso: 68 km/h (+8) -> pico 74 km/h (+14)
            valet.recordTelemetry(68.0, 5001.0);
            valet.recordTelemetry(74.0, 5001.5);
            // Retorna abaixo do limite
            valet.recordTelemetry(45.0, 5002.0);
            // Episódio 2 de excesso: 65 km/h (+5)
            valet.recordTelemetry(65.0, 5002.5);

            // Sem safe_zones manuais: desloca ~3,3 km ao norte (> 2 km + histerese)
            valet.recordLocation(-23.5205, -46.6333, Collections.emptyList());

            // PIN errado não encerra
            assertNull(valet.deactivate("9999", 1_060_000L, 5003.0));
            assertTrue(valet.isActive());

            // PIN correto encerra e retorna picos + excedentes + raio + zona segura
            ValetManager.SessionSummary summary = valet.deactivate("1357", 1_120_000L, 5003.0);
            assertNotNull(summary);
            assertFalse(valet.isActive());
            assertEquals(2, summary.safeRadiusKm);
            assertEquals(60, summary.speedLimitKmh);
            assertEquals(74.0, summary.maxSpeedKmh, 0.001);
            assertEquals(2, summary.speedExceedCount);
            assertEquals(14.0, summary.maxSpeedExcessKmh, 0.001);
            assertTrue(summary.leftSafeZone);

            String formatted = summary.format();
            assertTrue(formatted, formatted.contains("limite: 60 km/h"));
            assertTrue(formatted, formatted.contains("Excedentes de velocidade: 2 (pico +14 km/h)"));
            assertTrue(formatted, formatted.contains("Raio da zona segura: 2 km"));
        }
    }

    @Test
    public void sqliteV4ToV5AdditiveMigrationPreservesExistingData() {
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
            old.execSQL("CREATE TABLE safe_zones(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, "
                    + "lat REAL NOT NULL, lng REAL NOT NULL, radius_m REAL NOT NULL, enabled INTEGER NOT NULL DEFAULT 1, created_at INTEGER NOT NULL)");
            old.execSQL("CREATE TABLE automation_rules(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, "
                    + "trigger_type TEXT NOT NULL, zone_id INTEGER, action_type TEXT NOT NULL, action_value INTEGER NOT NULL, "
                    + "dry_run INTEGER NOT NULL DEFAULT 1, enabled INTEGER NOT NULL DEFAULT 0, cooldown_sec INTEGER NOT NULL DEFAULT 60, last_triggered_at INTEGER NOT NULL DEFAULT 0)");
            old.execSQL("CREATE TABLE automation_log(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, "
                    + "rule_id INTEGER, trigger_summary TEXT NOT NULL, action_summary TEXT NOT NULL, result TEXT NOT NULL)");
            old.execSQL("CREATE TABLE valet_sessions(id INTEGER PRIMARY KEY AUTOINCREMENT, started_at INTEGER NOT NULL, "
                    + "ended_at INTEGER, max_speed_kmh REAL NOT NULL DEFAULT 0, start_odo_km REAL, end_odo_km REAL, left_safe_zone INTEGER NOT NULL DEFAULT 0)");

            old.execSQL("INSERT INTO legacy_import VALUES (1)");
            old.execSQL("INSERT INTO valet_sessions(id,started_at,ended_at,max_speed_kmh,start_odo_km,end_odo_km,left_safe_zone) "
                    + "VALUES (7, 10000, 20000, 52.0, 1200.0, 1203.5, 1)");
            old.setVersion(4);
        }

        try (BydMaxDatabase helper = new BydMaxDatabase(context)) {
            SQLiteDatabase db = helper.getWritableDatabase();
            assertEquals(BydMaxDatabase.DB_VERSION, db.getVersion());

            try (Cursor c = db.rawQuery(
                    "SELECT max_speed_kmh, start_odo_km, end_odo_km, left_safe_zone, "
                            + "safe_radius_km, speed_limit_kmh, speed_exceed_count, max_speed_excess_kmh "
                            + "FROM valet_sessions WHERE id = 7", null)) {
                assertTrue(c.moveToFirst());
                assertEquals(52.0, c.getDouble(0), 0.001);
                assertEquals(1200.0, c.getDouble(1), 0.001);
                assertEquals(1203.5, c.getDouble(2), 0.001);
                assertEquals(1, c.getInt(3));
                assertEquals(3, c.getInt(4));
                assertEquals(60, c.getInt(5));
                assertEquals(0, c.getInt(6));
                assertEquals(0.0, c.getDouble(7), 0.001);
            }
        }
    }

    @Test
    public void activeValetScreenRespectsBlackAndWhiteThemesAndShowsMinimalContent() {
        try (BydMaxDatabase db = new BydMaxDatabase(context)) {
            ValetManager valet = new ValetManager(context, db);
            valet.setSafeZoneRadiusKm(4);
            valet.setSpeedLimitKmh(60);

            ValetUi.ActiveScreen screen = new ValetUi.ActiveScreen(context, () -> {});
            screen.bind(valet);

            assertEquals("Modo Valet", screen.title.getText().toString());
            String limitsText = screen.limits.getText().toString();
            assertTrue(limitsText, limitsText.contains("4 km"));
            assertTrue(limitsText, limitsText.contains("60 km/h"));
            assertTrue(screen.launcherNotice.getText().toString().toLowerCase().contains("launcher principal"));
            assertEquals("Sair do Modo Valet", screen.exitButton.getText().toString());

            ThemeManager theme = new ThemeManager(context);

            // Tema claro (branco)
            theme.set(ThemeManager.Mode.LIGHT);
            screen.applyTheme(theme.resolve(Configuration.UI_MODE_NIGHT_NO));
            assertTrue(screen.theme().light);
            assertEquals(Color.WHITE, ((ColorDrawable) screen.root.getBackground()).getColor());
            assertEquals(0xFF111111, screen.title.getCurrentTextColor());
            assertEquals(Color.WHITE, screen.exitButton.getCurrentTextColor());

            // Tema escuro / OLED (preto)
            theme.set(ThemeManager.Mode.DARK);
            screen.applyTheme(theme.resolve(Configuration.UI_MODE_NIGHT_YES));
            assertFalse(screen.theme().light);
            assertEquals(Color.BLACK, ((ColorDrawable) screen.root.getBackground()).getColor());
            assertEquals(Color.WHITE, screen.title.getCurrentTextColor());
            assertEquals(Color.BLACK, screen.exitButton.getCurrentTextColor());

            theme.set(ThemeManager.Mode.OLED);
            screen.applyTheme(theme.resolve(Configuration.UI_MODE_NIGHT_NO));
            assertFalse(screen.theme().light);
            assertEquals(Color.BLACK, ((ColorDrawable) screen.root.getBackground()).getColor());
        }
    }

    @Test
    public void mainActivityShowsMinimalActiveScreenWhileValetActiveAndRestoresOnDeactivate() {
        ValetManager valet = ValetManager.shared(context);
        assertTrue(valet.setPin("2468"));
        valet.setSafeZoneRadiusKm(5);
        valet.setSpeedLimitKmh(70);
        valet.activate(1_000_000L, 100.0);

        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                assertNotNull(activity.valetActiveScreen);
                assertEquals(View.VISIBLE, activity.valetActiveScreen.root.getVisibility());
                assertEquals("Modo Valet", activity.valetActiveScreen.title.getText().toString());
                assertTrue(activity.valetActiveScreen.limits.getText().toString().contains("5 km"));
                assertTrue(activity.valetActiveScreen.limits.getText().toString().contains("70 km/h"));

                // Desativa com PIN correto e atualiza tela
                ValetManager.SessionSummary summary = valet.deactivate("2468", 1_060_000L, 102.5);
                assertNotNull(summary);
                activity.refreshValetBanner();
                assertEquals(View.GONE, activity.valetActiveScreen.root.getVisibility());
            });
        }
    }
}
