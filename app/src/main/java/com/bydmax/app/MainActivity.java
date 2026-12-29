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
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.text.SimpleDateFormat;
import java.io.File;
import java.io.IOException;

public final class MainActivity extends ComponentActivity implements LocationListener {
    private static final int LOCATION_PERMISSION = 37;
    private static final int BYD_TELEMETRY_PERMISSION = 38;
    private static final long SAMPLE_MAX_AGE_MS = 5_000;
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

    private final VehicleRepository mockRepository = new MockVehicleRepository(() -> shownSpeed);
    private VehicleSnapshot latestVehicle;
    private Location lastLocation;
    private final java.util.function.Consumer<VehicleSnapshot> reading = snapshot -> {
        if(!resumed || demo)return;
        latestVehicle=snapshot;
        LocalAutomationEngine.shared(this).dispatchVehicleSnapshot(snapshot, false);
        if(ValetManager.shared(this).isActive() && snapshot != null){
            Double spd = snapshot.speed;
            Double odo = snapshot.odometer;
            BydMaxDatabase.IO.execute(() -> ValetManager.shared(this).recordTelemetry(spd, odo));
        }
        if(this.detail==8 && this.customization!=null) this.customization.signalLabels();
        refreshGauge();
    };
    private final Runnable telemetryTick = new Runnable() {
        @Override public void run() {
            refreshGauge();
            dashboard.vehicle.checkDock();
            VehicleCommandController.shared.expire(SystemClock.elapsedRealtime());
            if (detail == 5 && customization != null) customization.refreshDock();
            boolean recording = TelemetryService.active;
            long currentRevision = TelemetryService.revision.get();
            if(tripRevision != currentRevision) {
                tripRevision = currentRevision;
                updateTrips();
            }
            String label = recording ? "Parar gravação" : "● Gravar viagem";
            recordingButton.setContentDescription(recording ? label+" · "+autoStatus() : label);
            if (!label.contentEquals(recordingButton.getText())) {
                recordingButton.setText(label);
                if (!recording) updateTrips();
            }
            handler.postDelayed(this, 1500);
        }
    };
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable expireReading = () -> {
        shownSpeed = -1;
        refreshGauge();
        status.setText(R.string.gps_waiting);
    };

