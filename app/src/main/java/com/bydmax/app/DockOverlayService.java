package com.bydmax.app;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.Toast;

public final class DockOverlayService extends Service {
    private static final String CHANNEL = "global_dock";
    static boolean active;
    private View dock;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (active) return START_STICKY;
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(
                CHANNEL, "Barra global", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, DockOverlayService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        startForeground(41, new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("BYD Max • Barra global ativa")
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Desligar", stop).build())
                .build());
        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }

        View bar = LayoutInflater.from(this).inflate(R.layout.dashboard_dock, null);
        bar.setVisibility(View.VISIBLE);
        android.widget.LinearLayout row = (android.widget.LinearLayout) bar;
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        View climate = bar.findViewById(R.id.climate_power);
        View placeholder = (View) climate.getParent();
        row.removeView(placeholder);
        View navigation = (View) bar.findViewById(R.id.dock_panel).getParent();
        row.removeView(navigation);
        row.addView(navigation, new android.widget.LinearLayout.LayoutParams(0, -2, 1));
        if (getResources().getConfiguration().screenWidthDp >= 720) {
            row.addView(placeholder, -2, -2);
        }
        bind(bar, R.id.dock_panel, "Voltar", AccessibilityService.GLOBAL_ACTION_BACK);
        bind(bar, R.id.dock_trips, "Início", AccessibilityService.GLOBAL_ACTION_HOME);
        bind(bar, R.id.dock_apps, "Recentes", AccessibilityService.GLOBAL_ACTION_RECENTS);
        Button close = bar.findViewById(R.id.exit_immersive);
        close.setText("×");
        close.setContentDescription("Desligar barra global");
        close.setMinWidth(Math.round(48 * getResources().getDisplayMetrics().density));
        close.setOnClickListener(view -> stopSelf());

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.BOTTOM;
        try {
            getSystemService(WindowManager.class).addView(bar, params);
            dock = bar;
            active = true;
            return START_STICKY;
        } catch (WindowManager.BadTokenException | SecurityException error) {
            Toast.makeText(this, "A central recusou a barra global", Toast.LENGTH_LONG).show();
            stopSelf();
            return START_NOT_STICKY;
        }
    }

    private void bind(View bar, int id, String label, int action) {
        Button button = bar.findViewById(id);
        button.setText(label);
        button.setOnClickListener(view -> {
            if (!DockAccessibilityService.navigate(action)) {
                Toast.makeText(this, "Verifique BYD Max em Acessibilidade", Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    public void onDestroy() {
        active = false;
        if (dock != null) getSystemService(WindowManager.class).removeViewImmediate(dock);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
