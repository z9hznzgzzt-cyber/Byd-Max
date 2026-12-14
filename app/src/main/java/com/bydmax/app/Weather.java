package com.bydmax.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationManager;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

final class Weather {
    private static final long INTERVAL = 20 * 60_000L;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final SharedPreferences prefs;
    private final UnitManager units;

    Weather(Context context) {
        units = new UnitManager(context);
        prefs = context.getSharedPreferences("open_meteo", Context.MODE_PRIVATE);
    }

    static int icon(int code) {
        switch (code) {
            case 0: case 1: return R.drawable.rail_sun;
            case 2: case 3: return R.drawable.rail_cloud;
            case 45: case 48: return R.drawable.rail_fog;
            case 51: case 53: case 55: case 56: case 57:
            case 61: case 63: case 65: case 66: case 67:
            case 80: case 81: case 82: return R.drawable.rail_rain;
            case 71: case 73: case 75: case 77: case 85: case 86: return R.drawable.rail_snow;
            case 95: case 96: case 97: case 99: return R.drawable.rail_storm;
            default: return R.drawable.rail_neutral;
        }
    }

    int icon() { return icon(prefs.getInt("code",-1)); }
    String degrees() { return prefs.contains("temp") ? units.fahrenheit()?units.temperature(prefs.getInt("temp",0)):prefs.getInt("temp",0) + "°" : "--°"; }

    void cache(double temp, int code) {
        if (!Double.isFinite(temp) || temp < -100 || temp > 80) return;
        prefs.edit().putInt("temp",(int)Math.round(temp)).putInt("code",code).apply();
    }

    static boolean valid(Location fix, long nowNanos) {
        if (fix == null || fix.getElapsedRealtimeNanos() <= 0) return false;
        long elapsed = nowNanos - fix.getElapsedRealtimeNanos();
        return elapsed >= 0 && elapsed <= 3_600_000_000_000L
                && Math.abs(fix.getLatitude()) <= 90 && Math.abs(fix.getLongitude()) <= 180
                && (!fix.hasAccuracy() || fix.getAccuracy() <= 5000);
    }

    // Inclusive entre recriações da Activity. Falhas não apagam a última leitura.
    boolean reserve(Location fix, long now) {
        synchronized (Weather.class) {
            long last = prefs.getLong("attempt", -1);
            if (last >= 0 && now >= last && now-last < INTERVAL) {
                float[] result = new float[1];
                Location.distanceBetween(prefs.getFloat("lat",0), prefs.getFloat("lon",0),
                        fix.getLatitude(),fix.getLongitude(),result);
                if (result[0] <= 5000) return false;
            }
            prefs.edit().putLong("attempt",now).putFloat("lat",(float)fix.getLatitude())
                    .putFloat("lon",(float)fix.getLongitude()).apply();
            return true;
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    static Location latest(LocationManager manager) {
        if (manager == null) return null;
        Location latest = null;
        for (String name : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER}) {
            try {
                Location candidate = manager.getLastKnownLocation(name);
                if (valid(candidate, SystemClock.elapsedRealtimeNanos()) && (latest == null ||
                        candidate.getElapsedRealtimeNanos() > latest.getElapsedRealtimeNanos())) latest = candidate;
            } catch (RuntimeException restricted) { /* Permissão ausente ou provedor indisponível no firmware. */ }
        }
        return latest;
    }

    void update(Location fix, Runnable finished) {
        if (!valid(fix,SystemClock.elapsedRealtimeNanos()) || !reserve(fix,System.currentTimeMillis())) return;
        String address = String.format(Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&current=temperature_2m,weather_code",
                fix.getLatitude(),fix.getLongitude());
        IO.execute(() -> {
            HttpsURLConnection request = null;
            try {
                request = (HttpsURLConnection)new URL(address).openConnection();
                request.setConnectTimeout(5000);
                request.setReadTimeout(6000);
                request.setInstanceFollowRedirects(false);
                if (request.getResponseCode() != 200) return;
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                        request.getInputStream(), StandardCharsets.UTF_8))) {
                    StringBuilder body = new StringBuilder();
                    String line;
                    while ((line=reader.readLine()) != null) body.append(line);
                    JSONObject current = new JSONObject(body.toString()).getJSONObject("current");
                    cache(current.getDouble("temperature_2m"), current.getInt("weather_code"));
                }
            } catch (java.io.IOException | org.json.JSONException | RuntimeException unavailable) {
                // Preservar o cache offline sem registrar coordenadas.
            } finally {
                if (request != null) request.disconnect();
                finished.run();
            }
        });
    }
}
