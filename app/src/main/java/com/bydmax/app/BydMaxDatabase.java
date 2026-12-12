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

    BydMaxDatabase(Context context) {
        super(context, "bydmax.db", null, 2);
        this.context = context.getApplicationContext();
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE trips (id INTEGER PRIMARY KEY, started_at INTEGER NOT NULL, "
                + "ended_at INTEGER NOT NULL, duration_s INTEGER NOT NULL, distance_m REAL NOT NULL, "
                + "top_speed_kmh INTEGER NOT NULL, pending INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE legacy_import (done INTEGER NOT NULL)");
        addTripMetrics(db);
    }

    private static void addTripMetrics(SQLiteDatabase db) {
        for (String field : new String[]{"start_soc", "end_soc", "start_fuel", "end_fuel", "odometer_delta"}) {
            db.execSQL("ALTER TABLE trips ADD COLUMN " + field + " REAL");
        }
    }

    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
        if (from != 1 || to != 2) throw new IllegalStateException("Migração SQLite ausente");
        addTripMetrics(db);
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
        return db.rawQuery("SELECT started_at,duration_s,distance_m,top_speed_kmh FROM trips "
                + "WHERE pending = 0 ORDER BY started_at DESC, id DESC LIMIT 30", null);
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
