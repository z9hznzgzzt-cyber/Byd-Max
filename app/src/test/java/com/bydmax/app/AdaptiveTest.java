package com.bydmax.app;

import static org.junit.Assert.*;
import org.junit.Test;
import java.nio.charset.StandardCharsets;

public class AdaptiveTest {
    @Test public void vehicle(){
        VehicleCapabilities c=new VehicleCapabilities();
        for(String key:new String[]{"SUNSHADE","DRIVER_SEAT_HEATING","ATMOSPHERE_LIGHT"}){
            assertFalse(c.supports(key,true,1));
            c.flags.put(key,0);
            assertFalse(c.supports(key,true,1));
            c.flags.put(key,1);
            assertFalse(c.supports(key,false,1));
            for(int bad:new int[]{65535,-10011,-10013})assertFalse(c.supports(key,true,bad));
            assertTrue(c.supports(key,true,0));
        }
    }

    @SuppressWarnings("unused")
    public static class Body {
        int reading;
        public int getSunshadeState(){return reading;}
        public int setSunshadeState(int value){throw new AssertionError("Só detectar");}
    }

    @Test public void discoveryNeverWrites(){
        VehicleCapabilities c=new VehicleCapabilities();
        Body fake=new Body();
        c.devices.put(VehicleCapabilities.BODY,fake);
        c.flags.put("SUNSHADE",0);
        c.discover(null);
        assertTrue(c.commands.isEmpty());
        c.flags.put("SUNSHADE",1);
        c.discover(null);
        assertEquals(1,c.commands.size());
        fake.reading=-10013;
        c.discover(null);
        assertTrue(c.commands.isEmpty());
        c.devices.clear();
        c.discover(null);
        assertTrue(c.commands.isEmpty());
    }

    @Test public void gate(){
        SafetyGate.Decision ok=SafetyGate.Decision.ALLOWED;
        assertEquals(ok,SafetyGate.bodywork(false,true,1d,0d,1000000000L));
        assertNotEquals(ok,SafetyGate.bodywork(false,true,1d,0d,1000000001L));
        assertNotEquals(ok,SafetyGate.bodywork(false,true,1d,0d,-1));
        assertNotEquals(ok,SafetyGate.bodywork(true,true,1d,0d,0));
        assertNotEquals(ok,SafetyGate.bodywork(false,false,1d,0d,0));
        assertNotEquals(ok,SafetyGate.bodywork(false,true,4d,0d,0));
        assertNotEquals(ok,SafetyGate.bodywork(false,true,1d,0.01,0));
        assertNotEquals(ok,SafetyGate.bodywork(false,true,null,0d,0));
    }

    @Test public void controller() throws Exception {
        VehicleCommandController c=VehicleCommandController.shared;
        assertEquals("Bloqueado",c.bodywork(null,1,false,c.epoch(),()->true));
        assertEquals("Bloqueado",c.bodywork(null,1,true,c.epoch()-1,()->true));
        assertEquals("Bloqueado",c.bodywork(null,1,true,c.epoch(),()->false));
    }

    @Test public void endpoint(){
        assertTrue(LocalAdbClient.approved("settings put system screen_brightness 255"));
        assertFalse(LocalAdbClient.approved("settings put system screen_brightness 256"));
        assertFalse(LocalAdbClient.approved("settings get system screen_brightness; id"));
        LocalAdbClient.validate("127.0.0.1",5555);
        for(String host:new String[]{"localhost","::1","127.0.0.2","10.0.0.1",null}){
            try {LocalAdbClient.validate(host,5555);fail();}catch(IllegalArgumentException expected){}
        }
        try {LocalAdbClient.validate("127.0.0.1",5556);fail();}catch(IllegalArgumentException expected){}
    }

    @Test public void lists(){
        for(String n:new String[]{"MediaAccess","DockAccessibilityService"}){
            String component="com.bydmax.app/com.bydmax.app."+n;
            String old="other/.A:more/.B";
            assertEquals(component,LocalAdbPermissions.merge("null",component));
            String next=LocalAdbPermissions.merge(old,component);
            assertEquals(old+":"+component,next);
            assertEquals(next,LocalAdbPermissions.merge(next,component));
            String shortName="com.bydmax.app/."+n;
            assertEquals(shortName,LocalAdbPermissions.merge(shortName,component));
        }
    }

    @Test public void digest(){
        String text=EngineeringDigest.compact("sessão","EXIST_FAN=1","bruto=0",
                new String(new char[20000]).replace("\0","ç"),"erro");
        assertTrue(text.getBytes(StandardCharsets.UTF_8).length<15000);
        assertTrue(text.contains("EXIST_FAN=1") && text.contains("bruto=0") && text.contains("erro"));
    }
}
