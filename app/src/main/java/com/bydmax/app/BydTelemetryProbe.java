package com.bydmax.app;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Locale;

/** Reads only the public getters described in BYD OpenAPI v1.0.5, section 6.2. */
final class BydTelemetryProbe {
    private static final String STATISTICS = "android.hardware.bydauto.statistic.BYDAutoStatisticDevice";
    private static final String COMMON = "android.permission.BYDAUTO_STATISTIC_COMMON";
    private static final String READ = "android.permission.BYDAUTO_STATISTIC_GET";

    private BydTelemetryProbe() {}

    static String[] missingRuntimePermissions(Context context) {
        ArrayList<String> missing = new ArrayList<>();
        for (String permission : new String[]{COMMON, READ}) {
            try {
                PermissionInfo info = context.getPackageManager().getPermissionInfo(permission, 0);
                if ((info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE)
                        == PermissionInfo.PROTECTION_DANGEROUS
                        && context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                    missing.add(permission);
                }
            } catch (PackageManager.NameNotFoundException ignored) {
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
        for (String permission : new String[]{COMMON, READ}) {
            report.append("\n").append(permission.substring("android.permission.".length()))
                    .append(": ").append(permissionStatus(context, permission));
        }
        report.append("\n\n");

        String stage = "Carregar BYDAutoStatisticDevice";
        Class<?> type;
        Object device;
        try {
            type = Class.forName(STATISTICS, false, loader);
            report.append(stage).append(": OK\n");

            stage = "Localizar getInstance(Context)";
            Method factory = type.getMethod("getInstance", Context.class);
            report.append(stage).append(": OK\n");

            stage = "Executar getInstance(Context)";
            device = factory.invoke(null, context);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            return report.append(stage).append(": ").append(failure(error)).toString();
        }
        report.append(stage).append(device == null ? ": retornou null" : ": OK");
        if (device == null) return report.toString();

        return report.append("\n\n")
                .append(sample(type, device, "Bateria de tração", "getElecPercentageValue", "%", 100))
                .append("\n").append(sample(type, device, "Combustível", "getFuelPercentageValue", "%", 100))
                .append("\n").append(sample(type, device, "Autonomia elétrica", "getElecDrivingRangeValue", " km", 511))
                .toString();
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
