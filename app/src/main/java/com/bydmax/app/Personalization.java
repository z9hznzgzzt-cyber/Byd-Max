package com.bydmax.app;

import android.app.Dialog;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.Window;
import android.widget.*;
import java.util.ArrayList;
import static android.view.ViewGroup.LayoutParams.*;
import static com.bydmax.app.ThemeManager.*;

final class Personalization {
    final Dialog dialog;
    private final MainActivity activity;
    private final ThemeManager manager;
    private final LinearLayout sheet, options;
    private final SpeedGaugeView sample;
    private final TextView title, caption;
    private final ArrayList<TextView> labels = new ArrayList<>();
    private final ArrayList<Button> buttons = new ArrayList<>();

    Personalization(MainActivity owner, ThemeManager theme) {
        activity = owner;
        manager = theme;
        dialog = new Dialog(owner);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        sheet = column();
        sheet.setPadding(dp(18), dp(12), dp(18), dp(16));
        title = label("Personalização", 23);
        sheet.addView(title);
        caption = label("Prévia  ·  72 km/h", 13);
        caption.setGravity(Gravity.CENTER);
        sheet.addView(caption);
        sample = new SpeedGaugeView(owner, null);
        sample.setSpeed(72);
        sample.setContentDescription("Prévia do velocímetro a 72 km/h");
        int height = owner.getResources().getConfiguration().screenHeightDp;
        sheet.addView(sample, MATCH_PARENT, dp(Math.min(170, Math.max(90, height/5))));
        ScrollView scroll = new ScrollView(owner);
        options = column();
        options.setPadding(0,0,0,dp(12));
        scroll.addView(options);
        sheet.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        group("Aparência", Mode.values(), new String[]{"Automático (sistema)", "Claro", "Escuro", "OLED"}, 2);
        group("Destaque", Accent.values(), new String[]{"Azul BYD","Ciano Elétrico","Âmbar Esportivo","Esmeralda Eco"}, 2);
        group("Velocímetro", Gauge.values(), new String[]{"Digital","Analógico","Minimalista"}, 3);
        group("Fundo", Background.values(), new String[]{"Sólido","Oceano","Crepúsculo","Imagem local…"}, 2);
        group("Relógio", Clock.values(), new String[]{"24h", "12h AM/PM"}, 2);
        group("Barra global", DockSize.values(), new String[]{"Compacta","Expandida"}, 2);
        group("Transparência da barra", Transparency.values(), new String[]{"Opaca","Suave","Vidro"}, 3);
        LinearLayout footer = new LinearLayout(owner);
        sheet.addView(footer, MATCH_PARENT, WRAP_CONTENT);
        action(footer, "Restaurar padrão", () -> { owner.resetTheme(); });
        action(footer, "Concluir", dialog::dismiss).setSelected(true);
        dialog.setContentView(sheet);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(0));
        window.setGravity(Gravity.END);
        window.setDimAmount(.22f);
        dialog.setOnShowListener(d -> window.setLayout(Math.min(dp(480),
                owner.getResources().getDisplayMetrics().widthPixels), MATCH_PARENT));
    }

    private int dp(int n) { return ThemeViews.dp(sheet, n); }

    private LinearLayout column() {
        LinearLayout result = new LinearLayout(activity);
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }

    private TextView label(String name, int size) {
        TextView text = new TextView(activity);
        text.setText(name);
        text.setTextSize(size);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        labels.add(text);
        return text;
    }

    private Button action(LinearLayout row, String name, Runnable run) {
        Button b = new Button(activity);
        b.setText(name);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(48));
        b.setPadding(dp(4),dp(5),dp(4),dp(5));
        b.setOnClickListener(v -> run.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,MATCH_PARENT,1);
        lp.setMargins(dp(3),dp(3),dp(3),dp(3));
        row.addView(b, lp);
        buttons.add(b);
        return b;
    }

    private void group(String name, Enum<?>[] entries, String[] names, int columns) {
        TextView heading = label(name, 15);
        heading.setPadding(dp(4),dp(13),0,dp(5));
        options.addView(heading);
        LinearLayout row = null;
        if (activity.getResources().getConfiguration().screenWidthDp < 380) columns = 2;
        for (int i=0; i<entries.length; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(activity);
                options.addView(row, MATCH_PARENT, WRAP_CONTENT);
            }
            Enum<?> value = entries[i];
            action(row, names[i], () -> {
                if (value == Background.IMAGE) activity.pickWallpaper();
                else {
                    if (value instanceof Background) activity.cancelWallpaper();
                    manager.set(value);
                    activity.refreshTheme();
                }
            }).setTag(value);
        }
    }

    void render(Palette p, android.graphics.Bitmap photo) {
        sheet.setBackgroundColor(p.surface);
        sample.setBackground(manager.backdrop(p, photo));
        sample.apply(p, manager.gauge());
        for (TextView label : labels) label.setTextColor(p.muted);
        title.setTextColor(p.text);
        caption.setTextColor(p.accent);
        for (Button b : buttons) {
            Object value = b.getTag();
            if (value != null) b.setSelected(value == manager.mode() || value == manager.gauge()
                    || value == manager.accent() || value == manager.background()
                    || value == manager.clock() || value == manager.dockSize() || value == manager.transparency());
            ThemeViews.button(b, p, false);
            if (value instanceof Accent) {
                int color = p.color((Accent)value);
                android.graphics.drawable.GradientDrawable dot =
                        ThemeViews.shape(b, color, b.isSelected() ? p.ink : 0, 12);
                dot.setSize(dp(14),dp(14));
                b.setCompoundDrawablesRelativeWithIntrinsicBounds(dot,null,null,null);
                b.setCompoundDrawablePadding(dp(3));
            }
        }
    }
}
