package com.bydmax.app;

import android.content.Context;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

final class BydTelemetryProbe {
    private static final String[] CLASSES = {
        "android.hardware.bydauto.statistic.BYDAutoStatisticDevice",
        "android.hardware.bydauto.speed.BYDAutoSpeedDevice",
        "android.hardware.bydauto.energy.BYDAutoEnergyDevice",
        "android.hardware.bydauto.charging.BYDAutoChargingDevice",
        "android.hardware.bydauto.gearbox.BYDAutoGearboxDevice",
        "android.hardware.bydauto.bodywork.BYDAutoBodyworkDevice",
        "android.hardware.bydauto.ac.BYDAutoAcDevice",
        "android.hardware.bydauto.doorlock.BYDAutoDoorLockDevice",
        "android.hardware.bydauto.setting.BYDAutoSettingDevice",
        "android.hardware.bydauto.panorama.BYDAutoPanoramaDevice",
        "android.hardware.bydauto.tyre.BYDAutoTyreDevice",
        "android.hardware.bydauto.engine.BYDAutoEngineDevice",
        "android.hardware.bydauto.light.BYDAutoLightDevice",
        "android.hardware.bydauto.audio.BYDAutoAudioDevice"
    };
    private static final String[][] READERS = {
        {"getElecPercentageValue", "getFuelPercentageValue", "getElecDrivingRangeValue",
            "getFuelDrivingRangeValue", "getTotalMileageValue"},
        {"getCurrentSpeed"},
        {"getOperationMode"},
        {"getChargingState"},
        {"getGearboxAutoModeType"},
        {"getAutoVIN"},
        {"getAcStartState", "getAcWindLevel", "getAcControlMode", "getAcCompressorMode",
            "getAcCycleMode", "getAcWindMode", "getAcMaxCoolingState", "getQuickCleanAirState", "getAutoCleanAirState"},
        {"getDoorLockState"},
        {"getACBTWind"},
        {},
        {}, {"getEngineVoiceSimulatorState", "getEngineSimulatorVoiceSource"},
        {"getDayTimeLightState", "getDayRunningLightState"}, {"getSoundEffect"}
    };

    private BydTelemetryProbe() {}

    private static boolean listMethods(String name) {
        switch (name.substring(name.lastIndexOf('.') + 1)) {
            case "BYDAutoEnergyDevice": case "BYDAutoTyreDevice":
            case "BYDAutoAcDevice": case "BYDAutoBodyworkDevice":
            case "BYDAutoDoorLockDevice": case "BYDAutoSettingDevice":
            case "BYDAutoChargingDevice": case "BYDAutoLightDevice":
            case "BYDAutoEngineDevice": case "BYDAutoAudioDevice":
                return true;
            default: return false;
        }
    }

    static String read(Context context) {
        StringBuilder report = new StringBuilder("Sondagem DiLink com as permissões do aplicativo");
        for (int i = 0; i < CLASSES.length; i++) {
            probeDomain(report, context, CLASSES[i], READERS[i], listMethods(CLASSES[i]));
        }
        appendCameraMetadata(report, context.getClassLoader());
        return report.toString();
    }

