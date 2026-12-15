package com.bydmax.app;

import java.util.EnumMap;

/** Escopo de uma central e firmware. Descartar ao trocar a origem. */
final class VehicleCapabilities {
    enum State { UNKNOWN, RESTRICTED, SIMULATED, DETECTED, EXPERIMENTAL, UNAVAILABLE, VALIDATED }
    enum Operation {
        READ_TYRES, READ_ENGINE, READ_LIGHTS, READ_AUDIO,
        WINDOW, LOCK, SEAT, TRUNK, MIRROR, MEMORY,
        DRL, ADB, STEERING, CALL_REDUCTION, ENGINE_SOUND, AUDIO, AVAS, SCHEDULE,
        AC_POWER, FAN, DRIVER, PASSENGER, COMPRESSOR, SYNC, MAX_AC, FACE, FEET, GLASS,
        FRONT, REAR, RECIRCULATE, PURIFY, HEAT_LEFT, COOL_LEFT, HEAT_RIGHT, COOL_RIGHT,
        CABLE, CHARGING, SEAT_RETURN, MIRROR_FLIP, WINDOW_PERCENT, ALL_WINDOWS,
        ENGINE_SOURCE, OPERATION_MODE, SCHEDULE_ENABLED, ADB_SECOND
    }

    private final EnumMap<Operation, State> states = new EnumMap<>(Operation.class);

    State state(Operation operation) {
        return states.getOrDefault(operation, State.UNKNOWN);
    }

    static boolean absent(double value) {
        return value == 65535 || value == -10011 || value == -10013;
    }

    void observe(Operation op, Number value) {
        if (value == null || !Double.isFinite(value.doubleValue())) return;
        if (absent(value.doubleValue())) record(op, State.UNAVAILABLE);
        else if (state(op) != State.VALIDATED) record(op, State.DETECTED);
    }

    boolean visible(Operation op, boolean simulation) {
        if (simulation) return true;
        if (state(op) == State.UNAVAILABLE) return false;
        switch (op) {
            case HEAT_LEFT: case COOL_LEFT: case HEAT_RIGHT: case COOL_RIGHT:
                return state(op) == State.DETECTED || state(op) == State.VALIDATED;
            default: return true;
        }
    }

    void record(Operation operation, State state) {
        if (state == null) states.remove(operation);
        else states.put(operation, state);
    }
}
