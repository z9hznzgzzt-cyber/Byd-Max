package com.bydmax.app;

import android.content.Context;
import android.os.SystemClock;

final class BydVehicleRepository implements VehicleRepository {
    private final Context context;
    private Signals sample;

    BydVehicleRepository(Context context) {
        this.context = context;
    }

    Double readClimate() {
        return number(device("ac.BYDAutoAcDevice"), "getAcStartState");
    }

    @Override public VehicleSnapshot read() {
        sample = new Signals();
        Object speed = device("speed.BYDAutoSpeedDevice");
        Object stats = device("statistic.BYDAutoStatisticDevice");
        Object energy = device("energy.BYDAutoEnergyDevice");
        Double battery = number(stats, "getElecPercentageValue");
        Double fuel = number(stats, "getFuelPercentageValue");
        VehicleSnapshot v = new VehicleSnapshot(SystemClock.elapsedRealtime(), number(speed, "getCurrentSpeed"),
                percentage(battery), percentage(fuel), number(stats, "getElecDrivingRangeValue"),
                number(stats, "getFuelDrivingRangeValue"), number(stats, "getTotalMileageValue"),
                number(device("charging.BYDAutoChargingDevice"), "getChargingState"),
                number(device("gearbox.BYDAutoGearboxDevice"), "getGearboxAutoModeType"),
                readClimate(),
                number(energy, "getEnergyMode"), number(energy, "getPowerGenerationValue"));
        sample.standard(v);
        Object engine=device("engine.BYDAutoEngineDevice");
        sample.probe(5,engine,"getEngineSpeed",0,12000);
        sample.probe(6,engine,"getEnginePower",0,600);
        sample.probe(7,device("ac.BYDAutoAcDevice"),"getTemprature",14,34,1);
        Object body=device("bodywork.BYDAutoBodyworkDevice");
        sample.probe(8,body,"getOutsideTemperature",-50,70);
        sample.probe(9,body,"getBatteryVoltage",6,18);
        v.signals=sample;
        return v;
    }

    private Object device(String name) {
        try {
            return Class.forName("android.hardware.bydauto." + name, false, context.getClassLoader())
                    .getMethod("getInstance", Context.class).invoke(null, context);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if(sample!=null && denied(error)) {
                int[] indices=name.startsWith("statistic.")?new int[]{0,1,2,3,4}:name.startsWith("engine.")?new int[]{5,6}:
                        name.startsWith("ac.")?new int[]{7}:name.startsWith("bodywork.")?new int[]{8,9}:
                        name.startsWith("gearbox.")?new int[]{10}:name.startsWith("charging.")?new int[]{11}:new int[0];
                for(int i:indices) sample.states[i]=VehicleCapabilities.State.RESTRICTED;
            }
            return null;
        }
    }

    private boolean denied(Throwable e) { return e instanceof SecurityException || e.getCause() instanceof SecurityException; }

    private Double number(Object device, String name) {
        if (device == null) return null;
        try {
            Object result = device.getClass().getMethod(name).invoke(device);
            if (result instanceof Boolean) return (Boolean) result ? 1.0 : 0.0;
            if (!(result instanceof Number)) return null;
            double value = ((Number) result).doubleValue();
            return Double.isFinite(value) && (value >= 0 || name.equals("getPowerGenerationValue")) ? value : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if(sample!=null && denied(error)) {
                String[] methods={"getElecPercentageValue","getFuelPercentageValue","getElecDrivingRangeValue",
                        "getFuelDrivingRangeValue","getTotalMileageValue","","","","","","getGearboxAutoModeType","getChargingState"};
                for(int i=0;i<methods.length;i++) if(name.equals(methods[i])) sample.states[i]=VehicleCapabilities.State.RESTRICTED;
            }
            return null;
        }
    }

    private static Double percentage(Double value) {
        return value != null && value <= 100 ? value : null;
    }
}
