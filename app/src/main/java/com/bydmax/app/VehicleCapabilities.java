package com.bydmax.app;

import java.util.EnumMap;

/** Escopo de uma central e firmware. Descartar ao trocar a origem. */
final class VehicleCapabilities {
    enum State { UNKNOWN, RESTRICTED, SIMULATED, DETECTED, EXPERIMENTAL, UNAVAILABLE, VALIDATED }
    enum Operation {
        READ_TYRES, READ_ENGINE, READ_LIGHTS, READ_AUDIO,
        WINDOW, LOCK, SEAT, TRUNK
    }

    private final EnumMap<Operation, State> states = new EnumMap<>(Operation.class);

    State state(Operation operation) {
        return states.getOrDefault(operation, State.UNKNOWN);
    }

    void record(Operation operation, State state) {
        if (state == null) states.remove(operation);
        else states.put(operation, state);
    }
}
