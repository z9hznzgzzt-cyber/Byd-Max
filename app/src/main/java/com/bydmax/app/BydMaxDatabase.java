package com.bydmax.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class BydMaxDatabase extends SQLiteOpenHelper {
    private final Context context;

    static final int DB_VERSION = 6;

    BydMaxDatabase(Context context) {
        super(context, "bydmax.db", null, DB_VERSION);
        this.context = context.getApplicationContext();
    }

    static final java.util.concurrent.ExecutorService IO = java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE trips (id INTEGER PRIMARY KEY, started_at INTEGER NOT NULL, "
                + "ended_at INTEGER NOT NULL, duration_s INTEGER NOT NULL, distance_m REAL NOT NULL, "
                + "top_speed_kmh INTEGER NOT NULL, pending INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE legacy_import (done INTEGER NOT NULL)");
        addTripMetrics(db);
        addJournal(db);
        addAutomationAndValet(db);
        addValetLimitsAndExceedances(db);
        addRuleStructure(db);
    }

    private static void addJournal(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE trip_points(id INTEGER PRIMARY KEY AUTOINCREMENT, trip_id INTEGER NOT NULL "
                + "REFERENCES trips(id) ON DELETE CASCADE, segment INTEGER NOT NULL DEFAULT 0, recorded_at INTEGER NOT NULL,"
                + "elapsed_ms INTEGER, lat REAL NOT NULL CHECK(lat BETWEEN -90 AND 90), lng REAL NOT NULL CHECK(lng BETWEEN -180 AND 180),"
                + "speed_kmh REAL, accuracy_m REAL, bearing_deg REAL, altitude_m REAL)");
        db.execSQL("CREATE INDEX points_time ON trip_points(trip_id,recorded_at)");
        db.execSQL("CREATE UNIQUE INDEX points_sequence ON trip_points(trip_id,elapsed_ms)");
        db.execSQL("CREATE TABLE energy_logs(id INTEGER PRIMARY KEY AUTOINCREMENT, recorded_at INTEGER NOT NULL,"
                + "created_at INTEGER NOT NULL, kind TEXT NOT NULL CHECK(kind IN ('charge','fuel')), amount REAL NOT NULL CHECK(amount>0),"
                + "unit_price_micros INTEGER CHECK(unit_price_micros>=0), total_cost_cents INTEGER CHECK(total_cost_cents>=0),"
                + "odometer_km REAL, note TEXT, source TEXT NOT NULL DEFAULT 'manual', full_tank INTEGER NOT NULL DEFAULT 0,"
                + "start_soc REAL, end_soc REAL)");
        db.execSQL("CREATE INDEX energy_time ON energy_logs(recorded_at)");
        db.execSQL("CREATE TABLE consumption_markers(kind TEXT PRIMARY KEY, recorded_at INTEGER NOT NULL,"
                + "odometer_km REAL, energy_log_id INTEGER REFERENCES energy_logs(id) ON DELETE SET NULL)");
    }

    private static void addTripMetrics(SQLiteDatabase db) {
        for (String field : new String[]{"start_soc", "end_soc", "start_fuel", "end_fuel", "odometer_delta"}) {
            db.execSQL("ALTER TABLE trips ADD COLUMN " + field + " REAL");
        }
    }

    private static void addAutomationAndValet(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS safe_zones("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "name TEXT NOT NULL, "
                + "lat REAL NOT NULL CHECK(lat BETWEEN -90 AND 90), "
                + "lng REAL NOT NULL CHECK(lng BETWEEN -180 AND 180), "
                + "radius_m REAL NOT NULL CHECK(radius_m > 0), "
                + "enabled INTEGER NOT NULL DEFAULT 1, "
                + "created_at INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS automation_rules("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "name TEXT NOT NULL, "
                + "trigger_type TEXT NOT NULL, "
                + "zone_id INTEGER REFERENCES safe_zones(id) ON DELETE SET NULL, "
                + "action_type TEXT NOT NULL, "
                + "action_value INTEGER NOT NULL, "
                + "dry_run INTEGER NOT NULL DEFAULT 1, "
                + "enabled INTEGER NOT NULL DEFAULT 0, "
                + "cooldown_sec INTEGER NOT NULL DEFAULT 60 CHECK(cooldown_sec >= 60), "
                + "last_triggered_at INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS automation_log("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "ts INTEGER NOT NULL, "
                + "rule_id INTEGER REFERENCES automation_rules(id) ON DELETE SET NULL, "
                + "trigger_summary TEXT NOT NULL, "
                + "action_summary TEXT NOT NULL, "
                + "result TEXT NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS automation_log_ts ON automation_log(ts DESC)");
        db.execSQL("CREATE TABLE IF NOT EXISTS valet_sessions("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "started_at INTEGER NOT NULL, "
                + "ended_at INTEGER, "
                + "max_speed_kmh REAL NOT NULL DEFAULT 0, "
                + "start_odo_km REAL, "
                + "end_odo_km REAL, "
                + "left_safe_zone INTEGER NOT NULL DEFAULT 0)");
    }

    private static void addValetLimitsAndExceedances(SQLiteDatabase db) {
        addColumnIfMissing(db, "valet_sessions", "safe_radius_km", "INTEGER NOT NULL DEFAULT 3");
        addColumnIfMissing(db, "valet_sessions", "speed_limit_kmh", "INTEGER NOT NULL DEFAULT 60");
        addColumnIfMissing(db, "valet_sessions", "speed_exceed_count", "INTEGER NOT NULL DEFAULT 0");
        addColumnIfMissing(db, "valet_sessions", "max_speed_excess_kmh", "REAL NOT NULL DEFAULT 0");
    }

    private static void addColumnIfMissing(SQLiteDatabase db, String table, String column, String definition) {
        try (Cursor c = db.rawQuery("PRAGMA table_info(" + table + ")", null)) {
            while (c.moveToNext()) {
                if (column.equalsIgnoreCase(c.getString(1))) return;
            }
        }
        db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
    }

    @Override public void onOpen(SQLiteDatabase db) {
        super.onOpen(db);
        if (!db.isReadOnly()) addValetPermission(db);
    }

    private static void addValetPermission(SQLiteDatabase db) {
        addColumnIfMissing(db, "automation_rules", "allow_in_valet", "INTEGER NOT NULL DEFAULT 0");
    }

    private static void addRuleStructure(SQLiteDatabase db) {
        addValetPermission(db);
        addColumnIfMissing(db, "automation_rules", "trigger_json", "TEXT");
        addColumnIfMissing(db, "automation_rules", "conditions_json", "TEXT NOT NULL DEFAULT '[]'");
        addColumnIfMissing(db, "automation_rules", "condition_logic", "TEXT NOT NULL DEFAULT 'AND'");
        addColumnIfMissing(db, "automation_rules", "actions_json", "TEXT");
        addColumnIfMissing(db, "automation_rules", "ask_before_run", "INTEGER NOT NULL DEFAULT 0");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
        if (from < 2 && to >= 2) addTripMetrics(db);
        if (from < 3 && to >= 3) addJournal(db);
        if (from < 4 && to >= 4) addAutomationAndValet(db);
        if (from < 5 && to >= 5) addValetLimitsAndExceedances(db);
        if (from < 6 && to >= 6) addRuleStructure(db);
    }

    void checkpoint(long id, long started, long duration, double meters, int top, boolean pending) {
        ContentValues row = values(started, duration, meters, top);
        row.put("pending", pending ? 1 : 0);
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (db.update("trips", row, "id = ?", new String[]{Long.toString(id)}) == 0) {
                row.put("id", id);
                db.insertOrThrow("trips", null, row);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void discard(long id) {
        getWritableDatabase().delete("trips", "id = ? AND pending = 1", new String[]{Long.toString(id)});
    }

    void recoverInterruptedTrip() {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("trips", "pending = 1 AND duration_s < 2", null);
        db.execSQL("UPDATE trips SET pending = 0 WHERE pending = 1");
    }

    Cursor history() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try (Cursor imported = db.rawQuery("SELECT done FROM legacy_import", null)) {
            if (!imported.moveToFirst()) {
                try {
                    JSONArray old = new JSONArray(context.getSharedPreferences("painel", Context.MODE_PRIVATE)
                            .getString("resumo_gps", "[]"));
                    for (int i = 0; i < old.length(); i++) {
                        JSONObject entry = old.optJSONObject(i);
                        if (entry == null) continue;
                        db.insertOrThrow("trips", null, values(entry.optLong("date"), entry.optLong("seconds"),
                                entry.optDouble("meters", 0), entry.optInt("top")));
                    }
                } catch (JSONException ignored) {
                    // The legacy data remains available in preferences.
                }
                db.execSQL("INSERT INTO legacy_import VALUES (1)");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return db.rawQuery("SELECT started_at,duration_s,distance_m,top_speed_kmh,id FROM trips "
                + "WHERE pending = 0 ORDER BY started_at DESC, id DESC", null);
    }

    private static ContentValues values(long started, long duration, double meters, int top) {
        ContentValues row = new ContentValues();
        row.put("started_at", started);
        row.put("ended_at", started + 1000 * duration);
        row.put("duration_s", duration);
        row.put("distance_m", meters);
        row.put("top_speed_kmh", top);
        return row;
    }
}
