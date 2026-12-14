package com.bydmax.app;

import android.content.Context;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.*;

final class BydTelemetryProbe {
    static final String[] CLASSES = {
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
        "android.hardware.bydauto.audio.BYDAutoAudioDevice",
        "android.hardware.bydauto.pm2p5.BYDAutoPM2p5Device",
        "android.hardware.bydauto.radar.BYDAutoRadarDevice",
        "android.hardware.bydauto.safetybelt.BYDAutoSafetyBeltDevice",
        "android.hardware.bydauto.sensor.BYDAutoSensorDevice",
        "android.hardware.bydauto.multimedia.BYDAutoMultimediaDevice",
        "android.hardware.bydauto.power.BYDAutoPowerDevice",
        "android.hardware.bydauto.time.BYDAutoTimeDevice",
        "android.hardware.bydauto.seat.BYDAutoSeatDevice"
    };

    // Uma chamada Binder pode ignorar interrupção. Não acumular filas nem criar outro
    // trabalhador enquanto a central não devolver a chamada anterior.
    private static final ExecutorService WORKER = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new SynchronousQueue<>(), task -> {
                Thread thread = new Thread(task, "DiLink-read-only");
                thread.setDaemon(true);
                return thread;
            });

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
        Context app = context.getApplicationContext();
        StringBuffer report = new StringBuffer("Sondagem DiLink com as permissões do aplicativo");
        return bounded(report, () -> {
            synchronized(BydVehicleRepository.class){
            if(Thread.currentThread().isInterrupted())return;
            try {
                Class<?> ids = Class.forName("android.hardware.bydauto.BYDAutoFeatureIds", false, app.getClassLoader());
                report.append("\nGrupos BYDAutoFeatureIds: ").append(groups(ids));
            } catch (ClassNotFoundException | RuntimeException | LinkageError ignored) {
                report.append("\nGrupos BYDAutoFeatureIds indisponíveis");
            }
            for (String name : CLASSES) {
                if (Thread.currentThread().isInterrupted()) return;
                StringBuilder section = new StringBuilder();
                probeDomain(section, app, name, listMethods(name));
                report.append(section);
            }
            if (!Thread.currentThread().isInterrupted()) {
                StringBuilder camera = new StringBuilder();
                appendCameraMetadata(camera, app.getClassLoader());
                report.append(camera);
            }
            }
        }, 12000);
    }

    static String groups(Class<?> ids) {
        TreeSet<String> groups = new TreeSet<>();
        for (Class<?> group : ids.getDeclaredClasses()) groups.add(group.getSimpleName());
        return String.join(", ", groups);
    }

    static String bounded(StringBuffer report, Runnable scan, long timeoutMs) {
        Future<?> pending;
        try { pending = WORKER.submit(scan); }
        catch (RejectedExecutionException busy) { return report + "\nSondagem anterior ainda em andamento."; }
        try {
            pending.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            pending.cancel(true);
            report.append("\nTempo limite da sondagem. Relatório parcial.");
        } catch (InterruptedException cancelled) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            report.append("\nSondagem interrompida.");
        } catch (ExecutionException failure) {
            report.append("\nFalha na sondagem. Relatório parcial.");
        }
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
                                    boolean enumerateMethods) {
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
            scan(report, type, device);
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

    static void scan(StringBuilder out, Class<?> type, Object device) {
        switch (type.getSimpleName()) {
            case "BYDAutoTyreDevice":
                indexed(out, type, device, "getTyrePressureValue", 1, 4);
                indexed(out, type, device, "getTyreBatteryValue", 1, 4);
                break;
            case "BYDAutoBodyworkDevice":
                indexed(out, type, device, "getDoorState", 1, 6);
                indexed(out, type, device, "getWindowOpenPercent", 1, 4);
                indexed(out, type, device, "getWindowState", 1, 1);
                break;
            case "BYDAutoAcDevice":
                indexed(out, type, device, "getAcDefrostState", 1, 2);
                indexed(out, type, device, "getTemprature", 1, 4);
                break;
            case "BYDAutoSettingDevice":
                indexed(out, type, device, "getSeatHeatingState", 1, 2);
                indexed(out, type, device, "getSeatVentilatingState", 1, 2);
                break;
            case "BYDAutoLightDevice": indexed(out, type, device, "getLightAdbState", 0, 1); break;
            case "BYDAutoDoorLockDevice": indexed(out, type, device, "getDoorLockStatus", 1, 1); break;
        }
        Method[] methods = type.getMethods();
        Arrays.sort(methods, Comparator.comparing(Method::getName));
        int remaining = 192;
        for (Method method : methods) {
            if (Thread.currentThread().isInterrupted()) return;
            String name = method.getName();
            if (!name.startsWith("get") || method.getParameterCount() != 0 || method.isSynthetic()
                    || method.getReturnType() == void.class || sensitive(name)) continue;
            if (remaining-- == 0) { out.append("\nLimite de leituras atingido."); return; }
            sample(out, device, method, null);
        }
    }

    static boolean sensitive(String name) {
        switch (name) {
            case "getClass": case "getFeatureList": case "getAllStatus":
            case "getGetPermission": case "getSetPermission": return true;
            default:
                String key = name.toLowerCase(Locale.ROOT);
                return (name.contains("VIN") || key.endsWith("vin") || key.startsWith("getvin")) || key.contains("macaddr") || key.endsWith("mac")
                        || key.contains("location") || key.contains("latitude") || key.contains("longitude")
                        || key.contains("serial") || key.contains("imei") || key.contains("vehicleid");
        }
    }

    private static void indexed(StringBuilder out, Class<?> type, Object device, String name, int first, int last) {
        try {
            Method method = type.getMethod(name, int.class);
            for (int i = first; i <= last && !Thread.currentThread().isInterrupted(); i++)
                sample(out, device, method, i);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // Assinatura opcional.
        }
    }

    private static void sample(StringBuilder out, Object device, Method method, Integer index) {
        try {
            Object raw = index == null ? method.invoke(device) : method.invoke(device, index);
            String value = printable(raw);
            if (value != null) out.append("\n").append(method.getName()).append("(")
                    .append(index == null ? "" : index.toString()).append("): ").append(value);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // Uma leitura restrita não invalida as demais. Nunca registrar mensagens da HAL.
        }
    }

    static String printable(Object raw) {
        if (raw instanceof Boolean) return raw.toString();
        if (raw instanceof Number) {
            double n = ((Number) raw).doubleValue();
            if (!Double.isFinite(n) || VehicleCapabilities.absent(n)) return null;
            return raw instanceof Float || raw instanceof Double ? Double.toString(n)
                    : Long.toString(((Number) raw).longValue());
        }
        if (raw instanceof int[]) {
            int[] values = (int[]) raw;
            if (values.length == 0 || values.length > 16) return null;
            for (int value : values) if (VehicleCapabilities.absent(value)) return null;
            return Arrays.toString(values);
        }
        // Não serializar texto livre, objetos, endereços nem bytes de identificação.
        return null;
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
                + " (" + cause.getClass().getSimpleName() + ")";
    }
}
