package com.bydmax.app;

import java.util.EnumSet;
import com.bydmax.app.VehicleCapabilities.Operation;

/** Apenas decisão. Não interpreta números da HAL nem executa comandos. */
final class SafetyGate {
    // Dedicated laboratory exception. Never adds DRIVER to the production allowlist.
    static boolean acProbe(boolean demo,double gear,double speed,double power,double temp,long elapsedMs){
        return !demo && gear==1 && speed==0 && power==1 && temp>=17 && temp<=32
                && temp==Math.rint(temp) && elapsedMs>=0 && elapsedMs<=1000;
    }

    enum Gear { UNKNOWN, P, R, N, D }
    enum Decision {
        DENIED("Operação não autorizada"), SIMULATION("Sem atuação física"),
        UNSUPPORTED("Operação não validada"), INVALID("Telemetria inválida ou vencida"),
        STOP_REQUIRED("Pare o veículo"), PARK_REQUIRED("Pare e selecione P"), ALLOWED("Condições atendidas");

        final String message;
        Decision(String message) { this.message = message; }
    }

    private final EnumSet<Operation> allowed = EnumSet.noneOf(Operation.class);

    SafetyGate() {}

    // Lista independente da descoberta de hardware. Nenhuma escrita liberada por padrão.
    SafetyGate(EnumSet<Operation> policy) {
        allowed.addAll(policy);
    }

    enum Policy { PARK, CLIMATE, LIGHTS, SETTINGS, CHARGE, DENY }

    static Policy policy(Operation op) {
        if (op == null) return Policy.DENY;
        switch (op) {
            case WINDOW: case LOCK: case SEAT: case TRUNK: case MEMORY: case MIRROR:
            case ALL_WINDOWS: case SEAT_RETURN: case ENGINE_SOURCE: case OPERATION_MODE:
                return Policy.PARK;
            case FAN: case DRIVER: case PASSENGER: case COMPRESSOR: case SYNC: case MAX_AC:
            case FACE: case FEET: case GLASS: case FRONT: case REAR: case RECIRCULATE:
            case PURIFY: case HEAT_LEFT: case COOL_LEFT: case HEAT_RIGHT: case COOL_RIGHT:
                return Policy.CLIMATE;
            case DRL: case ADB: return Policy.LIGHTS;
            case STEERING: case CALL_REDUCTION: case ENGINE_SOUND: case AUDIO: case AVAS:
                return Policy.SETTINGS;
            case SCHEDULE: return Policy.CHARGE;
            default: return Policy.DENY;
        }
    }

    Decision evaluate(Operation op, VehicleCapabilities capabilities, boolean real,
                      Double speed, Gear gear, long capturedAt, long now) {
        Policy policy = policy(op);
        if (policy == Policy.DENY) return Decision.DENIED;
        if (!real) return Decision.SIMULATION;
        if (!allowed.contains(op)) return Decision.DENIED;
        if (capabilities == null || capabilities.state(op) != VehicleCapabilities.State.VALIDATED)
            return Decision.UNSUPPORTED;
        // Limite preliminar para testes com relógio monotônico em milissegundos.
        if (capturedAt <= 0 || now < capturedAt || now - capturedAt > 1000
                || speed == null || !Double.isFinite(speed) || speed < 0 || speed > 360
                || gear == null || gear == Gear.UNKNOWN) return Decision.INVALID;
        if (policy == Policy.PARK && (speed != 0 || gear != Gear.P)) return Decision.PARK_REQUIRED;
        if ((policy == Policy.CHARGE || policy == Policy.LIGHTS || op == Operation.STEERING)
                && speed != 0) return Decision.STOP_REQUIRED;
        return Decision.ALLOWED;
    }
}
