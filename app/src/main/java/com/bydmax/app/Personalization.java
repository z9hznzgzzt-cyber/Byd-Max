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

    private Button dockButton,accessShortcut,mediaShortcut,overlayShortcut;
    private TextView access;

    Personalization(MainActivity owner, ThemeManager theme, int page) {
        activity = owner;
        manager = theme;
        sheet = column();
        sheet.setPadding(dp(2), dp(6), dp(2), dp(8));
        caption = label("Prévia  ·  "+new UnitManager(owner).speed(72), 13);
        caption.setGravity(Gravity.CENTER);
        if (page == 3) sheet.addView(caption);
        sample = new SpeedGaugeView(owner, null);
        sample.setTag("gauge_preview");
        sample.setSpeed(72);
        sample.setContentDescription(caption.getText());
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
        } else if(page==2) {
            note("Tela inicial (Launcher)");
            Switch home=new Switch(owner);
            home.setMinHeight(dp(52));
            home.setText(R.string.settings_enable_home);
            home.setChecked(HomeMode.enabled(owner));
            home.setOnClickListener(v->home.setChecked(HomeMode.set(owner,home.isChecked())));
            labels.add(home);
            options.addView(home,MATCH_PARENT,WRAP_CONTENT);
            note("O Android controla a escolha padrão. Para voltar à tela da central, desative esta opção e selecione o launcher original.");
            fullButton("Escolher tela inicial do sistema",()->HomeMode.choose(owner));
            fullButton("Restaurar launcher original",()->{
                home.setChecked(HomeMode.set(owner,false));
                if(!home.isChecked()) HomeMode.choose(owner);
            });
        } else if (page == 3) {
            group("Velocímetro", Gauge.values(), new String[]{"Digital","Analógico","Minimalista"}, 3);
        } else if (page == 4) {
            select("vehicleShortcut","Atalho de controles",null,"Climatização","Carroceria","Luzes","Condução e som","Recarga","Oculto");
            select("indicators","Indicadores",null,"Ativos","Todos","Ocultos");
            group("Relógio", Clock.values(), new String[]{"24h", "12h"}, 2);
            group("Transparência da pílula", RailOpacity.values(), new String[]{"Opaca","Suave","Vidro"}, 3);
        } else if (page == 5) {
            access = label("",15);
            options.addView(access);
            LocalAdbPermissions.card(owner,options);
            dockButton = fullButton("Barra de Tarefas",owner::configureDock);
            overlayShortcut=fullButton("Alternativa Android · Permitir sobreposição",()->SystemSettingsNavigator.open(owner,"Apps → Exibir sobre outros apps",
                    android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
            group("Transparência", Transparency.values(), new String[]{"Opaca","Suave","Vidro"}, 3);
            note("Após atualizar o APK, abra o BYD Max antes de reativar BYD Max • Navegação em Acessibilidade. Prefira Permissões automáticas (ADB local). Os atalhos Android podem não abrir no DiLink.");
            note("Para ver a faixa em reprodução, o Android exige acesso às notificações. É opcional e amplo. O BYD Max consulta apenas as sessões de mídia.");
            accessShortcut=fullButton("Alternativa Android · Acessibilidade",()->SystemSettingsNavigator.access(owner));
            mediaShortcut=fullButton("Alternativa Android · Gerenciar acesso à mídia",()->SystemSettingsNavigator.media(owner));
            refreshDock();
            fullButton("Diagnóstico de mídia",()->new android.app.AlertDialog.Builder(owner)
                    .setMessage(DockMedia.diagnostic(owner)).setPositiveButton("OK",null).show());
        } else if (page == 6) {
            fullButton("Novidades e o que testar",owner::releaseNotes);
            note(ReleaseNotice.header(owner)+"\nAplicativo independente para DiLink.");
            note("Modo offline · Temperatura externa informada pelo veículo.");
        } else if(page==8) {
            toggle("hideMissing","Ocultar indisponíveis automaticamente");
            note("Leituras experimentais dependem da versão da central. Um sinal sem leitura recente aparece como indisponível.");
            for(int i=0;i<signals.length;i++) signals[i]=toggle("signal"+i,Signals.LABELS[i]);
            signalLabels();
        } else if(page==9) {
            toggle("auto","Gravação automática").setOnClickListener(v->owner.automatic(((Switch)v).isChecked()));
            note("Desligado para modo manual. No automático, abra o app com GPS ativo. A gravação começa com movimento sustentado. Se a central desligar, o último ponto de controle permite recuperar a viagem.");
            select("stop","Encerrar viagem automática",new int[]{3,5,10,0},"Parado por 3 min","Parado por 5 min","Parado por 10 min","Ao encerrar a central");
            select("ref","Referência de consumo",null,Energy.REFS);
            for(boolean fuel:new boolean[]{false,true}) {
                String key=fuel?"gasPrice":"chargePrice";
                String price=prefs().contains(key)?Journal.price(prefs().getLong(key,0),6):"—";
                fullButton((fuel?"Combustível · R$/L   ":"Recarga · R$/kWh   ")+price,()->owner.journal.tariff(fuel));
            }
            fullButton("Resetar histórico de consumo",()->owner.journal.confirm("Redefinir o marco de consumo para agora? Viagens e lançamentos serão mantidos.",
                    ()->owner.journal.write(db->db.execSQL("INSERT OR REPLACE INTO consumption_markers(kind,recorded_at) VALUES('reset',?)",new Object[]{System.currentTimeMillis()}))));
        } else if(page==10) {
            unit("distance","Distância e velocidade","km · km/h","mi · mph");
            unit("fuelUnit","Combustível","km/L","L/100 km");
            unit("powerUnit","Eletricidade","kWh/100 km","kWh/km");
            unit("pressure","Pressão dos pneus","PSI","bar","kPa");
            unit("temp","Temperatura","°C","°F");
        } else if(page==11) {
            QuickSettings quick=new QuickSettings(owner,theme);
            fullButton("Wi-Fi",quick::wifi);
            fullButton("Bluetooth",quick::bluetooth);
            fullButton("Localização",()->SystemSettingsNavigator.gps(owner));
            fullButton("Rede celular",()->SystemSettingsNavigator.cell(owner));
        } else if(page==12) {
            note("Durante viagens, as coordenadas ficam no banco local até a exclusão ou o fim da retenção. Desligar a gravação mantém os trajetos anteriores.");
            Switch routes=toggle("routes","Gravar trajeto");
            routes.setOnClickListener(v->{
                if(!routes.isChecked()) Travel.consent(owner,false);
                else {
                    routes.setChecked(false);
                    owner.journal.confirm("Permitir salvar pontos GPS durante as viagens, inclusive com o app em segundo plano?",()->{
                        Travel.consent(owner,true);
                        routes.setChecked(true);
                    });
                }
            });
            note("Mapa offline · O trajeto é desenhado localmente.");
            select("days","Guardar coordenadas",new int[]{0,30,90,180,365},"Até apagar","30 dias","90 dias","180 dias","365 dias");
            fullButton("Apagar trajetos",()->owner.journal.erase(-1));
        } else if(page==13) {
            ThemeManager.Palette resolved = theme.resolve(owner.getResources().getConfiguration().uiMode);
            AutomationUi.render(owner, options, resolved);
        } else if(page==14) {
            ThemeManager.Palette resolved = theme.resolve(owner.getResources().getConfiguration().uiMode);
            ValetUi.render(owner, options, resolved);
        }
    }

    private final Switch[] signals=new Switch[Signals.LABELS.length];

    void signalLabels() {
        Signals current=activity.signals();
        for(int i=0;i<signals.length;i++) if(signals[i]!=null)
            signals[i].setText(activity.getString(R.string.settings_signal_label,
                    Signals.LABELS[i], current.status(i, activity.simulating())));
    }

    private android.content.SharedPreferences prefs() { return Travel.prefs(activity); }

    private Switch toggle(String key,String title) {
        Switch item=new Switch(activity);
        item.setText(title);
        item.setMinHeight(dp(52));
        item.setChecked(prefs().getBoolean(key,key.startsWith("signal")));
        item.setOnClickListener(v->prefs().edit().putBoolean(key,item.isChecked()).apply());
        labels.add(item);
        options.addView(item,MATCH_PARENT,WRAP_CONTENT);
        return item;
    }

    private void select(String key,String title,int[] values,String... names) {
        int value=prefs().getInt(key,key.equals("stop")?5:0);
        int index=values==null?value:0;
        if(values!=null) for(int i=0;i<values.length;i++) if(values[i]==value) index=i;
        int selected=index;
        fullButton(title+" · "+names[selected],()->new android.app.AlertDialog.Builder(activity)
                .setTitle(title).setSingleChoiceItems(names,selected,(dialog,i)->{
                    dialog.dismiss();
                    int next=values==null?i:values[i];
                    Runnable apply=()->{
                        prefs().edit().putInt(key,next).apply();
                        if ("days".equals(key) && next>0)
                            activity.journal.write(db->Travel.prune(db,next,System.currentTimeMillis()));
                        activity.refreshSection();
                    };
                    if(key.equals("days") && next>0)
                        activity.journal.confirm("Apagar coordenadas com mais de "+next+" dias e aplicar esta retenção?",apply);
                    else apply.run();
                }).setNegativeButton("Cancelar",null).show());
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
        boolean enabled = manager.taskbar();
        boolean connected=DockAccessibilityService.current()!=null;
        accessShortcut.setVisibility(connected?android.view.View.GONE:android.view.View.VISIBLE);
        mediaShortcut.setVisibility(LocalAdbPermissions.mediaAllowed(activity)?android.view.View.GONE:android.view.View.VISIBLE);
        overlayShortcut.setVisibility(android.provider.Settings.canDrawOverlays(activity)?android.view.View.GONE:android.view.View.VISIBLE);
        String status = connected
                ? "Acessibilidade conectada" : "Acessibilidade desconectada";
        if(enabled && !DockOverlayService.active) status+=" · Aguardando autorização ou conexão";
        if (!status.contentEquals(access.getText())) access.setText(status);
        String action = enabled ? "Desativar Barra de Tarefas" : "Ativar Barra de Tarefas";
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

    private void unit(String key,String title,String... names) {
        TextView heading=label(title,15);
        heading.setPadding(dp(4),dp(8),0,dp(3));
        options.addView(heading);
        LinearLayout line=new LinearLayout(activity);
        options.addView(line,MATCH_PARENT,WRAP_CONTENT);
        for(int i=0;i<names.length;i++) {
            int index=i;
            Button b=action(line,names[i],()->{
                prefs().edit().putInt(key,index).apply();
                for(int k=0;k<line.getChildCount();k++) line.getChildAt(k).setSelected(index==k);
                activity.refreshTheme();
                activity.updateTrips();
            });
            b.setSelected(i==prefs().getInt(key,0));
        }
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
