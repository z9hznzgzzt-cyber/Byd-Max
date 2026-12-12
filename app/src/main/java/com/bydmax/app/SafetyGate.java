package com.bydmax.app;

import java.util.EnumSet;
import com.bydmax.app.VehicleCapabilities.Operation;

/** Apenas decisão. Não interpreta números da HAL nem executa comandos. */
final class SafetyGate {
    enum Gear { UNKNOWN, P, R, N, D }
    enum Decision {
        DENIED("Operação não autorizada"), SIMULATION("Sem atuação física"),
        UNSUPPORTED("Operação não validada"), INVALID("Telemetria inválida ou vencida"),
        PARK_REQUIRED("Pare e selecione P"), ALLOWED("Condições atendidas");

        final String message;
        Decision(String message) { this.message = message; }
    }

    private final EnumSet<Operation> allowed = EnumSet.noneOf(Operation.class);

    SafetyGate() {}

    // Política injetada para testes. Nenhum comando habilitado na versão 0.5.1.
    SafetyGate(EnumSet<Operation> policy) {
        allowed.addAll(policy);
        allowed.retainAll(EnumSet.of(Operation.WINDOW, Operation.LOCK, Operation.SEAT, Operation.TRUNK));
    }

    Decision evaluate(Operation op, VehicleCapabilities capabilities, boolean real,
                      Double speed, Gear gear, long capturedAt, long now) {
        if (!real) return Decision.SIMULATION;
        if (!allowed.contains(op)) return Decision.DENIED;
        if (capabilities == null || capabilities.state(op) != VehicleCapabilities.State.VALIDATED)
            return Decision.UNSUPPORTED;
        // Limite preliminar para testes com relógio monotônico em milissegundos.
        if (capturedAt <= 0 || now < capturedAt || now - capturedAt > 1000
                || speed == null || !Double.isFinite(speed) || speed < 0
                || gear == null || gear == Gear.UNKNOWN) return Decision.INVALID;
        if (speed != 0 || gear != Gear.P) return Decision.PARK_REQUIRED;
        return Decision.ALLOWED;
    }
}
