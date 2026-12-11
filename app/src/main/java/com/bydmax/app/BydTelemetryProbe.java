package com.bydmax.app;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Locale;

final class BydTelemetryProbe {
    private static final String STATISTICS = "android.hardware.bydauto.statistic.BYDAutoStatisticDevice";
    private static final String COMMON = "android.permission.BYDAUTO_STATISTIC_COMMON";
    private static final String READ = "android.permission.BYDAUTO_STATISTIC_GET";

    private static final String[] PERMISSIONS = {
        COMMON, READ,
        "android.permission.BYDAUTO_BODYWORK_COMMON",
        "android.permission.BYDAUTO_SPEED_COMMON",
        "android.permission.BYDAUTO_ENERGY_COMMON",
        "android.permission.BYDAUTO_CHARGING_COMMON",
        "android.permission.BYDAUTO_GEARBOX_COMMON",
        "android.permission.BYDAUTO_INSTRUMENT_COMMON",
        "android.permission.BYDAUTO_AC_COMMON",
        "android.permission.BYDAUTO_DOOR_LOCK_COMMON",
        "android.permission.BYDAUTO_SETTING_COMMON",
        "android.permission.BYDAUTO_PANORAMA_COMMON"
    };

    private BydTelemetryProbe() {}

    static String[] missingRuntimePermissions(Context context) {
        ArrayList<String> missing = new ArrayList<>();
        for (String permission : PERMISSIONS) {
            try {
                PermissionInfo info = context.getPackageManager().getPermissionInfo(permission, 0);
                if ((info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE)
                        == PermissionInfo.PROTECTION_DANGEROUS
                        && context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                    missing.add(permission);
                }
            } catch (PackageManager.NameNotFoundException | SecurityException ignored) {
                // Ordinary Android images do not define these vendor permissions.
            }
        }
        return missing.toArray(new String[0]);
    }

    static String read(Context context) {
        return read(context, context.getClassLoader());
    }

    static String read(Context context, ClassLoader loader) {
        StringBuilder report = new StringBuilder("Permissões da telemetria para o BYD Max");
        for (String permission : PERMISSIONS) {
            report.append("\n").append(permission.substring("android.permission.".length()))
                    .append(": ").append(permissionStatus(context, permission));
        }
        report.append("\n\n");

        report.append("Confira Configurações → Apps → BYD Max → Permissões.\n");
        probe(report, context, loader, STATISTICS, null);
        probe(report, context, loader, "android.hardware.bydauto.speed.BYDAutoSpeedDevice", "getCurrentSpeed");
        probe(report, context, loader, "android.hardware.bydauto.energy.BYDAutoEnergyDevice", "getElecPercentageValue");
        probe(report, context, loader, "android.hardware.bydauto.charging.BYDAutoChargingDevice", "getChargingState");
        probe(report, context, loader, "android.hardware.bydauto.gearbox.BYDAutoGearboxDevice", "getGearboxAutoModeType");
        probe(report, context, loader, "android.hardware.bydauto.bodywork.BYDAutoBodyworkDevice", "getAutoVIN");
        probe(report, context, loader, "android.hardware.bydauto.ac.BYDAutoAcDevice", "getAcStartState");
        probe(report, context, loader, "android.hardware.bydauto.instrument.BYDAutoInstrumentDevice", "getBacklightBrightness");
        return report.toString();
    }

    private static void probe(StringBuilder report, Context context, ClassLoader loader,
                              String className, String getter) {
        report.append("\n\n");
        String stage = "Carregar " + className.substring(className.lastIndexOf('.') + 1);
        Class<?> type;
        Object device;
        try {
            type = Class.forName(className, false, loader);
            report.append(stage).append(": OK\n");

            stage = "Localizar getInstance(Context)";
            Method factory = type.getMethod("getInstance", Context.class);
            report.append(stage).append(": OK\n");

            stage = "Executar getInstance(Context)";
            device = factory.invoke(null, context);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            report.append(stage).append(": ").append(failure(error));
            return;
        }
        report.append(stage).append(device == null ? ": retornou null" : ": OK");
        if (device == null) return;
        if (getter != null) {
            report.append("\n").append(sample(type, device, "Leitura", getter, "", Integer.MAX_VALUE));
            return;
        }

        report.append("\n\n")
                .append(sample(type, device, "Bateria de tração", "getElecPercentageValue", "%", 100))
                .append("\n").append(sample(type, device, "Combustível", "getFuelPercentageValue", "%", 100))
                .append("\n").append(sample(type, device, "Autonomia elétrica", "getElecDrivingRangeValue", " km", 511));
    }

    private static String permissionStatus(Context context, String permission) {
        try {
            context.getPackageManager().getPermissionInfo(permission, 0);
            return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
                    ? "concedida" : "não concedida";
        } catch (PackageManager.NameNotFoundException error) {
            return "não definida pelo sistema";
        } catch (RuntimeException error) {
            return "falha ao consultar (" + failure(error) + ")";
        }
    }

    private static String sample(Class<?> type, Object device, String label, String method,
                                 String unit, int max) {
        String prefix = label + " (" + method + "()): ";
        String stage = "localizar método";
        try {
            Method getter = type.getMethod(method);
            stage = "executar método";
            Object result = getter.invoke(device);
            if (method.equals("getAutoVIN")) {
                return prefix + (result instanceof String && !((String) result).trim().isEmpty()
                        ? "VIN recebido (oculto)" : "sem leitura");
            }
            if (result instanceof Boolean) return prefix + result;
            if (!(result instanceof Number)) return prefix + "sem leitura";
            double value = ((Number) result).doubleValue();
            if (!Double.isFinite(value) || value < 0 || value > max) {
                return prefix + "valor fora da faixa documentada (" + value + ")";
            }
            String format = value == Math.rint(value) ? "%.0f" : "%.1f";
            return prefix + String.format(Locale.getDefault(), format, value) + unit;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            return prefix + stage + " — " + failure(error);
        }
    }

    private static String failure(Throwable error) {
        String status = "falha";
        StringBuilder details = new StringBuilder();
        Throwable cause = error;
        for (int depth = 0; cause != null && depth < 8; depth++) {
            if (cause instanceof SecurityException || cause instanceof IllegalAccessException) {
                status = "acesso negado";
            } else if (cause instanceof ClassNotFoundException || cause instanceof NoSuchMethodException) {
                if (!status.equals("acesso negado")) status = "API indisponível";
            }
            if (depth > 0) details.append(" → ");
            details.append(cause.getClass().getSimpleName());
            String message = cause.getMessage();
            if (message != null && !message.isEmpty() && !(cause instanceof InvocationTargetException)) {
                details.append(": ").append(message);
            }
            cause = cause.getCause();
        }
        return status + "\n" + details;
    }
}
