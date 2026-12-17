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
public class Engineering512Test {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    @SuppressWarnings("unused")
    public static class Ids {
        public static class NewGroup {
            public static final int LAMP=-11;
            public static int mutable=42;
            public static final long ignored=0;
            private static final int hidden=2;
            public static class Another { public static final int ALIAS=-11; }
        }
    }
    @SuppressWarnings("unused")
    public static class Wrapper {
        public int featureId=-11;
        public int getFeatureType(){return 7;}
        public int getAreaId(){return 2;}
        public Values getData(){return new Values();}
    }
    @SuppressWarnings("unused")
    public static class Values {public double[] doubleArrayValue={1.5,2.5};}
    @SuppressWarnings("unused")
    public static class Mixed {
        public int intValue=0;
        public double doubleValue=1.5;
        public float floatValue=2;
        public int[] intArrayValue={1,2};
        public float[] floatArrayValue={3};
        public int getIntValue(){throw new SecurityException();}
    }
    @SuppressWarnings("unused")
    public static class Unknown {
        public String secret="PRIVATE";
        public void setFoo(){throw new AssertionError();}
        public int getFoo(){throw new AssertionError();}
    }
    @SuppressWarnings("unused")
    public static class Scalar {public double getDoubleValue(){return 3.5;}}
    @Test public void typedValuesAndMetadata(){
        EngineeringSession s=new EngineeringSession();
        EngineeringDecoder d=s.features;
        assertEquals("3.5",d.decode(new Scalar(),s).value);
        String v=d.decode(new Mixed(),s).value;
        for(String part:new String[]{"doubleValue=1.5","floatValue=2","intArrayValue=[1, 2]","floatArrayValue=[3]"})
            assertTrue(v.contains(part));
        assertFalse(v.contains("intValue=0"));
        assertNull(d.decode(new Unknown(),s).value);
        assertTrue(s.inventory.toString().contains("getFoo"));
        assertTrue(s.inventory.toString().contains("secret"));
        assertFalse(s.inventory.toString().contains("PRIVATE"));
    }
    @Test public void realListenerShapeAndThreeLevels() throws Exception {
        EngineeringSession s=new EngineeringSession();
        s.features.index(Ids.class,()->{});
        assertEquals(1,s.features.names.size());
        assertTrue(Objects.requireNonNull(s.features.names.get(-11)).contains("Another.ALIAS"));
        Engineering511Test.Device device=new Engineering511Test.Device();
        EngineeringEvents adapter=new EngineeringEvents();
        adapter.dualCallbackAudit=true;
        assertTrue(adapter.attach("light",device,device.getClass().getMethod("registerListener",android.hardware.IBYDAutoListener.class),s));
        device.listener.onDataChanged(new Wrapper());
        device.listener.onDataEventChanged(20,4);
        adapter.drain(s,30);adapter.close();
        String monitor=s.display(0,"",10);
        assertTrue(monitor.contains("[NOVO]") && monitor.contains("NewGroup.LAMP"));
        assertTrue(monitor.contains("[DESCONHECIDO]") && monitor.contains("20"));
        assertEquals("[1.5, 2.5]",Objects.requireNonNull(s.signals.get("light.push.-11@2")).value);
        assertEquals(-11,new JSONObject(s.events.getFirst()).getInt("featureId"));
        assertEquals("7",s.inventory.get("light.push.-11@2.tipo"));
        assertNull(device.listener);
    }
    @Test public void isolatedTrialsAndRecovery() throws Exception {
        EngineeringSession s=new EngineeringSession();
        s.journal=new EngineeringJournal(tmp.getRoot(),s.start);
        s.record(1,"gearbox.getGearboxAutoModeType()","1",0);
        assertTrue(s.beginTrial(10,"Neutro"));
        assertFalse(s.beginTrial(11,"Outro"));
        s.record(20,"gearbox.getGearboxAutoModeType()","3",0);
        for(int i=0;i<1000;i++)s.push(30+i,"light.push.12","FORMATO_RESTRITO");
        s.push(1100,"light.push.12","0");
        s.push(1200,"light.push.12","0");
        s.push(1250,"light.push.12","FORMATO_RESTRITO");
        s.push(1300,"light.push.12","1");
        s.endTrial(1400,"Finalizado");
        s.record(1500,"audio.getVolume()","1",1);s.record(1600,"audio.getVolume()","2",1);
        assertFalse(s.report().contains("Volume"));
        assertTrue(s.report().contains("Marcha: P → N"));
        assertTrue(s.report().contains("0 → 1"));
        assertFalse(s.display(0,"",20).contains("FORMATO_RESTRITO"));
        s.finish();
        try(ZipFile z=new ZipFile(s.save(tmp.getRoot(),"build"))){
            assertTrue(read(z,"observacoes.txt").contains("TESTE · Neutro"));
            assertTrue(read(z,"observacoes.txt").contains("Volume: 1 → 2"));
            assertTrue(read(z,"sinais.csv").contains("gearbox.getGearboxAutoModeType();3"));
            assertEquals(6,new JSONArray(read(z,"eventos.json")).length());
            assertEquals(1000,new JSONObject(read(z,"desempenho.json")).getJSONObject("light.push.12").getInt("repetições"));
        }
    }
    private String read(ZipFile z,String file)throws IOException{
        try(Scanner sc=new Scanner(z.getInputStream(z.getEntry(file)),java.nio.charset.StandardCharsets.UTF_8.name()).useDelimiter("\\A")){return sc.next();}
    }
    @Test public void boundedMonitorKeepsNewestAndFindsRawMethod(){
        EngineeringSession s=new EngineeringSession();
        for(int i=0;i<350;i++)s.record(i,"audio.getVolume()",String.valueOf(i),0);
        assertEquals(300,s.changes.size());
        String latest=s.display(0,"getVolume",1).trim();
        assertTrue(latest.contains("Volume: 348 → 349"));
        assertTrue(s.detail(latest).contains("audio.getVolume()"));
        assertFalse(s.display(0,"",350).contains("Volume: 0 → 1"));
    }
    @Test public void pausesAndEmptyTrialsAreExplicit(){
        EngineeringSession s=new EngineeringSession();
        s.paused=true;
        assertFalse(s.beginTrial(10,"Farol alto"));
        s.paused=false;
        assertTrue(s.beginTrial(15,"Farol alto"));
        s.endTrial(20,"Finalizado");
        assertTrue(s.report().contains("Nenhuma mudança"));
        assertTrue(s.beginTrial(21,"Pisca-alerta"));
        s.heartbeat=30;
        s.finish();
        assertTrue(s.report().contains("Interrompido"));
        assertEquals("",s.trialStatus());
    }
    @Test public void tapShowsOriginalSignal() throws Exception {
        EngineeringSession old=EngineeringService.last;
        EngineeringSession s=EngineeringService.last=new EngineeringSession();
        s.record(10,"audio.getVolume()","1",0);
        s.record(20,"audio.getVolume()","2",0);
        try(org.robolectric.android.controller.ActivityController<EngineeringActivity> controller=
                    org.robolectric.Robolectric.buildActivity(EngineeringActivity.class).setup()){
            java.lang.reflect.Field field=EngineeringActivity.class.getDeclaredField("body");
            field.setAccessible(true);
            android.widget.TextView body=Objects.requireNonNull((android.widget.TextView)field.get(controller.get()));
            android.text.Spanned text=(android.text.Spanned)body.getText();
            android.text.style.ClickableSpan[] spans=text.getSpans(0,text.length(),android.text.style.ClickableSpan.class);
            assertEquals(1,spans.length);
            spans[0].onClick(body);
            android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(dialog.isShowing());
            android.widget.TextView message=dialog.findViewById(android.R.id.message);
            assertTrue(message.getText().toString().contains("audio.getVolume()"));
            dialog.dismiss();
        }finally{EngineeringService.last=old;}
    }
    public static class Value {
        public static final int INVAILD_INT=-1234567;
        public static final double INVALID_DOUBLE=-999999999d;
        public int intValue;
        public double doubleValue;
        public float floatValue=-1.0E9f;
    }
    @Test public void compactValuesKeepRealZero(){
        EngineeringSession s=new EngineeringSession();
        Value v=new Value();
        assertEquals("0",s.features.decode(v,s).value);
        v.intValue=2;
        assertEquals("2",s.features.decode(v,s).value);
        v.intValue=0;v.doubleValue=7.3;
        assertEquals("7.3",s.features.decode(v,s).value);
        v.doubleValue=-7.256;
        assertEquals("-7.26",s.features.decode(v,s).value);
        v.intValue=Value.INVAILD_INT;v.doubleValue=Value.INVALID_DOUBLE;
        assertNull(s.features.decode(v,s).value);
    }
    @Test public void cumulativeThresholdsAndCounters() throws Exception {
        EngineeringSession s=new EngineeringSession();
        String angle="bodywork.push.300941320@1", speed="bodywork.push.300941336", amps="charging.push.1145045016";
        for(String v:new String[]{"7.2","7.3","8.1","8.2"})s.push(10,angle,v);
        for(String v:new String[]{"0","2","3.9","-10"})s.push(20,speed,v);
        for(String v:new String[]{"1.1","1.2","2.0","2.1"})s.push(30,amps,v);
        s.push(40,"setting.push.-1728052840","42");
        assertEquals(6,s.events.size());
        assertTrue(s.display(0,"",10).contains("7.2 → 8.2"));
        assertTrue(s.display(0,"",10).contains("1.1 → 2.1"));
        assertTrue(s.display(0,"",10).contains("0 → -10"));
        try(ZipFile z=new ZipFile(s.save(tmp.getRoot(),"test"))){
            JSONObject stats=new JSONObject(read(z,"desempenho.json"));
            assertEquals(1,stats.getJSONObject("setting.push.-1728052840").getInt("leituras"));
            assertEquals(4,stats.getJSONObject(angle).getInt("leituras"));
            assertEquals(2,stats.getJSONObject(amps).getInt("filtradas"));
            for(String f:new String[]{"eventos.json","observacoes.txt","sinais.csv"}){
                String content=read(z,f);
                assertFalse(content.contains("-1728052840") || content.contains("7.3"));
            }
        }
    }
    @Test public void burstDoesNotCrowdOutChanges() throws Exception {
        EngineeringSession s=new EngineeringSession();
        Engineering511Test.Device d=new Engineering511Test.Device();
        EngineeringEvents e=new EngineeringEvents();
        assertTrue(e.attach("setting",d,d.getClass().getMethod("registerListener",android.hardware.IBYDAutoListener.class),s));
        for(int i=0;i<4000;i++){
            d.listener.onDataEventChanged(-1728052840,i);
            d.listener.onDataEventChanged(592445488,1);
        }
        e.close();e.drain(s,12);
        assertEquals(4000,s.timestamps.get());
        assertEquals(4000,Objects.requireNonNull(s.signals.get("setting.push.592445488")).calls);
        assertEquals(1,s.events.size());
        assertFalse(s.inventory.containsKey("Eventos descartados"));
    }
    @Test public void mappedAliasesAndDiscoveryFilter(){
        EngineeringSession s=new EngineeringSession();
        for(String k:new String[]{"light.getTurnLightFlashState()","light.push.950009900@1"}){
            assertEquals("Setas / Pisca-alerta: Seta esquerda → Seta direita",EngineeringLabels.change(k,"2","4",s.features));
            assertEquals("Setas / Pisca-alerta: Pisca-alerta",EngineeringLabels.change(k,"","6",s.features));
        }
        for(String k:new String[]{"ac.push.1077936146","ac.getAcControlMode()"})
            assertEquals("Modo A/C: AUTO → Manual",EngineeringLabels.change(k,"0","1",s.features));
        assertEquals("Alavanca de seta: Seta dir. leve",EngineeringLabels.change("light.push.321912876","","4",s.features));
        s.features.names.put(99,"Light.New");
        s.push(1,"light.push.950009866","1");
        s.push(2,"light.push.99","2");
        s.push(3,"light.push.98","1");
        String filtered=s.display(0,"",10,true);
        assertTrue(filtered.contains("[NOVO]") && filtered.contains("[DESCONHECIDO]"));
        assertFalse(filtered.contains("Farol baixo"));
        assertTrue(s.display(0,"",10).contains("Farol baixo: Ligado"));
    }
    @Test public void twoConsecutiveExportsNeverMixOrPublishEmptyReadings() throws Exception {
        File root=tmp.getRoot();
        File[] files=new File[2];
        for(int i=0;i<2;i++){
            EngineeringSession s=new EngineeringSession();
            s.journal=new EngineeringJournal(root,12345);
            s.record(1,"signal"+i,"0",0);
            s.finish();
            files[i]=s.save(root,"test");
        }
        assertNotEquals(files[0],files[1]);
        for(int i=0;i<2;i++)try(ZipFile z=new ZipFile(files[i])){
            assertTrue(files[i].length()>0);
            assertEquals(8,z.size());
            for(String name:new String[]{"capacidades.json","comparacoes.txt","desempenho.json","eventos.json",
                    "falhas.csv","observacoes.txt","resumo.txt","sinais.csv"}){
                ZipEntry entry=z.getEntry(name);
                assertNotNull(name,entry);
                CRC32 crc=new CRC32();
                try(InputStream stream=z.getInputStream(entry)){crc.update(stream.readAllBytes());}
                assertEquals(name,entry.getCrc(),crc.getValue());
            }
            String csv=read(z,"sinais.csv");
            assertTrue(csv.contains("signal"+i));
            assertFalse(csv.contains("signal"+(1-i)));
            assertEquals(0,new JSONArray(read(z,"eventos.json")).length());
        }
        EngineeringSession empty=new EngineeringSession();
        empty.journal=new EngineeringJournal(root,12347);
        empty.finish();
        assertThrows(EngineeringJournal.EmptySession.class,()->empty.save(root,"test"));
        assertEquals(2,Objects.requireNonNull(root.list((d,n)->n.endsWith(".zip"))).length);
        assertEquals("eng-12346",Objects.requireNonNull(EngineeringJournal.latest(root)).getName());
    }
    @Test public void states(){
        EngineeringDecoder d=new EngineeringDecoder();
        assertEquals("A/C SYNC: Ligado → Independente",EngineeringLabels.change("ac.getAcTemperatureControlMode()","0","1",d));
        assertEquals("Setas / Pisca-alerta: Pisca-alerta",EngineeringLabels.change("light.getTurnLightFlashState()","","6",d));
        assertEquals("Marcha: R → N",EngineeringLabels.change("gearbox.getCurrentGear()","1","0",d));
        assertTrue(EngineeringLabels.change("bodywork.getWindowOpenPercent(1)","0","97",d).contains("0% → 97%"));
    }
}
