package com.bydmax.app;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Modo Valet com PIN local (SHA-256 + salt) e registro de sessões no SQLite v4. */
final class ValetManager {
    private static final String PREFS = "bydmax_valet";
    private static final String KEY_SALT = "pin_salt";
    private static final String KEY_HASH = "pin_hash";
    private static final String KEY_ACTIVE = "valet_active";
    private static final String KEY_SESSION_ID = "active_session_id";

    static final class SessionSummary {
        final long id;
        final long startedAt;
        final long endedAt;
        final double maxSpeedKmh;
        final Double startOdoKm;
        final Double endOdoKm;
        final boolean leftSafeZone;

        SessionSummary(long id, long startedAt, long endedAt, double maxSpeedKmh,
                       Double startOdoKm, Double endOdoKm, boolean leftSafeZone) {
            this.id = id;
            this.startedAt = startedAt;
            this.endedAt = endedAt;
            this.maxSpeedKmh = maxSpeedKmh;
            this.startOdoKm = startOdoKm;
            this.endOdoKm = endOdoKm;
            this.leftSafeZone = leftSafeZone;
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
            return String.format(Locale.ROOT,
                    "Duração: %d min %02d s\nVelocidade máxima HAL: %.0f km/h\nDistância (odômetro): %s\nSaiu de zona segura: %s",
                    min, remSec, maxSpeedKmh, distText, leftSafeZone ? "Sim" : "Não");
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

    private final SharedPreferences prefs;
    private final BydMaxDatabase database;

    ValetManager(Context context, BydMaxDatabase database) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.database = database;
    }

    static boolean validPin(String pin) {
        return pin != null && pin.matches("\\d{4,6}");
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
        if (!hasPin()) throw new IllegalStateException("Configure um PIN antes de ativar o Modo Valet");
        if (isActive()) return prefs.getLong(KEY_SESSION_ID, -1L);
        ContentValues cv = new ContentValues();
        cv.put("started_at", nowMs);
        cv.put("max_speed_kmh", 0.0);
        if (currentOdoKm != null && Double.isFinite(currentOdoKm) && currentOdoKm >= 0) {
            cv.put("start_odo_km", currentOdoKm);
            cv.put("end_odo_km", currentOdoKm);
        }
        cv.put("left_safe_zone", 0);
        long id = database.getWritableDatabase().insertOrThrow("valet_sessions", null, cv);
        prefs.edit().putBoolean(KEY_ACTIVE, true).putLong(KEY_SESSION_ID, id).apply();
        return id;
    }

    synchronized void recordTelemetry(Double speedKmh, Double odoKm) {
        if (!isActive()) return;
        long id = prefs.getLong(KEY_SESSION_ID, -1L);
        if (id <= 0) return;
        SQLiteDatabase db = database.getWritableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT max_speed_kmh, start_odo_km, end_odo_km FROM valet_sessions WHERE id = ?",
                new String[]{Long.toString(id)})) {
            if (!c.moveToFirst()) return;
            double maxSpeed = c.getDouble(0);
            Double startOdo = c.isNull(1) ? null : c.getDouble(1);
            Double endOdo = c.isNull(2) ? null : c.getDouble(2);
            boolean changed = false;
            ContentValues cv = new ContentValues();
            if (speedKmh != null && Double.isFinite(speedKmh) && speedKmh >= 0 && speedKmh > maxSpeed) {
                cv.put("max_speed_kmh", speedKmh);
                changed = true;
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

    synchronized void recordLocation(double lat, double lng, List<AutomationStore.SafeZone> activeZones) {
        if (!isActive() || activeZones == null || activeZones.isEmpty()) return;
        long id = prefs.getLong(KEY_SESSION_ID, -1L);
        if (id <= 0) return;
        boolean insideAny = false;
        for (AutomationStore.SafeZone z : activeZones) {
            if (!z.enabled) continue;
            double dist = LocalAutomationEngine.distanceMeters(lat, lng, z.lat, z.lng);
            if (dist <= z.radiusM + LocalAutomationEngine.hysteresisMeters(z.radiusM)) {
                insideAny = true;
                break;
            }
        }
        if (!insideAny) {
            ContentValues cv = new ContentValues();
            cv.put("left_safe_zone", 1);
            database.getWritableDatabase().update("valet_sessions", cv, "id = ?", new String[]{Long.toString(id)});
        }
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
        prefs.edit().putBoolean(KEY_ACTIVE, false).remove(KEY_SESSION_ID).apply();
        return summary;
    }

    synchronized List<SessionSummary> listSessions(int limit) {
        List<SessionSummary> out = new ArrayList<>();
        try (Cursor c = database.getReadableDatabase().rawQuery(
                "SELECT id,started_at,ended_at,max_speed_kmh,start_odo_km,end_odo_km,left_safe_zone "
                        + "FROM valet_sessions ORDER BY started_at DESC, id DESC LIMIT ?",
                new String[]{Integer.toString(Math.max(1, limit))})) {
            while (c.moveToNext()) {
                long ended = c.isNull(2) ? c.getLong(1) : c.getLong(2);
                Double startOdo = c.isNull(4) ? null : c.getDouble(4);
                Double endOdo = c.isNull(5) ? null : c.getDouble(5);
                out.add(new SessionSummary(c.getLong(0), c.getLong(1), ended,
                        c.getDouble(3), startOdo, endOdo, c.getInt(6) != 0));
            }
        }
        return out;
    }

    private static SessionSummary readSession(SQLiteDatabase db, long id, long fallbackEndMs) {
        try (Cursor c = db.rawQuery(
                "SELECT id,started_at,ended_at,max_speed_kmh,start_odo_km,end_odo_km,left_safe_zone "
                        + "FROM valet_sessions WHERE id = ?", new String[]{Long.toString(id)})) {
            if (c.moveToFirst()) {
                long ended = c.isNull(2) ? fallbackEndMs : c.getLong(2);
                Double startOdo = c.isNull(4) ? null : c.getDouble(4);
                Double endOdo = c.isNull(5) ? null : c.getDouble(5);
                return new SessionSummary(c.getLong(0), c.getLong(1), ended,
                        c.getDouble(3), startOdo, endOdo, c.getInt(6) != 0);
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
