package com.bydmax.app;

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
public class Engineering513Test {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    static CallbackAudit.Sample sample(boolean legacy,int id,String value,long ms){
        return new CallbackAudit.Sample("light","light."+(legacy?"legacy.7.":"push.")+id,value,
                legacy?"onDataChanged":"onDataEventChanged","",ms*1000000,ms);
    }
    @Test public void unorderedAndExclusive(){
        CallbackAudit a=new CallbackAudit();
        a.observe(sample(false,12,"1",51));a.observe(sample(true,17,"1",49));
        a.observe(sample(false,13,"2",51));a.observe(sample(true,18,"3",51));
        a.finish();
        Map<String,Object> stats=a.snapshot();
        assertEquals(1L,stats.get("paresProvaveis"));
        assertTrue(String.valueOf(stats.get("exclusivosOnDataChanged")).contains("legacy.7.18"));
        assertTrue(String.valueOf(stats.get("exclusivosOnDataEventChanged")).contains("push.13"));
        assertFalse(String.valueOf(stats.get("exclusivosOnDataEventChanged")).contains("push.12"));
    }
    @Test public void ambiguousEventsNeverDoubleMatch(){
        CallbackAudit a=new CallbackAudit();
        a.observe(sample(true,1,"0",3));a.observe(sample(false,1,"0",4));a.observe(sample(false,2,"0",5));
        a.finish();
        assertEquals(0L,a.snapshot().get("paresProvaveis"));
        assertEquals(3L,a.snapshot().get("correlacoesAmbiguas"));
    }
    @SuppressWarnings("unused")
    public static class Raw {
        public int getDeviceType(){return 7;}
        public int getEventType(){return 950009868;}
        public int getValue(){return 1;}
        public double getDoubleValue(){return 0;}
        public Object getData(){return "SEGREDO";}
        public byte[] getBufferData(){return new byte[]{11,22,33};}
    }
    private Engineering511Test.Device attach(EngineeringEvents e,EngineeringSession s)throws Exception{
        Engineering511Test.Device d=new Engineering511Test.Device();
        assertTrue(e.attach("light",d,d.getClass().getMethod("registerListener",android.hardware.IBYDAutoListener.class),s));
        return d;
    }
    @Test public void callbacksAndPrivacy()throws Exception{
        EngineeringSession s=new EngineeringSession();
        EngineeringEvents e=new EngineeringEvents();
        e.dualCallbackAudit=true;
        Engineering511Test.Device d=attach(e,s);
        d.listener.onDataChanged(new Raw());
        d.listener.onError(1,"SEGREDO");
        d.listener.onDataChanged(null);
        s.paused=true;d.listener.onDataEventChanged(42,1);s.paused=false;
        d.listener.onDataEventChanged(42,2);
        e.close();e.drain(s,9000);
        assertEquals(1,s.audit.sdk.get());assertEquals(1,s.audit.missing.get());
        assertEquals(2,s.audit.legacy.get());assertEquals(1,s.audit.modern.get());
        assertEquals(0,s.audit.full.get());
        JSONObject first=new JSONObject(s.events.getFirst());
        assertFalse(first.has("featureId"));
        assertEquals("light.legacy.7.950009868",first.getString("sinal"));
        assertEquals(first.getLong("recebidoNs")/1000000,first.getLong("ms"));
        assertTrue(first.getLong("processadoNs")>=first.getLong("recebidoNs"));
        assertEquals(1,first.getLong("seq"));
        assertFalse(s.inventory.toString().contains("SEGREDO"));
        assertFalse(s.events.toString().contains("11, 22"));
    }
    @Test public void exactOverflowAndPeak()throws Exception{
        EngineeringSession s=new EngineeringSession();EngineeringEvents e=new EngineeringEvents();
        Engineering511Test.Device d=attach(e,s);
        for(int i=0;i<4100;i++)d.listener.onDataEventChanged(42,3);
        e.close();e.drain(s,0);
        assertEquals(4,s.audit.full.get());
        assertEquals(4096L,s.audit.snapshot().get("picoOcupacaoFila"));
        assertEquals(4096,Objects.requireNonNull(s.signals.get("light.push.42")).calls);
        assertEquals(0,s.audit.sdk.get());
    }
    @Test public void catalogAndAvailability(){
        String k="gearbox.getCurrentGear()";
        assertEquals(SongProSignalCatalog.Confidence.CONFIRMADO,SongProSignalCatalog.lookup(k).confidence);
        assertEquals(SongProSignalCatalog.Availability.RESTRITO,SongProSignalCatalog.availability(k,"SecurityException",0,1));
        assertEquals(SongProSignalCatalog.Availability.DESATUALIZADO,SongProSignalCatalog.availability(k,"3",2,1));
        assertEquals("Normal/ECO",SongProSignalCatalog.lookup("energy.push.555745294").format("1"));
        assertEquals("Só EV",SongProSignalCatalog.lookup("energy.push.874512420").format("2"));
        assertEquals("Farol alto",SongProSignalCatalog.lookup("light.push.950009868").title);
        assertEquals(SongProSignalCatalog.Kind.CONFIGURACAO,SongProSignalCatalog.lookup("setting.push.1074790408").kind);
        assertEquals(SongProSignalCatalog.Confidence.EXPERIMENTAL,SongProSignalCatalog.lookup("setting.push.877658160").confidence);
        assertTrue(SongProSignalCatalog.lookup("charging.push.1145045016").title.contains("(A)"));
        assertEquals("Abrindo",SongProSignalCatalog.trunk("1","1","1"));
        assertEquals("Indeterminado",SongProSignalCatalog.trunk("1","1","2"));
        assertEquals("Fechando",SongProSignalCatalog.trunk("1","2","2"));
        assertEquals("Fechado",SongProSignalCatalog.trunk("0","0","0"));
        assertEquals("Aberto",SongProSignalCatalog.trunk("1","0","0"));
    }
    @Test public void keysAreLimitedAndPauseIsRespected(){
        assertFalse(EngineeringService.allowedKey(android.view.KeyEvent.KEYCODE_A));
        assertFalse(EngineeringService.allowedKey(android.view.KeyEvent.KEYCODE_1));
        assertTrue(EngineeringService.allowedKey(android.view.KeyEvent.KEYCODE_MEDIA_NEXT));
        EngineeringSession s=new EngineeringSession();
        s.paused=true;s.key(0,"KEYCODE_MEDIA_NEXT","DOWN");assertTrue(s.events.isEmpty());
        s.paused=false;s.key(1,"KEYCODE_MEDIA_NEXT","UP");assertEquals(1,s.events.size());
    }
    @Test public void publishedSongProFeaturesHaveDefinitions(){
        String[] keys={
            "ac.push.1033895944","ac.push.1077936137","ac.push.1077936144",
            "ac.push.1077936146","ac.push.1077936148","ac.push.1077936150",
            "ac.push.1077936152","ac.push.1077936156","ac.push.1077936168",
            "ac.push.1077936176","ac.push.1077936184","ac.push.1128267825",
            "audio.push.1108344840","audio.push.1108344868","audio.push.1249906718",
            "bodywork.push.1074790418","bodywork.push.1074790454","bodywork.push.300941320",
            "bodywork.push.300941336","bodywork.push.692060168","bodywork.push.692060186",
            "bodywork.push.950009896","charging.push.-960495562","charging.push.1145045000",
            "charging.push.1145045016","charging.push.1186988086","charging.push.1336934432",
            "doorlock.push.1196425224","energy.push.555745294","energy.push.874512420",
            "energy.push.874512424","gearbox.push.555745336","gearbox.push.562036753",
            "gearbox.push.692060194","gearbox.push.89129008","light.push.1340080142",
            "light.push.1340080148","light.push.321912867","light.push.321912876",
            "light.push.950009864","light.push.950009866","light.push.950009868",
            "light.push.950009874","light.push.950009900","light.push.985661476",
            "setting.push.-972029938","setting.push.1074790408","setting.push.1106247688",
            "setting.push.1106247692","setting.push.1106247694","setting.push.1175453710",
            "setting.push.1196425228","setting.push.1196425250","setting.push.1196425264",
            "setting.push.1313869840","setting.push.315621408","setting.push.592445488",
            "setting.push.606076973","setting.push.873463842","setting.push.873463848",
            "setting.push.877658160"
        };
        for(String key:keys)assertNotEquals(key,SongProSignalCatalog.Confidence.DESCONHECIDO,
                SongProSignalCatalog.lookup(key).confidence);
    }
    @Test public void sentinelsPerSignal(){
        EngineeringSession s=new EngineeringSession();
        s.record(0,"engine.getEngineSpeed()","8191",0);s.record(1,"other","8191",0);
        assertEquals(8191,Objects.requireNonNull(s.signals.get("other")).max,0);
        assertEquals(0.0,Objects.requireNonNull(s.signals.get("engine.getEngineSpeed()")).max,0);
        assertEquals(0,Objects.requireNonNull(s.signals.get("engine.getEngineSpeed()")).failures);
        for(String value:new String[]{"65535","-1.0E9"}){
            String line=EngineeringLabels.change("engine.getEngineSpeed()","",value,s.features);
            assertFalse(line.contains(value));
        }
        assertTrue(EngineeringLabels.change("engine.getEngineSpeed()","","8191",s.features).contains("0 (EV)"));
    }
    @Test public void consecutiveReportsAndVoiceDuration()throws Exception{
        File root=tmp.getRoot();
        for(int i=0;i<3;i++){
            EngineeringSession s=new EngineeringSession();
            s.journal=new EngineeringJournal(root,2026);
            s.record(0,"signal"+i,"1",1);
            for(int n=0;n<3;n++)s.nativeEvent(new CallbackAudit.Sample("audio","audio.push.1249906718",
                    new String[]{"1","2","0"}[n],"onDataEventChanged","",n*500000000L,n),n*500000000L+1);
            assertEquals(1000,new JSONObject(s.events.getLast()).getLong("duracaoMs"));
            s.finish();
            try(ZipFile z=new ZipFile(s.save(root,"test"));Scanner scan=new Scanner(z.getInputStream(
                    z.getEntry("capacidades.json")),java.nio.charset.StandardCharsets.UTF_8.name()).useDelimiter("\\A")){
                assertEquals(8,z.size());
                JSONObject report=new JSONObject(scan.next());
                assertTrue(report.has("callbacks"));
                assertTrue(report.getJSONObject("qualidade").has("signal"+i));
                assertFalse(report.getJSONObject("qualidade").has("signal"+(i-1)));
            }
        }
        assertEquals(3,Objects.requireNonNull(root.list((d,n)->n.endsWith(".zip"))).length);
    }
}
