package com.bydmax.app;

import static org.junit.Assert.*;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class Version070Test {
    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");
    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        ValetManager.resetShared();
        context.deleteDatabase("bydmax.db");
        context.getSharedPreferences("bydmax_valet", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test
    public void versionMetadataAndSqliteV5Unchanged() {
        assertTrue(BuildConfig.VERSION_CODE >= 39);
        assertNotNull(BuildConfig.VERSION_NAME);
        try (BydMaxDatabase helper = new BydMaxDatabase(context)) {
            SQLiteDatabase db = helper.getReadableDatabase();
            assertEquals(BydMaxDatabase.DB_VERSION, db.getVersion());
        }
    }

    @Test
    public void dmiPowertrainMapperShowsCargaNeverRegenDuringAcChargingWithNegativeEnginePower() {
        DmiPowertrainMapper mapper = new DmiPowertrainMapper();

        // Caso real de recarga AC: engine.getEnginePower() retorna -6,0 kW e BMS/Carga está ativa
        DmiPowertrainMapper.State charging = mapper.evaluate(
                5,        // mesmo se ENERGY_STATE reportar 5 (Regen EV)
                -6.0,     // engine.getEnginePower() negativo durante recarga AC
                350.0,    // Tensão HV
                -17.14,   // Corrente HV entrando na bateria (~ -6,0 kW)
                8191.0,   // RPM sentinela EV
                0.0,      // Veículo parado
                true,
                true,     // acCharging = true
                1_000L
        );

        assertTrue(charging.acCharging);
        assertFalse(charging.clutchCoupled);
        assertEquals(" · Carga", charging.totalPowerSuffix());
        assertEquals(" · Carga", charging.batteryPowerSuffix());
        assertEquals("-6,0 kW · Carga", charging.formatTotalPower(PT_BR));
        assertTrue(charging.formatBatteryPower(PT_BR), charging.formatBatteryPower(PT_BR).endsWith(" · Carga"));
        assertFalse(charging.formatTotalPower(PT_BR).contains("Regen"));
        assertFalse(charging.formatBatteryPower(PT_BR).contains("Regen"));
        assertEquals("Recarga AC", charging.modeBadgeLabel());
    }

    @Test
    public void dmiPowertrainMapperShowsRegenOnlyDuringDecelerationOutsideCharging() {
        DmiPowertrainMapper mapper = new DmiPowertrainMapper();

        // Desaceleração/regeneração em movimento fora de recarga
        DmiPowertrainMapper.State regen = mapper.evaluate(
                5,        // Regen EV
                -6.0,     // potência negativa em regeneração
                350.0,
                -17.14,
                8191.0,
                45.0,
                true,
                false,    // acCharging = false
                2_000L
        );

        assertFalse(regen.acCharging);
        assertEquals(" · Regen", regen.totalPowerSuffix());
        assertEquals(" · Regen", regen.batteryPowerSuffix());
        assertEquals("-6,0 kW · Regen", regen.formatTotalPower(PT_BR));
        assertTrue(regen.formatBatteryPower(PT_BR), regen.formatBatteryPower(PT_BR).endsWith(" · Regen"));
        assertFalse(regen.formatTotalPower(PT_BR).contains("Carga"));
        assertFalse(regen.formatBatteryPower(PT_BR).contains("Carga"));
        assertEquals("Regen EV", regen.modeBadgeLabel());

        // Descarga normal positiva
        DmiPowertrainMapper.State discharge = mapper.evaluate(
                2,
                22.5,
                350.0,
                40.0,
                8191.0,
                50.0,
                true,
                false,
                5_000L
        );
        assertEquals("22,5 kW", discharge.formatTotalPower(PT_BR));
        assertTrue(discharge.formatBatteryPower(PT_BR), discharge.formatBatteryPower(PT_BR).endsWith(" · Descarga"));
    }

    @Test
    public void vehicleReadingsIntegratesActiveAcChargingIntoDmiSnapshot() {
        VehicleReadings readings = new VehicleReadings();
        long epoch = readings.reset();
        long t0 = 10_000_000_000L;

        assertTrue(readings.accept(VehicleSignalCatalog.BMS, 1.0, SignalValue.Source.POLL, t0, t0, epoch, false));
        assertTrue(readings.accept(VehicleSignalCatalog.POWER, -6.0, SignalValue.Source.POLL, t0, t0, epoch, false));
        assertTrue(readings.accept(VehicleSignalCatalog.HV, 350.0, SignalValue.Source.POLL, t0, t0, epoch, false));
        assertTrue(readings.accept(VehicleSignalCatalog.AMPS, -17.14, SignalValue.Source.POLL, t0, t0, epoch, false));
        assertTrue(readings.accept(VehicleSignalCatalog.SPEED, 0.0, SignalValue.Source.POLL, t0, t0, epoch, false));

        VehicleSnapshot snapCharging = readings.snapshot(t0 + 100_000_000L);
        assertNotNull(snapCharging.dmi);
        assertTrue(snapCharging.dmi.acCharging);
        assertEquals("-6,0 kW · Carga", snapCharging.dmi.formatTotalPower(PT_BR));
        assertTrue(snapCharging.dmi.formatBatteryPower(PT_BR).endsWith(" · Carga"));

        // Sai da recarga (BMS = 15 Ocioso) -> potência negativa volta a ser Regen
        long t1 = t0 + 2_000_000_000L;
        assertTrue(readings.accept(VehicleSignalCatalog.BMS, 15.0, SignalValue.Source.POLL, t1, t1, epoch, false));
        assertTrue(readings.accept(VehicleSignalCatalog.POWER, -6.0, SignalValue.Source.POLL, t1, t1, epoch, false));
        assertTrue(readings.accept(VehicleSignalCatalog.SPEED, 40.0, SignalValue.Source.POLL, t1, t1, epoch, false));

        VehicleSnapshot snapRegen = readings.snapshot(t1 + 100_000_000L);
        assertNotNull(snapRegen.dmi);
        assertFalse(snapRegen.dmi.acCharging);
        assertEquals("-6,0 kW · Regen", snapRegen.dmi.formatTotalPower(PT_BR));
    }

    @Test
    public void valetUiOmitsExplicitRangeStringsWhileKeepingInternalBounds() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                LinearLayout container = new LinearLayout(activity);
                ThemeManager.Palette palette = new ThemeManager(activity).resolve(0);
                ValetUi.render(activity, container, palette);

                List<String> texts = new ArrayList<>();
                collectTexts(container, texts);
                String joined = String.join("\n", texts);

                assertTrue(joined, joined.contains("Raio da Safe Zone:"));
                assertTrue(joined, joined.contains("Limite de velocidade:"));
                assertFalse("Não deve exibir faixa 1–10 no rótulo", joined.contains("1–10") || joined.contains("1-10"));
                assertFalse("Não deve exibir faixa 40–80 no rótulo", joined.contains("40–80") || joined.contains("40-80"));

                // Limites internos permanecem intactos
                ValetManager valet = ValetManager.shared(activity);
                valet.setSafeZoneRadiusKm(0);
                assertEquals(1, valet.getSafeZoneRadiusKm());
                valet.setSafeZoneRadiusKm(99);
                assertEquals(10, valet.getSafeZoneRadiusKm());
                valet.setSpeedLimitKmh(10);
                assertEquals(40, valet.getSpeedLimitKmh());
                valet.setSpeedLimitKmh(200);
                assertEquals(80, valet.getSpeedLimitKmh());
            });
        }
    }

    @Test
    public void safetyGateBlocksAdbBootstrapWhenMovingOrSimulating() {
        assertEquals(SafetyGate.Decision.ALLOWED, SafetyGate.adbBootstrap(false, 0.0));
        assertEquals(SafetyGate.Decision.ALLOWED, SafetyGate.adbBootstrap(false, null));
        assertEquals(SafetyGate.Decision.STOP_REQUIRED, SafetyGate.adbBootstrap(false, 1.0));
        assertEquals(SafetyGate.Decision.STOP_REQUIRED, SafetyGate.adbBootstrap(false, 42.5));
        assertEquals(SafetyGate.Decision.SIMULATION, SafetyGate.adbBootstrap(true, 0.0));
    }

    private static void collectTexts(View view, List<String> out) {
        if (view instanceof TextView) {
            CharSequence text = ((TextView) view).getText();
            if (text != null) out.add(text.toString());
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectTexts(group.getChildAt(i), out);
            }
        }
    }
}
