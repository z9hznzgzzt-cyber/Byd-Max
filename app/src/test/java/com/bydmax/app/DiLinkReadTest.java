package com.bydmax.app;

import android.content.*;
import android.provider.Settings;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;
import static com.bydmax.app.VehicleCapabilities.Operation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class DiLinkReadTest {
    private final BydVehicleRepository repository = new BydVehicleRepository(null);

    @SuppressWarnings("unused")
    public static class Song {
        int mode, start = 1, calls;
        public int getTemprature(int zone) { return zone == 4 ? -7 : 20 + zone; }
        public int getOutsideTemperature() { throw new AssertionError(); }
        public int getAcStartState() { return start; }
        public int getAcControlMode() { return mode; }
        public int getAcWindLevel() { return 5; }
        public int getWindLevel() { throw new AssertionError(); }
        public int getAcWindMode() { return 6; }
        public int getAcCompressorMode() { return 0; }
        public int getAcCycleMode() { return 1; }
        public int getAcMaxCoolingState() { return 1; }
        public int getQuickCleanAirState() { return 1; }
        public int getDayTimeLightState() { return 1; }
        public int getSoundEffect() { return 2; }
        public int getACBTWind() { return 1; }
        public int getOperationMode() { return 3; }
        public int getEngineSimulatorVoiceSource() { return 2; }
        public int getEngineVoiceSimulatorState() { return 1; }
        public int getDoorLockStatus(int door) { return door; }
        public int setAcWindLevel(int zone, int level) { calls++; return 0; }
        public void setAcWindLevel(int level) { calls++; }
        private void setHidden() {}
    }

    @Test public void realSnapshotFeedsSharedClimateWithoutWritePermission() {
        Song song = new Song();
        VehicleSnapshot v = repository.read(name -> song);
        VehicleCommandController c = new VehicleCommandController();
        c.update(v, SafetyGate.Gear.UNKNOWN);
        assertEquals(-7, v.signals.values[8], 0);
        assertEquals(21, c.get(DRIVER));
        assertEquals(22, c.get(PASSENGER));
        assertEquals(8, c.get(FAN));
        assertEquals(5, c.airflowLevel());
        assertTrue(c.known(COMPRESSOR));
        assertFalse(c.on(COMPRESSOR));
        assertTrue(c.on(RECIRCULATE) && c.on(MAX_AC) && c.on(PURIFY));
        assertTrue(c.on(FEET) && c.on(GLASS) && c.on(FACE));
        assertTrue(c.on(DRL) && c.on(CALL_REDUCTION) && c.on(LOCK) && c.on(ENGINE_SOUND));
        assertEquals(2, c.get(AUDIO));
        assertEquals(3, v.operationMode, 0);
        assertEquals(2, v.engineVoiceSource, 0);
        assertEquals(CommandResult.BLOCKED, c.command(FAN, 3));
        song.mode = 1;
        c.update(repository.read(name -> song), SafetyGate.Gear.UNKNOWN);
        assertEquals(5, c.get(FAN));
        song.start = 0;
        song.mode = 0;
        c.update(repository.read(name -> song), SafetyGate.Gear.UNKNOWN);
        assertEquals(0, c.get(FAN));
        assertEquals(0, song.calls);
    }

    @SuppressWarnings("unused")
    public static class Legacy {
        public int getTemprature(int zone) { return 65535; }
        public int getOutsideTemperature() { return 18; }
        public int getAcWindLevel() { throw new SecurityException(); }
        public int getWindLevel() { return 2; }
        public int getAcStartState() { return 1; }
        public int getInnerLoopState() { return 1; }
        public int getMaxAcState() { return 1; }
        public int getDayTimeLightState() { return -10013; }
        public int getDayRunningLightState() { return 1; }
        public int getRapidPurificationState() { return 1; }
        public int getBluetoothCallFanReduction() { return 1; }
        public int getDoorLockState() { return 0; }
        public int getFootWindState() { return 1; }
    }

    @Test public void legacyFirmwareAndRestrictedRead() {
        Legacy legacy = new Legacy();
        VehicleSnapshot v = repository.read(name -> legacy);
        assertEquals(18, v.signals.values[8], 0);
        assertEquals(Integer.valueOf(2), v.controls.get(FAN));
        assertEquals(Integer.valueOf(0), v.controls.get(LOCK));
        for (VehicleCapabilities.Operation op : new VehicleCapabilities.Operation[]{
                COMPRESSOR, RECIRCULATE, MAX_AC, FEET, PURIFY, CALL_REDUCTION, DRL})
            assertEquals(op.name(), Integer.valueOf(1), v.controls.get(op));
        assertFalse(v.capabilities.visible(DRIVER, false));
        assertTrue(v.capabilities.visible(DRL, false));
    }

    @Test public void publicSignaturesIncludeOverloadsWithoutCallingMethods() {
        StringBuilder report = new StringBuilder();
        BydTelemetryProbe.appendMethods(report, Song.class);
        String text = report.toString();
        assertTrue(text.contains("getTemprature(int) → int"));
        assertTrue(text.contains("setAcWindLevel(int, int) → int"));
        assertTrue(text.contains("setAcWindLevel(int) → void"));
        assertFalse(text.contains("setHidden") || text.contains("getClass"));
    }

    @Test public void dockAndClimateRenderTheSameLiveReadings() {
        Context app = RuntimeEnvironment.getApplication();
        android.view.View bar = android.view.LayoutInflater.from(app).inflate(R.layout.global_dock, null);
        VehicleCommandController c = new VehicleCommandController();
        ThemeManager.Palette palette = new ThemeManager(app).resolve(0);
        DockClimate dock = new DockClimate(c);
        dock.attach(bar, new DockPanel(bar, null, 0), palette);
        ClimateScreen screen = new ClimateScreen(app, palette, c, () -> {});
        c.listen(screen::refresh);
        Song song = new Song();
        c.update(repository.read(name -> song), SafetyGate.Gear.UNKNOWN);
        android.widget.TextView badge = bar.findViewById(R.id.fan_badge);
        assertEquals(android.view.View.GONE, badge.getVisibility());
        assertTrue(bar.findViewById(R.id.global_air).isSelected());
        assertEquals("21°", ((android.widget.TextView) bar.findViewById(R.id.global_driver)).getText().toString());
        java.util.ArrayList<android.view.View> buttons = new java.util.ArrayList<>();
        screen.findViewsWithText(buttons, "AUTO", android.view.View.FIND_VIEWS_WITH_TEXT);
        assertTrue(buttons.get(0).isSelected());
        song.mode = 1;
        c.update(repository.read(name -> song), SafetyGate.Gear.UNKNOWN);
        assertFalse(buttons.get(0).isSelected());
        assertEquals(android.view.View.VISIBLE, badge.getVisibility());
        assertEquals("5", badge.getText().toString());
        dock.detach();
    }

    @Test public void gpsOpensOnlyGeneralSettingsWithInstructions() {
        int[] calls = {0};
        SystemSettingsNavigator.gps(new ContextWrapper(RuntimeEnvironment.getApplication()) {
            @Override public void startActivity(Intent intent) {
                calls[0]++;
                assertEquals(Settings.ACTION_SETTINGS, intent.getAction());
                assertTrue((intent.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
            }
        });
        assertEquals(1, calls[0]);
        assertTrue(ShadowToast.getTextOfLatestToast().contains("Localização"));
    }
}
