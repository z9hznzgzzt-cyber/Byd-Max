package com.bydmax.app;

final class VehicleSnapshot {
    final long capturedAt;
    Signals signals;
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

    boolean hasReadings() {
        return (signals != null && signals.any()) || speed != null || battery != null || fuel != null || electricRange != null
                || fuelRange != null || odometer != null || charging != null || gear != null
                || ac != null || energy != null || generation != null;
    }
}
