package com.bydmax.app;

import android.content.Context;
import android.os.SystemClock;

final class BydVehicleRepository implements VehicleRepository {
    private final Context context;

    BydVehicleRepository(Context context) {
        this.context = context;
    }

    Double readClimate() {
        return number(device("ac.BYDAutoAcDevice"), "getAcStartState");
    }

    @Override public VehicleSnapshot read() {
        Object speed = device("speed.BYDAutoSpeedDevice");
        Object stats = device("statistic.BYDAutoStatisticDevice");
        Object energy = device("energy.BYDAutoEnergyDevice");
        Double battery = number(stats, "getElecPercentageValue");
        Double fuel = number(stats, "getFuelPercentageValue");
        return new VehicleSnapshot(SystemClock.elapsedRealtime(), number(speed, "getCurrentSpeed"),
                percentage(battery), percentage(fuel), number(stats, "getElecDrivingRangeValue"),
                number(stats, "getFuelDrivingRangeValue"), number(stats, "getTotalMileageValue"),
                number(device("charging.BYDAutoChargingDevice"), "getChargingState"),
                number(device("gearbox.BYDAutoGearboxDevice"), "getGearboxAutoModeType"),
                readClimate(),
                number(energy, "getEnergyMode"), number(energy, "getPowerGenerationValue"));
    }

    private Object device(String name) {
        try {
            return Class.forName("android.hardware.bydauto." + name, false, context.getClassLoader())
                    .getMethod("getInstance", Context.class).invoke(null, context);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            return null;
        }
    }

    private static Double number(Object device, String name) {
        if (device == null) return null;
        try {
            Object result = device.getClass().getMethod(name).invoke(device);
            if (result instanceof Boolean) return (Boolean) result ? 1.0 : 0.0;
            if (!(result instanceof Number)) return null;
            double value = ((Number) result).doubleValue();
            return Double.isFinite(value) && (value >= 0 || name.equals("getPowerGenerationValue")) ? value : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            return null;
        }
    }

    private static Double percentage(Double value) {
        return value != null && value <= 100 ? value : null;
    }
}
