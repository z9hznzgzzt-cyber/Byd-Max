package com.bydmax.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;
import org.json.JSONException;
import org.json.JSONObject;

final class HomeAssistantTelemetry {
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;

    private HomeAssistantTelemetry() {}

    static final class Request {
        final URI origin;
        final String token;
        final String battery;
        final String fuel;
        final String range;

        Request(String address, String token, String battery, String fuel, String range) {
            try {
                origin = URI.create(address.trim());
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("Informe um endereço HTTPS válido.");
            }
            String path = origin.getRawPath();
            if (!"https".equalsIgnoreCase(origin.getScheme()) || origin.getHost() == null
                    || origin.getRawUserInfo() != null || origin.getRawQuery() != null
                    || origin.getRawFragment() != null || (path != null && !path.isEmpty() && !path.equals("/"))) {
                throw new IllegalArgumentException("Use o endereço HTTPS do servidor sem caminho adicional.");
            }
            this.token = token.trim();
            if (this.token.isEmpty() || this.token.length() > 4096
                    || !this.token.matches("[A-Za-z0-9._-]+")) {
                throw new IllegalArgumentException("Informe um token de acesso válido.");
            }
            this.battery = entity(battery, true);
            this.fuel = entity(fuel, false);
            this.range = entity(range, false);
        }

        private static String entity(String input, boolean required) {
            String result = input.trim();
            if (!required && result.isEmpty()) return result;
            if (!result.matches("sensor\\.[a-z0-9_]{1,160}")) {
                throw new IllegalArgumentException("Use o ID do sensor no formato sensor.nome.");
            }
            return result;
        }
    }

    static final class Reading {
        final String value;
        final String detail;

        Reading(String value, String detail) {
            this.value = value;
            this.detail = detail;
        }

        static Reading unavailable(String detail) {
            return new Reading(null, detail);
        }
    }

    static final class Snapshot {
        final Reading battery;
        final Reading fuel;
        final Reading range;

        Snapshot(Reading battery, Reading fuel, Reading range) {
            this.battery = battery;
            this.fuel = fuel;
            this.range = range;
        }

        boolean hasReadings() {
            return battery.value != null || fuel.value != null || range.value != null;
        }

        String describe() {
            return "Bateria: " + battery.detail + "\nCombustível: " + fuel.detail
                    + "\nAutonomia elétrica: " + range.detail;
        }
    }

    static Snapshot read(Request request) {
        return new Snapshot(readEntity(request, request.battery, false),
                readEntity(request, request.fuel, false), readEntity(request, request.range, true));
    }

    private static Reading readEntity(Request request, String entity, boolean distance) {
        if (entity.isEmpty()) return Reading.unavailable("sensor não configurado");

        HttpsURLConnection connection = null;
        try {
            connection = (HttpsURLConnection) request.origin.resolve("/api/states/" + entity)
                    .toURL().openConnection();
            connection.setRequestMethod("GET");
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(4_000);
            connection.setReadTimeout(4_000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Authorization", "Bearer " + request.token);
            int status = connection.getResponseCode();
            if (status == 401 || status == 403) return Reading.unavailable("token recusado");
            if (status == 404) return Reading.unavailable("sensor não encontrado");
            if (status != 200) return Reading.unavailable("servidor respondeu HTTP " + status);

            try (InputStream body = connection.getInputStream()) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int count;
                while ((count = body.read(buffer)) != -1) {
                    if (output.size() + count > MAX_RESPONSE_BYTES) {
                        return Reading.unavailable("resposta acima do limite");
                    }
                    output.write(buffer, 0, count);
                }
                JSONObject json = new JSONObject(new String(output.toByteArray(), StandardCharsets.UTF_8));
                if (!entity.equals(json.optString("entity_id"))) {
                    return Reading.unavailable("servidor respondeu com outro sensor");
                }
                return decode(json, distance);
            }
        } catch (SSLException error) {
            return Reading.unavailable("conexão HTTPS não pôde ser validada");
        } catch (IOException error) {
            return Reading.unavailable("servidor inacessível");
        } catch (JSONException error) {
            return Reading.unavailable("resposta inválida");
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static Reading decode(JSONObject state, boolean distance) {
        double measurement = state.optDouble("state", Double.NaN);
        if (!Double.isFinite(measurement) || measurement < 0) {
            return Reading.unavailable("sem valor numérico disponível");
        }
        JSONObject attributes = state.optJSONObject("attributes");
        String unit = attributes == null ? "" : attributes.optString("unit_of_measurement");
        if (distance && "mi".equals(unit)) {
            measurement *= 1.609344;
        } else if (distance ? !"km".equals(unit) : !"%".equals(unit)) {
            return Reading.unavailable("unidade incompatível");
        }
        if (!Double.isFinite(measurement) || measurement > (distance ? 10_000 : 100)) {
            return Reading.unavailable("valor fora da faixa");
        }
        String value = String.format(Locale.getDefault(), "%.0f%s", measurement,
                distance ? " km" : "%");
        String updated = state.optString("last_updated");
        String detail = updated.isEmpty() ? value : value + " · atualizado em " + updated;
        return new Reading(value, detail);
    }
}
