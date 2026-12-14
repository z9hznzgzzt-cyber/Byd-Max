package com.bydmax.app;

final class VehicleSnapshot {
    final long capturedAt;
    Signals signals;
    final VehicleCapabilities capabilities = new VehicleCapabilities();
    final java.util.EnumMap<VehicleCapabilities.Operation,Integer> controls =
            new java.util.EnumMap<>(VehicleCapabilities.Operation.class);
    int minTemp, maxTemp, windLevel;
    Double engineVoiceSource, operationMode;
    final Double speed, battery, fuel, electricRange, fuelRange, odometer, charging, gear, ac, energy, generation;

    VehicleSnapshot(long capturedAt, Double speed, Double battery, Double fuel, Double electricRange,
            Double fuelRange, Double odometer, Double charging, Double gear, Double ac,
            Double energy, Double generation) {
        this.capturedAt = capturedAt;
        this.speed = speed;
        this.battery = battery;
        this.fuel = fuel;
        this.electricRange = electricRange;
        this.fuelRange = fuelRange;
        this.odometer = odometer;
        this.charging = charging;
        this.gear = gear;
        this.ac = ac;
        this.energy = energy;
        this.generation = generation;
    }
}
