package com.bydmax.app;

import android.hardware.IBYDAutoListener;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class Engineering511Test {
    @Rule public TemporaryFolder folder=new TemporaryFolder();
    @SuppressWarnings("unused")
    public static class Device {
        IBYDAutoListener listener;
        public void registerListener(IBYDAutoListener l){listener=l;}
        public void unregisterListener(IBYDAutoListener l){assertSame(listener,l);listener=null;}
        public int getVolume(){return 4;}
    }
    @SuppressWarnings("unused")
    public static class Event {
        public int getFeatureId(){return 42;}
        public int getValue(){return 98;}
    }
    @Test public void nativeRegistrationAndCleanup() throws Exception {
        Device d=new Device();
        EngineeringEvents events=new EngineeringEvents();
        events.dualCallbackAudit=true;
        EngineeringSession session=new EngineeringSession();
        assertTrue(events.attach("bodywork",d,Device.class.getMethod("registerListener",IBYDAutoListener.class),session));
        android.os.IBinder identity=d.listener.asBinder();
        assertNotNull(identity);
        session.paused=true;
        assertSame(identity,d.listener.asBinder());
        session.paused=false;
        d.listener.onDataChanged();
        d.listener.onDataChanged(new Event());
        d.listener.onDataEventChanged(42,77);
        d.listener.onDataEventChanged(43,"private");
        events.drain(session,88);
        assertFalse(session.inventory.containsKey("Eventos descartados"));
        String firstEvent = java.util.Objects.requireNonNull(session.events.peek());
        assertEquals(42,new JSONObject(firstEvent).getInt("featureId"));
        assertEquals("push",new JSONObject(firstEvent).getString("origem"));
        assertEquals("77",java.util.Objects.requireNonNull(session.signals.get("bodywork.push.42")).value);
        assertTrue(session.display(0,"",5).contains("98 → 77"));
        assertFalse(session.display(0,"",5).contains("private"));
        events.close();
        assertNull(d.listener);
    }
    @SuppressWarnings("unused")
    public static class DeniedDevice {
        int registrations,removals;
        public void registerListener(IBYDAutoListener listener){
            registrations++;
            throw new SecurityException();
        }
        public void unregisterListener(IBYDAutoListener listener){removals++;}
    }
    @Test public void failedRegistrationDoesNotScheduleCleanup() throws Exception {
        DeniedDevice d=new DeniedDevice();
        EngineeringEvents events=new EngineeringEvents();
        events.dualCallbackAudit=true;
        assertFalse(events.attach("light",d,DeniedDevice.class.getMethod("registerListener",IBYDAutoListener.class),
                new EngineeringSession()));
        events.close();
        assertEquals(1,d.registrations);
        assertEquals(0,d.removals);
    }
    @Test public void diskSurvivesPreviewEvictionAndCompacts() throws Exception {
        EngineeringSession s=new EngineeringSession();
        File root=folder.getRoot();
        s.journal=new EngineeringJournal(root,s.start);
        for(int i=0;i<65000;i++)s.record(i,"audio.getVolume()",i<100?"4":"5",1);
        for(int i=0;i<5500;i++)s.record(i+65000,"changing",""+i,1);
        s.flush(71000,true);
        File recovery=EngineeringJournal.latest(root);
        File zip=EngineeringJournal.export(recovery,root,"recovered");
        s.finish();
        try(ZipFile z=new ZipFile(zip)){
            assertEquals(8,z.size());
            try(BufferedReader r=new BufferedReader(new InputStreamReader(z.getInputStream(z.getEntry("sinais.csv"))))){
                assertEquals(5505,r.lines().count());
            }
            try(Scanner scan=new Scanner(z.getInputStream(z.getEntry("eventos.json")),java.nio.charset.StandardCharsets.UTF_8.name()).useDelimiter("\\A")){
                assertEquals(5500,new JSONArray(scan.next()).length());
            }
        }
    }
    @Test public void noSilentDomains() throws Exception {
        for(String d:new String[]{"setting","audio","charging","statistic","radio","multimedia"})
            assertTrue(new EngineeringCollector.Reader(d,new Device(),Device.class.getMethod("getVolume"),null).period()>0);
        assertTrue(EngineeringLabels.label("ac.getAcWindMode()","6").contains("Todas"));
        assertTrue(EngineeringLabels.label("engine.getEngineSpeed()","8191").contains("0 (EV)"));
    }
}