    private final ReleaseNotice notice=new ReleaseNotice();
    void releaseNotes(){notice.show(this,theme,true);}
    private ThemeManager theme;
    private HomeShellBridge homeShell;
    private android.widget.FrameLayout welcomeOverlayHost;
    private final OnBackPressedCallback carPlayBack = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            if (homeShell != null) homeShell.setRoute(com.bydmax.app.ui.shell.ShellRoute.HOME);
        }
    };
    android.widget.FrameLayout welcomeHost() { return welcomeOverlayHost; }
    void onWelcomeVisibilityChanged(boolean visible) { /* reservado para foco/acessibilidade */ }
    private void syncHomeShellVisibility() {
        if (homeShell == null || dashboard == null) return;
        boolean show = dashboard.selectedTab() == 0 && !ValetManager.shared(this).isActive();
        homeShell.setVisible(show);
        carPlayBack.setEnabled(show && homeShell.getRoute() == com.bydmax.app.ui.shell.ShellRoute.CARPLAY);
    }
    ValetUi.ActiveScreen valetActiveScreen;
    private Personalization customization;
    private WallpaperModel photos;
    private final androidx.activity.result.ActivityResultLauncher<Intent> document =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        Intent data = result.getData();
                        if (result.getResultCode() != RESULT_OK || data == null || data.getData() == null) return;
                        photos.request(theme, data.getData());
                    });

    void pickWallpaper() {
        Uri gallery = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        Intent pick = new Intent(Intent.ACTION_PICK, gallery)
                .setDataAndType(gallery, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            document.launch(pick);
            return;
        } catch (ActivityNotFoundException noGallery) {
            try {
                document.launch(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .putExtra(Intent.EXTRA_LOCAL_ONLY, true).setType("image/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                return;
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                // Ambos os seletores indisponíveis.
            }
        } catch (SecurityException denied) {
            Toast.makeText(this, "A central negou acesso à galeria.", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "Seletor de imagens indisponível.", Toast.LENGTH_LONG).show();
    }

    boolean simulating() { return demo; }
    Signals signals() {
        if(latestVehicle==null || latestVehicle.signals==null ||
                SystemClock.elapsedRealtime()-latestVehicle.capturedAt>5000) return new Signals();
        return latestVehicle.signals;
    }

    private int detail;
    Journal journal;
    private long tripRevision;
    private boolean clusterAutoStartFired;
    void refreshSection() { if(detail!=0) showDetail(detail); updateTrips(); refreshGauge(); }

    private static final int[] SECTIONS = {0, R.id.personalize, R.id.hidden_apps, R.id.gauge_settings,
            R.id.rail_settings, R.id.global_dock, R.id.about, R.id.open_diagnostics,
            R.id.signals,R.id.trip_options,R.id.units,R.id.connections,R.id.privacy,
            R.id.automation,R.id.valet_mode,R.id.adb_bootstrap,R.id.secondary_display,R.id.apple_carplay};
    private static final String[] TITLES = {"", "Tela e Tema", "Aplicativos", "Painel e Velocímetro",
            "Barra de Status", "Barra de Tarefas", "Sobre", "Diagnóstico",
            "Telemetria","Viagens e Consumo","Unidades","Conectividade","Privacidade",
            "Automação","Modo Valet","ADB Local","Tela Secundária","Apple CarPlay"};
    private static final String[] HINTS = {"", "Aparência, cor e fundo", "Apps ocultos", "Prévia e estilo",
            "Relógio e transparência", "Navegação, clima e mídia", "BYD Max", "Teste DiLink",
            "Sinais e cards","Gravação, tarifas e marcos","Medidas e consumo","Redes, GPS e Bluetooth","Trajetos e mapas",
            "Regras offline e safe_zones","PIN local e bloqueio","Bootstrap 127.0.0.1:5555","Cluster, modos e temas","Conexão, tela e ajustes"};
    private static final int[] ICONS = {0,R.drawable.dock_theme,R.drawable.rail_apps,R.drawable.rail_panel,
            R.drawable.dock_rail,R.drawable.dock_bar,R.drawable.dock_info,R.drawable.rail_settings,
            R.drawable.rail_panel,R.drawable.rail_trips,R.drawable.dock_rail,R.drawable.rail_wifi,R.drawable.dock_info,
            R.drawable.rail_controls,R.drawable.rail_settings,R.drawable.rail_settings,R.drawable.rail_panel,R.drawable.rail_wifi};

    private void paintCategories(ThemeManager.Palette p) {
        for (int i=1; i<SECTIONS.length; i++) {
            View row = findViewById(SECTIONS[i]);
            boolean selected = i == detail;
            row.setSelected(selected);
            row.setBackground(ThemeViews.shape(row,selected ? p.accent : 0,0,12));
            android.widget.ImageView icon = row.findViewById(R.id.category_icon);
            icon.setImageResource(ICONS[i]);
            icon.setColorFilter(selected ? p.ink : p.accent);
            TextView title = row.findViewById(R.id.category_title);
            title.setText(TITLES[i]);
            title.setTextColor(selected ? p.ink : p.text);
            TextView hint = row.findViewById(R.id.category_hint);
            hint.setText(HINTS[i]);
            hint.setTextColor(selected ? p.ink : p.muted);
            TextView arrow = row.findViewById(R.id.category_arrow);
            arrow.setTextColor(selected ? p.ink : p.muted);
            if (i == 6) { arrow.setText(installedVersion()); arrow.setTextSize(12); }
            row.findViewById(R.id.category_line).setBackgroundColor((p.text & 0xffffff) | 0x20000000);
        }
    }

    private long gpsMovingUntil;
    private final OnBackPressedCallback valetBack = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            // Bloqueia saída acidental enquanto a tela ativa do Modo Valet estiver visível.
        }
    };
    private final OnBackPressedCallback backDetail = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() { settingsHome(); }
    };

    void settingsHome() { showDetail(0); }

    private boolean splitSettings() {
        android.content.res.Configuration config = getResources().getConfiguration();
        return config.screenWidthDp >= 720 ||
                config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    }

    void enterSettings() {
        if (splitSettings() && detail == 0) {
            showDetail(ValetManager.shared(this).isActive() ? 14 : 1);
        }
    }

    private void showDetail(int page) {
        if (page != 0 && page != 14 && ValetManager.shared(this).isActive()) {
            ValetUi.requireUnlock(this, ValetManager.shared(this), () -> showDetailUnlocked(page));
            return;
        }
        showDetailUnlocked(page);
    }

    private void showDetailUnlocked(int page) {
        boolean split = splitSettings();
        detail = page;
        backDetail.setEnabled(!split && page != 0);
        findViewById(R.id.settings_home).setVisibility(split || page == 0 ? View.VISIBLE : View.GONE);
        findViewById(R.id.settings_detail).setVisibility(page == 0 ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams)findViewById(R.id.settings_detail).getLayoutParams();
        params.setMarginStart(split ? ThemeViews.dp(dashboard.root,12) : 0);
        findViewById(R.id.settings_detail).setLayoutParams(params);
        findViewById(R.id.settings_back).setVisibility(split ? View.GONE : View.VISIBLE);
        ((TextView)findViewById(R.id.detail_title)).setText(TITLES[page]);
        findViewById(R.id.detail_scroll).scrollTo(0,0);
        LinearLayout body = findViewById(R.id.settings_body);
        dashboard.launcher.hiddenPage(null);
        body.removeAllViews();
        customization = null;
        if (page == 1 || page >= 3) {
            customization = new Personalization(this, theme, page);
            body.addView(customization.sheet);
        }
        if (page == 2) {
            customization=new Personalization(this,theme,page);
            body.addView(customization.sheet);
            LinearLayout hidden=new LinearLayout(this);
            hidden.setOrientation(LinearLayout.VERTICAL);
            body.addView(hidden);
            dashboard.launcher.hiddenPage(hidden);
        }
        paintTheme();
    }

    void leavingSettings() { if (detail != 0) settingsHome(); }

    public boolean moving() {
        long now = SystemClock.elapsedRealtime();
        return now < gpsMovingUntil || confirmedMotion(latestVehicle, now);
    }

    static boolean confirmedMotion(VehicleSnapshot v, long now) {
        return v != null && now >= v.capturedAt && now - v.capturedAt < SAMPLE_MAX_AGE_MS
                && v.speed != null && Double.isFinite(v.speed) && v.speed > 0;
    }

    void cancelWallpaper() { photos.cancel(); }

    void refreshTheme() {
        photos.refresh(theme);
        paintTheme();
    }

    private void paintTheme() {
        ThemeManager.Palette p = theme.resolve(getResources().getConfiguration().uiMode);
        android.graphics.Bitmap wallpaper = photos.current();
        if (photos.failed) {
            photos.failed = false;
            Toast.makeText(this, "Não foi possível abrir a imagem. Fundo sólido aplicado. Escolha outra imagem local.",
                    Toast.LENGTH_LONG).show();
        }
        dashboard.root.setBackground(theme.backdrop(p, wallpaper));
        dashboard.applyTheme(p, theme.gauge());
        paintCategories(p);
        if (resumed) dashboard.rail.refreshStatus();
        boolean valetActive = ValetManager.shared(this).isActive();
        int barColor = valetActive ? ValetUi.resolveActiveTheme(p).background : p.base;
        if (valetActiveScreen != null) valetActiveScreen.applyTheme(p);
        if (homeShell != null) homeShell.updateBackdrop(p, wallpaper);
        getWindow().setStatusBarColor(barColor);
        getWindow().setNavigationBarColor(barColor);
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(p.light);
        bars.setAppearanceLightNavigationBars(p.light);
        if (customization != null) customization.render(p, wallpaper);
    }

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        // Proteção de Display 0: realoca caso abra acidentalmente em display secundário
        if (Build.VERSION.SDK_INT >= 30) {
            Display currentDisplay = null;
            try {
                currentDisplay = getDisplay();
            } catch (UnsupportedOperationException ignored) {
                // Contexto ainda não associado a display (ex.: ambiente Robolectric)
            }
            if (currentDisplay != null && currentDisplay.getDisplayId() != Display.DEFAULT_DISPLAY) {
                Intent relaunch = new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                android.app.ActivityOptions opts = android.app.ActivityOptions.makeBasic()
                        .setLaunchDisplayId(Display.DEFAULT_DISPLAY);
                startActivity(relaunch, opts.toBundle());
                finish();
                return;
            }
        } else if (Build.VERSION.SDK_INT >= 26) {
            WindowManager wm = getSystemService(WindowManager.class);
            Display currentDisplay = wm != null ? wm.getDefaultDisplay() : null;
            if (currentDisplay != null && currentDisplay.getDisplayId() != Display.DEFAULT_DISPLAY) {
                Intent relaunch = new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                android.app.ActivityOptions opts = android.app.ActivityOptions.makeBasic()
                        .setLaunchDisplayId(Display.DEFAULT_DISPLAY);
                startActivity(relaunch, opts.toBundle());
                finish();
                return;
            }
        }

        VehicleCommandController.shared.connect(getApplicationContext());
        theme = new ThemeManager(this);
        photos = new androidx.lifecycle.ViewModelProvider(this).get(WallpaperModel.class);
        photos.changed = this::paintTheme;
        locationManager = getSystemService(LocationManager.class);
        dashboard = new DashboardView(this, theme, this::showDisplays, this::toggleDemo,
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
                VehicleCommandController.shared.simulation(true,value);
                refreshGauge();
            }
        });

        // Manter os mesmos limites úteis ao ocultar as barras do Android.
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        android.view.View content = dashboard.root;
        valetActiveScreen = new ValetUi.ActiveScreen(this,
                () -> ValetUi.promptDeactivate(this, ValetManager.shared(this), () -> {
                    refreshValetBanner();
                    refreshSection();
                }));
        android.widget.FrameLayout host = new android.widget.FrameLayout(this);
        host.addView(content, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        homeShell = new HomeShellBridge(
                this,
                theme,
                () -> dashboard.selectTab(2),
                () -> dashboard.openVehicle(0),
                () -> dashboard.openVehicle(1),
                route -> carPlayBack.setEnabled(
                        homeShell.getView().getVisibility() == View.VISIBLE &&
                                route == com.bydmax.app.ui.shell.ShellRoute.CARPLAY));
        dashboard.onTabChanged = tab -> syncHomeShellVisibility();
        host.addView(homeShell.getView(), new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        welcomeOverlayHost = new android.widget.FrameLayout(this);
        welcomeOverlayHost.setVisibility(View.GONE);
        host.addView(welcomeOverlayHost, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        host.addView(valetActiveScreen.root, new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        int margin = content.getPaddingLeft();
        int valetPad = ThemeViews.dp(valetActiveScreen.root, 32);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(host, (view, insets) -> {
            androidx.core.graphics.Insets stable = insets.getInsetsIgnoringVisibility(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            content.setPadding(margin + stable.left, margin + stable.top,
                    margin + stable.right, margin + stable.bottom);
            homeShell.getView().setPadding(stable.left, stable.top, stable.right, stable.bottom);
            welcomeOverlayHost.setPadding(stable.left, stable.top, stable.right, stable.bottom);
            valetActiveScreen.root.setPadding(valetPad + stable.left, valetPad + stable.top,
                    valetPad + stable.right, valetPad + stable.bottom);
            return insets;
        });
        setContentView(host);
        journal = new Journal(this);
        for (int i=1; i<SECTIONS.length; i++) {
            if(i==7 || i==15 || i==16 || i==17) continue;
            int section = i;
            findViewById(SECTIONS[i]).setOnClickListener(v -> showDetail(section));
        }
        findViewById(R.id.adb_bootstrap).setOnClickListener(v -> openAdbBootstrap());
        findViewById(R.id.secondary_display).setOnClickListener(v -> openSecondaryDisplay());
        findViewById(R.id.apple_carplay).setOnClickListener(v -> openAppleCarPlay());
        findViewById(R.id.settings_back).setOnClickListener(v -> settingsHome());
        QuickSettings quick = new QuickSettings(this, theme);
        findViewById(R.id.status_wifi).setOnClickListener(v -> quick.wifi());
        findViewById(R.id.status_bluetooth).setOnClickListener(v -> quick.bluetooth());
        findViewById(R.id.enter_immersive).setOnClickListener(view -> setDashboardImmersive(!immersive));
        getOnBackPressedDispatcher().addCallback(this, homeBack);
        homeBack.setEnabled(HomeMode.launched(getIntent()));
        getOnBackPressedDispatcher().addCallback(this, carPlayBack);
        getOnBackPressedDispatcher().addCallback(this, exitImmersive);
        getOnBackPressedDispatcher().addCallback(this, backDetail);
        getOnBackPressedDispatcher().addCallback(this, valetBack);

        if (state != null) {
            demo = state.getBoolean("demo");
            demoSpeed.setProgress(state.getInt("demoSpeed", 50));
            dashboard.vehicle.section=state.getInt("vehicleSection");
            dashboard.selectTab(state.getInt("tab"));
            if (state.getInt("detail") != 0) {
                showDetail(state.getInt("detail"));
            }
            ScrollView scroll = findViewById(R.id.page_scroll);
            scroll.post(() -> scroll.scrollTo(0,state.getInt("scroll")));

        }
        VehicleCommandController.shared.simulation(demo,demoSpeed.getProgress());
        if(state==null) openClimateIntent(getIntent());
        syncHomeShellVisibility();
        setDashboardImmersive(theme.fullscreen());
        updateTrips();
    }

    private final OnBackPressedCallback homeBack=new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() { dashboard.selectTab(0); }
    };

    @Override protected void onNewIntent(@androidx.annotation.NonNull Intent intent) {
        super.onNewIntent(intent);
        if (CLIMATE.equals(intent.getAction())) {
            openClimateIntent(intent);
            return;
        }
        setIntent(intent);
        homeBack.setEnabled(HomeMode.launched(intent));
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putInt("vehicleSection",dashboard.vehicle.section);
        state.putInt("detail", detail);

        state.putInt("scroll", findViewById(R.id.page_scroll).getScrollY());
        state.putBoolean("demo", demo);
        state.putInt("demoSpeed", demoSpeed.getProgress());
        state.putInt("tab", dashboard.selectedTab());

        super.onSaveInstanceState(state);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        EngineeringService.focus(this,hasFocus);
        if (hasFocus && immersive) updateSystemBars();
    }

    private void setDashboardImmersive(boolean enabled) {
        immersive = enabled;
        if(theme.fullscreen()!=enabled) theme.fullscreen(enabled);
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

    static final String CLIMATE="com.bydmax.app.CLIMATE";
    private void openClimateIntent(Intent intent) {
        if (intent!=null && CLIMATE.equals(intent.getAction())) dashboard.openVehicle(0);
    }

    void parkedDemo() { demoSpeed.setProgress(0); }

    private void openAdbBootstrap() {
        if (ValetManager.shared(this).isActive()) {
            ValetUi.requireUnlock(this, ValetManager.shared(this),
                    () -> startActivity(new Intent(this, com.bydmax.app.adb.AdbBootstrapActivity.class)));
            return;
        }
        startActivity(new Intent(this, com.bydmax.app.adb.AdbBootstrapActivity.class));
    }

    private void openSecondaryDisplay() {
        if (ValetManager.shared(this).isActive()) {
            ValetUi.requireUnlock(this, ValetManager.shared(this),
                    () -> startActivity(new Intent(this, com.bydmax.app.cluster.SecondaryDisplayActivity.class)));
            return;
        }
        startActivity(new Intent(this, com.bydmax.app.cluster.SecondaryDisplayActivity.class));
    }

    private void openAppleCarPlay() {
        if (ValetManager.shared(this).isActive()) {
            ValetUi.requireUnlock(this, ValetManager.shared(this),
                    () -> startActivity(new Intent(this, com.bydmax.app.carplay.CarPlayBridgeActivity.class)));
            return;
        }
        startActivity(new Intent(this, com.bydmax.app.carplay.CarPlayBridgeActivity.class));
    }

    private void refreshGauge() {
        boolean isMoving = moving();
        com.bydmax.app.adb.AdbBootstrapManager.updateVehicleMotion(
                latestVehicle == null ? null : latestVehicle.speed, isMoving);
        if (isMoving) dashboard.launcher.finishEditing();
        VehicleSnapshot currentSnap = demo ? mockRepository.read() : latestVehicle;
        dashboard.updateLiveSpeed(shownSpeed, currentSnap, demo);
        if (homeShell != null) {
            homeShell.updateTelemetry(currentSnap, shownSpeed >= 0 ? shownSpeed : null, demo);
        }
        if (valetActiveScreen != null) {
            ValetManager valet = ValetManager.shared(this);
            if (valet.isActive()) {
                Double liveSpeed = (latestVehicle != null && latestVehicle.speed != null)
                        ? latestVehicle.speed
                        : (shownSpeed >= 0 ? (double) shownSpeed : null);
                valetActiveScreen.updateSpeed(liveSpeed, valet.getSpeedLimitKmh());
            } else {
                valetActiveScreen.updateSpeed(null, valet.getSpeedLimitKmh());
            }
        }
    }

    void refreshValetBanner() {
        if (dashboard == null) return;
        ValetManager valet = ValetManager.shared(this);
        boolean active = valet.isActive();
        dashboard.showValetBanner(active, () -> ValetUi.promptDeactivate(this, valet, () -> {
            refreshValetBanner();
            refreshSection();
        }));
        valetBack.setEnabled(active);
        if (valetActiveScreen != null) {
            if (active) {
                valetActiveScreen.bind(valet);
                valetActiveScreen.applyTheme(theme.resolve(getResources().getConfiguration().uiMode));
                Double liveSpeed = (latestVehicle != null && latestVehicle.speed != null)
                        ? latestVehicle.speed
                        : (shownSpeed >= 0 ? (double) shownSpeed : null);
                valetActiveScreen.updateSpeed(liveSpeed, valet.getSpeedLimitKmh());
                valetActiveScreen.root.setVisibility(View.VISIBLE);
                dashboard.root.setVisibility(View.GONE);
            } else {
                valetActiveScreen.updateSpeed(null, valet.getSpeedLimitKmh());
                valetActiveScreen.root.setVisibility(View.GONE);
                dashboard.root.setVisibility(View.VISIBLE);
            }
        }
        syncHomeShellVisibility();
        paintTheme();
    }

    void requestValetLocationPermission() {
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION}, LOCATION_PERMISSION);
    }

    Location lastKnownLocation() {
        Location latest = lastLocation;
        if (locationManager != null && hasLocation()) {
            try {
                Location gps = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                if (gps != null && gps.hasAccuracy() && (latest == null || !latest.hasAccuracy()
                        || gps.getElapsedRealtimeNanos() > latest.getElapsedRealtimeNanos())) latest = gps;
            } catch (SecurityException | IllegalArgumentException ignored) { return null; }
        }
        return latest;
    }

    Double currentOdometerKm() {
        return latestVehicle == null ? null : latestVehicle.odometer;
    }

    @Override
    protected void onResume() {
        super.onResume();
        AutomationAlerts.attach(this);
        refreshTheme();
        refreshValetBanner();
        if (!DockOverlayService.active) DockOverlayService.recoverNavigationPolicy(this);
        com.bydmax.app.adb.AdbBootstrapManager.onAppResumed(this);
        if (!clusterAutoStartFired) {
            clusterAutoStartFired = true;
            handler.postDelayed(() -> {
                com.bydmax.app.cluster.engine.ClusterEngineRuntime rt =
                        com.bydmax.app.cluster.engine.ClusterEngineRuntime.shared(getApplicationContext());
                if (rt.getPrefs().getAutoStartEnabled() && rt.getPrefs().getClusterEnabled()) {
                    rt.startAsync(rt.getPrefs().getSelectedMode(), false, "main_on_resume");
                }
            }, 400L);
        }
        resumed = true;
        VehicleFeed.from(this).subscribe(reading);
        AutomationMonitorService.visibility(this, true);
        startTaskbar();
        dashboard.rail.start();
        dashboard.launcher.start();
        if (homeShell != null) homeShell.start();
        handler.post(telemetryTick);
        updateTrips();
        if (demo) showDemo();
        else { startGps(); arm(); }
        if (!ValetManager.shared(this).isActive()) notice.show(this,theme,false);
    }

    @Override
    protected void onPause() {
        resumed = false;
        AutomationMonitorService.visibility(this, false);
        VehicleFeed.from(this).unsubscribe(reading);
        dashboard.launcher.stop();
        dashboard.rail.stop();
        if (homeShell != null) homeShell.stop();
        engineSound.stop();
        handler.removeCallbacks(telemetryTick);
        stopGps();
        AutomationAlerts.detach(this);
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
            SystemSettingsNavigator.gps(this);
        } else {
            startGps();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == QuickSettings.CONNECT) {
            new QuickSettings(this, theme).showBluetooth();
            return;
        }
        if (code == BYD_TELEMETRY_PERMISSION) {
            readBydTelemetry();
            return;
        }
        if (code == LOCATION_PERMISSION && hasLocation() && resumed) {
            arm();
            startGps();
        } else if (code == LOCATION_PERMISSION && !hasLocation()) {
            status.setText(R.string.gps_permission_needed);
        }
    }

    private void startGps() {
        if (demo) return;
        gpsButton.setEnabled(true);
        if (!hasGps()) {
            status.setText(R.string.gps_unavailable_central);
            gpsButton.setText(R.string.gps_unavailable);
            gpsButton.setEnabled(false);
        } else if (!hasLocation()) {
            status.setText(R.string.gps_speed_label);
            gpsButton.setText(R.string.speed_allow_gps);
        } else if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            status.setText(R.string.gps_disabled);
            gpsButton.setText(R.string.gps_enable);
        } else {
            if (!listening) {
                try {
                    locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                            1_000L, 0f, this, Looper.getMainLooper());
                    listening = true;
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                } catch (IllegalArgumentException | SecurityException error) {
                    status.setText(R.string.gps_unavailable);
                    gpsButton.setText(R.string.gps_retry);
                    return;
                }
            }
            status.setText(shownSpeed < 0 ? R.string.gps_waiting : R.string.gps_speed_label);
            gpsButton.setText(R.string.gps_active);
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
    public void onLocationChanged(@androidx.annotation.NonNull Location location) {
        if (!listening) return;
        lastLocation = location;
        if (!demo) {
            double lat = location.getLatitude();
            double lng = location.getLongitude();
            LocalAutomationEngine.shared(this).dispatchGpsFix(lat, lng);
            if (ValetManager.shared(this).isActive()) {
                BydMaxDatabase.IO.execute(() -> ValetManager.shared(this).recordLocation(
                        location, LocalAutomationEngine.shared(this).store().activeZones()));
            }
        }

        if (!location.hasSpeed()) return;
        long ageMs = (SystemClock.elapsedRealtimeNanos() - location.getElapsedRealtimeNanos())
                / 1_000_000L;
        float metersPerSecond = location.getSpeed();
        if (ageMs < 0 || ageMs >= SAMPLE_MAX_AGE_MS || !Float.isFinite(metersPerSecond)
                || metersPerSecond < 0) return;
        gpsMovingUntil = metersPerSecond > 0 ? SystemClock.elapsedRealtime() + SAMPLE_MAX_AGE_MS - ageMs : 0;
        shownSpeed = Math.round(metersPerSecond * 3.6f);
        status.setText(R.string.gps_speed_label);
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
        if (!demo && TelemetryService.active) {
            Toast.makeText(this,"Encerre o monitoramento GPS antes de simular.",Toast.LENGTH_LONG).show();
            return;
        }
        engineSound.stop();
        latestVehicle=null;
        demo = !demo;
        if (demo) LocalAutomationEngine.shared(this).dispatchVehicleSnapshot(null, true);
        VehicleCommandController.shared.simulation(demo,demoSpeed.getProgress());
        AutomationMonitorService.sync(this);
        if (demo) {
            stopGps();
            showDemo();
        } else {
            dashboard.showMode(false);
            shownSpeed = -1;
            refreshGauge();
            updateTrips();
            startGps();
            arm();
        }
    }

    private void showDemo() {
        dashboard.showMode(true);
        status.setText(R.string.speed_drag_demo);
        shownSpeed = demoSpeed.getProgress();
        refreshGauge();
        updateTrips();
    }

    private void previewEngine() {
        if (demo && !engineSound.play()) {
            Toast.makeText(this, "Áudio indisponível", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onDestroy() {
        if(isFinishing() && demo) VehicleCommandController.shared.simulation(false,0);
        dashboard.launcher.close();
        photos.changed = null;

        notice.close();
        if (isFinishing()) {
            com.bydmax.app.cluster.ClusterPresentationManager.shared(this).detachAndDismiss();
            com.bydmax.app.cluster.ClusterDaemonManager.onAppFinish();
        }
        super.onDestroy();
    }

    private void toggleRecording() {
        Intent service = new Intent(this, TelemetryService.class);
        if (TelemetryService.active) {
            Travel.prefs(this).edit().putBoolean("auto",false).apply();
            stopService(service);
        } else if (listening && shownSpeed >= 0) {
            try { startForegroundService(service); }
            catch(RuntimeException denied) { Toast.makeText(this,"Gravação bloqueada pela central",Toast.LENGTH_LONG).show(); }
        } else {
            Toast.makeText(this, "Aguarde uma leitura válida do GPS", Toast.LENGTH_SHORT).show();
        }
    }

    private String autoStatus() {
        switch(TelemetryService.phase) {
            case MOVING: return "confirmando movimento";
            case RECORDING: return "gravando";
            case STOPPED: return "parada temporária";
            case LOST: return "GPS indisponível";
            default: return "aguardando";
        }
    }

    void automatic(boolean enabled) {
        if (enabled && (demo || TelemetryService.active)) {
            Toast.makeText(this,"Saia da simulação e encerre a viagem antes de ativar.",Toast.LENGTH_LONG).show();
            refreshSection();
            return;
        }
        Travel.prefs(this).edit().putBoolean("auto",enabled).apply();
        if (!enabled) stopService(new Intent(this,TelemetryService.class));
        else if (!hasLocation()) enableGps();
        else arm();
    }

    private void arm() {
        if(!demo && hasLocation() && !TelemetryService.active && Travel.prefs(this).getBoolean("auto",false)) {
            try { startForegroundService(new Intent(this,TelemetryService.class)); }
            catch(RuntimeException denied) { Toast.makeText(this,"Monitoramento bloqueado pela central",Toast.LENGTH_LONG).show(); }
        }
    }

    void showHistory(java.util.List<Long> ids,java.util.List<String> titles,java.util.List<String> descriptions) {
        dashboard.showTrips(ids.isEmpty()?"Nenhuma viagem registrada":"",
                titles.toArray(new String[0]), descriptions.toArray(new String[0]));
        LinearLayout rows=findViewById(R.id.trip_rows);
        for(int i=0;i<ids.size();i++) {
            int index=i;
            rows.getChildAt(i).setOnClickListener(v->RouteView.open(this,journal,ids.get(index),
                    titles.get(index),descriptions.get(index)));
        }
    }

    void updateTrips() {
        if (journal==null) return;
        if(!demo) { journal.refresh(); return; }
        journal.hide();
        UnitManager u=journal.units;
        dashboard.showTrips("Demonstração · valores ilustrativos",new String[]{"Percurso urbano","Rodovia","Percurso misto"},
                new String[]{u.format(18.4)+" · 36 min",u.format(62.8)+" · 58 min",u.format(27.1)+" · 42 min"});
    }

    private void startTaskbar() {
        if(!theme.taskbar() || DockOverlayService.active) return;
        try {
            if(DockAccessibilityService.current()!=null || Settings.canDrawOverlays(this))
                startForegroundService(new Intent(this,DockOverlayService.class));
        } catch(RuntimeException blocked) {
            Toast.makeText(this,"Barra de Tarefas indisponível",Toast.LENGTH_SHORT).show();
        }
    }

    void configureDock() {
        boolean active = theme.taskbar();
        String message = "Após atualizar o APK, abra o BYD Max antes de reativar BYD Max • Navegação em Acessibilidade. "
                + "Com o serviço conectado, use Voltar, Início e Recentes sem ADB. Sem ele, autorize a sobreposição. "
                + "A barra pode cobrir controles. Desative nas Configurações ou na notificação para desligar. "
                + "A ocultação automática depende da identificação da tela pela central.";
        new AlertDialog.Builder(this)
                .setTitle("Barra de Tarefas")
                .setMessage(message)
                .setPositiveButton(active ? "Desligar" : "Ativar", (dialog, which) -> {
                    theme.taskbar(!active);
                    Intent service = new Intent(this, DockOverlayService.class);
                    if (active) {
                        stopService(service);
                    } else if (DockAccessibilityService.current() != null || Settings.canDrawOverlays(this)) {
                        if (Build.VERSION.SDK_INT >= 33 &&
                                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 47);
                        }
                        startTaskbar();
                    } else {
                        Intent settings = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName()));
                        boolean opened = open(settings) || open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
                        Toast.makeText(this, opened ? "Autorize e volte para ativar a barra"
                                : "Ajustes de sobreposição indisponíveis", Toast.LENGTH_LONG).show();
                    }
                })
                .setNeutralButton(DockAccessibilityService.current()==null?"Alternativa Android · Acessibilidade":null, (dialog, which) -> SystemSettingsNavigator.access(this))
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
        if (ValetManager.shared(this).isActive()) {
            ValetUi.requireUnlock(this, ValetManager.shared(this), this::showDisplaysUnlocked);
            return;
        }
        showDisplaysUnlocked();
    }

    private void showDisplaysUnlocked() {
        String summary = fullDiagnostic();
        new AlertDialog.Builder(this).setTitle("Diagnóstico da central")
                .setMessage(summary)
                .setNeutralButton("Teste DiLink", (dialog, which) -> startBydTelemetryProbe())
                .setPositiveButton("Permissões", (dialog, which) ->
                        open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))))
                .setNegativeButton("Engenharia", (d,w) ->
                        startActivity(new Intent(this, EngineeringActivity.class))).show();
    }

    private String fullDiagnostic() {
        StringBuilder report = new StringBuilder("BYD Max ");
        try {
            android.content.pm.PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            long versionCode = android.os.Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
            report.append(info.versionName).append(" (").append(versionCode).append(")");
        } catch (PackageManager.NameNotFoundException error) {
            report.append("versão indisponível");
        }
        report.append("\n").append(DockMedia.diagnostic(this));
        report.append("\n").append(VehicleCommandController.shared.diagnostic());
        if (!demo && latestVehicle != null && SystemClock.elapsedRealtime() - latestVehicle.capturedAt <= 5000) {
            if (latestVehicle.engineVoiceSource != null)
                report.append("\ngetEngineSimulatorVoiceSource(): ").append(latestVehicle.engineVoiceSource);
            if (latestVehicle.operationMode != null)
                report.append("\ngetOperationMode(): ").append(latestVehicle.operationMode);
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
            int base = android.os.Build.VERSION.SDK_INT >= 28
                    ? info.getProtection()
                    : (info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE);
            String level = base == PermissionInfo.PROTECTION_NORMAL ? "normal"
                    : base == PermissionInfo.PROTECTION_DANGEROUS ? "dangerous"
                    : base == PermissionInfo.PROTECTION_SIGNATURE ? "signature" : "nível " + base;
            int flags = android.os.Build.VERSION.SDK_INT >= 28
                    ? info.getProtectionFlags()
                    : info.protectionLevel;
            if ((flags & PermissionInfo.PROTECTION_FLAG_PRIVILEGED) != 0) level += "|privileged";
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

    private String installedVersion() {
        try {
            String version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return version == null ? "—" : version;
        } catch (android.content.pm.PackageManager.NameNotFoundException unavailable) {
            return "—";
        }
    }

    private void startBydTelemetryProbe() {
        java.util.ArrayList<String> missing = new java.util.ArrayList<>();
        for (String domain : new String[]{"SPEED", "STATISTIC"}) {
            for (String suffix : new String[]{"_COMMON", "_GET"}) {
                String name = "android.permission.BYDAUTO_" + domain + suffix;
                try {
                    PermissionInfo info = getPackageManager().getPermissionInfo(name, 0);
                    if ((info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE)
                            == PermissionInfo.PROTECTION_DANGEROUS
                            && checkSelfPermission(name) != PackageManager.PERMISSION_GRANTED) {
                        missing.add(name);
                    }
                } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
                    // Continue o diagnóstico com as permissões existentes.
                }
            }
        }
        if (!missing.isEmpty()) {
            try {
                requestPermissions(missing.toArray(new String[0]), BYD_TELEMETRY_PERMISSION);
                return;
            } catch (SecurityException denied) {
                // A central pode restringir a solicitação mesmo em permissões de execução.
            }
        }
        readBydTelemetry();
    }

    private void readBydTelemetry() {
        if (isFinishing() || isDestroyed() || telemetryProbeRunning) return;
        if (EngineeringService.busy()) {
            android.widget.Toast.makeText(this,"Encerre a sessão de Engenharia primeiro",Toast.LENGTH_LONG).show();
            return;
        }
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
        new Thread(() -> {
            String message;
            try {
                String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date());
                File output = DiagnosticFile.save(getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
                        stamp, report);
                message = "Arquivo verificado na central · " + output.length() + " bytes\n\n"
                        + output.getAbsolutePath() + "\n\nConfira se a cópia no USB tem o mesmo tamanho.";
            } catch (IOException | RuntimeException error) {
                message = "Não foi possível confirmar a gravação. Use Copiar relatório.\n"
                        + error.getClass().getSimpleName() + " · " + error.getMessage();
            }
            String result = message;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    new AlertDialog.Builder(this).setTitle("Diagnóstico DiLink · R3")
                            .setMessage(result).setPositiveButton("OK", null).show();
                }
            });
        }, "byd-save-diagnostic").start();
    }



    @Override public boolean onKeyDown(int keyCode, android.view.KeyEvent event){
        EngineeringService.observeKey(this,event);
        return super.onKeyDown(keyCode,event);
    }
    @Override public boolean onKeyUp(int keyCode, android.view.KeyEvent event){
        EngineeringService.observeKey(this,event);
        return super.onKeyUp(keyCode,event);
    }
}
