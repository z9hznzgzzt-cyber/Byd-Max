package com.bydmax.app;

import android.Manifest;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Modo Valet com PIN local (SHA-256 + salt), limites configuráveis e registro de sessões no SQLite v5. */
final class ValetManager {
    private static final String PREFS = "bydmax_valet";
    private static final String KEY_SALT = "pin_salt";
    private static final String KEY_HASH = "pin_hash";
    private static final String KEY_ACTIVE = "valet_active";
    private static final String KEY_SESSION_ID = "active_session_id";
    private static final String KEY_SAFE_RADIUS_KM = "safe_zone_radius_km";
    private static final String KEY_SPEED_LIMIT_KMH = "speed_limit_kmh";
    private static final String KEY_ANCHOR_LAT = "anchor_lat";
    private static final String KEY_ANCHOR_LNG = "anchor_lng";

    static final int MIN_SAFE_RADIUS_KM = 1;
    static final int MAX_SAFE_RADIUS_KM = 10;
    static final int DEFAULT_SAFE_RADIUS_KM = 3;
    static final int SMALL_RADIUS_WARNING_KM = 2;
    static final int LARGE_RADIUS_WARNING_KM = 8;

    static final int MIN_SPEED_LIMIT_KMH = 40;
    static final int MAX_SPEED_LIMIT_KMH = 80;
    static final int DEFAULT_SPEED_LIMIT_KMH = 60;

    static final float MAX_LOCATION_ACCURACY_METERS = 50.0f;
    static final long MAX_LAST_KNOWN_AGE_MS = 60_000L;
    static final long MAX_FUTURE_CLOCK_SKEW_MS = 5_000L;

    enum LocationPrerequisite {
        READY,
        MISSING_PERMISSION,
        GPS_DISABLED
    }

    enum RadiusAlert {
        TOO_SMALL,
        BALANCED,
        TOO_LARGE
    }

    static final class SessionSummary {
        final long id;
        final long startedAt;
        final long endedAt;
        final double maxSpeedKmh;
        final Double startOdoKm;
        final Double endOdoKm;
        final boolean leftSafeZone;
        final int safeRadiusKm;
        final int speedLimitKmh;
        final int speedExceedCount;
        final double maxSpeedExcessKmh;

        SessionSummary(long id, long startedAt, long endedAt, double maxSpeedKmh,
                       Double startOdoKm, Double endOdoKm, boolean leftSafeZone) {
            this(id, startedAt, endedAt, maxSpeedKmh, startOdoKm, endOdoKm, leftSafeZone,
                    DEFAULT_SAFE_RADIUS_KM, DEFAULT_SPEED_LIMIT_KMH, 0, 0.0);
        }

        SessionSummary(long id, long startedAt, long endedAt, double maxSpeedKmh,
                       Double startOdoKm, Double endOdoKm, boolean leftSafeZone,
                       int safeRadiusKm, int speedLimitKmh, int speedExceedCount, double maxSpeedExcessKmh) {
            this.id = id;
            this.startedAt = startedAt;
            this.endedAt = endedAt;
            this.maxSpeedKmh = maxSpeedKmh;
            this.startOdoKm = startOdoKm;
            this.endOdoKm = endOdoKm;
            this.leftSafeZone = leftSafeZone;
            this.safeRadiusKm = clampSafeRadiusKm(safeRadiusKm);
            this.speedLimitKmh = clampSpeedLimitKmh(speedLimitKmh);
            this.speedExceedCount = Math.max(0, speedExceedCount);
            this.maxSpeedExcessKmh = Double.isFinite(maxSpeedExcessKmh) && maxSpeedExcessKmh > 0
                    ? maxSpeedExcessKmh : 0.0;
        }

        long durationMs() {
            return Math.max(0L, endedAt - startedAt);
        }

        Double distanceKm() {
            if (startOdoKm == null || endOdoKm == null) return null;
            double delta = endOdoKm - startOdoKm;
            return Double.isFinite(delta) && delta >= 0 ? delta : null;
        }

