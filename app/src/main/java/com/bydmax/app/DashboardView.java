package com.bydmax.app;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

final class DashboardView {
    static final int BACKGROUND = 0xff0c141b;
    private static final int SURFACE = 0xff16242e;
    private static final int BUTTON = 0xff243641;
    private static final int BORDER = 0xff314754;
    private static final int TEXT = 0xfff3f7fa;
    private static final int MUTED = 0xffafc2ce;
    private static final int ACCENT = 0xff87e5dc;
    private static final int DEMO = 0xffffd28b;

    private final MainActivity activity;
    final LinearLayout root;
    final TextView status;
    final Button gpsButton;
    final Button recordingButton;
    final SeekBar demoSpeed;
    private final Button demoButton;
    private final Button soundButton;
    private final Button[] tabs = new Button[3];
    private final LinearLayout[] pages = new LinearLayout[3];
    private final TextView[] readings = new TextView[6];
    private final TextView mode;
    private final TextView telemetrySubtitle;
    private final Gauge gauge;
    private final LinearLayout trips;
    private int shownSpeed = -1;
    private int selectedTab;

    DashboardView(MainActivity activity, Runnable diagnose, Runnable toggleDemo, Runnable gps,
                  Runnable toggleRecording, Runnable playSound) {
        this.activity = activity;
        root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BACKGROUND);

