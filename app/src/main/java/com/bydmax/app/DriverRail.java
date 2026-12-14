package com.bydmax.app;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.StateListDrawable;
import android.location.Location;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class DriverRail {
    private static final ThreadLocal<SimpleDateFormat> FORMAT_12 =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("h:mm a", Locale.US));
    private static final ThreadLocal<SimpleDateFormat> FORMAT_24 =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("HH:mm", Locale.US));

    private final View root;
    private final ThemeManager theme;
    private final Weather weather;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Context app;
    private final LocationManager locations;
    private final TextView railTime;
    private final TextView railTemp;
    private final ImageView railSky;
    private final ImageView statusAirplane;
    private final ImageView statusGps;
    private final ImageView statusWifi;
    private final ImageView statusBluetooth;
    private final ImageView statusCell;
    private final ImageButton[] navButtons;
    private ThemeManager.Palette palette;
    private String lastClock;
    private ThemeManager.Clock lastClockMode;
    boolean demo;
    private boolean active, online;
    private final Runnable pulse = new Runnable() {
        @Override public void run() {
            if (!active) return;
            refreshStatus();
            if (online) onFix(Weather.latest(locations));
            handler.postDelayed(this, Math.min(10000L, 60000L - System.currentTimeMillis() % 60000L));
        }
    };

    DriverRail(View root, ThemeManager theme) {
        this.root = root;
        this.theme = theme;
        app = root.getContext().getApplicationContext();
        railTime = root.findViewById(R.id.rail_time);
        railTemp = root.findViewById(R.id.rail_temp);
        railSky = root.findViewById(R.id.rail_sky);
        statusAirplane = root.findViewById(R.id.status_airplane);
        statusGps = root.findViewById(R.id.status_gps);
        statusWifi = root.findViewById(R.id.status_wifi);
        statusBluetooth = root.findViewById(R.id.status_bluetooth);
        statusCell = root.findViewById(R.id.status_cell);
        navButtons = new ImageButton[]{
                root.findViewById(R.id.tab_panel),
                root.findViewById(R.id.tab_trips),
                root.findViewById(R.id.tab_apps),
                root.findViewById(R.id.tab_settings), root.findViewById(R.id.tab_controls)
        };
        statusGps.setOnClickListener(v -> SystemSettingsNavigator.gps(app));
        statusCell.setOnClickListener(v -> SystemSettingsNavigator.cell(app));
        locations = app.getSystemService(LocationManager.class);
        weather = new Weather(app);
        boolean vertical = root instanceof android.widget.ScrollView;
        View row = ((android.view.ViewGroup) root).getChildAt(0);
        // Cinco páginas, atalho de 48 dp, relógio e até quatro indicadores.
        int fixed = ThemeViews.dp(root, vertical ? 536 : 546);
        int maxPad = ThemeViews.dp(root, vertical ? 30 : 28);
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int length = vertical ? b - t : r - l;
            int pad = Math.max(0, Math.min((length - fixed) / 2, maxPad));
            if (vertical) row.setPadding(0, pad, 0, pad);
            else row.setPadding(pad, 0, pad, 0);
        });
    }

    static String clock(Date now, ThemeManager.Clock clock) {
        SimpleDateFormat fmt = clock == ThemeManager.Clock.H12 ? FORMAT_12.get() : FORMAT_24.get();
        java.util.Objects.requireNonNull(fmt).setTimeZone(java.util.TimeZone.getDefault());
        return fmt.format(now);
    }

    void apply(ThemeManager.Palette p) {
        palette = p;
        int fill = (p.surface & 0xffffff) | (theme.railAlpha() << 24);
        root.setBackground(ThemeViews.shape(root, fill, (p.border & 0xffffff) | 0x66000000, 32));
        int[][] states = {{android.R.attr.state_selected}, {}};
        ColorStateList tint = new ColorStateList(states, new int[]{p.ink, p.muted});
        ColorStateList rippleColor = ColorStateList.valueOf(p.light ? 0x22000000 : 0x33ffffff);
        for (ImageButton button : navButtons) {
            StateListDrawable faces = new StateListDrawable();
            faces.addState(states[0], ThemeViews.shape(button, p.accent, 0, 16));
            faces.addState(states[1], ThemeViews.shape(button, 0, 0, 16));
            button.setBackground(new android.graphics.drawable.RippleDrawable(rippleColor, faces, null));
            button.setImageTintList(tint);
        }
        railTime.setTextColor(p.text);
        railTemp.setTextColor(p.text);
        railSky.setColorFilter(p.accent);
        display();
    }

    void start() {
        active = true;
        handler.removeCallbacks(pulse);
        pulse.run();
    }

    void stop() {
        active = false;
        handler.removeCallbacks(pulse);
    }

    void onFix(Location location) {
        if (active && online) weather.update(location, () -> handler.post(() -> {
            if (active) display();
        }));
    }

    static CharSequence clockLabel(Date now, ThemeManager.Clock mode) {
        String time = clock(now, mode);
        if (mode == ThemeManager.Clock.H24) return time;
        android.text.SpannableString label = new android.text.SpannableString(time);
        label.setSpan(new android.text.style.RelativeSizeSpan(.68f), time.length() - 2, time.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return label;
    }

    private void display() {
        ThemeManager.Clock mode = theme.clock();
        Date now = new Date();
        String formatted = clock(now, mode);
        if (!formatted.equals(lastClock) || mode != lastClockMode) {
            lastClock = formatted;
            lastClockMode = mode;
            railTime.setText(clockLabel(now, mode));
        }
        String degrees = weather.degrees();
        if (!degrees.contentEquals(railTemp.getText())) railTemp.setText(degrees);
        railSky.setImageResource(weather.icon());
    }

    private void status(ImageView icon, String name, Boolean on, int mode) {
        boolean activeFlag = Boolean.TRUE.equals(on);
        boolean show = mode != 2 && (activeFlag || mode == 1 && icon != statusAirplane);
        int nextVis = show ? View.VISIBLE : View.GONE;
        if (icon.getVisibility() != nextVis) icon.setVisibility(nextVis);
        if (palette != null) icon.setColorFilter(activeFlag ? palette.accent : palette.muted);
        icon.setAlpha(activeFlag ? 1f : .68f);
        icon.setContentDescription(name + (on == null ? " indisponível" : on ? " ativo" : " inativo"));
    }

    void refreshStatus() {
        display();
        Boolean gps = null, wifi = null, cell = null, bluetooth = null;
        online = false;
        try {
            if (locations != null) gps = locations.isProviderEnabled(LocationManager.GPS_PROVIDER);
        } catch (RuntimeException restricted) { gps = null; }
        try {
            ConnectivityManager cm = app.getSystemService(ConnectivityManager.class);
            if (cm != null) {
                boolean w = false, c = false;
                for (Network network : cm.getAllNetworks()) {
                    NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                    if (caps == null) continue;
                    w |= caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
                    c |= caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
                }
                wifi = w;
                cell = c;
                NetworkCapabilities net = cm.getNetworkCapabilities(cm.getActiveNetwork());
                online = net != null && net.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            }
        } catch (RuntimeException restricted) { online = false; }
        try {
            BluetoothManager manager = app.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter != null && (android.os.Build.VERSION.SDK_INT < 31 ||
                    app.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                            == android.content.pm.PackageManager.PERMISSION_GRANTED)) bluetooth = adapter.isEnabled();
        } catch (RuntimeException restricted) { /* Bluetooth indisponível ou restrito. */ }
        boolean flight = false;
        try {
            flight = android.provider.Settings.Global.getInt(app.getContentResolver(),
                    android.provider.Settings.Global.AIRPLANE_MODE_ON, 0) == 1;
        } catch (RuntimeException restricted) { /* Sem acesso ao estado do sistema. */ }
        showConnections(gps, wifi, bluetooth, cell, flight);
    }

    void showConnections(Boolean gps, Boolean wifi, Boolean bluetooth, Boolean cell, boolean flight) {
        int mode = Travel.prefs(app).getInt("indicators", 0);
        status(statusAirplane, "Modo avião", flight, mode);
        status(statusGps, "GPS", gps, mode);
        status(statusWifi, "Wi-Fi", wifi, mode);
        status(statusBluetooth, "Bluetooth", demo && !flight ? Boolean.TRUE : bluetooth, mode);
        status(statusCell, "Sinal celular", cell, mode);
        if (flight) statusCell.setVisibility(View.GONE);
    }
}
