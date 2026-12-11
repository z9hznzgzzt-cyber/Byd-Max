package com.bydmax.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class MainActivity extends Activity implements LocationListener {
    private static final int BACKGROUND = 0xff091115;
    private static final int SURFACE = 0xff132127;
    private static final int TEXT = 0xffedf5f2;
    private static final int MUTED = 0xffa9bcb9;
    private static final int ACCENT = 0xff9cecb8;
    private static final int LOCATION_PERMISSION = 37;
    private static final long SAMPLE_MAX_AGE_MS = 5_000;
    private static final String PREFS = "painel";
    private static final String DIAL = "mostrador_circular";
    private static final String HISTORY = "resumo_gps";
    private static final int HISTORY_LIMIT = 30;
    private static final CatalogApp[] APPS = {
        new CatalogApp("Waze", "Trânsito e navegação", "com.waze"),
        new CatalogApp("Google Maps", "Mapas e destinos", "com.google.android.apps.maps"),
        new CatalogApp("ABRP", "Rotas para elétricos", "com.iat.abrp.abetterrouteplanner"),
        new CatalogApp("Spotify", "Música e podcasts", "com.spotify.music")
    };

    private LocationManager locationManager;
    private TextView status;
    private Button gpsButton;
    private Button styleButton;
    private Button recordingButton;
    private SpeedGauge gauge;
    private int shownSpeed = -1;
    private boolean dial;
    private boolean listening;
    private boolean resumed;
    private boolean demo;
    private SeekBar demoSpeed;
    private long tripStart;
    private long tripStartWall;
    private Location previousTripFix;
    private double tripMeters;
    private int tripTopSpeed;
    private int tripSamples;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable expireReading = () -> {
        shownSpeed = -1;
        refreshGauge();
        status.setText("Aguardando leitura do GPS");
    };

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        locationManager = getSystemService(LocationManager.class);
        dial = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(DIAL, true);
        buildScreen();
    }

    private void buildScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BACKGROUND);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(20), dp(24), dp(24));
        scroll.addView(content);

        LinearLayout header = row();
        TextView title = label("BYD Max", 28, TEXT, true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        header.addView(button("Diagnóstico", this::showDisplays));
        content.addView(header);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setPadding(dp(12), dp(14), dp(12), dp(12));
        panel.setBackground(shape(SURFACE, 22));
        LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(-1, -2);
        panelParams.topMargin = dp(12);
        content.addView(panel, panelParams);

        status = label("", 15, MUTED, false);
        status.setGravity(Gravity.CENTER);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(status);
        gauge = new SpeedGauge();
        panel.addView(gauge, new LinearLayout.LayoutParams(-1, dp(182)));

        LinearLayout toggles = row();
        styleButton = button("", () -> {
            dial = !dial;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(DIAL, dial).apply();
            refreshGauge();
        });
        gpsButton = button("", this::enableGps);
        addWeighted(toggles, styleButton, 0);
        addWeighted(toggles, gpsButton, 8);
        panel.addView(toggles, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout actions = row();
        Button demoButton = button("Simular", () -> toggleDemo());
        recordingButton = button("Registrar trecho", this::toggleRecording);
        addWeighted(actions, demoButton, 0);
        addWeighted(actions, recordingButton, 8);
        addWeighted(actions, button("Histórico", this::showHistory), 8);
        content.addView(actions);

        demoSpeed = new SeekBar(this);
        demoSpeed.setMax(180);
        demoSpeed.setProgress(50);
        demoSpeed.setContentDescription("Velocidade simulada em quilômetros por hora");
        demoSpeed.setVisibility(View.GONE);
        demoSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (demo) {
                    shownSpeed = value;
                    refreshGauge();
                }
            }
        });
        content.addView(demoSpeed);

        TextView section = label("Apps", 21, TEXT, true);
        section.setPadding(0, dp(18), 0, dp(8));
        content.addView(section);
        for (int index = 0; index < APPS.length; index += 2) {
            LinearLayout appsRow = row();
            for (int offset = 0; offset < 2; offset++) {
                CatalogApp app = APPS[index + offset];
                addWeighted(appsRow, button(app.name + "\n" + app.description,
                        () -> openCatalogApp(app)), offset * 8);
            }
            content.addView(appsRow);
        }
        setContentView(scroll);
        refreshGauge();
    }

    private void refreshGauge() {
        styleButton.setText(dial ? "Visual digital" : "Visual circular");
        gauge.setContentDescription(shownSpeed < 0 ? "Velocidade GPS indisponível"
                : shownSpeed + " quilômetros por hora" + (demo ? ", simulação" : ", GPS"));
        gauge.invalidate();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (demo) showDemo();
        else startGps();
    }

    @Override
    protected void onPause() {
        resumed = false;
        finishTrip();
        stopGps();
        super.onPause();
    }

    private boolean hasLocation() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasGps() {
        return locationManager != null &&
                locationManager.getAllProviders().contains(LocationManager.GPS_PROVIDER);
    }

    private void enableGps() {
        if (!hasLocation()) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, LOCATION_PERMISSION);
        } else if (hasGps() && !locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            open(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        } else {
            startGps();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == LOCATION_PERMISSION && hasLocation() && resumed) {
            startGps();
        } else if (code == LOCATION_PERMISSION && !hasLocation()) {
            status.setText("Permita localização precisa para usar o velocímetro");
        }
    }

    private void startGps() {
        if (demo) return;
        gpsButton.setEnabled(true);
        if (!hasGps()) {
            status.setText("GPS indisponível nesta central");
            gpsButton.setText("GPS indisponível");
            gpsButton.setEnabled(false);
        } else if (!hasLocation()) {
            status.setText("Velocidade por GPS");
            gpsButton.setText("Permitir localização");
        } else if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            status.setText("A localização está desligada");
            gpsButton.setText("Ativar GPS");
        } else {
            if (!listening) {
                try {
                    locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                            1_000L, 0f, this, Looper.getMainLooper());
                    listening = true;
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                } catch (IllegalArgumentException | SecurityException error) {
                    status.setText("GPS indisponível");
                    gpsButton.setText("Tentar novamente");
                    return;
                }
            }
            status.setText(shownSpeed < 0 ? "Aguardando leitura do GPS" : "Velocidade por GPS");
            gpsButton.setText("GPS ativo");
            gpsButton.setEnabled(false);
        }
    }

    private void stopGps() {
        if (listening) {
            locationManager.removeUpdates(this);
            listening = false;
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        handler.removeCallbacks(expireReading);
        shownSpeed = -1;
        refreshGauge();
    }

    @Override
    public void onLocationChanged(Location location) {
        if (!listening || !location.hasSpeed()) return;
        long ageMs = (SystemClock.elapsedRealtimeNanos() - location.getElapsedRealtimeNanos())
                / 1_000_000L;
        float metersPerSecond = location.getSpeed();
        if (ageMs < 0 || ageMs >= SAMPLE_MAX_AGE_MS || !Float.isFinite(metersPerSecond)
                || metersPerSecond < 0) return;
        shownSpeed = Math.round(metersPerSecond * 3.6f);
        recordFix(location);
        status.setText("Velocidade por GPS");
        refreshGauge();
        handler.removeCallbacks(expireReading);
        handler.postDelayed(expireReading, SAMPLE_MAX_AGE_MS - ageMs);
    }

    @Override
    public void onProviderEnabled(String provider) {
        if (resumed) startGps();
    }

    @Override
    public void onProviderDisabled(String provider) {
        if (!listening) return;
        expireReading.run();
        startGps();
    }

    @Override
    public void onStatusChanged(String provider, int state, Bundle extras) {}

    private void toggleDemo() {
        finishTrip();
        demo = !demo;
        if (demo) {
            stopGps();
            showDemo();
        } else {
            demoSpeed.setVisibility(View.GONE);
            recordingButton.setEnabled(true);
            shownSpeed = -1;
            refreshGauge();
            startGps();
        }
    }

    private void showDemo() {
        demoSpeed.setVisibility(View.VISIBLE);
        recordingButton.setEnabled(false);
        gpsButton.setText("GPS pausado");
        gpsButton.setEnabled(false);
        status.setText("Simulação · toque em Simular para sair");
        shownSpeed = demoSpeed.getProgress();
        refreshGauge();
    }

    private void toggleRecording() {
        if (tripStart != 0) {
            finishTrip();
        } else if (listening && shownSpeed >= 0) {
            tripStart = SystemClock.elapsedRealtime();
            tripStartWall = System.currentTimeMillis();
            previousTripFix = null;
            tripMeters = 0;
            tripTopSpeed = 0;
            tripSamples = 0;
            recordingButton.setText("Encerrar trecho");
        } else {
            Toast.makeText(this, "Aguarde uma leitura válida do GPS", Toast.LENGTH_SHORT).show();
        }
    }

    private void recordFix(Location fix) {
        if (tripStart == 0 || !fix.hasAccuracy() || fix.getAccuracy() > 30f) return;
        long captured = fix.getElapsedRealtimeNanos();
        if (previousTripFix != null) {
            long interval = captured - previousTripFix.getElapsedRealtimeNanos();
            if (interval <= 0) return;
            if (interval <= SAMPLE_MAX_AGE_MS * 1_000_000L &&
                    fix.getSpeed() >= 1f && previousTripFix.getSpeed() >= 1f) {
                tripMeters += previousTripFix.distanceTo(fix);
            }
        }
        previousTripFix = fix;
        tripTopSpeed = Math.max(tripTopSpeed, shownSpeed);
        tripSamples++;
    }

    private JSONArray loadHistory() {
        try {
            return new JSONArray(getSharedPreferences(PREFS, MODE_PRIVATE).getString(HISTORY, "[]"));
        } catch (JSONException error) {
            return new JSONArray();
        }
    }

    private void finishTrip() {
        if (tripStart == 0) return;
        long seconds = (SystemClock.elapsedRealtime() - tripStart) / 1_000L;
        tripStart = 0;
        previousTripFix = null;
        recordingButton.setText("Registrar trecho");
        if (tripSamples < 2 || seconds < 2) {
            Toast.makeText(this, "Trecho sem leituras suficientes", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            JSONObject entry = new JSONObject().put("date", tripStartWall).put("seconds", seconds)
                    .put("meters", tripMeters).put("top", tripTopSpeed);
            JSONArray history = new JSONArray().put(entry);
            JSONArray saved = loadHistory();
            for (int index = 0; index < Math.min(saved.length(), HISTORY_LIMIT - 1); index++) {
                JSONObject previous = saved.optJSONObject(index);
                if (previous != null) history.put(previous);
            }
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(HISTORY, history.toString()).apply();
            Toast.makeText(this, "Trecho salvo", Toast.LENGTH_SHORT).show();
        } catch (JSONException error) {
            Toast.makeText(this, "Não foi possível salvar o trecho", Toast.LENGTH_SHORT).show();
        }
    }

    private void showHistory() {
        JSONArray history = loadHistory();
        StringBuilder summary = new StringBuilder();
        DateFormat dates = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        for (int index = 0; index < history.length(); index++) {
            JSONObject entry = history.optJSONObject(index);
            if (entry == null) continue;
            if (summary.length() > 0) summary.append("\n\n");
            long seconds = entry.optLong("seconds");
            summary.append(dates.format(new Date(entry.optLong("date")))).append('\n');
            summary.append(String.format(Locale.getDefault(), "%.2f km · %d min %02d s · pico %d km/h",
                    entry.optDouble("meters", 0) / 1_000.0, seconds / 60, seconds % 60, entry.optInt("top")));
        }
        if (summary.length() == 0) summary.append("Nenhum trecho GPS registrado.");
        new AlertDialog.Builder(this).setTitle("Histórico GPS").setMessage(summary)
                .setPositiveButton("Fechar", null).show();
    }

    private void openCatalogApp(CatalogApp app) {
        Intent installed = getPackageManager().getLaunchIntentForPackage(app.packageName);
        if (installed != null && open(installed)) return;

        Intent store = new Intent(Intent.ACTION_VIEW,
                Uri.parse("market://details?id=" + app.packageName));
        store.setPackage("com.android.vending");
        if (open(store)) return;

        if (!open(new Intent(Intent.ACTION_VIEW, Uri.parse(
                "https://play.google.com/store/apps/details?id=" + app.packageName)))) {
            Toast.makeText(this, "Nenhuma loja ou navegador disponível", Toast.LENGTH_LONG).show();
        }
    }

    private boolean open(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException error) {
            return false;
        }
    }

    private void showDisplays() {
        DisplayManager manager = getSystemService(DisplayManager.class);
        Display[] displays = manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        StringBuilder summary = new StringBuilder()
                .append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                .append("\nAndroid ").append(Build.VERSION.RELEASE)
                .append(" · API ").append(Build.VERSION.SDK_INT)
                .append("\nBuild ").append(Build.DISPLAY)
                .append("\nGPS ").append(hasGps() ? "disponível" : "indisponível")
                .append("\n\nTelas de apresentação");
        for (Display display : displays) {
            if (summary.length() > 0) summary.append('\n');
            summary.append(display.getName()).append(" · ").append(display.getDisplayId());
        }
        if (displays.length == 0) {
            summary.append("\nNenhuma tela extra exposta pelo Android.");
        }
        summary.append("\n\nO painel de instrumentos pode usar uma interface própria da central.");
        new AlertDialog.Builder(this).setTitle("Diagnóstico da central")
                .setMessage(summary).setPositiveButton("Fechar", null).show();
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private void addWeighted(LinearLayout layout, Button button, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
        params.setMargins(dp(margin), dp(3), 0, dp(3));
        layout.addView(button, params);
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        if (bold) label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return label;
    }

    private Button button(String name, Runnable clicked) {
        Button button = new Button(this);
        button.setText(name);
        button.setAllCaps(false);
        button.setTextSize(16);
        button.setTextColor(TEXT);
        button.setMinHeight(dp(52));
        button.setBackgroundTintList(ColorStateList.valueOf(SURFACE));
        button.setOnClickListener(view -> clicked.run());
        return button;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        return background;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static final class CatalogApp {
        final String name;
        final String description;
        final String packageName;

        CatalogApp(String name, String description, String packageName) {
            this.name = name;
            this.description = description;
            this.packageName = packageName;
        }
    }

    private final class SpeedGauge extends View {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();

        SpeedGauge() {
            super(MainActivity.this);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float x = getWidth() / 2f;
            float y = getHeight() / 2f + dp(10);
            if (dial) {
                float radius = Math.min(getWidth() / 2f - dp(12), dp(77));
                if (radius > 0) {
                    bounds.set(x - radius, y - radius, x + radius, y + radius);
                    ink.setStyle(Paint.Style.STROKE);
                    ink.setStrokeWidth(dp(7));
                    ink.setStrokeCap(Paint.Cap.ROUND);
                    ink.setColor(0xff32464b);
                    canvas.drawArc(bounds, 150, 240, false, ink);
                    if (shownSpeed > 0) {
                        ink.setColor(ACCENT);
                        canvas.drawArc(bounds, 150, Math.min(1f, shownSpeed / 180f) * 240,
                                false, ink);
                    }
                }
            }
            ink.setStyle(Paint.Style.FILL);
            ink.setTextAlign(Paint.Align.CENTER);
            ink.setTypeface(Typeface.create(dial ? "sans-serif-medium" : "monospace",
                    Typeface.NORMAL));
            ink.setTextSize(dp(dial ? 52 : 72));
            ink.setColor(shownSpeed < 0 ? MUTED : TEXT);
            canvas.drawText(shownSpeed < 0 ? "—" : Integer.toString(shownSpeed), x, y, ink);
            ink.setTypeface(Typeface.DEFAULT);
            ink.setTextSize(dp(14));
            ink.setColor(MUTED);
            canvas.drawText("km/h", x, y + dp(24), ink);
        }
    }
}
