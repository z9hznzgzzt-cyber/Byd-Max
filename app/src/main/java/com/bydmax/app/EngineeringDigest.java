package com.bydmax.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;
import org.json.JSONException;
import org.json.JSONObject;

final class EngineeringDigest {
    private static final int TOTAL_BUDGET_BYTES = 14800;
    private static final int MAX_ZIP_READ_CHARS = 512 * 1024;
    private static final java.util.ArrayDeque<String> recent = new java.util.ArrayDeque<>();

    static void record(String line) {
        long now = System.currentTimeMillis();
        synchronized (EngineeringDigest.class) {
            if (recent.size() == 40) recent.removeLast();
            recent.addFirst(now + " " + line);
        }
        EngineeringService service = EngineeringService.live();
        if (service != null && service.data != null) service.data.info("comando." + now, line);
    }

    /** Compacta por seção preservando fins de linha e mantendo JSON de callbacks 100% válido. */
    static String compact(String... parts) {
        if (parts == null || parts.length == 0) return "";
        int sectionBudget = Math.max(256, TOTAL_BUDGET_BYTES / parts.length);
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            out.append(compactSection(part == null ? "" : part, sectionBudget)).append('\n');
        }
        return out.toString();
    }

    private static String compactSection(String section, int budgetBytes) {
        if (section.isEmpty()) return "";
        String[] lines = section.split("\n", -1);
        StringBuilder out = new StringBuilder();
        int usedBytes = 0;
        boolean truncated = false;

        // Reserva espaço se houver linha JSON de callbacks para garantir que nunca seja truncada.
        String jsonLine = null;
        int jsonIndex = -1;
        for (int i = lines.length - 1; i >= 0; i--) {
            String trimmed = lines[i].trim();
            if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
                jsonLine = trimmed;
                jsonIndex = i;
                break;
            }
        }
        String fittedJson = null;
        int reservedForJson = 0;
        if (jsonLine != null) {
            fittedJson = fitValidJson(jsonLine, Math.max(256, budgetBytes / 2));
            reservedForJson = utf8Bytes(fittedJson) + 1;
        }
        int textBudget = Math.max(0, budgetBytes - reservedForJson);

        for (int i = 0; i < lines.length; i++) {
            if (i == jsonIndex) continue;
            String line = lines[i];
            int lineBytes = utf8Bytes(line) + (out.length() > 0 ? 1 : 0);
            if (usedBytes + lineBytes <= textBudget) {
                if (out.length() > 0) {
                    out.append('\n');
                    usedBytes++;
                }
                out.append(line);
                usedBytes += utf8Bytes(line);
            } else {
                truncated = true;
                break;
            }
        }
        if (truncated) {
            String marker = "... (truncado)";
            int markerBytes = utf8Bytes(marker) + (out.length() > 0 ? 1 : 0);
            if (usedBytes + markerBytes <= textBudget) {
                if (out.length() > 0) out.append('\n');
                out.append(marker);
            }
        }
        if (fittedJson != null) {
            if (out.length() > 0) out.append('\n');
            out.append(fittedJson);
        }
        return out.toString();
    }

    private static String fitValidJson(String rawJson, int maxBytes) {
        if (utf8Bytes(rawJson) <= maxBytes) {
            try {
                new JSONObject(rawJson);
                return rawJson;
            } catch (JSONException ignored) {
                return "{}";
            }
        }
        try {
            JSONObject full = new JSONObject(rawJson);
            String[] droppable = {
                    "recebidosPorSinal", "paresPorSinal", "foco", "teclas",
                    "exclusivosOnDataChanged", "exclusivosOnDataEventChanged"
            };
            for (String key : droppable) {
                if (full.has(key)) {
                    full.remove(key);
                    full.put(key + "Omitido", true);
                    String candidate = full.toString();
                    if (utf8Bytes(candidate) <= maxBytes) return candidate;
                }
            }
            JSONObject minimal = new JSONObject();
            String[] core = {
                    "recebidosOnDataChanged", "recebidosOnDataEventChanged",
                    "descartadosFilaCheia", "descartadosSemId",
                    "descartadosErroSdk", "descartadosExcecao", "picoOcupacaoFila"
            };
            for (String key : core) {
                if (full.has(key)) minimal.put(key, full.get(key));
            }
            minimal.put("compactado", true);
            String result = minimal.toString();
            return utf8Bytes(result) <= maxBytes ? result : "{\"compactado\":true}";
        } catch (JSONException ignored) {
            return "{}";
        }
    }

    private static int utf8Bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8).length;
    }

    private static String read(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) return "";
        try (Reader in = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int total = 0;
            int count;
            while ((count = in.read(buf)) >= 0 && total < MAX_ZIP_READ_CHARS) {
                int take = Math.min(count, MAX_ZIP_READ_CHARS - total);
                sb.append(buf, 0, take);
                total += take;
            }
            return sb.toString();
        }
    }

    static void save(android.content.Context context, File file) throws IOException {
        String snapshot = VehicleCapabilities.detect(context, new BydVehicleRepository(context)).snapshot();
        String history;
        synchronized (EngineeringDigest.class) {
            history = String.join("\n", recent);
        }
        try (ZipFile zip = new ZipFile(file)) {
            String text = compact(
                    file.getName() + "\n" + read(zip, "resumo.txt"),
                    "Hardware\n" + snapshot,
                    "Comandos recentes do processo\n" + history,
                    "Deltas\n" + read(zip, "comparacoes.txt"),
                    "Falhas\n" + read(zip, "falhas.csv")
            );
            android.util.AtomicFile out = new android.util.AtomicFile(new File(file.getParentFile(), "resumo-ia.txt"));
            FileOutputStream stream = out.startWrite();
            try {
                stream.write(text.getBytes(StandardCharsets.UTF_8));
                out.finishWrite(stream);
            } catch (IOException e) {
                out.failWrite(stream);
                throw e;
            }
        }
    }
}
