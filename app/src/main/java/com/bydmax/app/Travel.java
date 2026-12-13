package com.bydmax.app;

import android.content.*;
import android.database.sqlite.SQLiteDatabase;
import android.location.Location;
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicLong;

final class Travel {
    // Uma mudança de consentimento invalida inclusive as leituras já enfileiradas.
    static final AtomicLong epoch = new AtomicLong();
    static volatile long consentSince;
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("travel",0); }

    static void consent(Context c, boolean allow) {
        consentSince = SystemClock.elapsedRealtimeNanos();
        epoch.incrementAndGet();
        prefs(c).edit().putBoolean("routes",allow).apply();
    }

    static int erase(SQLiteDatabase db,long trip) {
        return db.delete("trip_points",trip < 0 ? null : "trip_id=?",
                trip < 0 ? null : new String[]{String.valueOf(trip)});
    }

    static void prune(SQLiteDatabase db,int days,long now) {
        if (days > 0) db.delete("trip_points","recorded_at < ?",new String[]{String.valueOf(now-days*86400000L)});
    }

    static boolean valid(Location p,long now) {
        long age = now-p.getElapsedRealtimeNanos();
        return age >= 0 && age < 5000000000L && p.hasAccuracy() && p.getAccuracy() > 0 && p.getAccuracy() <= 30
                && Math.abs(p.getLatitude()) <= 90 && Math.abs(p.getLongitude()) <= 180
                && (!p.hasSpeed() || (p.getSpeed() >= 0 && p.getSpeed() <= 100));
    }

    enum Phase { WAITING, MOVING, RECORDING, STOPPED, LOST }
    Phase phase = Phase.WAITING;
    long startMove, stopped, lastFix = -1, generation = -1;
    int segment;
    Location first, lastPoint;
    boolean gap;

    void lost(boolean running) {
        phase = running ? Phase.LOST : Phase.WAITING;
        first = null;
        gap = true;
    }

    boolean start(Location p,long ms) {
        if (first == null) first = p;
        if (first.distanceTo(p) >= Math.max(30,first.getAccuracy()+p.getAccuracy())) return true;
        if (p.hasSpeed() && p.getSpeed()*3.6 >= 5) {
            if (phase != Phase.MOVING) startMove = ms;
            phase = Phase.MOVING;
            return ms-startMove >= 10000;
        }
        phase = Phase.WAITING;
        return false;
    }

    boolean stop(Location p,long ms,int minutes) {
        if (!p.hasSpeed()) { phase = Phase.LOST; return false; }
        if (p.getSpeed()*3.6 > 2) { phase = Phase.RECORDING; return false; }
        if (phase != Phase.STOPPED) stopped = ms;
        phase = Phase.STOPPED;
        return minutes > 0 && ms-stopped >= minutes*60000L;
    }

    ContentValues sample(Location p,long trip,long start,long token) {
        long elapsed = p.getElapsedRealtimeNanos()/1000000;
        if (lastPoint != null) {
            long delta = elapsed-lastPoint.getElapsedRealtimeNanos()/1000000;
            if (delta <= 0) return null;
            if (gap || generation != token) segment++;
            else {
                float distance = lastPoint.distanceTo(p);
                if (distance < 20 && delta < 5000) return null;
                if (distance < 2 || ((!p.hasSpeed() || p.getSpeed()<.6f)
                        && distance < Math.max(10,lastPoint.getAccuracy()+p.getAccuracy()))) return null;
            }
        }
        lastPoint = p;
        generation = token;
        gap = false;
        ContentValues row = new ContentValues();
        row.put("trip_id",trip);
        row.put("segment",segment);
        row.put("elapsed_ms",elapsed-start);
        row.put("recorded_at",p.getTime() > 0 ? p.getTime() : System.currentTimeMillis());
        row.put("lat",p.getLatitude());
        row.put("lng",p.getLongitude());
        row.put("accuracy_m",p.getAccuracy());
        if (p.hasSpeed()) row.put("speed_kmh",p.getSpeed()*3.6);
        if (p.hasAltitude() && Double.isFinite(p.getAltitude())) row.put("altitude_m",p.getAltitude());
        if (p.hasBearing() && Float.isFinite(p.getBearing())) row.put("bearing_deg",p.getBearing());
        return row;
    }
}
