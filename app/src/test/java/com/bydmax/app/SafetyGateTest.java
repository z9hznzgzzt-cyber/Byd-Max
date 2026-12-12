package com.bydmax.app;

import static com.bydmax.app.SafetyGate.Decision.*;
import static com.bydmax.app.VehicleCapabilities.Operation.*;
import static org.junit.Assert.*;
import com.bydmax.app.VehicleCapabilities.Operation;
import com.bydmax.app.VehicleCapabilities.State;
import com.bydmax.app.SafetyGate.Gear;
import java.util.EnumSet;
import org.junit.Test;

public class SafetyGateTest {
    private final VehicleCapabilities caps = new VehicleCapabilities();
    private final SafetyGate gate = new SafetyGate(EnumSet.allOf(Operation.class));

    @Test public void capabilityIsSpecificAndDefaultIsClosed() {
        assertEquals(State.UNKNOWN, caps.state(WINDOW));
        caps.record(READ_AUDIO, State.VALIDATED);
        assertEquals(DENIED, gate.evaluate(READ_AUDIO, caps, true, 0d, Gear.P, 1, 2));
        for (State state : State.values()) {
            caps.record(WINDOW, state);
            assertEquals(state == State.VALIDATED ? ALLOWED : UNSUPPORTED,
                    gate.evaluate(WINDOW, caps, true, 0d, Gear.P, 1, 2));
        }
        assertEquals(DENIED, new SafetyGate().evaluate(WINDOW, caps, true, 0d, Gear.P, 1, 2));
        assertEquals(SIMULATION, gate.evaluate(WINDOW, caps, false, 0d, Gear.P, 1, 2));
    }

    @Test public void requiresFreshStoppedAndParkedForEverySensitiveAction() {
        for (Operation op : EnumSet.of(WINDOW, LOCK, SEAT, TRUNK)) {
            caps.record(op, State.VALIDATED);
            for (Double speed : new Double[]{null, Double.NaN, Double.POSITIVE_INFINITY, -1d, 0.01})
                assertNotEquals(ALLOWED, gate.evaluate(op, caps, true, speed, Gear.P, 1, 2));
            for (Gear gear : new Gear[]{null, Gear.UNKNOWN, Gear.D, Gear.R, Gear.N})
                assertNotEquals(ALLOWED, gate.evaluate(op, caps, true, 0d, gear, 1, 2));
            for (long time : new long[]{0, 1, 1003})
                assertEquals(INVALID, gate.evaluate(op, caps, true, 0d, Gear.P, time, 1002));
            assertEquals(ALLOWED, gate.evaluate(op, caps, true, 0d, Gear.P, 2, 1002));
        }
    }
}
