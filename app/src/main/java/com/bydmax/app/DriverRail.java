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
    private final View root;
    private final ThemeManager theme;
    private final Weather weather;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Context app;
    private final LocationManager locations;
    private ThemeManager.Palette palette;
    boolean demo;
    private boolean active, online;
    private final Runnable pulse = new Runnable() {
        @Override public void run() {
            if (!active) return;
            refreshStatus();
            if (online) onFix(Weather.latest(locations));
            handler.postDelayed(this, Math.min(10000L, 60000L-System.currentTimeMillis()%60000L));
        }
    };

    DriverRail(View root, ThemeManager theme) {
        this.root = root;
        this.theme = theme;
        app = root.getContext().getApplicationContext();
        root.findViewById(R.id.status_gps).setOnClickListener(v->SystemSettingsNavigator.gps(app));
        root.findViewById(R.id.status_cell).setOnClickListener(v->SystemSettingsNavigator.cell(app));
        locations = app.getSystemService(LocationManager.class);
        weather = new Weather(app);
        boolean vertical = root instanceof android.widget.ScrollView;
        View row = ((android.view.ViewGroup) root).getChildAt(0);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            int length = vertical ? b-t : r-l;
            int fixed = ThemeViews.dp(root, vertical ? 400 : 410);
            int pad = Math.max(0, Math.min((length-fixed)/2, ThemeViews.dp(root, vertical ? 30 : 28)));
            if (vertical) row.setPadding(0,pad,0,pad);
            else row.setPadding(pad,0,pad,0);
        });
    }

    static String clock(Date now, ThemeManager.Clock clock) {
        return new SimpleDateFormat(clock == ThemeManager.Clock.H12 ? "h:mm a" : "HH:mm", Locale.US).format(now);
    }

    void apply(ThemeManager.Palette p) {
        palette = p;
        int fill = (p.surface & 0xffffff) | (theme.railAlpha() << 24);
        root.setBackground(ThemeViews.shape(root,fill,(p.border & 0xffffff) | 0x66000000,32));
        int[][] states = {{android.R.attr.state_selected},{}};
        for (int id : new int[]{R.id.tab_panel,R.id.tab_trips,R.id.tab_apps,R.id.tab_settings}) {
            ImageButton button = root.findViewById(id);
            StateListDrawable faces = new StateListDrawable();
            faces.addState(states[0],ThemeViews.shape(button,p.accent,0,16));
            faces.addState(states[1],ThemeViews.shape(button,0,0,16));
            button.setBackground(new android.graphics.drawable.RippleDrawable(
                    ColorStateList.valueOf(p.light ? 0x22000000 : 0x33ffffff),faces,null));
            button.setImageTintList(new ColorStateList(states,new int[]{p.ink,p.muted}));
        }
        ((TextView)root.findViewById(R.id.rail_time)).setTextColor(p.text);
        ((TextView)root.findViewById(R.id.rail_temp)).setTextColor(p.text);
        ((ImageView)root.findViewById(R.id.rail_sky)).setColorFilter(p.accent);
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
        String time = clock(now,mode);
        if (mode == ThemeManager.Clock.H24) return time;
        android.text.SpannableString label = new android.text.SpannableString(time);
        label.setSpan(new android.text.style.RelativeSizeSpan(.68f), time.length()-2, time.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return label;
    }

    private void display() {
        ((TextView)root.findViewById(R.id.rail_time)).setText(clockLabel(new Date(),theme.clock()));
        ((TextView)root.findViewById(R.id.rail_temp)).setText(weather.degrees());
        ((ImageView)root.findViewById(R.id.rail_sky)).setImageResource(weather.icon());
    }

    private void status(int id, String name, Boolean on) {
        ImageView icon = root.findViewById(id);
        int mode=Travel.prefs(app).getInt("indicators",0);
        boolean show=mode!=2 && (Boolean.TRUE.equals(on) || mode==1 && id!=R.id.status_airplane);
        icon.setVisibility(show ? View.VISIBLE : View.GONE);
        if (palette != null) icon.setColorFilter(Boolean.TRUE.equals(on)?palette.accent:palette.muted);
        icon.setAlpha(Boolean.TRUE.equals(on) ? 1f : .68f);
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
        } catch (RuntimeException restricted) { bluetooth = null; }
        boolean flight = false;
        try {
            flight = android.provider.Settings.Global.getInt(app.getContentResolver(),
                    android.provider.Settings.Global.AIRPLANE_MODE_ON, 0) == 1;
        } catch (RuntimeException restricted) { /* Sem acesso ao estado do sistema. */ }
        showConnections(gps,wifi,bluetooth,cell,flight);
    }

    void showConnections(Boolean gps, Boolean wifi, Boolean bluetooth, Boolean cell, boolean flight) {
        status(R.id.status_airplane,"Modo avião",flight);
        status(R.id.status_gps,"GPS",gps);
        status(R.id.status_wifi,"Wi-Fi",wifi);
        status(R.id.status_bluetooth,"Bluetooth",demo && !flight ? Boolean.TRUE : bluetooth);
        status(R.id.status_cell,"Sinal celular",cell);
        if(flight) root.findViewById(R.id.status_cell).setVisibility(View.GONE);
    }
}