        boolean wide = activity.getResources().getConfiguration().screenWidthDp >= 720;
        int gutter = wide ? 32 : 16;
        LinearLayout header = horizontal();
        header.setPadding(dp(gutter), dp(12), dp(gutter), dp(10));
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));
        TextView name = text("BYD Max", wide ? 27 : 22, TEXT, true);
        header.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));

        mode = text("", 13, MUTED, true);
        mode.setGravity(Gravity.CENTER);
        mode.setPadding(dp(10), dp(7), dp(10), dp(7));
        header.addView(mode);
        if (wide) {
            for (int index = 0; index < tabs.length; index++) addTab(header, index);
        }
        Button diagnostic = button(wide ? "Diagnóstico" : "Info", diagnose);
        diagnostic.setContentDescription("Diagnóstico da central");
        addBeside(header, diagnostic);

        if (!wide) {
            LinearLayout nav = horizontal();
            nav.setPadding(dp(gutter - 8), 0, dp(gutter), dp(8));
            for (int index = 0; index < tabs.length; index++) addTab(nav, index);
            root.addView(nav, new LinearLayout.LayoutParams(-1, -2));
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout content = vertical();
        content.setPadding(dp(gutter), dp(8), dp(gutter), dp(20));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        for (int index = 0; index < pages.length; index++) {
            pages[index] = vertical();
            content.addView(pages[index], new LinearLayout.LayoutParams(-1, -2));
        }

        LinearLayout home = wide ? horizontal() : vertical();
        home.setGravity(Gravity.TOP);
        pages[0].addView(home);
        LinearLayout driving = card();
        LinearLayout telemetry = card();
        if (wide) {
            home.addView(driving, new LinearLayout.LayoutParams(0, -2, 1.08f));
            LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -2, 0.92f);
            right.leftMargin = dp(16);
            home.addView(telemetry, right);
        } else {
            home.addView(driving, new LinearLayout.LayoutParams(-1, -2));
            addBelow(home, telemetry, 12);
        }

        driving.addView(text("Velocidade", 15, MUTED, true));
        gauge = new Gauge();
        driving.addView(gauge, new LinearLayout.LayoutParams(-1, dp(wide ? 230 : 194)));
        status = text("", 14, MUTED, false);
        status.setGravity(Gravity.CENTER);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        driving.addView(status, new LinearLayout.LayoutParams(-1, -2));

        demoSpeed = new SeekBar(activity);
        demoSpeed.setMax(180);
        demoSpeed.setProgress(50);
        demoSpeed.setMinHeight(dp(48));
        demoSpeed.setProgressTintList(ColorStateList.valueOf(ACCENT));
        demoSpeed.setThumbTintList(ColorStateList.valueOf(ACCENT));
        demoSpeed.setContentDescription("Velocidade simulada em quilômetros por hora");
        addBelow(driving, demoSpeed, 5);

        LinearLayout controls = horizontal();
        demoButton = button("Simular", toggleDemo);
        gpsButton = button("Permitir GPS", gps);
        addPair(controls, demoButton, gpsButton);
        addBelow(driving, controls, 10);

        telemetry.addView(text("Telemetria", 21, TEXT, true));
        telemetrySubtitle = text("", 14, MUTED, false);
        addBelow(telemetry, telemetrySubtitle, 5);
        String[] labels = {"Bateria", "Combustível", "Autonomia", "Rotação do motor",
                "Temperatura da cabine", "Bateria auxiliar"};
        for (int index = 0; index < labels.length; index += 2) {
            LinearLayout line = horizontal();
            addPair(line, metric(labels[index], index), metric(labels[index + 1], index + 1));
            addBelow(telemetry, line, 9);
        }
        soundButton = button("Ouvir som do motor", playSound);
        addBelow(telemetry, soundButton, 10);

        LinearLayout journey = card();
        journey.addView(text("Viagens", 24, TEXT, true));
        recordingButton = button("Registrar trecho GPS", toggleRecording);
        addBelow(journey, recordingButton, 10);
        trips = vertical();
        addBelow(journey, trips, 10);
        pages[1].addView(journey);

        LinearLayout apps = card();
        apps.addView(text("Seus apps", 24, TEXT, true));
        pages[2].addView(apps);

        selectTab(0);
        showMode(false);
        updateSpeed(-1, false);
    }

    void addApps(String[] names, String[] descriptions, Runnable[] actions) {
        LinearLayout section = (LinearLayout) pages[2].getChildAt(0);
        for (int index = 0; index < names.length; index += 2) {
            LinearLayout line = horizontal();
            addPair(line, appTile(names[index], descriptions[index], actions[index]),
                    appTile(names[index + 1], descriptions[index + 1], actions[index + 1]));
            addBelow(section, line, 10);
        }
    }

    void showTrips(String title, String[] names, String[] details) {
        trips.removeAllViews();
        trips.addView(text(title, 15, MUTED, true));
        for (int index = 0; index < names.length; index++) {
            LinearLayout item = vertical();
            item.setPadding(dp(13), dp(12), dp(13), dp(12));
            item.setBackground(shape(BUTTON, 12, BORDER));
            item.addView(text(names[index], 16, TEXT, true));
            addBelow(item, text(details[index], 14, MUTED, false), 3);
            addBelow(trips, item, 8);
        }
    }

    void showMode(boolean demo) {
        mode.setText(demo ? "DEMONSTRAÇÃO" : "GPS");
        mode.setTextColor(demo ? DEMO : ACCENT);
        mode.setBackground(shape(SURFACE, 11, BORDER));
        telemetrySubtitle.setText(demo ? "Dados simulados do veículo" : "Dados do veículo indisponíveis");
        demoButton.setText(demo ? "Sair da simulação" : "Simular");
        demoSpeed.setVisibility(demo ? View.VISIBLE : View.GONE);
        soundButton.setVisibility(demo ? View.VISIBLE : View.GONE);
        recordingButton.setVisibility(demo ? View.GONE : View.VISIBLE);
        gpsButton.setVisibility(demo ? View.GONE : View.VISIBLE);
    }

    void updateSpeed(int speed, boolean demo) {
        shownSpeed = speed;
        gauge.setContentDescription(speed < 0 ? "Velocidade GPS indisponível"
                : speed + " quilômetros por hora" + (demo ? ", simulação" : ", GPS"));
        gauge.invalidate();

        int rpm = speed == 0 ? 0 : 800 + speed * 19;
        String[] values = demo ? new String[]{"68%", "54%", "416 km", rpm + " rpm", "24 °C", "12,6 V"}
                : new String[]{"—", "—", "—", "—", "—", "—"};
        for (int index = 0; index < readings.length; index++) {
            readings[index].setText(values[index]);
        }
    }

    private void addTab(LinearLayout header, int index) {
        String[] names = {"Painel", "Viagens", "Apps"};
        tabs[index] = button(names[index], () -> selectTab(index));
        addBeside(header, tabs[index]);
    }

    void selectTab(int index) {
        selectedTab = index;
        for (int item = 0; item < tabs.length; item++) {
            boolean selected = item == index;
            pages[item].setVisibility(selected ? View.VISIBLE : View.GONE);
            tabs[item].setSelected(selected);
            tabs[item].setTextColor(selected ? BACKGROUND : TEXT);
            tabs[item].setBackground(ripple(selected ? ACCENT : SURFACE, 14));
        }
    }

    int selectedTab() {
        return selectedTab;
    }

    private LinearLayout metric(String title, int index) {
        LinearLayout block = vertical();
        block.setPadding(dp(12), dp(9), dp(12), dp(9));
        block.setBackground(shape(BACKGROUND, 13, BORDER));
        block.addView(text(title, 14, MUTED, false));
        readings[index] = text("—", 24, TEXT, true);
        addBelow(block, readings[index], 3);
        return block;
    }

    private View appTile(String name, String description, Runnable open) {
        Button tile = button(name + "\n" + description, open);
        tile.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        tile.setMinHeight(dp(78));
        tile.setPadding(dp(16), dp(10), dp(12), dp(10));
        return tile;
    }

    private LinearLayout card() {
        LinearLayout layout = vertical();
        layout.setPadding(dp(18), dp(16), dp(18), dp(16));
        layout.setBackground(shape(SURFACE, 20, BORDER));
        return layout;
    }

    private Button button(String name, Runnable action) {
        Button button = new Button(activity);
        button.setText(name);
        button.setTextColor(TEXT);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setMinHeight(dp(48));
        button.setMinimumWidth(0);
        button.setMinWidth(0);
        button.setPadding(dp(12), dp(5), dp(12), dp(5));
        button.setStateListAnimator(null);
        button.setBackground(ripple(BUTTON, 13));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        background.setStroke(dp(1), stroke);
        return background;
    }

    private RippleDrawable ripple(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x30ffffff), shape(color, radius, color), null);
    }

    private void addPair(LinearLayout row, View first, View second) {
        row.addView(first, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -2, 1f);
        right.leftMargin = dp(9);
        row.addView(second, right);
    }

    private void addBelow(LinearLayout column, View view, int gap) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(gap);
        column.addView(view, params);
    }

    private void addBeside(LinearLayout row, View view) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.leftMargin = dp(8);
        row.addView(view, params);
    }

    private LinearLayout horizontal() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private LinearLayout vertical() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView label = new TextView(activity);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return label;
    }

    private int dp(float value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private final class Gauge extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF ring = new RectF();
        private final Typeface figures = Typeface.create("sans-serif-light", Typeface.NORMAL);
        private final Typeface captions = Typeface.create("sans-serif-medium", Typeface.NORMAL);

        Gauge() {
            super(activity);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float centerX = getWidth() / 2f;
            float centerY = getHeight() * 0.55f;
            float radius = Math.min(centerX - dp(13), getHeight() * 0.45f - dp(5));
            if (radius < dp(35)) return;
            ring.set(centerX - radius, centerY - radius, centerX + radius, centerY + radius);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(7));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(BORDER);
            canvas.drawArc(ring, 145, 250, false, paint);
            if (shownSpeed > 0) {
                paint.setColor(ACCENT);
                canvas.drawArc(ring, 145, Math.min(shownSpeed / 180f, 1f) * 250, false, paint);
            }
            paint.setStrokeWidth(dp(1));
            for (int index = 0; index <= 20; index++) {
                double angle = Math.toRadians(145 + index * 12.5);
                float cos = (float) Math.cos(angle);
                float sin = (float) Math.sin(angle);
                float outer = radius - dp(11);
                float inner = outer - dp(index % 5 == 0 ? 8 : 4);
                paint.setColor(index % 5 == 0 ? MUTED : BORDER);
                canvas.drawLine(centerX + inner * cos, centerY + inner * sin,
                        centerX + outer * cos, centerY + outer * sin, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(figures);
            paint.setTextSize(radius * 0.87f);
            paint.setColor(TEXT);
            canvas.drawText(shownSpeed < 0 ? "—" : Integer.toString(shownSpeed),
                    centerX, centerY + radius * 0.22f, paint);
            paint.setTypeface(captions);
            paint.setTextSize(dp(15));
            paint.setColor(MUTED);
            canvas.drawText("km/h", centerX, centerY + radius * 0.48f, paint);
        }
    }
}
