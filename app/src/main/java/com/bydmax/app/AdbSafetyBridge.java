package com.bydmax.app;

import com.bydmax.app.adb.AdbSafetyStatus;

/** Ponte entre SafetyGate/VehicleCommandController legados e o módulo isolado de ADB Bootstrap. */
public final class AdbSafetyBridge {
    private AdbSafetyBridge() {}

    public static AdbSafetyStatus evaluate(Double speedKmh, boolean forcedMoving) {
        boolean demo = VehicleCommandController.shared.demo;
        SafetyGate.Decision decision = SafetyGate.adbBootstrap(demo, speedKmh);
        boolean moving = forcedMoving || decision == SafetyGate.Decision.STOP_REQUIRED;
        boolean simulation = decision == SafetyGate.Decision.SIMULATION;
        return new AdbSafetyStatus(moving, simulation);
    }
}
