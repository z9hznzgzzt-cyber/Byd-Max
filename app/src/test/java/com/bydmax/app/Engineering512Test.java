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
    public static class Ids {
        public static class NewGroup {
            public static final int LAMP=-11;
            public static int mutable=42;
            public static final long ignored=0;
            private static final int hidden=2;
            public static class Another { public static final int ALIAS=-11; }
        }
    }
    public static class Wrapper {
        public int featureId=-11;
        public int getFeatureType(){return 7;}
        public int getAreaId(){return 2;}
        public Values getData(){return new Values();}
    }
    public static class Values {public double[] doubleArrayValue={1.5,2.5};}
    public static class Mixed {
        public int intValue=0;
        public double doubleValue=1.5;
        public float floatValue=2;
        public int[] intArrayValue={1,2};
        public float[] floatArrayValue={3};
        public int getIntValue(){throw new SecurityException();}
    }
    public static class Unknown {
        public String secret="PRIVATE";
        public void setFoo(){throw new AssertionError();}
        public int getFoo(){throw new AssertionError();}
    }
    public static class Scalar {public double getDoubleValue(){return 3.5;}}
    @Test public void typedValuesAndMetadata(){
        EngineeringSession s=new EngineeringSession();
        EngineeringDecoder d=s.features;
        assertEquals("3.5",d.decode(new Scalar(),s).value);
        String v=d.decode(new Mixed(),s).value;
        for(String part:new String[]{"intValue=0","doubleValue=1.5","floatValue=2.0","intArrayValue=[1, 2]","floatArrayValue=[3.0]"})
            assertTrue(v.contains(part));
        assertNull(d.decode(new Unknown(),s).value);
        assertTrue(s.inventory.toString().contains("getFoo"));
        assertTrue(s.inventory.toString().contains("secret"));
        assertFalse(s.inventory.toString().contains("PRIVATE"));
    }
    @Test public void realListenerShapeAndThreeLevels() throws Exception {
        EngineeringSession s=new EngineeringSession();
        s.features.index(Ids.class,()->{});
        assertEquals(1,s.features.names.size());
        assertTrue(s.features.names.get(-11).contains("Another.ALIAS"));
        Engineering511Test.Device device=new Engineering511Test.Device();
        EngineeringEvents adapter=new EngineeringEvents();
        assertTrue(adapter.attach("light",device,device.getClass().getMethod("registerListener",android.hardware.IBYDAutoListener.class),s));
        device.listener.onDataChanged(new Wrapper());
        device.listener.onDataEventChanged(20,4);
        adapter.drain(s,30);adapter.close();
        String monitor=s.display(0,"",10);
        assertTrue(monitor.contains("[NOVO]") && monitor.contains("NewGroup.LAMP"));
        assertTrue(monitor.contains("[DESCONHECIDO]") && monitor.contains("20"));
        assertEquals("[1.5, 2.5]",s.signals.get("light.push.-11@2").value);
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
        try(Scanner sc=new Scanner(z.getInputStream(z.getEntry(file)),"UTF-8").useDelimiter("\\A")){return sc.next();}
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
            android.widget.TextView body=(android.widget.TextView)field.get(controller.get());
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
    @Test public void states(){
        EngineeringDecoder d=new EngineeringDecoder();
        assertEquals("SYNC: Ligado → Desligado",EngineeringLabels.change("ac.getAcTemperatureControlMode()","0","1",d));
        assertEquals("Pisca-alerta: Ligado",EngineeringLabels.change("light.getTurnLightFlashState()","","6",d));
        assertEquals("Marcha atual: R → N",EngineeringLabels.change("gearbox.getCurrentGear()","1","0",d));
        assertTrue(EngineeringLabels.change("bodywork.getWindowOpenPercent(1)","0","97",d).contains("0% → 97%"));
    }
}
