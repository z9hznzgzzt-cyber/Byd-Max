package com.bydmax.app;

import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static com.bydmax.app.VehicleSignalCatalog.*;
import static com.bydmax.app.SignalValue.Source.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class VehicleReplayTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    private final VehicleReadings store=new VehicleReadings();
    private static long ms(long t){return t*1000000L;}
    private void emit(VehicleSignalCatalog k,long t,double n){
        assertTrue(store.accept(k,n,PUSH,ms(t),ms(t),0,false));
    }
    @Test public void replayGearAndLatePoll(){
        emit(GEAR,76220,1);
        emit(GEAR,672636,3);
        assertFalse(store.accept(GEAR,1d,POLL,ms(672620),ms(672860),0,false));
        assertEquals("N",store.snapshot(ms(672900)).label(GEAR));
        emit(GEAR,672928,2);
        assertEquals("R",store.snapshot(ms(672929)).label(GEAR));
        assertFalse(store.accept(GEAR,3d,LEGACY,ms(672930),ms(672930),0,false));
        assertTrue(store.accept(GEAR,4d,POLL,ms(673000),ms(673100),0,false));
    }
    @Test public void suspensionAndReconnection(){
        emit(GEAR,20,4);
        assertEquals(SignalValue.Status.STALE,java.util.Objects.requireNonNull(store.snapshot(ms(60000)).readings.get(GEAR)).status);
        long epoch=store.reset();
        assertFalse(store.accept(GEAR,1d,POLL,ms(59999),ms(60010),0,false));
        assertTrue(store.accept(GEAR,2d,PUSH,ms(60012),ms(60012),epoch,false));
        assertEquals("R",store.snapshot(ms(60013)).label(GEAR));
        assertFalse(store.accept(GEAR,3d,DEMO,ms(60015),ms(60015),epoch,false));
    }
    @Test public void pushOnlySurvivesTimeButNotReset(){
        for(VehicleSignalCatalog k:VehicleSignalCatalog.values())if(k.pushOnly())emit(k,100,1);
        VehicleSnapshot live=store.snapshot(ms(100));
        assertSame(live,store.snapshot(ms(600000)));
        for(VehicleSignalCatalog k:VehicleSignalCatalog.values())if(k.pushOnly())
            assertEquals(k.name(),SignalValue.Status.VALID,java.util.Objects.requireNonNull(live.readings.get(k)).status);
        assertFalse(store.accept(LOW,null,POLL,ms(600001),ms(600002),0,false));
        long session=store.reset();
        VehicleSnapshot reset=store.snapshot(ms(600003));
        assertNotSame(live,reset);
        for(VehicleSignalCatalog k:VehicleSignalCatalog.values())if(k.pushOnly())
            assertEquals(k.name(),SignalValue.Status.STALE,java.util.Objects.requireNonNull(reset.readings.get(k)).status);
        assertTrue(store.accept(LOW,0d,PUSH,ms(600004),ms(600004),session,false));
        assertEquals("OFF",store.snapshot(ms(600005)).label(LOW));
    }
    @Test public void cacheRefreshesOnSampleAndExpiryOnly(){
        emit(LOW,0,1);
        VehicleSnapshot first=store.snapshot(0);
        emit(GEAR,10,1);
        VehicleSnapshot second=store.snapshot(ms(10));
        assertNotSame(first,second);
        assertSame(second,store.snapshot(ms(10)+GEAR.ttl));
        VehicleSnapshot stale=store.snapshot(ms(10)+GEAR.ttl+1);
        assertNotSame(second,stale);
        assertNull(stale.value(GEAR));
        assertEquals("ON",stale.label(LOW));
        assertSame(stale,store.snapshot(ms(50000)));
    }
    @Test public void vendorAreaFallsBackOnlyForUnzonedFeatures(){
        assertSame(LOW,resolve("light",950009866,42));
        assertSame(GEAR,resolve("gearbox",555745336,1));
        assertNull(resolve("bodywork",950009866,42));
        for(VehicleSignalCatalog k:new VehicleSignalCatalog[]{WINDOW1,WINDOW2,WINDOW3,WINDOW4,LEFT,RIGHT}){
            assertSame(k,resolve(k.device,k.id,k.area));
            assertNull(resolve(k.device,k.id,k.area+1));
        }
    }
    @Test public void collisionAndArea(){
        for(String device:new String[]{"setting","bodywork"})assertNull(resolve(device,1267728400,0));
        assertNull(resolve("bodywork",947912744,3));
        assertNull(resolve("setting",947912744,2));
        emit(resolve("bodywork",947912744,2),580940,98);
        assertEquals(98,java.util.Objects.requireNonNull(store.snapshot(ms(581000)).value(WINDOW2)),0);
        assertNull(store.snapshot(ms(581000)).value(WINDOW1));
    }
    @Test public void presetsAndSeparateZones(){
        emit(SEPARATE,867529,1);
        assertEquals("Independente",store.snapshot(ms(868000)).label(SEPARATE));
        emit(SEPARATE,880233,0);
        assertEquals(Integer.valueOf(1),store.snapshot(ms(880234)).controls.get(VehicleCapabilities.Operation.SYNC));
        assertEquals("Jazz",EQ.format(2d));assertEquals("Personalizado",EQ.format(11d));
        assertTrue(OUTSIDE.valid(-12));assertTrue(SPEED.valid(0));assertFalse(RPM.valid(8191));
        assertFalse(FM.valid(65535));assertFalse(SOC.valid(-10011));
    }
    @Test public void noisyChangesAndDiscreteEdges(){
        EngineeringSession s=new EngineeringSession();
        s.push(0,"gearbox.push.555745336","1");
        for(int i=1;i<=6000;i++){
            s.push(i,"bodywork.push.300941320",i%2==0?"-26.6":"494.9");
            s.push(i,"setting.push.-1728052840","0");
        }
        s.push(6001,"gearbox.push.555745336","3");
        s.push(6293,"gearbox.push.555745336","2");
        String line=s.display(0,"@gearbox",10);
        assertTrue(line.contains("P → N") && line.contains("N → R"));
        assertFalse(line.contains("bodywork"));
        assertTrue(s.display(0,"@bodywork",10).contains("mín -26.6 / máx 494.9"));
    }
    private static String read(ZipFile zip,String entry)throws IOException{
        try(Scanner scan=new Scanner(zip.getInputStream(zip.getEntry(entry)),java.nio.charset.StandardCharsets.UTF_8.name()).useDelimiter("\\A")){
            return scan.next();
        }
    }
    @Test public void twoSeparateArchivesWithFortyCompleteWindows()throws Exception{
        for(int run=0;run<2;run++){
            EngineeringSession s=new EngineeringSession();
            s.journal=new EngineeringJournal(tmp.getRoot(),25);
            for(int i=0;i<40;i++){
                long at=20000+i*30000L;
                s.push(at-15000,"audio.push.1108344840","1");
                s.mark(at,"Sessão "+run+" marca "+i);
                s.push(at+10000,"audio.push.1108344840","2");
                s.flush(at+10001,true);
            }
            s.finish();
            try(ZipFile zip=new ZipFile(s.save(tmp.getRoot(),"26"))){
                String notes=read(zip,"observacoes.txt");
                assertEquals(40,notes.split("@ ",-1).length-1);
                assertTrue(notes.contains("5000 ms") && notes.contains("30000 ms"));
                assertFalse(notes.contains("Sessão "+(1-run)));
                assertTrue(read(zip,"resumo.txt").contains("40 marcas"));
                assertTrue(read(zip,"sinais.csv").contains("1108344840"));
            }
        }
    }
    public static class Denied {
        int calls;
        public int getState(){calls++;throw new SecurityException();}
    }
    @Test public void panoramaRestricted()throws Exception{
        Denied d=new Denied();
        EngineeringCollector.Reader r=new EngineeringCollector.Reader("panorama",d,Denied.class.getMethod("getState"),null);
        assertEquals("SecurityException",r.read());assertEquals("SecurityException",r.read());
        assertEquals(1,d.calls);
        assertTrue(VehicleFeed.delay(2)>VehicleFeed.delay(1));
    }
    @Test public void redactsIdentifiersInManualMarkers(){
        EngineeringSession s=new EngineeringSession();
        s.mark(1,"Clima 11:22:33:44:55:66 teste@example.invalid -12.345678");
        String notes=s.marks.getFirst().text.toString();
        assertTrue(notes.contains("Clima"));
        assertFalse(notes.contains("11:22") || notes.contains("example") || notes.contains("345678"));
    }
    @Test public void rotationKeepsSubscriptionAndInstalledBuild(){
        android.app.Application app=RuntimeEnvironment.getApplication();
        VehicleFeed feed=VehicleFeed.from(app);
        java.util.function.Consumer<VehicleSnapshot> bar=v->{};
        java.util.function.Consumer<VehicleSnapshot> panel=v->{};
        feed.subscribe(bar);feed.subscribe(panel);
        try{
            VehicleSnapshot reference=feed.snapshots().getValue();
            feed.unsubscribe(panel);
            RuntimeEnvironment.setQualifiers("+land");
            feed.subscribe(panel);
            assertSame(reference,feed.snapshots().getValue());
            assertNotEquals(ReleaseNotice.key(1),ReleaseNotice.key(2));
        }finally{feed.unsubscribe(panel);feed.unsubscribe(bar);}
    }
}