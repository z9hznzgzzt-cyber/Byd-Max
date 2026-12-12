package com.bydmax.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class BydMaxDatabaseTest {
    @Test public void interruptedTripIsRecoveredOnceAndLegacyHistoryIsKept() {
        Context context = ApplicationProvider.getApplicationContext();
        context.getSharedPreferences("painel", Context.MODE_PRIVATE).edit()
                .putString("resumo_gps", "[{\"date\":2000,\"seconds\":10,\"meters\":100,\"top\":25}]")
                .commit();
        try (BydMaxDatabase database = new BydMaxDatabase(context)) {
            assertEquals(1, count(database));
            database.checkpoint(3000, 3000, 6, 60, 32, true);
            database.checkpoint(3000, 3000, 11, 120, 42, true);
            database.checkpoint(4000, 4000, 1, 0, 0, true);
            assertEquals(1, count(database));
        }
        try (BydMaxDatabase database = new BydMaxDatabase(context)) {
            database.recoverInterruptedTrip();
            database.recoverInterruptedTrip();
            try (Cursor rows = database.history()) {
                assertTrue(rows.moveToNext());
                assertEquals(3000, rows.getLong(0));
                assertEquals(11, rows.getLong(1));
                assertEquals(120, rows.getDouble(2), 0);
                assertEquals(42, rows.getInt(3));
                assertTrue(rows.moveToNext());
                assertEquals(2000, rows.getLong(0));
                assertFalse(rows.moveToNext());
            }
        }
    }

    @Test public void migrationAndCheckpointsPreserveTripMetrics() {
        Context context = ApplicationProvider.getApplicationContext();
        context.deleteDatabase("bydmax.db");
        try (android.database.sqlite.SQLiteDatabase old = context.openOrCreateDatabase("bydmax.db", 0, null)) {
            old.execSQL("CREATE TABLE trips (id INTEGER PRIMARY KEY, started_at INTEGER NOT NULL, "
                    + "ended_at INTEGER NOT NULL, duration_s INTEGER NOT NULL, distance_m REAL NOT NULL, "
                    + "top_speed_kmh INTEGER NOT NULL, pending INTEGER NOT NULL DEFAULT 0)");
            old.execSQL("CREATE TABLE legacy_import (done INTEGER NOT NULL)");
            old.execSQL("INSERT INTO legacy_import VALUES (1)");
            old.execSQL("INSERT INTO trips VALUES (7,100,5100,5,20,22,1)");
            old.setVersion(1);
        }
        try (BydMaxDatabase database = new BydMaxDatabase(context)) {
            android.database.sqlite.SQLiteDatabase db = database.getWritableDatabase();
            assertEquals(2, db.getVersion());
            try (Cursor row = db.rawQuery("SELECT pending,start_soc,end_soc,start_fuel,end_fuel,"
                    + "odometer_delta FROM trips WHERE id=7", null)) {
                assertTrue(row.moveToFirst());
                assertEquals(1, row.getInt(0));
                for (int i = 1; i <= 5; i++) assertTrue(row.isNull(i));
            }
            db.execSQL("UPDATE trips SET start_soc=85, end_fuel=31 WHERE id=7");
            database.checkpoint(7, 100, 6, 30, 25, true);
            database.checkpoint(7, 100, 8, 40, 28, false);
            try (Cursor row = db.rawQuery("SELECT start_soc,end_fuel,duration_s FROM trips "
                    + "WHERE pending=0 AND id=7 AND (SELECT done FROM legacy_import)=1", null)) {
                assertTrue(row.moveToFirst());
                assertEquals(85, row.getInt(0));
                assertEquals(31, row.getInt(1));
                assertEquals(8, row.getInt(2));
            }
        }
    }

    private static int count(BydMaxDatabase database) {
        try (Cursor rows = database.history()) {
            return rows.getCount();
        }
    }
}
