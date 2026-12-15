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
        + "|\\b[a-f0-9]{12}\\b|[a-z0-9]{15,}|(?:\\d[ -]?){14,16}\\d");
    private static final Pattern ID = Pattern.compile("uid=\\d+(?:\\([^)]*\\))?\\s+gid=\\d+(?:\\([^)]*\\))?");

    static String sanitize(String value) {
        return SENSITIVE.matcher(value).replaceAll("[oculto]");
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
                String value = sanitize(client.read(q)).trim();
                if (q == Query.ID) {
                    Matcher id = ID.matcher(value);
                    status += id.find() ? " • " + id.group() : " • uid/gid indisponíveis";
                }
                if (q == Query.BYD) {
                    String[] lines = value.split("\\r?\\n", 21);
                    if (lines.length > 20) {
                        lines[20] = "… (primeiras 20 linhas)";
                        value = String.join("\n", lines);
                    }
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
