package com.bydmax.app;

import dadb.AdbKeyPair;
import dadb.AdbShellResponse;
import dadb.Dadb;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.concurrent.*;

final class AdbLabClient implements AutoCloseable {
    enum Query {
        ID("id"), KERNEL("uname -a"), BUILD("getprop ro.build.fingerprint"),
        PORT("getprop service.adb.tcp.port"), USB("getprop persist.sys.usb.config"),
        STATE("getprop sys.usb.state"), SERVICES("dumpsys -l"),
        BYD("dumpsys activity services com.byd"), PACKAGES("pm list packages byd"),
        DISPLAY("dumpsys display"), CDR("dumpsys IBYDCDRService"),
        CAR("dumpsys byd_car_service"), SYSTEM("settings list system"), GLOBAL("settings list global");

        final String command;
        Query(String command) { this.command = command; }
    }

    private static final int LIMIT = 4000;
    private final Dadb device;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    AdbLabClient(String host, File files) throws IOException {
        if (!"127.0.0.1".equals(host)) throw new IllegalArgumentException("Somente loopback IPv4");
        File key = new File(files, "adb_lab_key");
        File pub = new File(files, "adb_lab_key.pub");
        if (!key.isFile() || !pub.isFile()) {
            clear(files);
            AdbKeyPair.generate(key, pub);
        }
        device = Dadb.create(host, 5555, AdbKeyPair.read(key, pub), LIMIT, LIMIT, false);
    }

    static void clear(File files) throws IOException {
        Files.deleteIfExists(new File(files, "adb_lab_key").toPath());
        Files.deleteIfExists(new File(files, "adb_lab_key.pub").toPath());
    }

    // Dadb connects lazily. Separate authentication from shell timeouts.
    void connect() throws Exception {
        timed(() -> device.supportsFeature("shell_v2"));
    }

    String read(Query query) throws Exception {
        AdbShellResponse response = timed(() -> device.shell(query.command));
        String output = response.getAllOutput();
        return response.getExitCode() == 0 ? output : "Saída " + response.getExitCode() + "\n" + output;
    }

    private static String checked(AdbShellResponse response) throws IOException {
        if (response.getExitCode() != 0 || !response.getErrorOutput().trim().isEmpty())
            throw new IOException("Falha em settings");
        return response.getOutput().trim();
    }

    private int getBrightness() throws Exception {
        String text = checked(timed(() -> device.shell("settings get system screen_brightness")));
        if (!text.matches("[0-9]{1,3}")) throw new IOException("Brilho inválido");
        int value = Integer.parseInt(text);
        if (value > 255) throw new IOException("Brilho fora da faixa");
        return value;
    }

    private void putBrightness(int value) throws Exception {
        if (value < 0 || value > 255) throw new IllegalArgumentException("Brilho fora da faixa");
        if (!checked(timed(() -> device.shell("settings put system screen_brightness " + value))).isEmpty())
            throw new IOException("Resposta inesperada");
    }

    String testBrightness(File files) {
        return AdbLabProbe.checkBrightness(new AdbLabProbe.Brightness() {
            public int read() throws Exception { return getBrightness(); }
            public void write(int value) throws Exception { putBrightness(value); }
            public int recover(int original) throws Exception {
                // A timed-out shell may still occupy the original worker.
                try (AdbLabClient retry = new AdbLabClient("127.0.0.1", files)) {
                    retry.connect();
                    retry.putBrightness(original);
                    return retry.getBrightness();
                }
            }
        }, Thread::sleep);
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
