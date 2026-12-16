package com.bydmax.app;

import java.io.File;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.regex.*;
import com.bydmax.app.AdbLabClient.Query;

final class AdbLabProbe {
    private static final Pattern SENSITIVE = Pattern.compile(
        "(?i)(?:serial(?:no|number)?|imei\\d?|vin|bssid|mac(?:[ _-]?address)?|\\bs/n\\b)"
        + "(?=[\\s:=.\\]\"_-])[^\\r\\n]*"
        + "|(?:[a-f0-9]{2}[:-]){5}[a-f0-9]{2}|(?:[a-f0-9]{4}\\.){2}[a-f0-9]{4}"
        + "|\\b[a-f0-9]{12}\\b|(?-i:\\b(?=[A-Z0-9]*\\d)[A-Z0-9]{15,17}\\b)|(?:\\d[ -]?){13,}\\d");
    private static final Pattern ID = Pattern.compile("uid=\\d+(?:\\([^)]*\\))?\\s+gid=\\d+(?:\\([^)]*\\))?");

    static String sanitize(String value) {
        return SENSITIVE.matcher(value).replaceAll("[oculto]");
    }

    private static final Pattern PRIVATE_KEY = Pattern.compile(
        "(?i)android_?id|token|password|passwd|secret|credential|account|ssid|address|"
        + "auth|cookie|passphrase|psk|pairing|serial|imei|bssid|mac|vin|"
        + "(?:^|_)(?:id|key|pin|uuid|name|user|url)(?:_|$)");
    private static final Pattern GLOBAL_KEY = Pattern.compile(
        "(?:screen_brightness(?:_mode)?|auto_brightness_adj|accelerometer_rotation|user_rotation|"
        + "adb_(?:enabled|wifi_enabled)|wifi_(?:on|scan_always_enabled|sleep_policy|watchdog_on)|"
        + "bluetooth_(?:on|disabled_profiles|a2dp_offload_disabled)|"
        + "volume_(?:music|ring|alarm|system|voice|notification|bluetooth_sco)|"
        + "audio_(?:safe_volume_state|safe_volume_enabled|mode|volume|mute|output_mode)|"
        + "byd_(?:[a-z0-9]+_)*(?:brightness|volume|rotation|mode|enabled|level|mute|state|switch|on))");
    private static final Pattern DISPLAY_LINE = Pattern.compile(
        "(?i)DisplayDeviceInfo|DisplayInfo|physical\\s*display|physicalId|localdisplaydevice|"
        + "mPhysical|DisplayDevice\\{|supportedModes|activeModeId|mDisplayId");

    private static boolean safeSetting(String line, boolean global) {
        int split = line.indexOf('=');
        if (split <= 0) return false;
        String key = line.substring(0, split);
        if (PRIVATE_KEY.matcher(key).find() && !key.equals("user_rotation")) return false;
        if (!global) return true;
        return GLOBAL_KEY.matcher(key).matches()
            && line.substring(split + 1).matches("-?[0-9]{1,10}(?:\\.[0-9]{1,6})?|true|false");
    }

    static String format(Query query, String raw) {
        int limit;
        switch (query) {
            case BYD: limit = 20; break;
            case DISPLAY: limit = 60; break;
            case CDR: case CAR: limit = 40; break;
            case SYSTEM: case GLOBAL: limit = 80; break;
            default: return sanitize(raw).trim();
        }
        StringBuilder result = new StringBuilder();
        int count = 0;
        for (String line : raw.split("\\r?\\n")) {
            line = line.trim();
            if (line.isEmpty()) continue;
            if (query == Query.DISPLAY && !DISPLAY_LINE.matcher(line).find()) continue;
            if ((query == Query.SYSTEM || query == Query.GLOBAL)
                    && !safeSetting(line, query == Query.GLOBAL)) continue;
            if (count++ > 0) result.append('\n');
            result.append(sanitize(line));
            if (count == limit) break;
        }
        return result.toString();
    }

    static String failure(Exception e, boolean handshake) {
        if (e instanceof ConnectException)
            return "PORTA_FECHADA • Revise o Passo 1 e a porta 5555.";
        if (handshake && (e instanceof SocketTimeoutException || e instanceof TimeoutException))
            return "AGUARDANDO_AUTORIZACAO • Aceite o pop-up na central e teste novamente.";
        return "ERRO • Não foi possível concluir a leitura (" + e.getClass().getSimpleName() + ").";
    }

