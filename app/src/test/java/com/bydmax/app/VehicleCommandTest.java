package com.bydmax.app;

import org.junit.Test;
import java.util.EnumSet;
import static org.junit.Assert.*;
import static com.bydmax.app.VehicleCapabilities.Operation.*;
import static com.bydmax.app.VehicleCapabilities.State.*;
import static com.bydmax.app.SafetyGate.Decision.*;
import static com.bydmax.app.SafetyGate.Gear.*;
import static com.bydmax.app.CommandResult.*;

public class VehicleCommandTest {
    private static class Port implements VehicleCommandController.Port {
        int sends, reads;
        Integer value=1;
        boolean fail;
        public void send(VehicleCapabilities.Operation op,int v) { sends++; }
        public Integer read(VehicleCapabilities.Operation op) throws Exception {
            reads++;
            if(fail) throw new Exception();
            return value;
        }
    }

    private VehicleSnapshot snapshot() {
        return new VehicleSnapshot(100,0d,null,null,null,null,null,null,null,null,null,null);
    }

    @Test public void commandRequiresPolicyValidationAndIndependentReturn() {
        Port port=new Port();
        VehicleCommandController c=new VehicleCommandController(new SafetyGate(EnumSet.of(LOCK)),port);
        VehicleSnapshot v=snapshot();
        c.update(v,P);
        assertEquals(BLOCKED,c.execute(LOCK,1,101));
        v.capabilities.record(LOCK,VALIDATED);
        assertEquals(BLOCKED,c.execute(LOCK,2,101));
        assertEquals(BLOCKED,c.execute(LOCK,1,1101));
        assertEquals(BLOCKED,c.execute(WINDOW,1,101));
        assertEquals(0,port.sends);
        assertEquals(CONFIRMED,c.execute(LOCK,1,101));
        port.value=null;
        assertEquals(SENT,c.execute(LOCK,1,101));
        port.value=0;
        assertEquals(UNCERTAIN,c.execute(LOCK,1,101));
        port.fail=true;
        assertEquals(UNCERTAIN,c.execute(LOCK,1,101));
        assertEquals(4,port.sends);
        assertEquals(4,port.reads);
        assertTrue(c.diagnostic().contains("UNCERTAIN"));
    }

    @Test public void policiesAreExplicitAndFailClosed() {
        VehicleCapabilities caps=new VehicleCapabilities();
        SafetyGate gate=new SafetyGate(EnumSet.allOf(VehicleCapabilities.Operation.class));
        for(VehicleCapabilities.Operation op:VehicleCapabilities.Operation.values()) {
            caps.record(op,VALIDATED);
            assertEquals(DENIED,new SafetyGate().evaluate(op,caps,true,0d,P,100,101));
            if(SafetyGate.policy(op)==SafetyGate.Policy.DENY) continue;
            assertEquals(INVALID,gate.evaluate(op,caps,true,0d,SafetyGate.Gear.UNKNOWN,100,101));
            assertEquals(INVALID,gate.evaluate(op,caps,true,65535d,P,100,101));
            assertEquals(INVALID,gate.evaluate(op,caps,true,0d,P,102,101));
            assertEquals(SafetyGate.policy(op)==SafetyGate.Policy.PARK?PARK_REQUIRED:ALLOWED,
                    gate.evaluate(op,caps,true,0d,N,100,101));
        }
        assertEquals(ALLOWED,gate.evaluate(FAN,caps,true,40d,D,100,101));
        assertEquals(STOP_REQUIRED,gate.evaluate(SCHEDULE,caps,true,40d,D,100,101));
        assertEquals(STOP_REQUIRED,gate.evaluate(ADB,caps,true,40d,D,100,101));
        assertEquals(PARK_REQUIRED,gate.evaluate(MIRROR,caps,true,0.01,P,100,101));
    }

    @Test public void missingHardwareAndIndependentSeatHalves() {
        VehicleCapabilities caps=new VehicleCapabilities();
        assertFalse(caps.visible(COOL_LEFT,false));
        caps.observe(HEAT_LEFT,0);
        assertTrue(caps.visible(HEAT_LEFT,false));
        for(int code:new int[]{65535,-10011,-10013}) {
            caps.observe(COOL_LEFT,code);
            caps.observe(MIRROR,code);
            assertFalse(caps.visible(COOL_LEFT,false));
            assertFalse(caps.visible(MIRROR,false));
            assertTrue(caps.visible(COOL_LEFT,true));
        }
        assertEquals(DETECTED,caps.state(HEAT_LEFT));
    }

    @Test public void staleDisplayIsClearedAndRestrictedStateIsNotPromoted() {
        VehicleCommandController c=new VehicleCommandController();
        VehicleSnapshot v=snapshot();
        v.controls.put(DRIVER,22);
        v.capabilities.record(DRIVER,DETECTED);
        c.update(v,P);
        assertTrue(c.known(DRIVER));
        assertEquals(BLOCKED,c.execute(DRIVER,23,100));
        c.expire(5101);
        assertFalse(c.known(DRIVER));
    }

    @Test public void simulationNeverWritesAndResetsWhenLeaving() {
        Port port=new Port();
        VehicleCommandController c=new VehicleCommandController(new SafetyGate(EnumSet.of(LOCK)),port);
        c.simulation(true,20);
        assertEquals(BLOCKED,c.execute(LOCK,1,100));
        c.simulation(true,0);
        assertEquals(CONFIRMED,c.execute(LOCK,1,100));
        assertEquals(0,port.sends);
        assertEquals(15,c.divisions());
        assertEquals(30,c.temperature(0));
        assertEquals(16,c.temperature(1));
        c.execute(SYNC,1,100);
        c.execute(PASSENGER,26,100);
        assertEquals(26,c.get(DRIVER));
        c.execute(SYNC,0,100);
        c.execute(DRIVER,20,100);
        assertEquals(26,c.get(PASSENGER));
        c.execute(HEAT_LEFT,3,100);
        assertEquals(3,c.seat(true));
        c.execute(COOL_LEFT,2,100);
        assertEquals(-2,c.seat(true));
        assertEquals(0,c.seat(false));
        c.execute(MAX_AC,1,100);
        assertEquals(7,c.get(FAN));
        c.execute(FAN,0,100);
        assertFalse(c.on(COMPRESSOR));
        c.simulation(false,0);
        assertFalse(c.known(DRIVER));
        assertEquals(BLOCKED,c.execute(LOCK,1,100));
        VehicleSnapshot v=snapshot();
        v.minTemp=18; v.maxTemp=28;
        c.update(v,P);
        assertEquals(11,c.divisions());
    }
}
