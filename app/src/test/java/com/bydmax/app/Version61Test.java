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
    @SuppressWarnings("unused")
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
    @Test public void queueDoesNotAgeFreshReadings(){
        EngineeringSession s=new EngineeringSession();
        Devices d=new Devices();
        s.probe.request(SystemClock.elapsedRealtime());
        SystemClock.sleep(5100);
        s.probe.step(s,k->d,5100,false);
        assertEquals(AcProbe.Result.EXPIRED,s.probe.resultCode);
        assertEquals(0,d.attempts);
        assertTrue(s.probe.request(SystemClock.elapsedRealtime()));
        SystemClock.sleep(1200);
        s.probe.step(s,k->d,6300,false);
        assertEquals(AcProbe.Result.RETURNED,s.probe.resultCode);
        assertEquals(1,d.attempts);
    }
    @Test public void longVoicePreservesDisplayAndRawPreset(){
        VehicleReadings r=new VehicleReadings();
        r.accept(EQ,11d,SignalValue.Source.PUSH,1,1,0,false);
        r.accept(VOICE,1d,SignalValue.Source.PUSH,2,2,0,false);
        r.accept(VOICE,0d,SignalValue.Source.PUSH,3,3,0,false);
        r.accept(EQ,1d,SignalValue.Source.POLL,4,4,0,false);
        VehicleSnapshot s=r.snapshot(7_400_000_000L);
        assertEquals("Personalizado",s.label(EQ));
        assertEquals(1d,java.util.Objects.requireNonNull(s.value(EQ)),0);
        // The firmware polls EQ every 3 s. Keep its 9 s validity independent of voice suppression.
        assertTrue(r.accept(EQ,1d,SignalValue.Source.POLL,9_000_000_000L,9_000_000_001L,0,false));
        assertEquals("Personalizado",r.snapshot(9_500_000_000L).label(EQ));
        assertEquals("Padrão / Flat",r.snapshot(11_000_000_000L).label(EQ));
        assertEquals("—",r.snapshot(19_000_000_000L).label(EQ));
    }
    @Test public void staleReadingsAndSimulationNeverConsumeAttempt(){
        EngineeringSession s=new EngineeringSession();
        Devices d=new Devices(){
            @Override public int getCurrentSpeed(){SystemClock.sleep(1100);return 0;}
        };
        assertTrue(s.probe.request(SystemClock.elapsedRealtime()));
        s.probe.step(s,k->d,1,true);
        assertEquals(AcProbe.Result.BLOCKED,s.probe.resultCode);
        assertTrue(s.probe.request(SystemClock.elapsedRealtime()));
        s.probe.step(s,k->d,2,false);
        assertEquals(AcProbe.Result.UNAVAILABLE,s.probe.resultCode);
        assertEquals(0,d.attempts);
        assertTrue(s.probe.request(SystemClock.elapsedRealtime()));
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
        assertEquals("Carregando",PHONE.format(0d));
        assertEquals("Aguardando",PHONE.format(3d));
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
        assertTrue(r.accept(EQ,1d,SignalValue.Source.PUSH,20,20,0,false));
        assertEquals("-4,76 kW",r.snapshot(30).chargePower());
        assertEquals("Personalizado",r.snapshot(30).label(EQ));
    }
}
