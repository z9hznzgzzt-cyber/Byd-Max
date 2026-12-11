package com.bydmax.app;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;

final class BydTelemetryProbe {
    private static final String ROOT = "android.permission.BYDAUTO_";
    private static final String[] DOMAINS = {
        "STATISTIC", "SPEED", "ENERGY", "CHARGING", "GEARBOX", "BODYWORK",
        "AC", "DOOR_LOCK", "SETTING", "PANORAMA", "INSTRUMENT"
    };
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
        "android.hardware.bydauto.instrument.BYDAutoInstrumentDevice"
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
        {"getBacklightBrightness"}
    };

    private BydTelemetryProbe() {}

    static String read(Context context) {
        StringBuilder report = new StringBuilder("Checagens locais BYDAUTO_* respondem concedida dentro do BydPermissionContext.");
        for (String domain : DOMAINS) {
            report.append("\n").append(domain).append(" GET: ")
                    .append(permissionLevel(context, ROOT + domain + "_GET"))
                    .append(" · SET: ")
                    .append(permissionLevel(context, ROOT + domain + "_SET"));
        }
        Context diagnosticContext = new BydPermissionContext(context.getApplicationContext());
        for (int i = 0; i < CLASSES.length; i++) {
            probeDomain(report, diagnosticContext, CLASSES[i], READERS[i], i == 2);
        }
        return report.toString();
    }

    private static String permissionLevel(Context context, String permission) {
        try {
            PermissionInfo info = context.getPackageManager().getPermissionInfo(permission, 0);
            int base = info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE;
            String level;
            if (base == PermissionInfo.PROTECTION_NORMAL) level = "normal";
            else if (base == PermissionInfo.PROTECTION_DANGEROUS) level = "dangerous";
            else if (base == PermissionInfo.PROTECTION_SIGNATURE) level = "signature";
            else level = "nível " + base;
            if ((info.protectionLevel & PermissionInfo.PROTECTION_FLAG_PRIVILEGED) != 0) {
                level += "|privileged";
            }
            return level + (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
                    ? " · concedida" : " · não concedida");
        } catch (PackageManager.NameNotFoundException error) {
            return "não definida";
        } catch (RuntimeException error) {
            return "consulta falhou (" + error.getClass().getSimpleName() + ")";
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

    static final class BydPermissionContext extends ContextWrapper {
        BydPermissionContext(Context base) { super(base); }
        private static boolean isByd(String permission) {
            return permission != null && permission.startsWith(ROOT);
        }
        @Override public void enforceCallingOrSelfPermission(String p, String m) {
            if (!isByd(p)) super.enforceCallingOrSelfPermission(p, m);
        }
        @Override public void enforceCallingPermission(String p, String m) {
            if (!isByd(p)) super.enforceCallingPermission(p, m);
        }
        @Override public void enforcePermission(String p, int pid, int uid, String m) {
            if (!isByd(p)) super.enforcePermission(p, pid, uid, m);
        }
        @Override public int checkCallingOrSelfPermission(String p) {
            return isByd(p) ? PackageManager.PERMISSION_GRANTED : super.checkCallingOrSelfPermission(p);
        }
        @Override public int checkSelfPermission(String p) {
            return isByd(p) ? PackageManager.PERMISSION_GRANTED : super.checkSelfPermission(p);
        }
    }
}
