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

    private static int count(BydMaxDatabase database) {
        try (Cursor rows = database.history()) {
            return rows.getCount();
        }
    }
}
