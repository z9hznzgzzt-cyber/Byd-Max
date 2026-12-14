package com.bydmax.app;

import android.content.Context;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Comparator;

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
        "android.hardware.bydauto.instrument.BYDAutoInstrumentDevice",
        "android.hardware.bydauto.tyre.BYDAutoTyreDevice",
        "android.hardware.bydauto.engine.BYDAutoEngineDevice",
        "android.hardware.bydauto.light.BYDAutoLightDevice",
        "android.hardware.bydauto.audio.BYDAutoAudioDevice"
    };
    private static final String[][] READERS = {
        {"getElecPercentageValue", "getFuelPercentageValue", "getElecDrivingRangeValue",
            "getFuelDrivingRangeValue", "getTotalMileageValue"},
        {"getCurrentSpeed"},
        {},
        {"getChargingState"},
        {"getGearboxAutoModeType"},
        {"getAutoVIN"},
        {"getAcStartState"},
        {},
        {},
        {},
        {"getBacklightBrightness"},
        {}, {}, {}, {}
    };

    private BydTelemetryProbe() {}

    static String read(Context context) {
        StringBuilder report = new StringBuilder("Sondagem DiLink com as permissões do aplicativo");
        for (int i = 0; i < CLASSES.length; i++) {
            probeDomain(report, context, CLASSES[i], READERS[i], i == 2 || i >= 11);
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
                                    String[] getters, boolean enumerateGetters) {
        report.append("\n\n").append(className.substring(className.lastIndexOf('.') + 1));
        try {
            Class<?> type = Class.forName(className, false, context.getClassLoader());
            report.append("\nCarregar classe: OK");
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
            if (enumerateGetters) appendAvailableGetters(report, type);
        } catch (ClassNotFoundException error) {
            report.append("\nCarregar classe: API indisponível");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            report.append("\nInicializar domínio: ").append(failure(error));
        }
    }

    private static void appendAvailableGetters(StringBuilder report, Class<?> type) {
        report.append("\nMétodos públicos get*() sem parâmetros");
        Method[] methods = type.getMethods();
        Arrays.sort(methods, Comparator.comparing(Method::getName));
        int count = 0;
        for (Method method : methods) {
            if (method.getName().startsWith("get") && method.getParameterCount() == 0
                    && method.getReturnType() != Void.TYPE) {
                report.append("\n").append(method.getName()).append("() → ")
                        .append(method.getReturnType().getSimpleName());
                count++;
            }
        }
        if (count == 0) report.append("\nNenhum encontrado");
    }

    private static String sample(Class<?> type, Object device, String name) {
        String stage = "localizar método";
        try {
            Method method = type.getMethod(name);
            stage = "executar método";
            Object value = method.invoke(device);
            if (name.equals("getAutoVIN")) {
                return name + "(): " + (value instanceof String && !((String) value).isEmpty()
                        ? "VIN recebido (oculto)" : "sem leitura");
            }
            if (value == null) return name + "(): null";
            if (value instanceof Number || value instanceof Boolean || value instanceof CharSequence) {
                return name + "(): " + value;
            }
            return name + "(): retorno " + value.getClass().getSimpleName();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            return name + "(): " + stage + " — " + failure(error);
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
