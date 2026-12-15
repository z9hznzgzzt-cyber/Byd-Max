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
import android.widget.Toast;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class DockOverlayService extends Service {
    private static final String CHANNEL = "global_dock";
    static boolean active;
    private static final String POLICY_CONTROL = "policy_control";
    private static final String IMMERSIVE_POLICY = "immersive.navigation=*";
    private static final String POLICY_PREFS = "dock_policy_recovery";
    private static final String PENDING = "pending";
    private static final String PREVIOUS = "previous";
    private static java.lang.ref.WeakReference<DockOverlayService> running;
    private final DockVisibility visibility = new DockVisibility();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final DockClimate climate = new DockClimate();
    private DockMedia media;
    private ThemeManager theme;
    private WindowManager owner;
    private View dock;
    private final Runnable rebuild = () -> {
        if (!active) return;
        detach();
        reconcile();
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener preferences = (prefs, key) -> {
        if ("fullscreen".equals(key) || "taskbar".equals(key)) return;
        if (prefs==Travel.prefs(this) && !"temp".equals(key)) return;
        handler.removeCallbacks(rebuild);
        handler.post(rebuild);
    };

    private static DockOverlayService current() {
        return running == null ? null : running.get();
    }

    static void priorityChanged(boolean priority) {
        DockOverlayService service = current();
        if (service != null && service.visibility.setPriority(priority)) service.reconcile();
    }

    static void mediaChanged() {
        DockOverlayService service = current();
        if (service != null && service.media != null) service.media.start();
    }

    static void connectionChanged() {
        DockOverlayService service = current();
        if (service == null || !active) return;
        DockAccessibilityService access = DockAccessibilityService.current();
        if (access != null) service.visibility.setPriority(access.priorityWindow());
        service.rebuild.run();
    }

    private final java.util.function.Consumer<VehicleSnapshot> reading = v -> { if(this.media!=null)this.media.vehicle(v); };
    @Override public void onCreate() {
        super.onCreate();
        VehicleFeed.from(this).subscribe(reading);
        running = new java.lang.ref.WeakReference<>(this);
        theme = new ThemeManager(this);
        theme.prefs.registerOnSharedPreferenceChangeListener(preferences);
        Travel.prefs(this).registerOnSharedPreferenceChangeListener(preferences);
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        rebuild.run();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) theme.taskbar(false);
        if (!theme.taskbar()) {
            active = false;
            detach();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (active) { reconcile(); return START_STICKY; }
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(
                CHANNEL, "Barra de Tarefas", NotificationManager.IMPORTANCE_LOW));
        startForeground(41, notification(false));
        active = true;
        DockAccessibilityService access = DockAccessibilityService.current();
        visibility.setPriority(access != null && access.priorityWindow());
        reconcile();
        if (!active) return START_NOT_STICKY;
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
        Toast.makeText(this, "A central recusou a Barra de Tarefas", Toast.LENGTH_LONG).show();
        active = false;
        stopSelf();
    }

    private Notification notification(boolean waiting) {
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, DockOverlayService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle(waiting ? "Barra de Tarefas • Aguardando Acessibilidade" : "BYD Max • Barra de Tarefas ativa")
                .setOngoing(true).addAction(new Notification.Action.Builder(null, "Desligar", stop).build()).build();
    }

    @android.annotation.SuppressLint("InflateParams")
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
            DockPanel panels = new DockPanel(bar,manager,type);
            ThemeManager.Palette colors = theme.resolve(getResources().getConfiguration().uiMode);
            climate.attach(bar,panels,colors);
            media = new DockMedia(bar,panels,colors);
            DockPanel.feedback(bar,colors);
            media.start();
            return true;
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException
                | SecurityException | IllegalArgumentException error) {
            if (dock == null) visibility.release();
            else detach();
            return false;
        }
    }

    private void detach() {
        climate.detach();
        if (media != null) media.stop();
        media = null;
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
    }

    static void styleBar(LinearLayout bar, ThemeManager theme, Configuration config) {
        ThemeManager.Palette p = theme.resolve(config.uiMode);
        int opacity = theme.transparency() == ThemeManager.Transparency.OPAQUE ? 255
                : theme.transparency() == ThemeManager.Transparency.SOFT ? 225 : 170;
        bar.setBackgroundColor((p.surface & 0xffffff) | (opacity << 24));
        int pad = ThemeViews.dp(bar,4);
        bar.setPadding(pad,pad,pad,pad);
        tint(bar,p);
        ((TextView)bar.findViewById(R.id.global_artist)).setTextColor(p.muted);
    }

    static void tint(View v,ThemeManager.Palette p) {
        if (v instanceof android.widget.ImageView) ((android.widget.ImageView)v).setColorFilter(p.text);
        if (v instanceof TextView) ((TextView)v).setTextColor(p.text);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup)v;
            for (int i=0;i<group.getChildCount();i++) tint(group.getChildAt(i),p);
        }
    }

    private void bind(View bar, int id, int action) {
        bar.findViewById(id).setOnClickListener(v -> {
            if (!DockAccessibilityService.navigate(action)) {
                Toast.makeText(this, "Abra o BYD Max e reative BYD Max • Navegação em Acessibilidade",
                        Toast.LENGTH_LONG).show();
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
                prefs.edit().clear().apply();
            }
        } catch (SecurityException | IllegalArgumentException error) {
            Toast.makeText(context, "Não foi possível restaurar a barra original", Toast.LENGTH_LONG).show();
        }
    }

    @Override public void onDestroy() {
        active = false;
        running = null;
        theme.prefs.unregisterOnSharedPreferenceChangeListener(preferences);
        Travel.prefs(this).unregisterOnSharedPreferenceChangeListener(preferences);
        handler.removeCallbacksAndMessages(null);
        detach();
        recoverNavigationPolicy(this);
        VehicleFeed.from(this).unsubscribe(reading);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
