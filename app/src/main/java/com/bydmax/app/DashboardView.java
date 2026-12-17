package com.bydmax.app;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import com.bydmax.app.flags.DashboardFeatureFlags;
import com.bydmax.app.ui.apps.DashboardAppsComposeHost;
import com.bydmax.app.ui.apps.AppLauncher;

final class DashboardView {
    final View root;
    final TextView status;
    final Button gpsButton;
    final Button recordingButton;
    final SeekBar demoSpeed;
    private final Context context;
    private final LayoutInflater inflater;
    private final Button demoButton;
    private final Button soundButton;
    private final View[] tabs;
    final DriverRail rail;
    final AppLauncher launcher;
    private final View[] pages;
    private static final Signals EMPTY_SIGNALS = new Signals();
    private final TextView[] readings = new TextView[Signals.LABELS.length];
    private final UnitManager units;
    private final TextView mode;
    private final TextView telemetrySubtitle;
    private final TextView dmiModeBadge;
    private final TextView dmiTotalPower;
    private final TextView dmiBatteryPower;
    private final TextView dmiIcePower;
    private final Button tpmsUnitToggle;
    private final TextView[] tpmsWheels;
    private VehicleSnapshot lastSnapshot;
    private boolean lastDemo;
    private final SpeedGaugeView gauge;
    private final TextView tripStatus;
    private final LinearLayout trips;
    private final TextView recentTitle;
    private final View pageScroll;
    private final android.widget.Switch immersiveToggle;
    private final boolean hasEnergyPane;
    final VehiclePages vehicle;
    private boolean valetActive;
    private Runnable valetClick;
    private int selectedTab;
    private ThemeManager.Palette palette;
    private boolean simulated;
    private final java.util.WeakHashMap<TextView, Boolean> secondary = new java.util.WeakHashMap<>();

    void applyTheme(ThemeManager.Palette colors, ThemeManager.Gauge style) {
        palette = colors;
        paintChildren((ViewGroup) root);
        recentTitle.setCompoundDrawableTintList(
                android.content.res.ColorStateList.valueOf(colors.muted));
        rail.apply(colors);
        vehicle.theme(colors);
        launcher.applyPalette(colors);
        gauge.apply(colors, style);
        mode.setTextColor(simulated ? colors.demo : colors.accent);
        dmiModeBadge.setTextColor(colors.accent);
        dmiModeBadge.setBackground(ThemeViews.shape(dmiModeBadge, colors.button, colors.border, 12));
        android.content.res.ColorStateList tint = android.content.res.ColorStateList.valueOf(colors.accent);
        demoSpeed.setThumbTintList(tint);
        demoSpeed.setProgressTintList(tint);
    }

