package com.bydmax.app;

import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.*;
import java.util.ArrayList;
import static android.view.ViewGroup.LayoutParams.*;
import static com.bydmax.app.ThemeManager.*;

final class Personalization {
    private final MainActivity activity;
    private final ThemeManager manager;
    final LinearLayout sheet;
    private final LinearLayout options;
    private final SpeedGaugeView sample;
    private final TextView caption;
    private final ArrayList<TextView> labels = new ArrayList<>();
    private final ArrayList<Button> buttons = new ArrayList<>();

    private Button dockButton;
    private TextView access;

    Personalization(MainActivity owner, ThemeManager theme, int page) {
        activity = owner;
        manager = theme;
        sheet = column();
        sheet.setPadding(dp(2), dp(6), dp(2), dp(8));
        caption = label("Prévia  ·  72 km/h", 13);
        caption.setGravity(Gravity.CENTER);
        if (page == 3) sheet.addView(caption);
        sample = new SpeedGaugeView(owner, null);
        sample.setTag("gauge_preview");
        sample.setSpeed(72);
        sample.setContentDescription("Prévia do velocímetro a 72 km/h");
        int height = owner.getResources().getConfiguration().screenHeightDp;
        if (page == 3) sheet.addView(sample, MATCH_PARENT, dp(Math.min(112, Math.max(96, height/7))));
        options = column();
        options.setPadding(0,0,0,dp(12));
        sheet.addView(options, MATCH_PARENT, WRAP_CONTENT);

        if (page == 1) {
            group("Aparência", Mode.values(), new String[]{"Automático", "Claro", "Escuro", "OLED"}, 2);
            group("Cor de destaque", Accent.values(), new String[]{"Azul BYD","Ciano Elétrico",
                    "Âmbar Esportivo","Esmeralda Eco","Vermelho Performance","Roxo Aurora",
                    "Grafite Prata","Rosa Coral"}, 4);
            group("Fundo e papel de parede", Background.values(),
                    new String[]{"Sólido","Oceano","Crepúsculo","Galeria…"}, 2);
        } else if (page == 3) {
            group("Velocímetro", Gauge.values(), new String[]{"Digital","Analógico","Minimalista"}, 3);
        } else if (page == 4) {
            group("Relógio", Clock.values(), new String[]{"24h", "12h"}, 2);
            group("Transparência da pílula", RailOpacity.values(), new String[]{"Opaca","Suave","Vidro"}, 3);
        } else if (page == 5) {
            access = label("",15);
            options.addView(access);
            dockButton = fullButton("Barra Global",owner::configureDock);
            refreshDock();
            group("Transparência", Transparency.values(), new String[]{"Opaca","Suave","Vidro"}, 3);
            note("Após atualizar o APK, abra o BYD Max antes de reativar BYD Max • Navegação em Acessibilidade. A climatização é apenas uma simulação.");
            note("Para ver a faixa em reprodução, o Android exige acesso às notificações. É opcional e amplo. O BYD Max consulta apenas as sessões de mídia.");
            fullButton("Gerenciar acesso à mídia", () -> {
                try {
                    owner.startActivity(new android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } catch (RuntimeException blocked) {
                    Toast.makeText(owner,"Ajuste indisponível nesta central",Toast.LENGTH_SHORT).show();
                }
            });
        } else if (page == 6) {
            note("BYD Max · 0.5.6 (17)\nAplicativo independente para DiLink.");
            note("Clima por https://open-meteo.com/ · Com localização autorizada, o app consulta o clima usando coordenadas aproximadas.");
        }
    }

    private void note(String text) {
        TextView view = label(text,14);
        view.setPadding(dp(6),dp(14),dp(6),dp(10));
        options.addView(view);
    }

    private Button fullButton(String name, Runnable click) {
        LinearLayout row = new LinearLayout(activity);
        options.addView(row,MATCH_PARENT,WRAP_CONTENT);
        return action(row,name,click);
    }

    void refreshDock() {
        boolean enabled = DockOverlayService.active;
        String status = DockAccessibilityService.current() != null
                ? "Acessibilidade conectada" : "Acessibilidade desconectada";
        if (!status.contentEquals(access.getText())) access.setText(status);
        String action = enabled ? "Desativar Barra Global" : "Ativar Barra Global";
        if (!action.contentEquals(dockButton.getText())) dockButton.setText(action);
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
        heading.setPadding(dp(4),dp(6),0,dp(2));
        options.addView(heading);
        LinearLayout row = null;
        if (columns == 3 && activity.getResources().getConfiguration().screenWidthDp < 380) columns = 2;
        for (int i=0; i<entries.length; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(activity);
                options.addView(row, MATCH_PARENT, WRAP_CONTENT);
            }
            Enum<?> value = entries[i];
            Button choice = action(row, names[i], () -> {
                if (value == Background.IMAGE) activity.pickWallpaper();
                else {
                    if (value instanceof Background) activity.cancelWallpaper();
                    manager.set(value);
                    activity.refreshTheme();
                }
            });
            choice.setTag(value);
            if (value instanceof Accent) {
                choice.setTextSize(13);
                choice.setMaxLines(2);
                choice.setAutoSizeTextTypeUniformWithConfiguration(9,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                choice.setMinHeight(dp(58));
            }
        }
    }

    void render(Palette p, android.graphics.Bitmap photo) {
        sheet.setBackgroundColor(p.surface);
        sample.setBackground(manager.backdrop(p, photo));
        sample.apply(p, manager.gauge());
        for (TextView label : labels) label.setTextColor(p.muted);
        caption.setTextColor(p.accent);
        for (Button b : buttons) {
            Object value = b.getTag();
            if (value != null) b.setSelected(value == manager.mode() || value == manager.gauge()
                    || value == manager.accent() || value == manager.background()
                    || value == manager.railOpacity() || value == manager.clock() || value == manager.transparency());
            ThemeViews.choice(b,p);
            if (value instanceof Accent) {
                int color = p.color((Accent)value);
                android.graphics.drawable.GradientDrawable shape =
                        ThemeViews.shape(b,b.isSelected() ? color : p.button,0,12);
                shape.setStroke(dp(2),color);
                b.setBackground(shape);
            }
        }
    }
}
