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
import android.content.ContentResolver;
import android.content.pm.PackageManager;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.Toast;

public final class DockOverlayService extends Service {
    private static final String CHANNEL = "global_dock";
    static boolean active;
    private static final String POLICY_CONTROL = "policy_control";
    private static final String IMMERSIVE_POLICY = "immersive.navigation=*";
    private static final String POLICY_PREFS = "dock_policy_recovery";
    private static final String PENDING = "pending";
    private static final String PREVIOUS = "previous";
    private View dock;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            recoverNavigationPolicy(this);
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
            applyNavigationPolicy();
            return START_STICKY;
        } catch (WindowManager.BadTokenException | SecurityException error) {
            Toast.makeText(this, "A central recusou a barra global", Toast.LENGTH_LONG).show();
            stopSelf();
            return START_NOT_STICKY;
        }
    }

    private void applyNavigationPolicy() {
        if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "A barra original pode continuar visível", Toast.LENGTH_LONG).show();
            return;
        }
        android.content.SharedPreferences prefs = getSharedPreferences(POLICY_PREFS, MODE_PRIVATE);
        ContentResolver resolver = getContentResolver();
        try {
            if (!prefs.getBoolean(PENDING, false)) {
                String previous = Settings.Global.getString(resolver, POLICY_CONTROL);
                android.content.SharedPreferences.Editor editor = prefs.edit().putBoolean(PENDING, true);
                if (previous == null) editor.remove(PREVIOUS);
                else editor.putString(PREVIOUS, previous);
                if (!editor.commit()) {
                    Toast.makeText(this, "Não foi possível guardar a configuração anterior", Toast.LENGTH_LONG).show();
                    return;
                }
            }
            if (!Settings.Global.putString(resolver, POLICY_CONTROL, IMMERSIVE_POLICY)) {
                recoverNavigationPolicy(this);
            }
        } catch (SecurityException | IllegalArgumentException error) {
            Toast.makeText(this, "Não foi possível ocultar a barra original", Toast.LENGTH_LONG).show();
        }
    }

    static void recoverNavigationPolicy(android.content.Context context) {
        android.content.SharedPreferences prefs = context.getSharedPreferences(POLICY_PREFS, MODE_PRIVATE);
        if (!prefs.getBoolean(PENDING, false)) return;
        if (context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(context, "Permissão necessária para restaurar a barra original", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            String current = Settings.Global.getString(context.getContentResolver(), POLICY_CONTROL);
            if (!IMMERSIVE_POLICY.equals(current) || Settings.Global.putString(
                    context.getContentResolver(), POLICY_CONTROL, prefs.getString(PREVIOUS, null))) {
                prefs.edit().clear().commit();
            }
        } catch (SecurityException | IllegalArgumentException error) {
            Toast.makeText(context, "Não foi possível restaurar a barra original", Toast.LENGTH_LONG).show();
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
        recoverNavigationPolicy(this);
        if (dock != null) getSystemService(WindowManager.class).removeViewImmediate(dock);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
