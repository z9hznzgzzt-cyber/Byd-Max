package com.bydmax.app;

import dadb.AdbKeyPair;
import dadb.AdbShellResponse;
import dadb.Dadb;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.*;

final class LocalAdbClient implements AutoCloseable {
    private static final int LIMIT = 4000;
    private final Dadb device;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    static void validate(String host,int port) {
        if (port != 5555) throw new IllegalArgumentException("Porta inválida");
        if (!"127.0.0.1".equals(host)) throw new IllegalArgumentException("Somente loopback IPv4");
    }

    LocalAdbClient(String host,int port,File files) throws IOException {
        validate(host,port);
        File key = new File(files, "adb_lab_key");
        File pub = new File(files, "adb_lab_key.pub");
        if (!key.isFile() || !pub.isFile()) {
            clear(files);
            AdbKeyPair.generate(key, pub);
        }
        device = Dadb.create(host, port, AdbKeyPair.read(key, pub), LIMIT, LIMIT, false);
    }

    private LocalAdbClient(String host, int port, File files, boolean allowDynamicPort) throws IOException {
        if (allowDynamicPort) {
            com.bydmax.app.adb.AdbEndpointPolicy.validateLoopback(host, port);
        } else {
            validate(host, port);
        }
        File key = new File(files, "adb_lab_key");
        File pub = new File(files, "adb_lab_key.pub");
        if (!key.isFile() || !pub.isFile()) {
            clear(files);
            AdbKeyPair.generate(key, pub);
        }
        device = Dadb.create(host, port, AdbKeyPair.read(key, pub), LIMIT, LIMIT, false);
    }

    static LocalAdbClient openLocal(File files) throws IOException {
        int port = com.bydmax.app.adb.AdbBootstrapManager.resolvedPort();
        return new LocalAdbClient("127.0.0.1", port, files, true);
    }

    static void clear(File files) throws IOException {
        Files.deleteIfExists(new File(files, "adb_lab_key").toPath());
        Files.deleteIfExists(new File(files, "adb_lab_key.pub").toPath());
    }

    // Dadb connects lazily. Separate authentication from shell timeouts.
    void connect() throws Exception {
        timed(() -> device.supportsFeature("shell_v2"));
    }

    static boolean approved(String command) {
        if (command.matches("(cmd media_session|media) volume --stream (3|11|13) --set (0|[1-9][0-9]{0,2})")) {
            return Integer.parseInt(command.substring(command.lastIndexOf(' ') + 1)) <= 255;
        }
        String pkg="com.bydmax.app";
        if(command.equals("cmd notification allow_listener "+pkg+"/"+pkg+".MediaAccess") ||
                command.equals("settings put secure accessibility_enabled 1") ||
                command.equals("appops set "+pkg+" SYSTEM_ALERT_WINDOW allow") ||
                command.equals("pm grant "+pkg+" android.permission.WRITE_SECURE_SETTINGS") ||
                command.equals("settings get system screen_brightness"))return true;
        for(String key:new String[]{"enabled_notification_listeners","enabled_accessibility_services"}){
            if(command.equals("settings get secure "+key))return true;
            String prefix="settings put secure "+key+" ";
            if(command.startsWith(prefix) && command.substring(prefix.length()).matches("'[a-zA-Z0-9_.$/:]+'"))
                return true;
        }
        String prefix="settings put system screen_brightness ";
        if(!command.startsWith(prefix))return false;
        String number=command.substring(prefix.length());
        return number.matches("[1-9][0-9]{0,2}") && Integer.parseInt(number)<=255;
    }

    void stopLauncherApp(android.content.Context context, String packageName) throws Exception {
        if (!packageName.matches("[a-zA-Z][a-zA-Z0-9_]*(?:[.][a-zA-Z][a-zA-Z0-9_]*)+")
                || packageName.equals(context.getPackageName())
                || context.getPackageManager().getLaunchIntentForPackage(packageName) == null
                || (context.getPackageManager().getApplicationInfo(packageName, 0).flags
                    & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0)
            throw new IOException("Aplicativo não permitido");
        if (VehicleCommandController.shared.demo) throw new IOException("Simular");
        checked(timed(() -> device.shell("am force-stop " + packageName)));
    }

    String run(String command) throws Exception {
        if(!approved(command))throw new IOException("Operação ADB recusada");
        if(VehicleCommandController.shared.demo)throw new IOException("Simular");
        return checked(timed(() -> device.shell(command)));
    }

    private static String checked(AdbShellResponse response) throws IOException {
        if (response.getExitCode() != 0 || !response.getErrorOutput().trim().isEmpty())
            throw new IOException("Falha em settings");
        return response.getOutput().trim();
    }

    private <T> T timed(Callable<T> operation) throws Exception {
        Future<T> task = worker.submit(operation);
        try {
            return task.get(LIMIT, TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Exception) throw (Exception)e.getCause();
            throw e;
        } finally {
            task.cancel(true);
        }
    }

    @Override public void close() throws Exception {
        worker.shutdownNow();
        device.close();
    }
}