    @android.annotation.SuppressLint("PrivateApi")
    private static void appendCameraMetadata(StringBuilder report, ClassLoader loader) {
        report.append("\n\nMetadados de câmeras DiLink");
        try {
            Class<?> info = Class.forName("android.hardware.BmmCameraInfo", false, loader);
            Method getId = info.getMethod("getCameraId", String.class);
            if (!java.lang.reflect.Modifier.isStatic(getId.getModifiers())) {
                report.append("\nConsulta estática de IDs indisponível");
                return;
            }
            for (String tag : new String[]{"pano_h", "pano_l", "byd_apa", "apa"}) {
                report.append("\n").append(tag).append(": ");
                try {
                    Object value = getId.invoke(null, tag);
                    report.append(value instanceof Number ? value : "indisponível");
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    report.append(failure(error));
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            report.append("\n").append(failure(error));
        }
    }

    private static void probeDomain(StringBuilder report, Context context, String className,
                                    String[] getters, boolean enumerateMethods) {
        report.append("\n\n").append(className.substring(className.lastIndexOf('.') + 1));
        try {
            Class<?> type = Class.forName(className, false, context.getClassLoader());
            report.append("\nCarregar classe: OK");
            if (enumerateMethods) {
                try { appendMethods(report, type); }
                catch (RuntimeException | LinkageError unavailable) {
                    report.append("\nAssinaturas indisponíveis");
                }
            }
            Method factory = type.getMethod("getInstance", Context.class);
            report.append("\nLocalizar getInstance(Context): OK");
            Object device;
            try {
                device = factory.invoke(null, context);
                report.append("\nExecutar getInstance(Context): ")
                        .append(device == null ? "retornou null" : "OK");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                report.append("\nExecutar getInstance(Context): ").append(failure(error));
                return;
            }
            if (device == null) return;
            for (String getter : getters) {
                report.append("\n").append(sample(type, device, getter));
            }
            if (className.endsWith("BYDAutoDoorLockDevice"))
                report.append("\n").append(sample(type, device, "getDoorLockStatus", 1));
            if (className.endsWith("BYDAutoAcDevice"))
                for (int zone : new int[]{1, 2, 4})
                    report.append("\n").append(sample(type, device, "getTemprature", zone));
        } catch (ClassNotFoundException error) {
            report.append("\nCarregar classe: API indisponível");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            report.append("\nInicializar domínio: ").append(failure(error));
        }
    }

    static void appendMethods(StringBuilder report, Class<?> type) {
        report.append("\nMétodos públicos get* / set* (somente assinaturas)");
        java.util.TreeSet<String> signatures = new java.util.TreeSet<>();
        for (Method method : type.getMethods()) {
            String name = method.getName();
            if (method.getDeclaringClass() == Object.class || method.isSynthetic()
                    || !(name.startsWith("get") || name.startsWith("set"))) continue;
            java.util.StringJoiner args = new java.util.StringJoiner(", ");
            for (Class<?> parameter : method.getParameterTypes()) args.add(parameter.getSimpleName());
            signatures.add(name + "(" + args + ") → " + method.getReturnType().getSimpleName());
        }
        for (String signature : signatures) report.append("\n").append(signature);
        if (signatures.isEmpty()) report.append("\nNenhum encontrado");
    }

    private static String sample(Class<?> type, Object device, String name, int... args) {
        String label = name + "(" + (args.length == 0 ? "" : args[0]) + "): ";
        String stage = "localizar método";
        try {
            Method method = args.length == 0 ? type.getMethod(name) : type.getMethod(name, int.class);
            stage = "executar método";
            Object value = args.length == 0 ? method.invoke(device) : method.invoke(device, args[0]);
            if (name.equals("getAutoVIN")) {
                return label + (value instanceof String && !((String) value).isEmpty()
                        ? "VIN recebido (oculto)" : "sem leitura");
            }
            if (value == null) return label + "null";
            if (value instanceof Number || value instanceof Boolean || value instanceof CharSequence) {
                return label + value;
            }
            return label + "retorno " + value.getClass().getSimpleName();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            return label + stage + " — " + failure(error);
        }
    }

    private static String failure(Throwable error) {
        Throwable cause = error;
        for (int i = 0; cause instanceof InvocationTargetException && i < 8; i++) {
            cause = cause.getCause();
        }
        if (cause == null) return "erro desconhecido";
        return (cause instanceof SecurityException || cause instanceof IllegalAccessException
                ? "acesso negado" : cause instanceof NoSuchMethodException
                || cause instanceof ClassNotFoundException ? "API indisponível" : "falha")
                + " (" + cause.getClass().getSimpleName()
                + (cause.getMessage() == null ? "" : ": " + cause.getMessage()) + ")";
    }

}