    // Read the advertised port even when adbd refuses the socket. Never redirect the client.
    private static String localPort() throws InterruptedException {
        Process process = null;
        try {
            process = new ProcessBuilder("/system/bin/getprop", "service.adb.tcp.port").start();
            if (process.waitFor(1, java.util.concurrent.TimeUnit.SECONDS) && process.exitValue() == 0) {
                try (java.io.InputStream stream = process.getInputStream()) {
                    byte[] data = new byte[16];
                    int count = stream.read(data);
                    if (count > 0) {
                        String port = new String(data, 0, count, java.nio.charset.StandardCharsets.US_ASCII).trim();
                        if (port.matches("-?[0-9]{1,5}")) return port;
                    }
                }
            }
        } catch (java.io.IOException | SecurityException ignored) {
            // The firmware may restrict getprop to the authorized shell.
        } finally {
            if (process != null) process.destroy();
        }
        return "indisponível";
    }

    interface Brightness {
        int read() throws Exception;
        void write(int value) throws Exception;
        int recover(int original) throws Exception;
    }

    interface Delay { void waitMs(long millis) throws InterruptedException; }

    static String brightness(File files) {
        boolean handshake = false;
        try (AdbLabClient client = new AdbLabClient("127.0.0.1", files)) {
            handshake = true;
            client.connect();
            handshake = false;
            return client.testBrightness(files);
        } catch (Exception e) {
            return failure(e, handshake) + "\nBrilho • antes=— • durante=— • depois=—";
        }
    }

    static String checkBrightness(Brightness screen, Delay delay) {
        int before;
        try {
            before = screen.read();
            if (before < 0 || before > 255) throw new IllegalArgumentException();
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return "ERRO • Leitura inicial inválida. Nenhuma escrita (" + e.getClass().getSimpleName()
                + ").\nBrilho • antes=— • durante=— • depois=—";
        }

        int target = before <= 240 ? before + 10 : before - 10;
        Integer during = null, after = null;
        String error = null;
        boolean interrupted = false;
        try {
            screen.write(target);
            during = screen.read();
            if (during != target) error = "Alvo não confirmado";
            delay.waitMs(1500);
        } catch (Exception e) {
            interrupted = e instanceof InterruptedException;
            error = "Teste interrompido (" + e.getClass().getSimpleName() + ")";
        } finally {
            // Even a failed put may have reached the device. Restore before propagating cancellation.
            interrupted |= Thread.interrupted();
            try {
                screen.write(before);
                after = screen.read();
            } catch (Exception e) {
                interrupted |= e instanceof InterruptedException;
                error = "Falha na restauração (" + e.getClass().getSimpleName() + ")";
            }
            if (after == null || after != before) {
                interrupted |= Thread.interrupted();
                try {
                    after = screen.recover(before);
                } catch (Exception e) {
                    interrupted |= e instanceof InterruptedException;
                    after = null;
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
        String status = after == null || after != before
            ? "ERRO • Restauração não confirmada. Confira o brilho e ajuste para " + before + "."
            : error == null ? "CONFIRMADO • Valor do sistema restaurado" : "ERRO • " + error + ". Brilho restaurado.";
        return status + "\nBrilho • antes=" + before + " • alvo=" + target
            + " • durante=" + (during == null ? "—" : during) + " • depois=" + (after == null ? "—" : after);
    }

    static String run(File files, Consumer<String> progress) {
        StringBuilder report = new StringBuilder("ADB local • 127.0.0.1:5555 • somente leitura\n");
        boolean handshake = false;
        try (AdbLabClient client = new AdbLabClient("127.0.0.1", files)) {
            report.append("service.adb.tcp.port (app): ").append(localPort()).append('\n');
            handshake = true;
            client.connect();
            handshake = false;
            String status = "CONECTADO";
            for (Query q : Query.values()) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                progress.accept(status + " • " + q.command);
                String value = format(q, client.read(q));
                if (q == Query.ID) {
                    Matcher id = ID.matcher(value);
                    status += id.find() ? " • " + id.group() : " • uid/gid indisponíveis";
                }
                report.append("\n$ ").append(q.command).append('\n')
                      .append(value.isEmpty() ? "(sem saída)" : value).append('\n');
            }
            progress.accept(status);
            return status + "\n" + report;
        } catch (Exception e) {
            String error = failure(e, handshake);
            progress.accept(error);
            return error + "\n" + report;
        }
    }
}
