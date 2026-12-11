package com.bydmax.app;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.display.DisplayManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Environment;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Display;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.bydmax.app.flags.DashboardFeatureFlags;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.text.SimpleDateFormat;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class MainActivity extends ComponentActivity implements LocationListener {
    private static final int LOCATION_PERMISSION = 37;
    private static final int BYD_TELEMETRY_PERMISSION = 38;
    private static final long SAMPLE_MAX_AGE_MS = 5_000;
    private static final String PREFS = "painel";
    private static final String HISTORY = "resumo_gps";
    private static final int HISTORY_LIMIT = 30;
    private static final CatalogApp[] APPS = {
        new CatalogApp("Waze", "com.waze",
                "https://www.waze.com/live-map"),
        new CatalogApp("Google Maps", "com.google.android.apps.maps",
                "https://www.google.com/maps"),
        new CatalogApp("ABRP", "com.iat.abrp.abetterrouteplanner",
                "https://abetterrouteplanner.com/"),
        new CatalogApp("Spotify", "com.spotify.music",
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
    private boolean telemetryProbeRunning;
    private boolean immersive;
    private final OnBackPressedCallback exitImmersive = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            setDashboardImmersive(false);
        }
    };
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
        getWindow().setStatusBarColor(getColor(R.color.dash_background));
        getWindow().setNavigationBarColor(getColor(R.color.dash_background));
        locationManager = getSystemService(LocationManager.class);
        dashboard = new DashboardView(this, this::showDisplays, this::toggleDemo,
                this::enableGps, this::toggleRecording, this::previewEngine,
                index -> openCatalogApp(APPS[index]));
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

        if (!DashboardFeatureFlags.isAppsComposeEnabled()) {
            int[] appButtons = {R.id.app_waze, R.id.app_maps, R.id.app_abrp, R.id.app_spotify};
            for (int index = 0; index < APPS.length; index++) {
                CatalogApp app = APPS[index];
                dashboard.root.findViewById(appButtons[index])
                        .setOnClickListener(view -> openCatalogApp(app));
            }
        }
        setContentView(dashboard.root);
        findViewById(R.id.global_dock).setOnClickListener(view -> configureDock());
        findViewById(R.id.enter_immersive).setOnClickListener(view -> setDashboardImmersive(true));
        findViewById(R.id.exit_immersive).setOnClickListener(view -> setDashboardImmersive(false));
        getOnBackPressedDispatcher().addCallback(this, exitImmersive);

        if (state != null) {
            demo = state.getBoolean("demo");
            demoSpeed.setProgress(state.getInt("demoSpeed", 50));
            dashboard.selectTab(state.getInt("tab"));
            if (state.getBoolean("immersive")) setDashboardImmersive(true);
        }
        updateTrips();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("demo", demo);
        state.putInt("demoSpeed", demoSpeed.getProgress());
        state.putInt("tab", dashboard.selectedTab());
        state.putBoolean("immersive", immersive);
        super.onSaveInstanceState(state);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && immersive) updateSystemBars();
    }

    private void setDashboardImmersive(boolean enabled) {
        immersive = enabled;
        exitImmersive.setEnabled(enabled);
        dashboard.showImmersiveControls(enabled);
        updateSystemBars();
    }

    private void updateSystemBars() {
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(
                getWindow(), getWindow().getDecorView());
        if (immersive) {
            bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(WindowInsetsCompat.Type.systemBars());
        } else {
            bars.show(WindowInsetsCompat.Type.systemBars());
            bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_DEFAULT);
        }
    }

    private void refreshGauge() {
        dashboard.updateSpeed(shownSpeed, demo);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!DockOverlayService.active) DockOverlayService.recoverNavigationPolicy(this);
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
        if (code == BYD_TELEMETRY_PERMISSION) {
            readBydTelemetry();
            return;
        }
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

    private void configureDock() {
        boolean active = DockOverlayService.active;
        String message = "A barra aparece sobre outros apps e pode cobrir controles. Feche-a pelo botão ×. Para usar Voltar, Início e Recentes, habilite BYD Max em Acessibilidade.";
        if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) {
            message += "\n\nPara ocultar a barra nativa, conecte por ADB e execute:\nadb shell pm grant com.bydmax.app android.permission.WRITE_SECURE_SETTINGS";
        }
        new AlertDialog.Builder(this)
                .setTitle("Barra global")
                .setMessage(message)
                .setPositiveButton(active ? "Desligar" : "Ativar", (dialog, which) -> {
                    Intent service = new Intent(this, DockOverlayService.class);
                    if (active) {
                        stopService(service);
                    } else if (Settings.canDrawOverlays(this)) {
                        startForegroundService(service);
                    } else {
                        Intent settings = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName()));
                        boolean opened = open(settings) || open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
                        Toast.makeText(this, opened ? "Autorize e volte para ativar a barra"
                                : "Ajustes de sobreposição indisponíveis", Toast.LENGTH_LONG).show();
                    }
                })
                .setNeutralButton("Acessibilidade", (dialog, which) -> {
                    if (!open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) {
                        Toast.makeText(this, "Acessibilidade indisponível", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancelar", null).show();
    }

    private boolean open(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException error) {
            return false;
        }
    }

    private String describeCentral() {
        DisplayManager manager = getSystemService(DisplayManager.class);
        StringBuilder summary = new StringBuilder()
                .append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                .append(" · ").append(Build.DEVICE)
                .append("\nAndroid ").append(Build.VERSION.RELEASE)
                .append(" · API ").append(Build.VERSION.SDK_INT)
                .append("\nBuild ").append(Build.DISPLAY)
                .append("\nBuild incremental ").append(Build.VERSION.INCREMENTAL)
                .append("\nFingerprint ").append(Build.FINGERPRINT)
                .append("\nGPS ").append(hasGps() ? "disponível" : "indisponível")
                .append("\nSobreposição ").append(Settings.canDrawOverlays(this) ? "autorizada" : "sem autorização")
                .append("\n\nTelas expostas pelo Android");
        Display[] displays = manager.getDisplays();
        for (Display display : displays) {
            Display.Mode mode = display.getMode();
            summary.append("\nID ").append(display.getDisplayId()).append(" · ").append(display.getName())
                    .append(" · ").append(mode.getPhysicalWidth()).append(" × ").append(mode.getPhysicalHeight())
                    .append(" · flags 0x").append(Integer.toHexString(display.getFlags()));
        }
        if (displays.length == 0) summary.append("\nNenhuma.");
        return summary.toString();
    }

    private void showDisplays() {
        String summary = fullDiagnostic();
        new AlertDialog.Builder(this).setTitle("Diagnóstico da central")
                .setMessage(summary)
                .setNeutralButton("Teste DiLink", (dialog, which) -> startBydTelemetryProbe())
                .setPositiveButton("Permissões", (dialog, which) ->
                        open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))))
                .setNegativeButton("Fechar", null).show();
    }

    private String fullDiagnostic() {
        StringBuilder report = new StringBuilder("BYD Max ");
        try {
            android.content.pm.PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            report.append(info.versionName).append(" (").append(info.versionCode).append(")");
        } catch (PackageManager.NameNotFoundException error) {
            report.append("versão indisponível");
        }
        report
                .append("\nData local: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date()))
                .append("\n\n").append(describeCentral())
                .append("\n\nWRITE_SECURE_SETTINGS: ")
                .append(checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED
                        ? "concedida" : "não concedida");
        PowerManager power = getSystemService(PowerManager.class);
        report.append("\nBateria sem restrição: ")
                .append(power != null && power.isIgnoringBatteryOptimizations(getPackageName()) ? "sim" : "não");
        String enabled = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        report.append("\nAcessibilidade BYD Max: ")
                .append(enabled != null && enabled.contains(getPackageName() + "/.DockAccessibilityService")
                        ? "ativada" : "desativada");
        report.append("\nPacotes BYD:");
        for (String pkg : new String[]{"com.byd.containerservice", "com.byd.data.collect", "com.byd.vehiclesettings"}) {
            try {
                getPackageManager().getApplicationInfo(pkg, 0);
                report.append("\n").append(pkg).append(": presente");
            } catch (PackageManager.NameNotFoundException error) {
                report.append("\n").append(pkg).append(": ausente ou oculto");
            }
        }
        appendPermissionLevels(report);
        appendCameras(report);
        return report.toString();
    }

    private void appendPermissionLevels(StringBuilder report) {
        report.append("\n\nProteção BYDAUTO GET/SET:");
        for (String domain : new String[]{"STATISTIC", "SPEED", "CHARGING", "GEARBOX", "BODYWORK",
                "AC", "INSTRUMENT", "PANORAMA", "SETTING", "DOOR_LOCK"}) {
            report.append("\n").append(domain).append(" GET ")
                    .append(permissionProtection("android.permission.BYDAUTO_" + domain + "_GET"))
                    .append(" · SET ").append(permissionProtection("android.permission.BYDAUTO_" + domain + "_SET"));
        }
    }

    private String permissionProtection(String name) {
        try {
            PermissionInfo info = getPackageManager().getPermissionInfo(name, 0);
            int base = info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE;
            String level = base == PermissionInfo.PROTECTION_NORMAL ? "normal"
                    : base == PermissionInfo.PROTECTION_DANGEROUS ? "dangerous"
                    : base == PermissionInfo.PROTECTION_SIGNATURE ? "signature" : "nível " + base;
            if ((info.protectionLevel & PermissionInfo.PROTECTION_FLAG_PRIVILEGED) != 0) level += "|privileged";
            return level + (checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
                    ? ", concedida" : ", não concedida");
        } catch (PackageManager.NameNotFoundException error) {
            return "não definida";
        } catch (RuntimeException error) {
            return "falha na consulta";
        }
    }

    private void appendCameras(StringBuilder report) {
        report.append("\n\nCâmeras visíveis ao Android:");
        try {
            CameraManager manager = getSystemService(CameraManager.class);
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics chars = manager.getCameraCharacteristics(id);
                Integer facing = chars.get(CameraCharacteristics.LENS_FACING);
                android.util.Size largest = null;
                android.hardware.camera2.params.StreamConfigurationMap map =
                        chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                if (map != null) {
                    android.util.Size[] outputs = map.getOutputSizes(android.graphics.SurfaceTexture.class);
                    if (outputs != null) for (android.util.Size size : outputs) {
                        if (largest == null || (long) size.getWidth() * size.getHeight()
                                > (long) largest.getWidth() * largest.getHeight()) largest = size;
                    }
                }
                report.append("\nID ").append(id).append(" · facing ")
                        .append(facing == null ? "?" : facing).append(" · maior ").append(largest);
            }
        } catch (Exception error) {
            report.append("\nFalha: ").append(error.getClass().getSimpleName());
        }
    }

    private void startBydTelemetryProbe() {
        readBydTelemetry();
    }

    private void readBydTelemetry() {
        if (isFinishing() || isDestroyed() || telemetryProbeRunning) return;
        telemetryProbeRunning = true;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Telemetria do carro")
                .setMessage("Consultando a central DiLink…")
                .setNeutralButton("Copiar relatório", null)
                .setNegativeButton("Salvar .txt", null)
                .setPositiveButton("Fechar", null)
                .show();
        Button copyReport = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        Button saveReport = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        copyReport.setEnabled(false);
        saveReport.setEnabled(false);
        Runnable timeout = () -> {
            if (dialog.isShowing()) dialog.setMessage("A central ainda não respondeu à leitura.");
        };
        handler.postDelayed(timeout, 5_000);
        Context context = getApplicationContext();
        String central = fullDiagnostic();
        new Thread(() -> {
            String result = central + "\n\n" + BydTelemetryProbe.read(context);
            runOnUiThread(() -> {
                handler.removeCallbacks(timeout);
                telemetryProbeRunning = false;
                if (!isFinishing() && !isDestroyed() && dialog.isShowing()) {
                    dialog.setMessage(result);
                    copyReport.setEnabled(true);
                    saveReport.setEnabled(true);
                    saveReport.setOnClickListener(view -> saveDiagnostic(result));
                    copyReport.setOnClickListener(view -> {
                        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
                        clipboard.setPrimaryClip(ClipData.newPlainText("Diagnóstico DiLink", result));
                        Toast.makeText(this, "Relatório copiado", Toast.LENGTH_SHORT).show();
                    });
                }
            });
        }, "byd-telemetry-probe").start();
    }

    private void saveDiagnostic(String report) {
        File documents = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (documents == null || (!documents.exists() && !documents.mkdirs())) {
            Toast.makeText(this, "Pasta Documents indisponível", Toast.LENGTH_LONG).show();
            return;
        }
        String time = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
        File output = new File(documents, "bydmax-diagnostico-" + time + ".txt");
        try (FileOutputStream stream = new FileOutputStream(output)) {
            stream.write(report.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Toast.makeText(this, output.getAbsolutePath(), Toast.LENGTH_LONG).show();
        } catch (IOException error) {
            Toast.makeText(this, "Falha ao salvar " + error.getClass().getSimpleName(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private static final class CatalogApp {
        final String name;
        final String packageName;
        final String webUrl;

        CatalogApp(String name, String packageName, String webUrl) {
            this.name = name;
            this.packageName = packageName;
            this.webUrl = webUrl;
        }
    }
}
