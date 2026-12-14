package com.bydmax.app;

import android.content.Context;
import com.bydmax.app.VehicleCapabilities.Operation;
import static com.bydmax.app.VehicleCapabilities.Operation.*;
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
        return read(this::device);
    }

    VehicleSnapshot read(java.util.function.Function<String, Object> resolve) {
        sample = new Signals();
        Object speed = resolve.apply("speed.BYDAutoSpeedDevice");
        Object stats = resolve.apply("statistic.BYDAutoStatisticDevice");
        Object energy = resolve.apply("energy.BYDAutoEnergyDevice");
        Object ac = resolve.apply("ac.BYDAutoAcDevice");
        Object charging = resolve.apply("charging.BYDAutoChargingDevice");
        Double battery = number(stats, "getElecPercentageValue");
        Double fuel = number(stats, "getFuelPercentageValue");
        VehicleSnapshot v = new VehicleSnapshot(SystemClock.elapsedRealtime(), number(speed, "getCurrentSpeed"),
                percentage(battery), percentage(fuel), number(stats, "getElecDrivingRangeValue"),
                number(stats, "getFuelDrivingRangeValue"), number(stats, "getTotalMileageValue"),
                number(charging, "getChargingState"),
                number(resolve.apply("gearbox.BYDAutoGearboxDevice"), "getGearboxAutoModeType"),
                number(ac, "getAcStartState"),
                number(energy, "getEnergyMode"), number(energy, "getPowerGenerationValue"));
        sample.standard(v);
        Object engine = resolve.apply("engine.BYDAutoEngineDevice");
        sample.probe(5, engine, "getEngineSpeed", 0, 12000);
        sample.probe(6, engine, "getEnginePower", 0, 600);
        sample.probe(7, ac, "getTemprature", 14, 34, 1);
        Object body = resolve.apply("bodywork.BYDAutoBodyworkDevice");
        sample.probe(8, ac, "getTemprature", -50, 70, 4);
        if (sample.values[8] == null) sample.probe(8, body, "getOutsideTemperature", -50, 70);
        sample.probe(9, body, "getBatteryVoltage", 6, 18);
        // Sondagens opcionais de leitura. A descoberta não autoriza nenhum setter.
        alternatives(v, ac, FAN, "getAcWindLevel", "getWindLevel");
        Double mode = number(ac, "getAcControlMode");
        Integer level = v.controls.get(FAN);
        if (level != null) v.windLevel = level;
        if (v.ac != null && v.ac == 0) v.controls.put(FAN, 0);
        else if (mode != null && mode == 0 && (level == null || level > 0)
                && v.capabilities.visible(FAN, false)) {
            v.controls.put(FAN, 8);
            v.capabilities.observe(FAN, 8);
        }
        observe(v, ac, DRIVER, "getTemprature", 1);
        observe(v, ac, PASSENGER, "getTemprature", 2);
        alternatives(v, ac, COMPRESSOR, "getAcCompressorMode", "getAcStartState");
        observe(v, ac, SYNC, "getDualZoneSyncState");
        alternatives(v, ac, MAX_AC, "getAcMaxCoolingState", "getMaxAcState");
        alternatives(v, ac, RECIRCULATE, "getAcCycleMode", "getInnerLoopState");
        Double wind = number(ac, "getAcWindMode");
        if (wind != null && wind == Math.rint(wind) && wind >= 1 && wind <= 7) {
            // Máscara experimental. Conferir o código bruto no diagnóstico do firmware.
            direction(v, FACE, wind.intValue() & 1);
            direction(v, FEET, wind.intValue() & 2);
            direction(v, GLASS, wind.intValue() & 4);
        } else {
            observe(v, ac, FACE, "getFaceWindState");
            observe(v, ac, FEET, "getFootWindState");
            observe(v, ac, GLASS, "getWindshieldWindState");
        }
        observe(v, ac, FRONT, "getFrontDefrostState");
        observe(v, ac, REAR, "getRearDefrostState");
        alternatives(v, ac, PURIFY, "getQuickCleanAirState", "getAutoCleanAirState", "getRapidPurificationState");
        observe(v, ac, HEAT_LEFT, "getSeatHeatingLevel", 1);
        observe(v, ac, HEAT_RIGHT, "getSeatHeatingLevel", 2);
        observe(v, ac, COOL_LEFT, "getSeatVentilationLevel", 1);
        observe(v, ac, COOL_RIGHT, "getSeatVentilationLevel", 2);
        Double low=number(ac,"getMinTemprature"), high=number(ac,"getMaxTemprature");
        if(low!=null && high!=null && low==Math.rint(low) && high==Math.rint(high)) {
            v.minTemp=low.intValue(); v.maxTemp=high.intValue();
        }
        Object lights=resolve.apply("light.BYDAutoLightDevice"), settings=resolve.apply("setting.BYDAutoSettingDevice");
        alternatives(v, lights, DRL, "getDayTimeLightState", "getDayRunningLightState");
        observe(v, lights, ADB, "getAdbState");
        observe(v, settings, STEERING, "getSteeringAssistMode");
        alternatives(v, settings, CALL_REDUCTION, "getACBTWind", "getBluetoothCallFanReduction");
        observe(v, engine, ENGINE_SOUND, "getEngineVoiceSimulatorState");
        Object audio=resolve.apply("audio.BYDAutoAudioDevice");
        observe(v, audio, AUDIO, "getSoundEffect");
        observe(v, audio, AVAS, "getAvasMode");
        observe(v, charging, CABLE, "getChargingGunState");
        observe(v, charging, CHARGING, "getChargingState");
        observe(v, charging, SCHEDULE, "getChargingStartTime");
        Object locks = resolve.apply("doorlock.BYDAutoDoorLockDevice");
        observe(v, locks, LOCK, "getDoorLockState");
        if (!v.controls.containsKey(LOCK)) observe(v, locks, LOCK, "getDoorLockStatus", 1);
        observe(v, body, WINDOW, "getWindowState");
        observe(v, body, MIRROR, "getMirrorFoldState");
        observe(v, body, TRUNK, "getTrunkState");
        observe(v, body, SEAT, "getSeatPosition");
        observe(v, body, MEMORY, "getSeatMemory");
        v.engineVoiceSource = number(engine, "getEngineSimulatorVoiceSource");
        v.operationMode = number(energy, "getOperationMode");
        v.signals = sample;
        return v;
    }

    private static void direction(VehicleSnapshot v, Operation op, int bit) {
        v.controls.put(op, bit == 0 ? 0 : 1);
        v.capabilities.observe(op, bit);
    }

    private void alternatives(VehicleSnapshot v, Object device, Operation op, String... names) {
        for (String name : names) {
            observe(v, device, op, name);
            if (v.controls.containsKey(op)) return;
        }
    }

    private void observe(VehicleSnapshot v,Object device,Operation op,String name,int... zone) {
        if(device==null) return;
        String key=device.getClass().getName()+"#probe:"+name+zone.length;
        try {
            if(!getters.containsKey(key)) {
                try {
                    getters.put(key,zone.length==0 ? device.getClass().getMethod(name)
                            : device.getClass().getMethod(name,int.class));
                } catch(NoSuchMethodException missing) { getters.put(key,null); }
            }
            Method method=getters.get(key);
            if(method==null) return;
            Object raw=zone.length==0 ? method.invoke(device) : method.invoke(device,zone[0]);
            if(raw instanceof Boolean) raw=(Boolean)raw?1:0;
            if(!(raw instanceof Number)) return;
            Number n=(Number)raw;
            v.capabilities.observe(op,n);
            double value=n.doubleValue();
            if(!Double.isFinite(value) || VehicleCapabilities.absent(value) || value!=Math.rint(value)) return;
            int limit=op==FAN?7:op==SCHEDULE?1439:op==DRIVER || op==PASSENGER?40:
                    op==CABLE || op==CHARGING?255:3;
            if(value>=0 && value<=limit && ((op!=DRIVER && op!=PASSENGER) || value>=10))
                v.controls.put(op,n.intValue());
        } catch(ReflectiveOperationException | RuntimeException | LinkageError e) {
            if(denied(e)) v.capabilities.record(op,VehicleCapabilities.State.RESTRICTED);
        }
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
            return Double.isFinite(value) && !VehicleCapabilities.absent(value) && (value >= 0 || name.equals("getPowerGenerationValue")) ? value : null;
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
