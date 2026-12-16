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

    String run(String command) throws Exception {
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
