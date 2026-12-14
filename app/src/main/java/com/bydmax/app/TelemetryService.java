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
    static volatile boolean recording, active;
    static volatile Travel.Phase phase = Travel.Phase.WAITING;
    static final java.util.concurrent.atomic.AtomicLong revision = new java.util.concurrent.atomic.AtomicLong();
    private static final String CHANNEL = "trip_recording";
    private final android.os.Handler main = new android.os.Handler( android.os.Looper.getMainLooper());
    private LocationManager gps;
    private BydMaxDatabase database;
    private Travel trip = new Travel();
    private long id, wall, start, last, lastSave;
    private int count, peak, ticks;
    private double meters;
    private boolean automatic, running;
    private Location previous;
    private volatile boolean closing;

    private Notification notice() {
        PendingIntent stop = PendingIntent.getService(this,0,new Intent(this,TelemetryService.class)
                .setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle(recording ? "BYD Max · Viagem em andamento" : "BYD Max · Aguardando movimento")
                .setOngoing(true).addAction(new Notification.Action.Builder(null,"Encerrar monitoramento",stop).build()).build();
    }

    private void submit(Runnable work) {
        BydMaxDatabase.IO.execute(() -> {
            try { work.run(); }
            catch (RuntimeException error) {
                closing = true;
                main.post(() -> {
                    Toast.makeText(this,"Falha ao salvar viagem. Confira o armazenamento.",Toast.LENGTH_LONG).show();
                    stopSelf();
                });
            }
        });
    }

    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            if (automatic) Travel.prefs(this).edit().putBoolean("auto",false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (active) return START_NOT_STICKY;
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this,"GPS indisponível para gravação",Toast.LENGTH_SHORT).show();
            stopSelf();
            return START_NOT_STICKY;
        }
        automatic = Travel.prefs(this).getBoolean("auto",false);
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL,"Viagem GPS",NotificationManager.IMPORTANCE_LOW));
        active = true;
        startForeground(42,notice());
        database = new BydMaxDatabase(this);
        submit(() -> {
            database.recoverInterruptedTrip();
            Travel.prune(database.getWritableDatabase(),Travel.prefs(this).getInt("days",0),System.currentTimeMillis());
        });
        gps = getSystemService(LocationManager.class);
        try {
            gps.requestLocationUpdates(LocationManager.GPS_PROVIDER,1000,0,this);
            main.postDelayed(timer,15000);
        } catch (RuntimeException denied) {
            Toast.makeText(this,"GPS indisponível para gravação",Toast.LENGTH_SHORT).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private final Runnable timer = new Runnable() {
        public void run() {
            submit(() -> {
                if (trip.lastFix >= 0 && SystemClock.elapsedRealtime()-trip.lastFix >= 30000) lost();
                if (running) save(true);
                if (++ticks >= 240) {
                    ticks=0;
                    Travel.prune(database.getWritableDatabase(),Travel.prefs(TelemetryService.this)
                            .getInt("days",0),System.currentTimeMillis());
                }
            });
            main.postDelayed(this,15000);
        }
    };

    @Override public void onLocationChanged(@androidx.annotation.NonNull Location location) {
        long token = Travel.epoch.get();
        Location p = new Location(location);
        submit(() -> accept(p,token));
    }

    private void accept(Location p,long token) {
        if (closing || !Travel.valid(p,SystemClock.elapsedRealtimeNanos())) return;
        long ms = p.getElapsedRealtimeNanos()/1000000;
        if (ms <= trip.lastFix) return;
        if (trip.lastFix >= 0 && ms-trip.lastFix >= 30000) lost();
        // Uma lacuna curta interrompe a confirmação de movimento ou parada.
        else if (trip.lastFix>=0 && ms-trip.lastFix>5000) {
            trip.first=null;
            trip.phase=running ? Travel.Phase.RECORDING : Travel.Phase.WAITING;
        }
        trip.lastFix = ms;
        if (!running) {
            if (automatic && !trip.start(p,ms)) { phase = trip.phase; return; }
            wall = System.currentTimeMillis();
            start = last = lastSave = ms;
            android.content.ContentValues row = new android.content.ContentValues();
            row.put("started_at",wall);
            row.put("ended_at",wall);
            row.put("duration_s",0);
            row.put("distance_m",0);
            row.put("top_speed_kmh",0);
            row.put("pending",1);
            id = database.getWritableDatabase().insertOrThrow("trips",null,row);
            running = recording = true;
            main.post(() -> { if (!closing) startForeground(42,notice()); });
        }
        if (previous != null && ms-last < 30000) {
            float delta = previous.distanceTo(p);
            if (delta <= (ms-last)*.10 && (p.hasSpeed() ? p.getSpeed() >= .6f :
                    delta > p.getAccuracy()+previous.getAccuracy())) meters += delta;
        }
        previous = p;
        last = ms;
        count++;
        if (p.hasSpeed()) peak = Math.max(peak,Math.round(p.getSpeed()*3.6f));
        android.content.SharedPreferences prefs = Travel.prefs(this);
        if (token == Travel.epoch.get() && prefs.getBoolean("routes",false)
                && p.getElapsedRealtimeNanos() >= Travel.consentSince) {
            android.content.ContentValues point = trip.sample(p,id,start,token);
            if (point != null && token == Travel.epoch.get())
                database.getWritableDatabase().insertOrThrow("trip_points",null,point);
        }
        if (ms-lastSave >= 15000 || count == 2) save(true);
        if (automatic && trip.stop(p,ms,prefs.getInt("stop",5))) finishTrip();
        else phase = automatic ? trip.phase : Travel.Phase.RECORDING;
    }

    private void save(boolean pending) {
        database.checkpoint(id,wall,(last-start)/1000,meters,peak,pending);
        lastSave = last;
    }

    private void finishTrip() {
        if (running) {
            if (count >= 2 && last-start >= 2000) save(false);
            else database.discard(id);
        }
        running = recording = false;
        meters = count = peak = 0;
        previous = null;
        trip = new Travel();
        phase = trip.phase;
        revision.incrementAndGet();
        main.post(() -> { if (!closing) startForeground(42,notice()); });
    }

    private void lost() { trip.lost(running); phase = trip.phase; previous = null; }

    @Override public void onDestroy() {
        closing = true;
        active = false;
        main.removeCallbacks(timer);
        if (gps != null) try { gps.removeUpdates(this); } catch (RuntimeException ignored) {}
        if (database != null) submit(() -> {
            try { finishTrip(); }
            finally { database.close(); recording = false; }
        });
        super.onDestroy();
    }

    @Override public void onProviderEnabled(String provider) {}
    @Override public void onProviderDisabled(String provider) { submit(this::lost); }
    @Override public void onStatusChanged(String provider,int status,Bundle extras) {}
    @Override public IBinder onBind(Intent intent) { return null; }
}
