package com.bydmax.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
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
import android.view.WindowManager;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class MainActivity extends Activity implements LocationListener {
    private static final int LOCATION_PERMISSION = 37;
    private static final long SAMPLE_MAX_AGE_MS = 5_000;
    private static final String PREFS = "painel";
    private static final String HISTORY = "resumo_gps";
    private static final int HISTORY_LIMIT = 30;
    private static final CatalogApp[] APPS = {
        new CatalogApp("Waze", "Trânsito e navegação", "com.waze",
                "https://www.waze.com/live-map"),
        new CatalogApp("Google Maps", "Mapas e destinos", "com.google.android.apps.maps",
                "https://www.google.com/maps"),
        new CatalogApp("ABRP", "Rotas para elétricos", "com.iat.abrp.abetterrouteplanner",
                "https://abetterrouteplanner.com/"),
        new CatalogApp("Spotify", "Música e podcasts", "com.spotify.music",
                "https://open.spotify.com/")
    };

    private LocationManager locationManager;
    private TextView status;
    private Button gpsButton;
    private Button recordingButton;
    private DashboardView dashboard;
    private final EnginePreview engineSound = new EnginePreview();
    private int shownSpeed = -1;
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
        getWindow().setStatusBarColor(DashboardView.BACKGROUND);
        getWindow().setNavigationBarColor(DashboardView.BACKGROUND);
        locationManager = getSystemService(LocationManager.class);
        dashboard = new DashboardView(this, this::showDisplays, this::toggleDemo,
                this::enableGps, this::toggleRecording, this::previewEngine);
        status = dashboard.status;
        gpsButton = dashboard.gpsButton;
        recordingButton = dashboard.recordingButton;
        demoSpeed = dashboard.demoSpeed;
        demoSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (!demo) return;
                shownSpeed = value;
                refreshGauge();
            }
        });

        String[] names = new String[APPS.length];
        String[] descriptions = new String[APPS.length];
        Runnable[] actions = new Runnable[APPS.length];
        for (int index = 0; index < APPS.length; index++) {
            CatalogApp app = APPS[index];
            names[index] = app.name;
            descriptions[index] = app.description;
            actions[index] = () -> openCatalogApp(app);
        }
        dashboard.addApps(names, descriptions, actions);
        setContentView(dashboard.root);

        if (state != null) {
            demo = state.getBoolean("demo");
            demoSpeed.setProgress(state.getInt("demoSpeed", 50));
            dashboard.selectTab(state.getInt("tab"));
        }
        updateTrips();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("demo", demo);
        state.putInt("demoSpeed", demoSpeed.getProgress());
        state.putInt("tab", dashboard.selectedTab());
        super.onSaveInstanceState(state);
    }

    private void refreshGauge() {
        dashboard.updateSpeed(shownSpeed, demo);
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
        engineSound.stop();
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
            gpsButton.setText("Permitir GPS");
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
        engineSound.stop();
        demo = !demo;
        if (demo) {
            stopGps();
            showDemo();
        } else {
            dashboard.showMode(false);
            shownSpeed = -1;
            refreshGauge();
            updateTrips();
            startGps();
        }
    }

    private void showDemo() {
        dashboard.showMode(true);
        status.setText("Arraste para simular a velocidade");
        shownSpeed = demoSpeed.getProgress();
        refreshGauge();
        updateTrips();
    }

    private void previewEngine() {
        if (demo && !engineSound.play()) {
            Toast.makeText(this, "Áudio indisponível", Toast.LENGTH_SHORT).show();
        }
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
        recordingButton.setText("Registrar trecho GPS");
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
            updateTrips();
            Toast.makeText(this, "Trecho salvo", Toast.LENGTH_SHORT).show();
        } catch (JSONException error) {
            Toast.makeText(this, "Não foi possível salvar o trecho", Toast.LENGTH_SHORT).show();
        }
    }

    private void updateTrips() {
        if (demo) {
            dashboard.showTrips("Viagens de demonstração · custos ilustrativos",
                    new String[]{"Percurso urbano", "Rodovia", "Percurso misto"},
                    new String[]{"18,4 km · 36 min · 2,6 kWh · 0,4 L · R$ 5,00",
                            "62,8 km · 58 min · 4,1 kWh · 3,5 L · R$ 25,10",
                            "27,1 km · 42 min · 3,2 kWh · 0,7 L · R$ 7,40"});
            return;
        }
        JSONArray history = loadHistory();
        ArrayList<String> names = new ArrayList<>();
        ArrayList<String> details = new ArrayList<>();
        DateFormat dates = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        for (int index = 0; index < history.length(); index++) {
            JSONObject entry = history.optJSONObject(index);
            if (entry == null) continue;
            long seconds = entry.optLong("seconds");
            names.add(dates.format(new Date(entry.optLong("date"))));
            details.add(String.format(Locale.getDefault(), "%.2f km · %d min %02d s · pico %d km/h",
                    entry.optDouble("meters", 0) / 1_000.0, seconds / 60,
                    seconds % 60, entry.optInt("top")));
        }
        dashboard.showTrips(history.length() == 0 ? "Nenhum trecho GPS registrado" : "Histórico GPS",
                names.toArray(new String[0]), details.toArray(new String[0]));
    }

    private void openCatalogApp(CatalogApp app) {
        Intent installed = getPackageManager().getLaunchIntentForPackage(app.packageName);
        if (installed != null && open(installed)) return;

        new AlertDialog.Builder(this)
                .setTitle(app.name)
                .setMessage(installed == null ? "App não instalado neste dispositivo."
                        : "Não foi possível abrir o app instalado.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Abrir no navegador", (dialog, button) -> {
                    if (!open(new Intent(Intent.ACTION_VIEW, Uri.parse(app.webUrl)))) {
                        Toast.makeText(this, "Nenhum navegador disponível", Toast.LENGTH_LONG).show();
                    }
                })
                .show();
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

    private static final class CatalogApp {
        final String name;
        final String description;
        final String packageName;
        final String webUrl;

        CatalogApp(String name, String description, String packageName, String webUrl) {
            this.name = name;
            this.description = description;
            this.packageName = packageName;
            this.webUrl = webUrl;
        }
    }
}
