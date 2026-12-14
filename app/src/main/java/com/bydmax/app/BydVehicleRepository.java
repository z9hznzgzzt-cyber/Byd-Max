package com.bydmax.app;

import android.content.Context;
import android.os.SystemClock;
import java.lang.reflect.Method;
import java.util.HashMap;

final class BydVehicleRepository implements VehicleRepository {
    private static final String[] RESTRICTED_METHODS = {
            "getElecPercentageValue", "getFuelPercentageValue", "getElecDrivingRangeValue",
            "getFuelDrivingRangeValue", "getTotalMileageValue", "", "", "", "", "",
            "getGearboxAutoModeType", "getChargingState"
    };
    private final Context context;
    private final HashMap<String, Method> deviceFactories = new HashMap<>();
    private final HashMap<String, Method> getters = new HashMap<>();
    private Signals sample;

    BydVehicleRepository(Context context) {
        this.context = context;
    }

    @Override public VehicleSnapshot read() {
        sample = new Signals();
        Object speed = device("speed.BYDAutoSpeedDevice");
        Object stats = device("statistic.BYDAutoStatisticDevice");
        Object energy = device("energy.BYDAutoEnergyDevice");
        Object ac = device("ac.BYDAutoAcDevice");
        Double battery = number(stats, "getElecPercentageValue");
        Double fuel = number(stats, "getFuelPercentageValue");
        VehicleSnapshot v = new VehicleSnapshot(SystemClock.elapsedRealtime(), number(speed, "getCurrentSpeed"),
                percentage(battery), percentage(fuel), number(stats, "getElecDrivingRangeValue"),
                number(stats, "getFuelDrivingRangeValue"), number(stats, "getTotalMileageValue"),
                number(device("charging.BYDAutoChargingDevice"), "getChargingState"),
                number(device("gearbox.BYDAutoGearboxDevice"), "getGearboxAutoModeType"),
                number(ac, "getAcStartState"),
                number(energy, "getEnergyMode"), number(energy, "getPowerGenerationValue"));
        sample.standard(v);
        Object engine = device("engine.BYDAutoEngineDevice");
        sample.probe(5, engine, "getEngineSpeed", 0, 12000);
        sample.probe(6, engine, "getEnginePower", 0, 600);
        sample.probe(7, ac, "getTemprature", 14, 34, 1);
        Object body = device("bodywork.BYDAutoBodyworkDevice");
        sample.probe(8, body, "getOutsideTemperature", -50, 70);
        sample.probe(9, body, "getBatteryVoltage", 6, 18);
        v.signals = sample;
        return v;
    }

    private Object device(String name) {
        try {
            Method factory;
            if (deviceFactories.containsKey(name)) {
                factory = deviceFactories.get(name);
            } else {
                try {
                    factory = Class.forName("android.hardware.bydauto." + name, false, context.getClassLoader())
                            .getMethod("getInstance", Context.class);
                } catch (ReflectiveOperationException | LinkageError absent) {
                    factory = null;
                }
                deviceFactories.put(name, factory);
            }
            return factory == null ? null : factory.invoke(null, context);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if (sample != null && denied(error)) {
                int[] indices = name.startsWith("statistic.") ? new int[]{0, 1, 2, 3, 4}
                        : name.startsWith("engine.") ? new int[]{5, 6}
                        : name.startsWith("ac.") ? new int[]{7}
                        : name.startsWith("bodywork.") ? new int[]{8, 9}
                        : name.startsWith("gearbox.") ? new int[]{10}
                        : name.startsWith("charging.") ? new int[]{11} : new int[0];
                for (int i : indices) sample.states[i] = VehicleCapabilities.State.RESTRICTED;
            }
            return null;
        }
    }

    private boolean denied(Throwable e) { return e instanceof SecurityException || e.getCause() instanceof SecurityException; }

    private Double number(Object device, String name) {
        if (device == null) return null;
        try {
            String key = device.getClass().getName() + '#' + name;
            Method getter;
            if (getters.containsKey(key)) {
                getter = getters.get(key);
            } else {
                try {
                    getter = device.getClass().getMethod(name);
                } catch (NoSuchMethodException absent) {
                    getter = null;
                }
                getters.put(key, getter);
            }
            if (getter == null) return null;
            Object result = getter.invoke(device);
            if (result instanceof Boolean) return (Boolean) result ? 1.0 : 0.0;
            if (!(result instanceof Number)) return null;
            double value = ((Number) result).doubleValue();
            return Double.isFinite(value) && (value >= 0 || name.equals("getPowerGenerationValue")) ? value : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if (sample != null && denied(error)) {
                for (int i = 0; i < RESTRICTED_METHODS.length; i++) {
                    if (name.equals(RESTRICTED_METHODS[i])) sample.states[i] = VehicleCapabilities.State.RESTRICTED;
                }
            }
            return null;
        }
    }

    private static Double percentage(Double value) {
        return value != null && value <= 100 ? value : null;
    }
}
