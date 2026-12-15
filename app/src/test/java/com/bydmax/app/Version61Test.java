package com.bydmax.app;

import android.os.SystemClock;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static com.bydmax.app.VehicleSignalCatalog.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class Version61Test {
    public static class Devices {
        int attempts,temperature=22;
        boolean denied;
        public int getTemprature(int zone){return zone==1?temperature:20;}
        public int getAcStartState(){return 1;}
        public int getCurrentSpeed(){return 0;}
        public int getGearboxAutoModeType(){return 1;}
        public int setAcTemperature(int zone,int n,int source,int unit){
            attempts++;
            assertArrayEquals(new int[]{1,23,0,1},new int[]{zone,n,source,unit});
            if(denied)throw new SecurityException();
            temperature=n;
            return 42;
        }
    }
    @Test public void singleAttemptAndReadback(){
        EngineeringSession data=new EngineeringSession();
        Devices d=new Devices();
        assertTrue(data.probe.request(SystemClock.elapsedRealtime()));
        data.probe.step(data,k->d,1,false);
        assertFalse(data.probe.request(SystemClock.elapsedRealtime()));
        assertTrue(data.probe.status.contains("42"));
        SystemClock.sleep(1600);
        data.probe.step(data,k->d,1601,false);
        assertTrue(data.probe.status.contains("alvo observado"));
        assertEquals(1,d.attempts);
    }
    @Test public void permissionDeniedNeverRetries(){
        EngineeringSession data=new EngineeringSession();
        Devices d=new Devices();d.denied=true;
        data.probe.request(SystemClock.elapsedRealtime());
        data.probe.step(data,k->d,1,false);
        assertTrue(data.probe.status.contains("SecurityException"));
        data.probe.step(data,k->d,2,false);
        assertEquals(1,d.attempts);
    }
    @Test public void gate(){
        assertTrue(SafetyGate.acProbe(false,1,0,1,32,400));
        assertFalse(SafetyGate.acProbe(true,1,0,1,22,0));
        assertFalse(SafetyGate.acProbe(false,4,0,1,22,0));
        assertFalse(SafetyGate.acProbe(false,1,Double.NaN,1,22,0));
        assertFalse(SafetyGate.acProbe(false,1,1,1,22,0));
        assertFalse(SafetyGate.acProbe(false,1,0,0,22,0));
        assertFalse(SafetyGate.acProbe(false,1,0,1,33,0));
        assertFalse(SafetyGate.acProbe(false,1,0,1,22,1001));
    }
    @Test public void compositeValues(){
        assertEquals(19,VehicleFeed.pairValue(PM_IN,new int[]{19,72}),0);
        assertEquals(72,VehicleFeed.pairValue(PM_OUT,new int[]{19,72}),0);
        assertNull(VehicleFeed.pairValue(REST,new int[]{255,255}));
        assertEquals(90,VehicleFeed.pairValue(REST,new int[]{1,30}),0);
        assertEquals("Carregando",PHONE.format(3d));
        assertEquals("Inativo",PHONE.format(0d));
        assertEquals("Rápido",WIPER.format(3d));
        assertEquals("Em espera",BMS.format(13d));
        assertEquals("Ocioso",BMS.format(15d));
    }
    @Test public void chargingAndVoice(){
        VehicleReadings r=new VehicleReadings();
        for(VehicleSignalCatalog k:new VehicleSignalCatalog[]{HV,AMPS,BMS,EQ,VOICE}){
            double n=k==HV?355:k==AMPS?-13.4:k==EQ?11:1;
            r.accept(k,n,SignalValue.Source.PUSH,10,10,0,false);
        }
        assertFalse(r.accept(EQ,1d,SignalValue.Source.PUSH,20,20,0,false));
        assertEquals("-4,76 kW",r.snapshot(30).chargePower());
        assertEquals("Personalizado",r.snapshot(30).label(EQ));
    }
}
