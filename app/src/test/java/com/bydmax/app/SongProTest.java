package com.bydmax.app;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.RuntimeEnvironment;
import static org.junit.Assert.*;
import com.bydmax.app.VehicleCapabilities.Operation;
import static com.bydmax.app.VehicleCapabilities.Operation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class SongProTest {
    @SuppressWarnings("unused")
    public static class BYDAutoAcDevice {
        int mode = 1;
        public int getAcWindMode() { return mode; }
        public int getAcDefrostState(int zone) { return zone == 1 ? 1 : 0; }
        public int getAcTemperatureControlMode() { return 1; }
        public int getTemprature(int zone) { return zone == 4 ? 35 : 20 + zone; }
        public int setAcWindMode(int a, int b) { throw new AssertionError(); }
    }
    @SuppressWarnings("unused")
    public static class BYDAutoSettingDevice {
        public int getSteerAssis() { return 2; }
        public int getDoorLock() { return 1; }
        public int getRearViewMirrorAutoFoldMode() { return 1; }
        public int getRearViewMirrorFlip() { return 0; }
        public int getBackDoorElectricMode() { return 1; }
        public int getDriverSeatAutoReturn() { return 1; }
        public int getSeatHeatingState(int area) { return area == 1 ? 2 : 65535; }
        public int getSeatVentilatingState(int area) { return area == 1 ? -10011 : 3; }
    }
    @SuppressWarnings("unused")
    public static class BYDAutoBodyworkDevice {
        public int getBatteryVoltageLevel() { return 13; }
        public int getWindowState(int area) { return area; }
        public int getWindowOpenPercent(int area) { return 20 * area; }
        public int getDoorState(int area) { return area % 2; }
    }
    @SuppressWarnings("unused")
    public static class BYDAutoTyreDevice {
        public int getTyrePressureValue(int area) { return 220 + area; }
        public int getTyreBatteryValue(int area) { return 90 + area; }
    }
    @SuppressWarnings("unused")
    public static class Lights {
        public int getLightAdbState(int area) { return area; }
        public int getDayTimeLightState() { return 1; }
    }
    @SuppressWarnings("unused")
    public static class Charging {
        int[] time = {21, 15};
        public int getChargingScheduleEnableState() { return 1; }
        public int[] getChargingScheduleTime() { return time; }
    }
    private final BYDAutoAcDevice ac = new BYDAutoAcDevice();
    private final Charging charging = new Charging();
    private final BydVehicleRepository repo = new BydVehicleRepository(RuntimeEnvironment.getApplication());
    private boolean seatDevice;
    private VehicleSnapshot snapshot() {
        return repo.read(name -> {
            switch (name) {
                case "ac.BYDAutoAcDevice": return ac;
                case VehicleCapabilities.SEATS: return seatDevice ? new BYDAutoSettingDevice() : null;
                case "setting.BYDAutoSettingDevice": return new BYDAutoSettingDevice();
                case "bodywork.BYDAutoBodyworkDevice": return new BYDAutoBodyworkDevice();
                case "charging.BYDAutoChargingDevice": return charging;
                case "light.BYDAutoLightDevice": return new Lights();
                default: return null;
            }
        });
    }

    @Test public void sevenModesAndEveryOutletChange() {
        int[] masks = {0, 1, 3, 2, 6, 4, 7, 5};
        Operation[] outlets = {FACE, FEET, GLASS};
        for (int code = 1; code <= 7; code++) {
            ac.mode = code;
            VehicleSnapshot v = snapshot();
            for (int i = 0; i < 3; i++) {
                assertEquals(Integer.valueOf((masks[code] >> i) & 1), v.controls.get(outlets[i]));
                for (int value = 0; value <= 1; value++) {
                    int expected = (masks[code] & ~(1 << i)) | (value << i);
                    try {
                        int next = WindModes.change(code, outlets[i], value);
                        assertTrue(next > 0);
                        assertEquals(expected, masks[next]);
                    } catch (IllegalArgumentException blocked) { assertEquals(0, expected); }
                }
            }
        }
    }

    @SuppressWarnings("unused")
    public static final class Rotation {
        int calls, reads, position, speed;
        public int getGearboxAutoModeType(){return 1;}
        public int getCurrentSpeed(){return speed;}
        public int setPadRotation(int value){calls++;position=value;return 37;}
    }

    @Test public void rotationNeedsOnlyFlagAndSetter(){
        VehicleCapabilities caps=new VehicleCapabilities();
        caps.devices.put(VehicleCapabilities.SET,new Rotation());
        caps.flags.put("ROTATION",0);
        caps.discover(null);
        assertTrue(caps.commands.isEmpty());
        caps.flags.put("ROTATION",1);
        caps.discover(null);
        assertEquals(1,caps.commands.size());
        assertEquals("setPadRotation",caps.commands.get(0).setter.getName());
        caps.devices.put(VehicleCapabilities.SET,new Object());
        caps.discover(null);
        assertTrue(caps.commands.isEmpty());
    }

    @SuppressWarnings("unused")
    public static class Hardware {
        int lock;
        int[] args;
        public int getGearboxAutoModeType(){return 1;}
        public int getCurrentSpeed(){return 0;}
        public int getDoorLock(){return lock;}
        public int getDoorLockStatus(int zone){return 1;}
        public int setDoorLock(int value){return -2147482648;}
        public int getWindowPercent(int area){return area==1?0:45;}
        public int getWindowState(int area){return area==1?0:1;}
        public int setBodyWindowCtrlState(int area,int value){args=new int[]{area,value};return 0;}
        public int setAllWindowState(int a,int b,int c,int d){args=new int[]{a,b,c,d};return 0;}
    }

    @Test public void lockHiddenOnNegativeReadOrUnsupportedWrite()throws Exception{
        Hardware h=new Hardware();
        VehicleCapabilities caps=new VehicleCapabilities();
        caps.flags.put("CAR_SETTINGS",1);
        caps.devices.put(VehicleCapabilities.SET,h);
        caps.devices.put(VehicleCapabilities.LOCKS,h);
        for(int n:new int[]{-10011,-1,65535}){
            h.lock=n;
            caps.discover(null);
            assertTrue(caps.commands.isEmpty());
        }
        h.lock=1;
        caps.discover(null);
        assertEquals(1,caps.commands.size());
        BydCommandPort.BodyCommand cmd=new BydCommandPort.BodyCommand(name->h,
                "Travas",h,"setDoorLock",h,"getDoorLockStatus",1,1,0,2);
        assertTrue(cmd.send(1,()->true).contains("bruto=-2147482648"));
        caps.discover(null);
        assertTrue(caps.commands.isEmpty());
        caps.devices.put(VehicleCapabilities.SET,new Hardware(){});
        caps.discover(null);
        assertEquals(1,caps.commands.size());
    }

    @Test public void windowButtonsAndReadback()throws Exception{
        Hardware h=new Hardware();
        VehicleCapabilities caps=new VehicleCapabilities();
        caps.flags.put("CAR_WINDOW",1);
        caps.devices.put(VehicleCapabilities.BODY,h);
        caps.discover(null);
        assertEquals(5,caps.commands.size());
        assertEquals("0% Fechado",caps.commands.get(0).state());
        assertEquals("45% Aberto",caps.commands.get(1).state());
        String[] names={"Abrir","Meio","Fechar","Parar"};
        int[] values={1,4,2,3};
        assertEquals(names.length,BodyPanel.WindowAction.values().length);
        for(BodyPanel.WindowAction action:BodyPanel.WindowAction.values()){
            int expected=values[action.ordinal()];
            assertEquals(names[action.ordinal()],action.label);
            assertEquals(expected,action.value);
            for(boolean all:new boolean[]{false,true}){
                BydCommandPort.BodyCommand cmd=new BydCommandPort.BodyCommand(name->h,"Vidros",h,
                        all?"setAllWindowState":"setBodyWindowCtrlState",h,null,all?1:2,all?4:2,0,4);
                cmd.send(action.value,()->true);
                assertArrayEquals(all?new int[]{expected,expected,expected,expected}:new int[]{2,expected},h.args);
            }
        }
    }

    @Test public void rotationButtons()throws Exception{
        Rotation device=new Rotation();
        BydCommandPort.BodyCommand cmd=new BydCommandPort.BodyCommand(name->device,
                "Rotação",device,"setPadRotation",device,null,0,1,0,2);
        assertTrue(cmd.rotation());
        String[] names={"Horizontal","Vertical"};
        int[] values={1,2};
        assertEquals(names.length,BodyPanel.RotationAction.values().length);
        for(BodyPanel.RotationAction action:BodyPanel.RotationAction.values()){
            int expected=values[action.ordinal()];
            assertEquals(names[action.ordinal()],action.label);
            assertEquals(expected,action.value);
            cmd.send(action.value,()->true);
            assertEquals(expected,device.position);
        }
    }

    @Test public void neutralVoiceStates(){
        SongProSignalCatalog.Definition d=SongProSignalCatalog.lookup("audio.push.1249906718");
        assertEquals("Solto / inativo",d.format("0"));
        assertEquals("Pressionado (Estado 1)",d.format("1"));
        assertEquals("Pulso / Evento 2 (experimental)",d.format("2"));
    }

    @Test public void oneGestureOneCallAndReadback() throws Exception {
        Rotation device=new Rotation();
        BydCommandPort.BodyCommand cmd=new BydCommandPort.BodyCommand(name->device,
                "Rotação",device,"setPadRotation",device,null,0,1,0,2);
        cmd.orientation=()->{device.reads++;return String.valueOf(device.position);};
        VehicleCommandController c=new VehicleCommandController();
        String result=c.bodywork(cmd,1,true,c.epoch(),()->true);
        assertTrue(result,result.contains("bruto=37") && result.contains("0 → Horizontal (~3 s)"));
        assertEquals(1,device.calls);
        assertEquals(1,device.reads);
        device.speed=1;
        assertEquals(SafetyGate.Decision.STOP_REQUIRED.message,c.bodywork(cmd,0,true,c.epoch(),()->true));
        device.speed=0;
        c.demo=true;
        assertEquals("Bloqueado",c.bodywork(cmd,0,true,c.epoch(),()->true));
        assertEquals(1,device.calls);
    }

    @Test public void readsAreasAndHidesAbsentHardware() {
        android.content.ContentResolver resolver=RuntimeEnvironment.getApplication().getContentResolver();
        for(String key:new String[]{"DRIVER_SEAT_HEATING","PASSENGER_SEAT_HEATING",
                "SEAT_VENTILATION","PASSENGER_SEAT_VENTILATION"})
            android.provider.Settings.System.putInt(resolver,"EXIST_"+key,1);
        assertFalse(snapshot().capabilities.visible(HEAT_LEFT,false));
        seatDevice=true;
        android.provider.Settings.System.putInt(resolver,"EXIST_DRIVER_SEAT_HEATING",0);
        assertFalse(snapshot().capabilities.visible(HEAT_LEFT,false));
        android.provider.Settings.System.putInt(resolver,"EXIST_DRIVER_SEAT_HEATING",1);
        VehicleSnapshot v = snapshot();
        assertEquals(35, v.signals.values[8], 0);
        assertEquals(13, v.signals.values[9], 0);
        for (Operation op : new Operation[]{FRONT, SYNC, LOCK, MIRROR, TRUNK, SEAT_RETURN,
                WINDOW, DRL, ADB_SECOND, SCHEDULE_ENABLED}) assertEquals(op.name(), Integer.valueOf(1), v.controls.get(op));
        for (Operation op : new Operation[]{REAR, MIRROR_FLIP, ADB}) assertEquals(Integer.valueOf(0), v.controls.get(op));
        assertEquals(Integer.valueOf(2), v.controls.get(STEERING));
        assertEquals(Integer.valueOf(20), v.controls.get(WINDOW_PERCENT));
        assertEquals(Integer.valueOf(1275), v.controls.get(SCHEDULE));
        assertEquals(Integer.valueOf(2), v.controls.get(HEAT_LEFT));
        assertEquals(Integer.valueOf(3), v.controls.get(COOL_RIGHT));
        for (Operation op : new Operation[]{COOL_LEFT, HEAT_RIGHT, MEMORY, SEAT, AVAS}) {
            assertFalse(v.capabilities.visible(op, false));
            assertTrue(v.capabilities.visible(op, true));
        }
        for (int[] invalid : new int[][]{null, {}, {24, 0}, {0, 60}, {-10013, 1}, {12, 1, 3}})
            { charging.time = invalid; assertFalse(snapshot().controls.containsKey(SCHEDULE)); }
    }

    @Test public void portRefusesEvenDetectedOrManuallyMarkedHardware() throws Exception {
        BydCommandPort port = new BydCommandPort();
        port.connect(RuntimeEnvironment.getApplication());
        VehicleCommandController c = BydCommandPort.controller();
        c.connect(RuntimeEnvironment.getApplication());
        VehicleSnapshot v = new VehicleSnapshot(100, 0d,null,null,null,null,null,null,null,null,null,null);
        for (Operation op : Operation.values()) {
            v.capabilities.record(op, VehicleCapabilities.State.VALIDATED);
            c.update(v, SafetyGate.Gear.P);
            assertEquals(CommandResult.BLOCKED, c.execute(op, 1, 101));
            try { port.send(op, 1); fail(); } catch (BydCommandPort.Blocked expected) { }
        }
        assertEquals("setAcWindMode", BydCommandPort.signature(FACE, 1).resolve(ac).getName());
        assertEquals(4, BydCommandPort.signature(DRIVER, 21).count);
        assertEquals(4, BydCommandPort.signature(ALL_WINDOWS, 1).count);
        assertEquals("setAcControlMode", BydCommandPort.signature(FAN, 8).name);
        assertEquals("setAcWindLevel", BydCommandPort.signature(FAN, 4).name);
    }

    @SuppressWarnings("unused")
    public static class Extra {
        int forbidden;
        public int getAutoVIN() { return ++forbidden; }
        public int getRealAutoVIN() { return ++forbidden; }
        public int getBTMacAddr() { return ++forbidden; }
        public int getFeatureList() { return ++forbidden; }
        public int getAllStatus() { return ++forbidden; }
        public int getGetPermission() { return ++forbidden; }
        public int getSetPermission() { return ++forbidden; }
        public void setState() { forbidden++; }
        public String getName() { return "01:23:45:67:89:AB"; }
        public int getInvalid() { return -10013; }
        public int getDenied() { throw new SecurityException("sensitive"); }
        public int getDrivingMode() { return 0; }
        public boolean getOk() { return true; }
    }
    private String scan(Object o) {
        StringBuilder out = new StringBuilder();
        BydTelemetryProbe.scan(out, o.getClass(), o);
        return out.toString();
    }
    @Test public void privateAndInvalidReadingsNeverReachReport() {
        Extra extra = new Extra();
        assertEquals("\ngetDrivingMode(): 0\ngetOk(): true", scan(extra));
        assertEquals(0, extra.forbidden);
        assertNull(BydTelemetryProbe.printable(65535));
        assertNull(BydTelemetryProbe.printable(-10011));
        assertNull(BydTelemetryProbe.printable(Double.NaN));
        assertTrue(BydTelemetryProbe.groups(SongProTest.class).contains("BYDAutoAcDevice"));
    }
    @Test public void indexedReadsAndDeadline() {
        String tyres = scan(new BYDAutoTyreDevice());
        String body = scan(new BYDAutoBodyworkDevice());
        String climate = scan(ac);
        for (int i = 1; i <= 6; i++) {
            assertTrue(body.contains("getDoorState(" + i + ")"));
            if (i > 4) continue;
            assertTrue(body.contains("getWindowOpenPercent(" + i + ")"));
            assertTrue(tyres.contains("getTyrePressureValue(" + i + ")"));
            assertTrue(tyres.contains("getTyreBatteryValue(" + i + ")"));
            assertTrue(climate.contains("getTemprature(" + i + ")"));
            if (i <= 2) assertTrue(climate.contains("getAcDefrostState(" + i + ")"));
        }
        assertTrue(BydTelemetryProbe.bounded(new StringBuffer(), () -> {
            try { Thread.sleep(10000); } catch (InterruptedException ignored) {}
        }, 50).contains("Tempo limite"));
    }
}
