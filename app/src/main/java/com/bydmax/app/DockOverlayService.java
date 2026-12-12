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
import android.content.pm.PackageManager;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.Toast;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class DockOverlayService extends Service {
    private static final String CHANNEL = "global_dock";
    static boolean active;
    private static final String POLICY_CONTROL = "policy_control";
    private static final String IMMERSIVE_POLICY = "immersive.navigation=*";
    private static final String POLICY_PREFS = "dock_policy_recovery";
    private static final String PENDING = "pending";
    private static final String PREVIOUS = "previous";
    private static DockOverlayService running;
    private final DockVisibility visibility = new DockVisibility();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ScheduledExecutorService climate = Executors.newSingleThreadScheduledExecutor();
    private ThemeManager theme;
    private WindowManager owner;
    private View dock;
    private String ac = "A/C —";
    private final Runnable rebuild = () -> {
        if (!active) return;
        detach();
        reconcile();
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener preferences = (prefs, key) -> {
        handler.removeCallbacks(rebuild);
        handler.post(rebuild);
    };

    static void priorityChanged(boolean priority) {
        DockOverlayService service = running;
        if (service != null && service.visibility.setPriority(priority)) service.reconcile();
    }

    static void connectionChanged() {
        DockOverlayService service = running;
        if (service == null || !active) return;
        DockAccessibilityService access = DockAccessibilityService.current();
        if (access != null) service.visibility.setPriority(access.priorityWindow());
        service.rebuild.run();
    }

    @Override public void onCreate() {
        super.onCreate();
        running = this;
        theme = new ThemeManager(this);
        theme.prefs.registerOnSharedPreferenceChangeListener(preferences);
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        rebuild.run();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            active = false;
            detach();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (active) { reconcile(); return START_STICKY; }
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(
                CHANNEL, "Barra global", NotificationManager.IMPORTANCE_LOW));
        startForeground(41, notification(false));
        active = true;
        DockAccessibilityService access = DockAccessibilityService.current();
        visibility.setPriority(access != null && access.priorityWindow());
        reconcile();
        if (!active) return START_NOT_STICKY;
        BydVehicleRepository vehicle = new BydVehicleRepository(getApplicationContext());
        climate.scheduleWithFixedDelay(() -> {
            Double state = vehicle.readClimate();
            String label = state == null ? "A/C —" : "A/C · " + state.intValue();
            handler.post(() -> {
                ac = label;
                if (dock != null) ((TextView)dock.findViewById(R.id.global_climate)).setText(ac);
            });
        }, 0, 5, TimeUnit.SECONDS);
        return START_STICKY;
    }

    private void reconcile() {
        if (!active || visibility.hidden()) {
            detach();
            return;
        }
        if (dock != null) return;
        startForeground(41, notification(false));
        DockAccessibilityService access = DockAccessibilityService.current();
        if (access != null && attach(access, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)) return;
        if (Settings.canDrawOverlays(this) && attach(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)) return;
        if (access == null && !Settings.canDrawOverlays(this)) {
            // Uma reconexão pode devolver a janela. A notificação continua oferecendo Desligar.
            startForeground(41, notification(true));
            return;
        }
        Toast.makeText(this, "A central recusou a barra global", Toast.LENGTH_LONG).show();
        active = false;
        stopSelf();
    }

    private Notification notification(boolean waiting) {
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, DockOverlayService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle(waiting ? "BYD Max • Aguardando Acessibilidade" : "BYD Max • Barra global ativa")
                .setOngoing(true).addAction(new Notification.Action.Builder(null, "Desligar", stop).build()).build();
    }

    private boolean attach(Context context, int type) {
        WindowManager manager = context.getSystemService(WindowManager.class);
        if (!visibility.claim(manager)) return false;
        try {
            LinearLayout bar = (LinearLayout) LayoutInflater.from(this).inflate(R.layout.global_dock, null);
            configure(bar);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.BOTTOM;
            manager.addView(bar, params);
            owner = manager;
            dock = bar;
            return true;
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException
                | SecurityException | IllegalArgumentException error) {
            visibility.release();
            return false;
        }
    }

    private void detach() {
        if (dock == null) return;
        try {
            owner.removeViewImmediate(dock);
        } catch (IllegalArgumentException removed) {
            // O sistema já retirou a janela ao desconectar a Acessibilidade.
        }
        dock = null;
        owner = null;
        visibility.release();
    }

    private void configure(LinearLayout bar) {
        styleBar(bar, theme, getResources().getConfiguration());
        bind(bar, R.id.global_back, AccessibilityService.GLOBAL_ACTION_BACK);
        bind(bar, R.id.global_home, AccessibilityService.GLOBAL_ACTION_HOME);
        bind(bar, R.id.global_recent, AccessibilityService.GLOBAL_ACTION_RECENTS);
        media(bar, R.id.global_previous, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        media(bar, R.id.global_play, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        media(bar, R.id.global_next, KeyEvent.KEYCODE_MEDIA_NEXT);
        ((TextView)bar.findViewById(R.id.global_climate)).setText(ac);
        bar.findViewById(R.id.global_shortcut).setOnClickListener(v -> startActivity(
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)));
        bar.findViewById(R.id.global_close).setOnClickListener(v -> stopSelf());
    }

    static void styleBar(LinearLayout bar, ThemeManager theme, Configuration config) {
        ThemeManager.Palette p = theme.resolve(config.uiMode);
        boolean compact = theme.dockSize() == ThemeManager.DockSize.COMPACT;
        int opacity = theme.transparency() == ThemeManager.Transparency.OPAQUE ? 255
                : theme.transparency() == ThemeManager.Transparency.SOFT ? 225 : 170;
        bar.setBackgroundColor((p.surface & 0xffffff) | (opacity << 24));
        int pad = ThemeViews.dp(bar, compact ? 2 : 8);
        bar.setPadding(pad,pad,pad,pad);
        boolean wide = config.screenWidthDp >= (compact ? 560 : 720);
        if (wide) bar.setOrientation(LinearLayout.HORIZONTAL);
        for (int i=0; i<bar.getChildCount(); i++) {
            LinearLayout row = (LinearLayout)bar.getChildAt(i);
            if (wide) row.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            else if (i == 1) row.setPadding(0,pad,0,0);
            for (int j=0; j<row.getChildCount(); j++) {
                View child = row.getChildAt(j);
                if (child instanceof Button) ThemeViews.button((Button)child, p, false);
            }
        }
        TextView indicator = bar.findViewById(R.id.global_climate);
        indicator.setTextColor(p.text);
        indicator.setBackground(ThemeViews.shape(bar,p.button,0,13));
        bar.findViewById(R.id.global_shortcut).setVisibility(compact ? View.GONE : View.VISIBLE);
        bar.findViewById(R.id.global_close).setSelected(true);
    }

    private void bind(View bar, int id, int action) {
        bar.findViewById(id).setOnClickListener(v -> {
            if (!DockAccessibilityService.navigate(action)) {
                Toast.makeText(this, "Abra o BYD Max e reative BYD Max • Navegação em Acessibilidade",
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private void media(View bar, int id, int code) {
        bar.findViewById(id).setOnClickListener(v -> {
            AudioManager audio = getSystemService(AudioManager.class);
            if (audio == null) return;
            try {
                audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
                audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
            } catch (SecurityException failure) {
                Toast.makeText(this, "Controle de mídia indisponível", Toast.LENGTH_SHORT).show();
            }
        });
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

    @Override public void onDestroy() {
        active = false;
        running = null;
        theme.prefs.unregisterOnSharedPreferenceChangeListener(preferences);
        handler.removeCallbacksAndMessages(null);
        climate.shutdownNow();
        detach();
        recoverNavigationPolicy(this);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