    private void paintChildren(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) paintView(group.getChildAt(i));
    }

    private void paintView(View view) {
        if (view == vehicle) return;
        if (view.getId() == R.id.driver_rail || view.getId() == R.id.launcher_grid) return;
        if (view instanceof androidx.compose.ui.platform.ComposeView) return;
        if (view instanceof Button) {
            if (view instanceof android.widget.Switch) {
                ((TextView)view).setTextColor(palette.text);
                ((android.widget.Switch)view).setThumbTintList(new android.content.res.ColorStateList(
                        new int[][]{{android.R.attr.state_checked},{}},new int[]{palette.accent,palette.muted}));
            } else ThemeViews.button((Button)view, palette);
        } else if (view instanceof TextView) {
            TextView label = (TextView)view;
            boolean subtle = secondary.computeIfAbsent(label,
                    v -> v.getCurrentTextColor() == context.getColor(R.color.dash_muted));
            label.setTextColor(subtle ? palette.muted : palette.text);
            if (label == mode) label.setBackground(ThemeViews.shape(view, palette.button, 0, 12));
        } else if (view instanceof ViewGroup) {
            if (view.getBackground() != null) {
                int surface = (palette.surface & 0x00ffffff) | 0xe8000000;
                view.setBackground(ThemeViews.shape(view, surface, palette.border, 16));
            }
            paintChildren((ViewGroup)view);
        }
    }

    DashboardView(MainActivity activity, ThemeManager theme, Runnable diagnose, Runnable toggleDemo, Runnable gps,
                  Runnable toggleRecording, Runnable playSound) {
        context = activity;
        inflater = activity.getLayoutInflater();
        root = inflater.inflate(R.layout.activity_dashboard, activity.findViewById(android.R.id.content), false);
        status = root.findViewById(R.id.gps_status);
        gpsButton = root.findViewById(R.id.enable_gps);
        recordingButton = root.findViewById(R.id.record_trip);
        demoSpeed = root.findViewById(R.id.demo_speed);
        demoButton = root.findViewById(R.id.toggle_demo);
        soundButton = root.findViewById(R.id.play_engine);
        mode = root.findViewById(R.id.source_mode);
        telemetrySubtitle = root.findViewById(R.id.telemetry_status);
        dmiModeBadge = root.findViewById(R.id.dmi_mode_badge);
        dmiTotalPower = root.findViewById(R.id.dmi_total_power);
        dmiBatteryPower = root.findViewById(R.id.dmi_battery_power);
        dmiIcePower = root.findViewById(R.id.dmi_ice_power);
        tpmsUnitToggle = root.findViewById(R.id.tpms_unit_toggle);
        tpmsWheels = new TextView[]{
                root.findViewById(R.id.tpms_fl), root.findViewById(R.id.tpms_fr),
                root.findViewById(R.id.tpms_rl), root.findViewById(R.id.tpms_rr)
        };
        gauge = root.findViewById(R.id.speed_gauge);
        tripStatus = root.findViewById(R.id.trip_status);
        trips = root.findViewById(R.id.trip_rows);
        recentTitle = root.findViewById(R.id.recent_title);
        pageScroll = root.findViewById(R.id.page_scroll);
        immersiveToggle = root.findViewById(R.id.enter_immersive);
        hasEnergyPane = root.findViewById(R.id.energy_pane) != null;
        tabs = new View[]{root.findViewById(R.id.tab_panel), root.findViewById(R.id.tab_trips),
                root.findViewById(R.id.tab_apps), root.findViewById(R.id.tab_settings),root.findViewById(R.id.tab_controls)};
        rail = new DriverRail(root.findViewById(R.id.driver_rail), theme);
        View legacyAppsPage = root.findViewById(R.id.page_apps);
        launcher = new AppLauncher(activity, legacyAppsPage);
        View appsPage;
        if (DashboardFeatureFlags.isAppsComposeEnabled()) {
            legacyAppsPage.setVisibility(View.GONE);
            ViewGroup parent = (ViewGroup) legacyAppsPage.getParent();
            int insertIndex = parent.indexOfChild(legacyAppsPage);
            View composeAppsPage = DashboardAppsComposeHost.createComposeView(context, launcher);
            composeAppsPage.setVisibility(View.GONE);
            parent.addView(composeAppsPage, insertIndex, legacyAppsPage.getLayoutParams());
            appsPage = composeAppsPage;
        } else {
            appsPage = legacyAppsPage;
        }
        vehicle = new VehiclePages(activity,root);
        vehicle.setId(R.id.page_controls);
        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(
                (LinearLayout.LayoutParams)root.findViewById(R.id.page_settings).getLayoutParams());
        ((ViewGroup)root).addView(vehicle,layout);
        pages = new View[]{root.findViewById(R.id.page_panel), root.findViewById(R.id.page_trips),
                appsPage, root.findViewById(R.id.page_settings), vehicle};
        units=new UnitManager(activity);
        tpmsUnitToggle.setOnClickListener(v -> {
            boolean psi = !units.prefs.getBoolean("tpms_psi", false);
            units.prefs.edit().putBoolean("tpms_psi", psi).apply();
            updateTpmsCard(lastSnapshot, lastDemo);
        });
        android.widget.GridLayout grid=root.findViewById(R.id.signal_grid);
        for(int i=0;i<readings.length;i++) {
            LinearLayout cell=new LinearLayout(activity);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setBackground(ThemeViews.shape(cell,context.getColor(R.color.dash_background),0,12));
            int pad=ThemeViews.dp(cell,9);
            cell.setPadding(pad,pad,pad,pad);
            TextView name=new TextView(activity);
            name.setText(Signals.LABELS[i]);
            name.setTextSize(12);
            name.setTextColor(context.getColor(R.color.dash_muted));
            cell.addView(name);
            TextView value=readings[i]=new TextView(activity);
            value.setTextSize(18);
            value.setSingleLine(true);
            value.setHorizontallyScrolling(false);
            value.setAutoSizeTextTypeUniformWithConfiguration(10,18,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            cell.addView(value,-1,ThemeViews.dp(cell,32));
            android.widget.GridLayout.LayoutParams lp=new android.widget.GridLayout.LayoutParams();
            lp.columnSpec=android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED,1f);
            lp.width=0;
            lp.setMargins(4,4,4,4);
            grid.addView(cell,lp);
        }

        root.findViewById(R.id.open_diagnostics).setOnClickListener(view -> diagnose.run());
        demoButton.setOnClickListener(view -> toggleDemo.run());
        gpsButton.setOnClickListener(view -> gps.run());
        recordingButton.setOnClickListener(view -> toggleRecording.run());
        soundButton.setOnClickListener(view -> playSound.run());
        for (int index = 0; index < tabs.length; index++) {
            final int position = index;
            tabs[index].setOnClickListener(view -> selectTab(position));
        }
        selectTab(0);
        showMode(false);
        updateSpeed(-1, false);
    }

    void showTrips(String title, String[] names, String[] details) {
        tripStatus.setText(title);
        tripStatus.setVisibility(title.isEmpty()?View.GONE:View.VISIBLE);
        trips.removeAllViews();
        for (int index = 0; index < names.length; index++) {
            View row = inflater.inflate(R.layout.dashboard_trip_item, trips, false);
            TextView name = row.findViewById(R.id.trip_name);
            TextView detail = row.findViewById(R.id.trip_details);
            name.setText(names[index]);
            detail.setText(details[index]);
            if (palette != null) paintChildren((ViewGroup)row);
            trips.addView(row);
        }
    }

    void showValetBanner(boolean active, Runnable onClick) {
        valetActive = active;
        valetClick = onClick;
        mode.setOnClickListener(active && onClick != null ? v -> onClick.run() : null);
        if (active) {
            mode.setText("Modo Valet ativo");
            if (palette != null) mode.setTextColor(palette.demo);
        }
    }

    void showMode(boolean demo) {
        mode.setText(valetActive ? "Modo Valet ativo" : (demo ? "DEMONSTRAÇÃO" : "GPS"));
        simulated = demo;
        rail.demo = demo;
        if (palette != null) rail.refreshStatus();
        if (palette != null) mode.setTextColor((valetActive || demo) ? palette.demo : palette.accent);
        demoButton.setText(demo ? "Sair da simulação" : "Simular");
        demoSpeed.setVisibility(demo ? View.VISIBLE : View.GONE);
        soundButton.setVisibility(demo ? View.VISIBLE : View.GONE);
        recordingButton.setVisibility(demo ? View.GONE : View.VISIBLE);
        gpsButton.setVisibility(demo ? View.GONE : View.VISIBLE);
    }

    void updateSpeed(int speed, boolean demo) {
        lastDemo = demo;
        gauge.setContentDescription(speed < 0 ? "Velocidade GPS indisponível"
                : units.speed(speed) + (demo ? ", simulação" : ", GPS"));
        gauge.setSpeed(speed);
        telemetrySubtitle.setText(demo ? R.string.telemetry_simulated : R.string.telemetry_unavailable);
        displaySignals(EMPTY_SIGNALS, demo);
        updateDmiCard(null, demo);
        updateTpmsCard(null, demo);
    }

    static String formatTpmsPressure(Double kpa, boolean psi) {
        if (kpa == null || !Double.isFinite(kpa) || kpa < 0) return "—";
        java.util.Locale ptBr = java.util.Locale.forLanguageTag("pt-BR");
        if (psi) return String.format(ptBr, "%.1f PSI", kpa * 0.145038);
        return String.format(ptBr, "%.0f kPa", kpa);
    }

    private void updateDmiCard(VehicleSnapshot snapshot, boolean demo) {
        java.util.Locale ptBr = java.util.Locale.forLanguageTag("pt-BR");
        if (demo) {
            setTextIfChanged(dmiModeBadge, "HEV Paralelo");
            setTextIfChanged(dmiTotalPower, "36,0 kW");
            setTextIfChanged(dmiBatteryPower, "14,5 kW · Descarga");
            setTextIfChanged(dmiIcePower, "1800 rpm · 21,5 kW");
            return;
        }
        DmiPowertrainMapper.State dmi = snapshot == null ? null : snapshot.dmi;
        if (dmi == null) {
            setTextIfChanged(dmiModeBadge, "—");
            setTextIfChanged(dmiTotalPower, "—");
            setTextIfChanged(dmiBatteryPower, "—");
            setTextIfChanged(dmiIcePower, "—");
            return;
        }
        setTextIfChanged(dmiModeBadge, dmi.mode.label);
        setTextIfChanged(dmiTotalPower, dmi.totalPowerKw == null ? "—"
                : String.format(ptBr, "%.1f kW", dmi.totalPowerKw));
        if (dmi.batteryPowerKw == null) {
            setTextIfChanged(dmiBatteryPower, "—");
        } else {
            String dir = dmi.batteryPowerKw < -0.1 ? " · Regen" : dmi.batteryPowerKw > 0.1 ? " · Descarga" : "";
            setTextIfChanged(dmiBatteryPower, String.format(ptBr, "%.1f kW%s", dmi.batteryPowerKw, dir));
        }
        if (dmi.engineRpm == null) {
            setTextIfChanged(dmiIcePower, "—");
        } else if (dmi.clutchCoupled && dmi.iceWheelPowerKw != null) {
            setTextIfChanged(dmiIcePower, String.format(ptBr, "%d rpm · %.1f kW",
                    Math.round(dmi.engineRpm), dmi.iceWheelPowerKw));
        } else if (dmi.evRpmMode || dmi.engineRpm == 0.0) {
            setTextIfChanged(dmiIcePower, "0 rpm (EV)");
        } else {
            setTextIfChanged(dmiIcePower, String.format(ptBr, "%d rpm", Math.round(dmi.engineRpm)));
        }
    }

    private void updateTpmsCard(VehicleSnapshot snapshot, boolean demo) {
        boolean psi = units.prefs.getBoolean("tpms_psi", false);
        setTextIfChanged(tpmsUnitToggle, psi ? "PSI" : "kPa");
        VehicleSignalCatalog[] keys = {
                VehicleSignalCatalog.TYRE1, VehicleSignalCatalog.TYRE2,
                VehicleSignalCatalog.TYRE3, VehicleSignalCatalog.TYRE4
        };
        double[] sampleKpa = {240.0, 240.0, 238.0, 238.0};
        for (int i = 0; i < tpmsWheels.length; i++) {
            Double kpa = demo ? Double.valueOf(sampleKpa[i]) : (snapshot == null ? null : snapshot.value(keys[i]));
            setTextIfChanged(tpmsWheels[i], formatTpmsPressure(kpa, psi));
        }
    }

    private static void setTextIfChanged(TextView view, String text) {
        if (!text.contentEquals(view.getText())) view.setText(text);
    }

    private void displaySignals(Signals signals, boolean demo) {
        for (int i = 0; i < readings.length; i++) {
            int nextVis = signals.visible(units.prefs, i, demo) ? View.VISIBLE : View.GONE;
            View parent = (View) readings[i].getParent();
            if (parent.getVisibility() != nextVis) parent.setVisibility(nextVis);
            String formatted = signals.format(units, i, demo);
            if (!formatted.contentEquals(readings[i].getText())) readings[i].setText(formatted);
        }
    }

    void updateLiveSpeed(int gps, VehicleSnapshot snapshot, boolean demo) {
        long age = snapshot == null ? Long.MAX_VALUE
                : android.os.SystemClock.elapsedRealtime() - snapshot.capturedAt;
        boolean fresh = age >= 0 && age <= 5000;
        Double bydSpeed = fresh ? snapshot.speed : null;
        int speed = bydSpeed == null ? gps : (int) Math.round(bydSpeed);
        if (demo) {
            updateSpeed(speed, true);
            String simMode = valetActive ? "Modo Valet ativo · SIMULAÇÃO" : "SIMULAÇÃO";
            if (!simMode.contentEquals(mode.getText())) mode.setText(simMode);
            return;
        }
        gauge.setSpeed(speed);
        String baseMode = bydSpeed != null ? "BYD · HAL" : gps >= 0 ? "GPS" : "SEM VELOCIDADE";
        String nextMode = valetActive ? "Modo Valet ativo · " + baseMode : baseMode;
        if (!nextMode.contentEquals(mode.getText())) mode.setText(nextMode);
        gauge.setContentDescription(speed < 0 ? "Velocidade indisponível"
                : units.speed(speed) + " , " + (bydSpeed != null ? "BYD" : "GPS"));
        if (!fresh) {
            lastSnapshot = null;
            lastDemo = false;
            telemetrySubtitle.setText(snapshot != null ? R.string.telemetry_byd_stale : R.string.telemetry_unavailable);
            displaySignals(EMPTY_SIGNALS, false);
            updateDmiCard(null, false);
            updateTpmsCard(null, false);
            return;
        }
        lastSnapshot = snapshot;
        lastDemo = false;
        String info=snapshot.summary(VehicleSignalCatalog.EPB,VehicleSignalCatalog.DRIVE,VehicleSignalCatalog.ENERGY,
                VehicleSignalCatalog.MEDIA,VehicleSignalCatalog.REGEN,VehicleSignalCatalog.SAVE,VehicleSignalCatalog.TURN,
                VehicleSignalCatalog.HIGH,VehicleSignalCatalog.FOG,VehicleSignalCatalog.REVERSE);
        telemetrySubtitle.setText(info.isEmpty()?context.getString(R.string.telemetry_byd_reading, age / 1000):info);
        displaySignals(snapshot.signals != null ? snapshot.signals : EMPTY_SIGNALS, false);
        updateDmiCard(snapshot, false);
        updateTpmsCard(snapshot, false);
    }

    void showImmersiveControls(boolean immersive) {
        immersiveToggle.setChecked(immersive);
        immersiveToggle.setSelected(immersive);
    }

    void selectTab(int index) {
        if (index < 0 || index >= tabs.length) index = 0;
        pageScroll.scrollTo(0, 0);
        if (selectedTab == 3 && index != 3) ((MainActivity) context).leavingSettings();
        if (index != 2) launcher.finishEditing();
        selectedTab = index;
        boolean separateTrips = index == 1 && hasEnergyPane;
        vehicle.open(index==4);
        pageScroll.setVisibility(index >= 3 || separateTrips ? View.GONE : View.VISIBLE);
        if (index == 3) ((MainActivity)context).enterSettings();
        for (int item = 0; item < tabs.length; item++) {
            boolean selected = item == index;
            pages[item].setVisibility(selected ? View.VISIBLE : View.GONE);
            if (selected && !tabs[item].isSelected() && tabs[item].isLaidOut()) {
                tabs[item].setAlpha(.8f);
                tabs[item].animate().alpha(1f).setDuration(180).start();
            }
            tabs[item].setSelected(selected);

        }
    }

    void openVehicle(int section) {
        vehicle.section=section;
        selectTab(4);
    }

    int selectedTab() {
        return selectedTab;
    }
}
