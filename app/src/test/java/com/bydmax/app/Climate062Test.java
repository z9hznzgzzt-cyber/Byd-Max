package com.bydmax.app;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.bydmax.app.VehicleCapabilities.Operation.*;
import static com.bydmax.app.SafetyGate.Decision.*;
import static com.bydmax.app.SignalValue.Source.POLL;

public class Climate062Test {
    @Test public void requiresRealFreshTelemetry(){
        VehicleReadings readings=new VehicleReadings();
        readings.accept(VehicleSignalCatalog.SPEED,50d,POLL,1,1,0,false);
        readings.accept(VehicleSignalCatalog.GEAR,4d,POLL,2,2,0,false);
        readings.accept(VehicleSignalCatalog.LEFT,22d,POLL,3,3,0,false);
        VehicleSnapshot v=readings.snapshot(900_000_000L);
        assertEquals(ALLOWED,SafetyGate.climate(DRIVER,32,false,v,1_000_000_001L));
        assertEquals(INVALID,SafetyGate.climate(DRIVER,23,false,v,1_000_000_002L));
        assertEquals(INVALID,SafetyGate.climate(DRIVER,23,false,v,1));
        assertEquals(SIMULATION,SafetyGate.climate(DRIVER,23,true,v,4));
        assertEquals(DENIED,SafetyGate.climate(DRIVER,16,false,v,4));
        assertEquals(DENIED,SafetyGate.climate(DRIVER,33,false,v,4));
        assertEquals(DENIED,SafetyGate.climate(FAN,8,false,v,4));
        assertEquals(DENIED,SafetyGate.climate(LOCK,1,false,v,4));
        assertEquals(DENIED,SafetyGate.climate(HEAT_LEFT,1,false,v,4));
        readings.reset();
        assertEquals(INVALID,SafetyGate.climate(DRIVER,23,false,readings.snapshot(10),10));
    }

    @SuppressWarnings("unused")
    public static class Device {
        public static final int AC_TEMP_IN_CELSIUS_MAX=30;
        int calls,zone,mode=1;
        boolean restricted;
        public int getAcTemperatureControlMode(){return mode;}
        public int setAcTemperature(int area,int value,int source,int unit){
            calls++;zone=area;args=new int[]{area,value,source,unit};
            assertEquals(0,source);assertEquals(1,unit);
            if(restricted)throw new SecurityException();
            return 0;
        }
        int[] args;
        public int getAcWindMode(){return 1;}
        public int setAcWindMode(int source,int mode){args=new int[]{source,mode};return 0;}
        public int setAcWindLevel(int source,int level){args=new int[]{source,level};return 0;}
        public int setAcTemperatureControlMode(int source,int mode){args=new int[]{source,mode};return 0;}
        public int setAcDefrostState(int source,int area,int value){args=new int[]{source,area,value};return 0;}
        public int setAcCycleMode(int source,int value){args=new int[]{source,value};return 0;}
        public int setAcCompressorMode(int source,int value){args=new int[]{source,value};return 0;}
        public int setAcMaxCoolingState(int value){args=new int[]{value};return 0;}
        public int start(int source){calls++;args=new int[]{source};return -10013;}
        public int stop(int source){calls++;args=new int[]{source};return 0;}
    }
    private void check(VehicleCapabilities.Operation op,int value,int... expected)throws Exception{
        Device ac=new Device();
        assertEquals(0,AcWriter.send(ac,op,value,()->true));
        assertArrayEquals(op.name(),expected,ac.args);
    }
    @Test public void controlsTranslateToHalValues() throws Exception {
        check(DRIVER,24,1,24,0,1);
        check(PASSENGER,22,2,22,0,1);
        check(FAN,6,0,6);
        check(FACE,1,0,1);
        check(FEET,1,0,2);
        check(GLASS,1,0,7);
        check(COMPRESSOR,1,0,1);
        check(RECIRCULATE,1,0,1);
        check(MAX_AC,1,1);
        check(SYNC,1,0,0);
        check(SYNC,0,0,1);
        check(FRONT,0,0,1,0);
        check(REAR,1,0,2,1);
        assertThrows(IllegalArgumentException.class,()->AcWriter.send(new Device(),FACE,0,()->true));
    }
    @Test public void powerNeedsBothMethods() throws Exception {
        check(AC_POWER,0,0);
        @SuppressWarnings("unused")
        Object onOnly=new Object(){public int start(int source){throw new AssertionError();}};
        @SuppressWarnings("unused")
        Object offOnly=new Object(){public int stop(int source){throw new AssertionError();}};
        assertThrows(NoSuchMethodException.class,()->AcWriter.send(onOnly,AC_POWER,1,()->true));
        assertThrows(NoSuchMethodException.class,()->AcWriter.send(offOnly,AC_POWER,0,()->true));
    }
    @Test public void oneDispatchAndNoFallbackAfterDenial() throws Exception {
        Device ac=new Device();
        assertEquals(0,AcWriter.send(ac,PASSENGER,22,()->true));
        assertEquals(2,ac.zone);
        ac.mode=0;
        assertEquals(0,AcWriter.send(ac,DRIVER,24,()->true));
        assertEquals(0,ac.zone);
        assertThrows(IllegalArgumentException.class,()->AcWriter.send(ac,DRIVER,31,()->true));
        assertThrows(BydCommandPort.Blocked.class,()->AcWriter.send(ac,DRIVER,23,()->false));
        assertThrows(NoSuchMethodException.class,()->AcWriter.send(new Object(),COMPRESSOR,1,()->true));
        ac.restricted=true;
        Exception e=assertThrows(java.lang.reflect.InvocationTargetException.class,
                ()->AcWriter.send(ac,DRIVER,22,()->true));
        assertTrue(e.getCause() instanceof SecurityException);
        assertEquals(3,ac.calls);
        assertEquals(-10013,AcWriter.send(ac,AC_POWER,1,()->true));
        assertEquals(4,ac.calls);
        assertArrayEquals(new int[]{0},ac.args);
    }
}