        String format() {
            long sec = durationMs() / 1000L;
            long min = sec / 60L;
            long remSec = sec % 60L;
            Double dist = distanceKm();
            String distText = dist == null ? "indisponível"
                    : String.format(Locale.ROOT, "%.1f km", dist);
            String exceedText = speedExceedCount == 0
                    ? "0"
                    : String.format(Locale.ROOT, "%d (pico +%.0f km/h)", speedExceedCount, maxSpeedExcessKmh);
            return String.format(Locale.ROOT,
                    "Duração: %d min %02d s\nVelocidade máxima HAL: %.0f km/h (limite: %d km/h)\n"
                            + "Excedentes de velocidade: %s\nRaio da zona segura: %d km\n"
                            + "Distância (odômetro): %s\nSaiu de zona segura: %s",
                    min, remSec, maxSpeedKmh, speedLimitKmh, exceedText, safeRadiusKm,
                    distText, leftSafeZone ? "Sim" : "Não");
        }
    }

    private static volatile ValetManager sharedInstance;

    static ValetManager shared(Context context) {
        if (sharedInstance == null) {
            synchronized (ValetManager.class) {
                if (sharedInstance == null) {
                    Context app = context.getApplicationContext();
                    sharedInstance = new ValetManager(app, new BydMaxDatabase(app));
                }
            }
        }
        return sharedInstance;
    }

    static synchronized void resetShared() {
        sharedInstance = null;
    }

    private final SharedPreferences prefs;
    private final BydMaxDatabase database;
    private boolean currentlyExceedingSpeed;

