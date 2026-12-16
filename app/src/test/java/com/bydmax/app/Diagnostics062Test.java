package com.bydmax.app;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.bydmax.app.SongProSignalCatalog.*;

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk=35)
public class Diagnostics062Test {
    @Test public void liveTracksOnlyCurrentDifferences(){
        EngineeringSession s=new EngineeringSession();
        s.record(1,"custom.x","1",0);
        s.record(1,"custom.y","SecurityException",0);
        s.liveComparison(true);
        s.record(2,"custom.x","2",0);
        assertTrue(s.display(2,"",100).contains("[DESCONHECIDO] custom.x   1 → 2"));
        assertFalse(s.display(2,"",100).contains("custom.y"));
        assertTrue(s.display(1,"",100,false,1).contains("custom.x"));
        assertFalse(s.display(1,"",100,false,2).contains("custom.y"));
        assertTrue(s.display(1,"",100,false,3).contains("custom.y"));
        s.record(3,"custom.x","1",0);
        assertTrue(s.display(2,"",100).contains("0 diferenças"));
        s.liveComparison(false);
        assertFalse(s.display(2,"",100).contains("ao vivo"));
    }
    @Test public void legacyUsesPublishedBaseline(){
        EngineeringSession s=new EngineeringSession();
        for(String key:new String[]{"bodywork.legacy.1001.300941320","bodywork.legacy.1001.300941336",
                "charging.legacy.1009.1145045016"}){
            s.push(1,key,"1");
            s.push(2,key,"1.1");
            EngineeringSession.Signal sig = java.util.Objects.requireNonNull(s.signals.get(key));
            assertEquals(0,sig.changes);
            assertEquals(2,sig.calls);
            s.push(3,key,"11");
            assertEquals(1,sig.changes);
        }
    }
    @Test public void confirmedAcAndDistinctBatteryLabels(){
        assertNotEquals(lookup("charging.push.1105199115").title,lookup("statistic.getRemainingBatteryPower()").title);
        for(String id:new String[]{"1077936164","1314914314","1127219248"})
            assertEquals(Confidence.CONFIRMADO,lookup("ac.push."+id).confidence);
        assertEquals("SYNC",lookup("ac.push.1077936164").format("0"));
        assertEquals("Independente",lookup("ac.push.1077936164").format("1"));
        assertEquals("Ventilação",lookup("ac.push.1314914314").format("1"));
        assertEquals("Desligado",lookup("ac.push.1314914314").format("0"));
        assertEquals(Kind.CONFIGURACAO,lookup("ac.push.1127219248").kind);
    }
    @Test public void sentinelsAreScoped(){
        for(String key:new String[]{"sensor.getTemperatureSensorValue()","sensor.getHumiditySensorValue()"})
            assertEquals(Availability.INDISPONIVEL,availability(key,"-1.0",0,0));
        assertEquals(Availability.DISPONIVEL,availability("ac.getTemprature(4)","-1.0",0,0));
        for(int i=1;i<=4;i++){
            assertEquals(Availability.INDISPONIVEL,availability("tyre.getTyreBatteryValue("+i+")","-2.147482645E9",0,0));
            assertEquals(Confidence.CONFIRMADO,lookup("tyre.getTyrePressureValue("+i+")").confidence);
        }
        assertEquals(Confidence.EXPERIMENTAL,lookup("charging.push.1105199115").confidence);
    }
}
