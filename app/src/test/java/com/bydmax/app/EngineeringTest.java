package com.bydmax.app;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.json.*;
import java.util.*;
import java.util.zip.ZipFile;
import java.io.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class EngineeringTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    public static class Device {
        int calls;
        public int getWindowOpenPercent(int area){return 98;}
        public int getRestricted(){calls++;throw new SecurityException("do not log");}
        public int getVIN(){return 10;}
        public int getBTMacAddr(){return 1;}
        public int setWindow(){throw new AssertionError();}
        public int[] getTime(){return new int[]{255,255};}
    }
    public interface Listener {void onAcWindLevelChanged(int value);}
    public static class Source {
        Listener listener;
        public void registerListener(Listener value){listener=value;}
        public void unregisterListener(Listener value){if(listener==value)listener=null;}
    }
    @Test public void eventsAreBoundedAndUnregistered() throws Exception {
        Source src=new Source();
        EngineeringSession data=new EngineeringSession();
        EngineeringEvents events=new EngineeringEvents();
        assertTrue(events.attach("ac",src,Source.class.getMethod("registerListener",Listener.class),data));
        src.listener.onAcWindLevelChanged(1);
        src.listener.onAcWindLevelChanged(3);
        events.drain(data,100);
        assertTrue(data.display(0,"push",4).contains("1 → 3"));
        events.close();
        assertNull(src.listener);
    }
    @Test public void serializedReadersAndQuarantine() throws Exception {
        Device d=new Device();
        EngineeringCollector.Reader r=new EngineeringCollector.Reader("bodywork",d,Device.class.getMethod("getWindowOpenPercent",int.class),1);
        assertEquals("98",r.read());
        assertEquals(250,r.period());

        r.timing(151);assertNull(r.quarantine);r.timing(160);r.timing(170);assertNotNull(r.quarantine);
        r=new EngineeringCollector.Reader("setting",d,Device.class.getMethod("getRestricted"),null);
        assertTrue(r.period()>0);
        assertEquals(2000,r.period());
        assertEquals("SecurityException",r.read());r.read();assertEquals(1,d.calls);
        for(String n:new String[]{"getVIN","getBTMacAddr","setWindow"})
            assertFalse(EngineeringCollector.eligible(Device.class.getMethod(n)));
        assertEquals("[255, 255]",new EngineeringCollector.Reader("charging",d,Device.class.getMethod("getTime"),null).read());
    }
    @Test public void windowTravelPreservesMeasuredLimit(){
        EngineeringSession s=new EngineeringSession();
        String k="bodywork.getWindowOpenPercent(1)";
        s.record(10,k,"0",1);s.record(20,k,"98",1);
        assertTrue(s.display(0,"",1).contains("98% · abrindo"));
        s.record(30,k,"15",1);
        assertTrue(s.display(0,"",1).contains("15% · fechando"));
    }
    @Test public void historyAndRawSentinels() {
        EngineeringSession s=new EngineeringSession();
        s.record(0,"window","0",1);s.record(1,"window","1",2);s.record(18000,"window","98",2);
        s.record(18100,"window","98",2);s.mark(20000,"Vidro");
        s.record(24000,"window","65535",3);s.record(31000,"window","4",4);
        String note=s.marks.getFirst().text.toString();
        assertTrue(note.contains("98") && note.contains("65535"));
        assertFalse(note.contains("31000 ms") || note.contains("0 → 1"));
        assertEquals(98,s.signals.get("window").max,0);
        assertEquals(4,s.signals.get("window").changes);
    }
    @Test public void diffAndExport() throws Exception {
        EngineeringSession s=new EngineeringSession();
        Map<String,String> m=new HashMap<>();m.put("fixo","4");m.put("ar","1");
        s.capture(true,m,20);m.put("ar","6");s.capture(false,m,30);
        assertFalse(s.comparison.contains("fixo"));assertTrue(s.comparison.contains("1 → 6"));
        s.info("ac","Ativo");s.mark(45,"A/C");
        try(ZipFile zip=new ZipFile(s.save(tmp.getRoot(),"21"))){
            assertEquals(8,zip.size());
            for(String n:new String[]{"resumo.txt","sinais.csv","comparacoes.txt","observacoes.txt","eventos.json","capacidades.json"}){
                try(Scanner scan=new Scanner(zip.getInputStream(zip.getEntry(n)),"UTF-8").useDelimiter("\\A")){
                    String text=scan.next();
                    if(n.equals("eventos.json")) assertEquals(1,new JSONArray(text).length());
                    if(n.equals("capacidades.json")) assertEquals("Ativo",new JSONObject(text).get("ac"));
                }
            }
        }
    }
    private static void assertOptions(android.app.AlertDialog dialog,String... labels){
        android.widget.ListView list=dialog.getListView();
        assertEquals(labels.length,list.getCount());
        for(int i=0;i<labels.length;i++)assertEquals(labels[i],list.getItemAtPosition(i));
    }

    @Test public void screenOpensWithoutStartingHardware(){
        try(org.robolectric.android.controller.ActivityController<EngineeringActivity> activity=Robolectric.buildActivity(EngineeringActivity.class).setup()){
            android.view.ViewGroup content=activity.get().findViewById(android.R.id.content);
            android.view.ViewGroup root=(android.view.ViewGroup)content.getChildAt(0);
            android.view.ViewGroup bar=(android.view.ViewGroup)root.getChildAt(0);
            String[] labels={"Voltar","Iniciar","Marcar","Exportar ZIP","Lab ADB","Mais ▾"};
            assertEquals(labels.length,bar.getChildCount());
            for(int i=0;i<labels.length;i++)
                assertEquals(labels[i],((android.widget.Button)bar.getChildAt(i)).getText().toString());
            assertEquals(3,root.getChildCount());
            assertTrue(root.getChildAt(2) instanceof android.widget.ScrollView);
            bar.getChildAt(4).performClick();
            android.content.Intent intent=org.robolectric.Shadows.shadowOf(activity.get()).getNextStartedActivity();
            assertEquals(new android.content.ComponentName(activity.get(),AdbLabActivity.class),intent.getComponent());

            bar.getChildAt(5).performClick();
            android.app.AlertDialog menu=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertOptions(menu,"Pausar","Flutuante","Comparar A/B");
            menu.getListView().performItemClick(null,2,2);
            android.app.AlertDialog compare=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertOptions(compare,"Capturar A","Capturar B","Ao vivo","Limpar");
            compare.dismiss();
            assertFalse(EngineeringService.busy());
        }
    }
}
