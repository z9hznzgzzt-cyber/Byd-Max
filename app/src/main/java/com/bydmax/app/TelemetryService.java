package com.bydmax.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.IBinder;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.Toast;

public final class TelemetryService extends Service implements LocationListener {
    static final String STOP = "com.bydmax.app.STOP_TRIP";
    static boolean recording;
    private BydMaxDatabase database;
    private LocationManager locations;
    private Location previous;
    private long startedAt;
    private long startedElapsed;
    private long lastCheckpoint;
    private double meters;
    private int top;
    private int samples;

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (recording) return START_NOT_STICKY;
        String channel = "trip_recording";
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(channel, "Viagem GPS", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, TelemetryService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        startForeground(42, new Notification.Builder(this, channel)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("BYD Max · Viagem em andamento").setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Encerrar trecho", stop).build()).build());

        database = new BydMaxDatabase(this);
        database.recoverInterruptedTrip();
        startedAt = System.currentTimeMillis();
        startedElapsed = SystemClock.elapsedRealtime();
        locations = getSystemService(LocationManager.class);
        try {
            locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this);
            recording = true;
        } catch (SecurityException | IllegalArgumentException error) {
            Toast.makeText(this, "GPS indisponível para gravação", Toast.LENGTH_SHORT).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override public void onLocationChanged(Location fix) {
        if (!recording || !fix.hasAccuracy() || fix.getAccuracy() > 30f || !fix.hasSpeed()
                || !Float.isFinite(fix.getSpeed()) || fix.getSpeed() < 0) return;
        long now = SystemClock.elapsedRealtime();
        long age = now - fix.getElapsedRealtimeNanos() / 1_000_000L;
        if (age < 0 || age >= 5000) return;
        if (previous != null) {
            long interval = fix.getElapsedRealtimeNanos() - previous.getElapsedRealtimeNanos();
            if (interval <= 0) return;
            if (interval <= 5_000_000_000L && fix.getSpeed() >= 1f && previous.getSpeed() >= 1f) {
                meters += previous.distanceTo(fix);
            }
        }
        previous = fix;
        top = Math.max(top, Math.round(fix.getSpeed() * 3.6f));
        samples++;
        if (samples >= 2 && (lastCheckpoint == 0 || now - lastCheckpoint >= 5000)) {
            save(true);
            lastCheckpoint = now;
        }
    }

    private void save(boolean pending) {
        database.checkpoint(startedAt, startedAt, (SystemClock.elapsedRealtime() - startedElapsed) / 1000,
                meters, top, pending);
    }

    @Override public void onDestroy() {
        try {
            if (recording) {
                locations.removeUpdates(this);
                if (samples >= 2 && SystemClock.elapsedRealtime() - startedElapsed >= 2000) save(false);
                else database.discard(startedAt);
            }
        } finally {
            recording = false;
            if (database != null) database.close();
            super.onDestroy();
        }
    }

    @Override public void onProviderEnabled(String provider) {}
    @Override public void onProviderDisabled(String provider) { previous = null; }
    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
    @Override public IBinder onBind(Intent intent) { return null; }
}