    ValetManager(Context context, BydMaxDatabase database) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.database = database;
    }

    static boolean validPin(String pin) {
        return pin != null && pin.matches("\\d{4,6}");
    }

    static LocationPrerequisite checkLocationPrerequisite(Context context) {
        if (context == null) return LocationPrerequisite.MISSING_PERMISSION;
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return LocationPrerequisite.MISSING_PERMISSION;
        }
        LocationManager lm = context.getSystemService(LocationManager.class);
        if (lm == null) return LocationPrerequisite.GPS_DISABLED;
        boolean providerEnabled = lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        boolean locationEnabled = Build.VERSION.SDK_INT < Build.VERSION_CODES.P || lm.isLocationEnabled();
        return (providerEnabled && locationEnabled)
                ? LocationPrerequisite.READY
                : LocationPrerequisite.GPS_DISABLED;
    }

    static boolean isValidFix(Location location) {
        if (location == null) return false;
        double lat = location.getLatitude();
        double lng = location.getLongitude();
        if (!Double.isFinite(lat) || !Double.isFinite(lng)) return false;
        if (!location.hasAccuracy()) return false;
        float acc = location.getAccuracy();
        return Float.isFinite(acc) && acc >= 0f && acc <= MAX_LOCATION_ACCURACY_METERS;
    }

    static boolean isValidAnchorLocation(Location location, long nowMs) {
        if (!isValidFix(location)) return false;
        long timeMs = location.getTime();
        if (timeMs <= 0L) return false;
        if (timeMs > nowMs) {
            return (timeMs - nowMs) <= MAX_FUTURE_CLOCK_SKEW_MS;
        }
        return (nowMs - timeMs) <= MAX_LAST_KNOWN_AGE_MS;
    }

    boolean hasAnchor() {
        return prefs.getString(KEY_ANCHOR_LAT, null) != null
                && prefs.getString(KEY_ANCHOR_LNG, null) != null;
    }

    static int clampSafeRadiusKm(int km) {
        return Math.max(MIN_SAFE_RADIUS_KM, Math.min(MAX_SAFE_RADIUS_KM, km));
    }

    static RadiusAlert radiusAlert(int radiusKm) {
        int clamped = clampSafeRadiusKm(radiusKm);
        if (clamped <= SMALL_RADIUS_WARNING_KM) return RadiusAlert.TOO_SMALL;
        if (clamped >= LARGE_RADIUS_WARNING_KM) return RadiusAlert.TOO_LARGE;
        return RadiusAlert.BALANCED;
    }

    static String radiusAlertMessage(int radiusKm) {
        RadiusAlert alert = radiusAlert(radiusKm);
        if (alert == RadiusAlert.TOO_SMALL) {
            return "Atenção: raio muito pequeno (≤ 2 km) tem risco de oscilação de GPS.";
        }
        if (alert == RadiusAlert.TOO_LARGE) {
            return "Atenção: raio muito grande (≥ 8 km) cobre uma área ampla.";
        }
        return "Raio equilibrado para monitoramento da Safe Zone.";
    }

    static int clampSpeedLimitKmh(int kmh) {
        return Math.max(MIN_SPEED_LIMIT_KMH, Math.min(MAX_SPEED_LIMIT_KMH, kmh));
    }

    static boolean isRecommendedSpeedLimit(int kmh) {
        return clampSpeedLimitKmh(kmh) == DEFAULT_SPEED_LIMIT_KMH;
    }

    static String speedLimitLabel(int kmh) {
        int clamped = clampSpeedLimitKmh(kmh);
        return isRecommendedSpeedLimit(clamped)
                ? clamped + " km/h (recomendado)"
                : clamped + " km/h";
    }

    int getSafeZoneRadiusKm() {
        return clampSafeRadiusKm(prefs.getInt(KEY_SAFE_RADIUS_KM, DEFAULT_SAFE_RADIUS_KM));
    }

    synchronized void setSafeZoneRadiusKm(int km) {
        prefs.edit().putInt(KEY_SAFE_RADIUS_KM, clampSafeRadiusKm(km)).apply();
    }

    int getSpeedLimitKmh() {
        return clampSpeedLimitKmh(prefs.getInt(KEY_SPEED_LIMIT_KMH, DEFAULT_SPEED_LIMIT_KMH));
    }

    synchronized void setSpeedLimitKmh(int kmh) {
        prefs.edit().putInt(KEY_SPEED_LIMIT_KMH, clampSpeedLimitKmh(kmh)).apply();
    }

    boolean hasPin() {
        return !prefs.getString(KEY_HASH, "").isEmpty() && !prefs.getString(KEY_SALT, "").isEmpty();
    }

    synchronized boolean setPin(String pin) {
        if (!validPin(pin)) return false;
        byte[] saltBytes = new byte[16];
        new SecureRandom().nextBytes(saltBytes);
        String saltHex = toHex(saltBytes);
        String hashHex = hashPin(saltHex, pin);
        prefs.edit().putString(KEY_SALT, saltHex).putString(KEY_HASH, hashHex).apply();
        return true;
    }

    synchronized boolean verifyPin(String pin) {
        if (!validPin(pin) || !hasPin()) return false;
        String saltHex = prefs.getString(KEY_SALT, "");
        String expectedHex = prefs.getString(KEY_HASH, "");
        String candidateHex = hashPin(saltHex, pin);
        return MessageDigest.isEqual(
                expectedHex.getBytes(StandardCharsets.UTF_8),
                candidateHex.getBytes(StandardCharsets.UTF_8));
    }

    boolean isActive() {
        return prefs.getBoolean(KEY_ACTIVE, false);
    }

    synchronized long activate(long nowMs, Double currentOdoKm) {
        return activate(nowMs, currentOdoKm, null, null);
    }

    synchronized long activateWithLocation(long nowMs, Double currentOdoKm, Location lastKnown) {
        if (isValidAnchorLocation(lastKnown, nowMs)) {
            return activate(nowMs, currentOdoKm, lastKnown.getLatitude(), lastKnown.getLongitude());
        }
        return activate(nowMs, currentOdoKm, null, null);
    }

    synchronized long activate(long nowMs, Double currentOdoKm, Double anchorLat, Double anchorLng) {
        if (!hasPin()) throw new IllegalStateException("Configure um PIN antes de ativar o Modo Valet");
        if (isActive()) return prefs.getLong(KEY_SESSION_ID, -1L);
        int radiusKm = getSafeZoneRadiusKm();
        int speedLimit = getSpeedLimitKmh();
        ContentValues cv = new ContentValues();
        cv.put("started_at", nowMs);
        cv.put("max_speed_kmh", 0.0);
        if (currentOdoKm != null && Double.isFinite(currentOdoKm) && currentOdoKm >= 0) {
            cv.put("start_odo_km", currentOdoKm);
            cv.put("end_odo_km", currentOdoKm);
        }
        cv.put("left_safe_zone", 0);
        cv.put("safe_radius_km", radiusKm);
        cv.put("speed_limit_kmh", speedLimit);
        cv.put("speed_exceed_count", 0);
        cv.put("max_speed_excess_kmh", 0.0);
        long id = database.getWritableDatabase().insertOrThrow("valet_sessions", null, cv);
        currentlyExceedingSpeed = false;
        SharedPreferences.Editor editor = prefs.edit()
                .putBoolean(KEY_ACTIVE, true)
                .putLong(KEY_SESSION_ID, id);
        if (anchorLat != null && anchorLng != null
                && Double.isFinite(anchorLat) && Double.isFinite(anchorLng)) {
            editor.putString(KEY_ANCHOR_LAT, Double.toString(anchorLat))
                    .putString(KEY_ANCHOR_LNG, Double.toString(anchorLng));
        } else {
            editor.remove(KEY_ANCHOR_LAT).remove(KEY_ANCHOR_LNG);
        }
        editor.apply();
        return id;
    }

    synchronized void recordTelemetry(Double speedKmh, Double odoKm) {
        if (!isActive()) return;
        long id = prefs.getLong(KEY_SESSION_ID, -1L);
        if (id <= 0) return;
        SQLiteDatabase db = database.getWritableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT max_speed_kmh, start_odo_km, end_odo_km, speed_limit_kmh, "
                        + "speed_exceed_count, max_speed_excess_kmh FROM valet_sessions WHERE id = ?",
                new String[]{Long.toString(id)})) {
            if (!c.moveToFirst()) return;
            double maxSpeed = c.getDouble(0);
            Double startOdo = c.isNull(1) ? null : c.getDouble(1);
            Double endOdo = c.isNull(2) ? null : c.getDouble(2);
            int speedLimit = clampSpeedLimitKmh(c.getInt(3));
            int exceedCount = c.getInt(4);
            double maxExcess = c.getDouble(5);
            boolean changed = false;
            ContentValues cv = new ContentValues();
            if (speedKmh != null && Double.isFinite(speedKmh) && speedKmh >= 0) {
                if (speedKmh > maxSpeed) {
                    cv.put("max_speed_kmh", speedKmh);
                    changed = true;
                }
                if (speedKmh > speedLimit) {
                    double excess = speedKmh - speedLimit;
                    if (!currentlyExceedingSpeed) {
                        currentlyExceedingSpeed = true;
                        cv.put("speed_exceed_count", exceedCount + 1);
                        changed = true;
                    }
                    if (excess > maxExcess) {
                        cv.put("max_speed_excess_kmh", excess);
                        changed = true;
                    }
                } else {
                    currentlyExceedingSpeed = false;
                }
            }
            if (odoKm != null && Double.isFinite(odoKm) && odoKm >= 0) {
                if (startOdo == null) {
                    cv.put("start_odo_km", odoKm);
                    changed = true;
                }
                if (endOdo == null || odoKm > endOdo) {
                    cv.put("end_odo_km", odoKm);
                    changed = true;
                }
            }
            if (changed) {
                db.update("valet_sessions", cv, "id = ?", new String[]{Long.toString(id)});
            }
        }
    }

    synchronized boolean recordLocation(Location location, List<AutomationStore.SafeZone> activeZones) {
        if (!isActive() || !isValidFix(location)) return false;
        recordLocation(location.getLatitude(), location.getLongitude(), activeZones);
        return true;
    }

    synchronized void recordLocation(double lat, double lng, List<AutomationStore.SafeZone> activeZones) {
        if (!isActive() || !Double.isFinite(lat) || !Double.isFinite(lng)) return;
        long id = prefs.getLong(KEY_SESSION_ID, -1L);
        if (id <= 0) return;

        if (activeZones != null && !activeZones.isEmpty()) {
            boolean insideAny = false;
            boolean hasEnabledZone = false;
            for (AutomationStore.SafeZone z : activeZones) {
                if (!z.enabled) continue;
                hasEnabledZone = true;
                double dist = LocalAutomationEngine.distanceMeters(lat, lng, z.lat, z.lng);
                if (dist <= z.radiusM + LocalAutomationEngine.hysteresisMeters(z.radiusM)) {
                    insideAny = true;
                    break;
                }
            }
            if (hasEnabledZone && !insideAny) {
                markLeftSafeZone(id);
            }
            return;
        }

        // Sem safe_zones manuais: usa ponto de ancoragem da sessão com o raio configurado (1–10 km).
        String anchorLatStr = prefs.getString(KEY_ANCHOR_LAT, null);
        String anchorLngStr = prefs.getString(KEY_ANCHOR_LNG, null);
        if (anchorLatStr == null || anchorLngStr == null) {
            prefs.edit()
                    .putString(KEY_ANCHOR_LAT, Double.toString(lat))
                    .putString(KEY_ANCHOR_LNG, Double.toString(lng))
                    .apply();
            return;
        }
        try {
            double anchorLat = Double.parseDouble(anchorLatStr);
            double anchorLng = Double.parseDouble(anchorLngStr);
            double radiusM = getSafeZoneRadiusKm() * 1000.0;
            double dist = LocalAutomationEngine.distanceMeters(lat, lng, anchorLat, anchorLng);
            if (dist > radiusM + LocalAutomationEngine.hysteresisMeters(radiusM)) {
                markLeftSafeZone(id);
            }
        } catch (NumberFormatException ignored) {
            // Âncora inválida ignorada.
        }
    }

    private void markLeftSafeZone(long sessionId) {
        ContentValues cv = new ContentValues();
        cv.put("left_safe_zone", 1);
        database.getWritableDatabase().update("valet_sessions", cv, "id = ?",
                new String[]{Long.toString(sessionId)});
    }

    synchronized SessionSummary deactivate(String pin, long nowMs, Double currentOdoKm) {
        if (!isActive() || !verifyPin(pin)) return null;
        long id = prefs.getLong(KEY_SESSION_ID, -1L);
        if (currentOdoKm != null) recordTelemetry(null, currentOdoKm);
        SQLiteDatabase db = database.getWritableDatabase();
        ContentValues endValues = new ContentValues();
        endValues.put("ended_at", nowMs);
        db.update("valet_sessions", endValues, "id = ?", new String[]{Long.toString(id)});
        SessionSummary summary = readSession(db, id, nowMs);
        currentlyExceedingSpeed = false;
        prefs.edit()
                .putBoolean(KEY_ACTIVE, false)
                .remove(KEY_SESSION_ID)
                .remove(KEY_ANCHOR_LAT)
                .remove(KEY_ANCHOR_LNG)
                .apply();
        return summary;
    }

    synchronized List<SessionSummary> listSessions(int limit) {
        List<SessionSummary> out = new ArrayList<>();
        try (Cursor c = database.getReadableDatabase().rawQuery(
                "SELECT id,started_at,ended_at,max_speed_kmh,start_odo_km,end_odo_km,left_safe_zone,"
                        + "safe_radius_km,speed_limit_kmh,speed_exceed_count,max_speed_excess_kmh "
                        + "FROM valet_sessions ORDER BY started_at DESC, id DESC LIMIT ?",
                new String[]{Integer.toString(Math.max(1, limit))})) {
            while (c.moveToNext()) {
                long ended = c.isNull(2) ? c.getLong(1) : c.getLong(2);
                Double startOdo = c.isNull(4) ? null : c.getDouble(4);
                Double endOdo = c.isNull(5) ? null : c.getDouble(5);
                out.add(new SessionSummary(c.getLong(0), c.getLong(1), ended,
                        c.getDouble(3), startOdo, endOdo, c.getInt(6) != 0,
                        c.getInt(7), c.getInt(8), c.getInt(9), c.getDouble(10)));
            }
        }
        return out;
    }

    private static SessionSummary readSession(SQLiteDatabase db, long id, long fallbackEndMs) {
        try (Cursor c = db.rawQuery(
                "SELECT id,started_at,ended_at,max_speed_kmh,start_odo_km,end_odo_km,left_safe_zone,"
                        + "safe_radius_km,speed_limit_kmh,speed_exceed_count,max_speed_excess_kmh "
                        + "FROM valet_sessions WHERE id = ?", new String[]{Long.toString(id)})) {
            if (c.moveToFirst()) {
                long ended = c.isNull(2) ? fallbackEndMs : c.getLong(2);
                Double startOdo = c.isNull(4) ? null : c.getDouble(4);
                Double endOdo = c.isNull(5) ? null : c.getDouble(5);
                return new SessionSummary(c.getLong(0), c.getLong(1), ended,
                        c.getDouble(3), startOdo, endOdo, c.getInt(6) != 0,
                        c.getInt(7), c.getInt(8), c.getInt(9), c.getDouble(10));
            }
        }
        return new SessionSummary(id, fallbackEndMs, fallbackEndMs, 0.0, null, null, false);
    }

    static String hashPin(String saltHex, String pin) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((saltHex + ":" + pin).getBytes(StandardCharsets.UTF_8));
            return toHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponível", e);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format(Locale.ROOT, "%02x", b));
        return sb.toString();
    }
}
