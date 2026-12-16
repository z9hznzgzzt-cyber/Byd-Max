package com.bydmax.app;

import android.view.*;
import android.widget.*;
import java.util.*;
import com.bydmax.app.VehicleCapabilities.Operation;
import static com.bydmax.app.VehicleCapabilities.Operation.*;

@android.annotation.SuppressLint("ViewConstructor")
final class VehiclePages extends LinearLayout {
    private static final String[] SECTIONS={"Climatização","Carroceria e acesso","Luzes","Condução e som","Recarga"};
    private final MainActivity host;
    private final VehicleCommandController c=VehicleCommandController.shared;
    private final FrameLayout shortcut;
    private final Runnable update=this::refresh;
    private final androidx.activity.OnBackPressedCallback climateBack =
            new androidx.activity.OnBackPressedCallback(false) {
                @Override public void handleOnBackPressed() { select(1); }
            };
    private final ArrayList<Runnable> bindings=new ArrayList<>();
    private ThemeManager.Palette p;
    private boolean active, dock;
    private String layoutKey="";
    int section=1;

    VehiclePages(MainActivity activity,View root) {
        super(activity);
        host=activity;
        shortcut=root.findViewById(R.id.future_vehicle_shortcuts);
        setOrientation(VERTICAL);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        host.getOnBackPressedDispatcher().addCallback(host,climateBack);
        c.listen(update);
    }
    @Override protected void onDetachedFromWindow() {
        climateBack.remove();
        c.remove(update);
        super.onDetachedFromWindow();
    }

    private int dp(int n) { return ThemeViews.dp(this,n); }
    void theme(ThemeManager.Palette palette) {
        p=palette;
        int which=Travel.prefs(host).getInt("vehicleShortcut",0);
        shortcut.removeAllViews();
        shortcut.setVisibility(which>=0 && which<SECTIONS.length?VISIBLE:GONE);
        if(shortcut.getVisibility()==VISIBLE) {
            shortcut.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));
            ImageButton b=new ImageButton(host);
            b.setImageResource(new int[]{R.drawable.dock_fan,R.drawable.rail_controls,R.drawable.rail_sun,
                    R.drawable.dock_music,R.drawable.trip_energy}[which]);
            b.setColorFilter(p.accent);
            b.setBackground(ThemeViews.shape(b,p.button,p.border,16));
            b.setContentDescription("Atalho · "+SECTIONS[which]);
            b.setOnClickListener(v->{ section=which; host.findViewById(R.id.tab_controls).performClick(); });
            shortcut.addView(b,-1,-1);
        }
        layoutKey="";
        refresh();
    }

    void checkDock() {
        boolean next=DockOverlayService.active;
        if(dock!=next) {
            dock=next;
            setPadding(0,0,0,dock?dp(56):0);
        }
    }

    void open(boolean selected) {
        active=selected;
        climateBack.setEnabled(active && section==0);
        if(!active) {
            removeAllViews();
            bindings.clear();
            layoutKey="";
        } else { checkDock(); refresh(); }
    }

    private void refresh() {
        if (!active || p==null) return;
        StringBuilder signature=new StringBuilder(section+"-"+c.demo);
        for(Operation op:Operation.values()) if(!c.visible(op)) signature.append(op);
        if (!layoutKey.contentEquals(signature)) {
            layoutKey=signature.toString();
            removeAllViews();
            bindings.clear();
            if(section==0) {
                ClimateScreen climate=new ClimateScreen(host,p,c,()->select(1));
                addView(climate,-1,-1);
                bindings.add(climate::refresh);
            } else controls();
        }
        for(Runnable r:bindings) r.run();
    }
    private void select(int index) { section=index; open(true); }

    private LinearLayout column() {
        LinearLayout result=new LinearLayout(host);
        result.setOrientation(VERTICAL);
        result.setPadding(dp(10),dp(10),dp(10),dp(10));
        result.setBackground(ThemeViews.shape(this,p.surface,p.border,18));
        return result;
    }
    private TextView label(LinearLayout parent,String text,int size) {
        TextView v=new TextView(host);
        v.setText(text);
        v.setTextColor(p.text);
        v.setTextSize(size);
        v.setPadding(dp(6),dp(6),dp(6),dp(6));
        parent.addView(v,-1,-2);
        return v;
    }
    private Button button(LinearLayout parent,String text,Runnable callback) {
        Button b=new Button(host);
        b.setText(text);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setMinHeight(dp(48));
        b.setMinimumWidth(0);
        b.setMinWidth(0);
        b.setOnClickListener(v->callback.run());
        boolean row=parent.getOrientation()==HORIZONTAL;
        LayoutParams lp=new LayoutParams(row?0:-1,-2,row?1:0);
        lp.setMargins(dp(3),dp(3),dp(3),dp(3));
        parent.addView(b,lp);
        ThemeViews.button(b,p);
        return b;
    }
    private void send(Operation op,int value) {
        if(c.command(op,value)==CommandResult.BLOCKED)
            Toast.makeText(host,c.message,Toast.LENGTH_SHORT).show();
    }
    private void reading(LinearLayout body, Operation op, String title, String suffix) {
        if (c.demo || !c.visible(op)) return;
        TextView text = label(body, "", 15);
        bindings.add(() -> text.setText(host.getString(R.string.vehicle_reading_format,
                title, c.known(op) ? c.get(op) + suffix : "—")));
    }

    private void options(LinearLayout body,Operation op,String title,String... labels) {
        if(!c.visible(op)) return;
        if (!c.demo && (op == WINDOW || op == AUDIO || op == STEERING || op == ENGINE_SOUND)) {
            reading(body, op, title + " · código", "");
            return;
        }
        label(body,title,15);
        LinearLayout row=new LinearLayout(host);
        body.addView(row,-1,-2);
        for(int i=0;i<labels.length;i++) {
            int value=i;
            Button b=button(row,labels[i],()->send(op,value));
            bindings.add(()->{
                b.setSelected(c.known(op) && c.get(op)==value);
                b.setAlpha(c.demo?1:.68f);
            });
        }
    }

    private void readings(LinearLayout body,VehicleSignalCatalog... keys){
        if(c.demo)return;
        for(VehicleSignalCatalog k:keys){
            TextView row=label(body,"",16);
            bindings.add(()->{
                VehicleSnapshot v=c.current;
                SignalValue s=v==null?null:v.readings.get(k);
                String value=v==null?"—":v.label(k);
                if(s==null && k.pushOnly())value="Aguardando evento";
                if(s!=null && s.status==SignalValue.Status.STALE)value="— · desatualizado";
                row.setText(host.getString(R.string.vehicle_signal_row_format, k.label, value));
            });
        }
    }
    private void controls() {
        boolean wide=getResources().getConfiguration().orientation==2;
        LinearLayout wrap=new LinearLayout(host);
        wrap.setOrientation(wide?HORIZONTAL:VERTICAL);
        LinearLayout nav=column(),body=column();
        if(wide) {
            addView(wrap,-1,-1);
            for(LinearLayout pane:new LinearLayout[]{nav,body}) {
                ScrollView scroll=new ScrollView(host);
                scroll.setFillViewport(true);
                scroll.addView(pane,-1,-2);
                LayoutParams lp=new LayoutParams(0,-1,pane==nav?36:64);
                if(pane==body) lp.setMarginStart(dp(12));
                wrap.addView(scroll,lp);
            }
        } else {
            ScrollView scroll=new ScrollView(host);
            addView(scroll,-1,-1);
            scroll.addView(wrap,-1,-2);
            wrap.addView(nav,-1,-2);
            wrap.addView(body,-1,-2);
        }
        label(nav,"Controles",24);
        for(int i=0;i<SECTIONS.length;i++) {
            int index=i;
            button(nav,SECTIONS[i],()->select(index)).setSelected(section==i);
        }
        label(body,SECTIONS[section],22);
        TextView badge=label(body,"",14);
        badge.setTextColor(p.accent);
        bindings.add(()->badge.setText(c.badge()));
        if(!c.demo) {
            if(section==1)button(body,"Carroceria e energia · P + 0 km/h",()->BodyPanel.open(host,false));
        }
        else if(section==1) {
            Button park=button(body,"Simular estacionamento em P",host::parkedDemo);
            bindings.add(()->park.setVisibility(c.check(LOCK,0)==SafetyGate.Decision.PARK_REQUIRED?VISIBLE:GONE));
        }
        switch(section) {
            case 1:
                if(!c.demo){
                    label(body,"Portas",18);
                    readings(body,VehicleSignalCatalog.DOOR1,VehicleSignalCatalog.DOOR2,VehicleSignalCatalog.DOOR3,VehicleSignalCatalog.DOOR4);
                    if(VehicleCapabilities.flag(host,"CAR_WINDOW")==1){
                    label(body,"Abertura dos vidros",18);
                    readings(body,VehicleSignalCatalog.WINDOW1,VehicleSignalCatalog.WINDOW2,VehicleSignalCatalog.WINDOW3,
                            VehicleSignalCatalog.WINDOW4);
                    }
                    readings(body,VehicleSignalCatalog.BOOT);
                    label(body,"Conforto",18);
                    readings(body,VehicleSignalCatalog.AUTO_LOCK,VehicleSignalCatalog.RISE,VehicleSignalCatalog.KEY_UP,
                            VehicleSignalCatalog.KEY_DOWN,VehicleSignalCatalog.HANDLE_UP,VehicleSignalCatalog.HANDLE_DOWN,
                            VehicleSignalCatalog.FOLD,VehicleSignalCatalog.INSIDE);
                    break;
                }
                options(body,LOCK,"Travas","Destravar","Travar");
                options(body,WINDOW,"Vidros","Fechar","Abrir");
                reading(body, WINDOW_PERCENT, "Abertura do vidro · área 1", "%");
                options(body,MIRROR,"Rebatimento automático","Desativar","Ativar");
                reading(body, MIRROR_FLIP, "Inclinação dos retrovisores · código", "");
                options(body,TRUNK,"Modo elétrico do porta-malas","Desativar","Ativar");
                options(body,SEAT_RETURN,"Recuo automático do motorista","Desativar","Ativar");
                options(body,SEAT,"Posição do banco","Neutra","Conforto","Condução","Saída");
                options(body,MEMORY,"Memória do banco","Padrão","1","2","3");
                break;
            case 2:
                if(!c.demo){
                    readings(body,VehicleSignalCatalog.SELECTOR,VehicleSignalCatalog.HEIGHT,VehicleSignalCatalog.WIPER,
                            VehicleSignalCatalog.LOW,VehicleSignalCatalog.SIDE,
                            VehicleSignalCatalog.DRL_LEFT,VehicleSignalCatalog.DRL_RIGHT,
                            VehicleSignalCatalog.HIGH,VehicleSignalCatalog.FOG,VehicleSignalCatalog.REVERSE,VehicleSignalCatalog.TURN);
                    break;
                }
                options(body,DRL,"DRL · luz diurna","Desativar","Ativar");
                options(body,ADB,"ADB · farol alto adaptativo","Desativar","Ativar");
                reading(body, ADB_SECOND, "ADB · área 1 · código", "");
                break;
            case 3:
                if(!c.demo){
                    readings(body,VehicleSignalCatalog.DRIVE,VehicleSignalCatalog.ENERGY,VehicleSignalCatalog.REGEN,
                            VehicleSignalCatalog.SAVE,VehicleSignalCatalog.STEER,VehicleSignalCatalog.EV_MODE,VehicleSignalCatalog.EQ,VehicleSignalCatalog.MEDIA,
                            VehicleSignalCatalog.NAV,VehicleSignalCatalog.MUTE);
                    break;
                }
                options(body,STEERING,"Assistência da direção","Conforto","Normal","Esporte");
                options(body,CALL_REDUCTION,"Reduzir ventilação em chamadas Bluetooth","Não","Sim");
                options(body,ENGINE_SOUND,"Simulador de motor","OFF","Suave","Esporte");
                options(body,AUDIO,"Áudio","Padrão","Voz","Música","Cinema");
                reading(body, ENGINE_SOURCE, "Fonte do som do motor · código", "");
                reading(body, OPERATION_MODE, "Modo de operação · código", "");
                options(body,AVAS,"AVAS · perfil de som","Padrão","Perfil 1","Perfil 2");
                break;
            case 4:
                if(!c.demo){
                    label(body,"Recarga AC",18);
                    readings(body,VehicleSignalCatalog.CAP,VehicleSignalCatalog.GUN,VehicleSignalCatalog.PLUG,
                            VehicleSignalCatalog.BMS,VehicleSignalCatalog.REST,VehicleSignalCatalog.HV,VehicleSignalCatalog.AMPS);
                    TextView power = label(body, "", 16);
                    bindings.add(() -> power.setText(host.getString(R.string.vehicle_charge_power_format,
                            c.current == null ? "—" : c.current.chargePower())));
                    label(body,"Carregador sem fio",18);
                    readings(body,VehicleSignalCatalog.WIRELESS,VehicleSignalCatalog.PHONE);
                    break;
                }
                TextView status=label(body,"",16);
                bindings.add(()->status.setText(c.demo?"Cabo conectado · Carregando":
                    "Cabo · "+code(CABLE)+"    Recarga · "+code(CHARGING)));
                if (!c.demo) {
                    if (c.visible(SCHEDULE_ENABLED) || c.visible(SCHEDULE)) {
                        TextView schedule = label(body, "", 16);
                        bindings.add(() -> {
                            String state = !c.known(SCHEDULE_ENABLED) ? "—" :
                                    c.on(SCHEDULE_ENABLED) ? "Ativo" : "Desativado";
                            int minutes = c.get(SCHEDULE);
                            String time = c.known(SCHEDULE) ? String.format(Locale.ROOT, "%02d:%02d",
                                    minutes / 60, minutes % 60) : "—";
                            schedule.setText(host.getString(R.string.vehicle_schedule_format, state, time));
                        });
                    }
                } else if(c.visible(SCHEDULE)) {
                    Button start=button(body,"",()->{
                        int minutes=Math.max(0,c.get(SCHEDULE));
                        new android.app.TimePickerDialog(host,(v,h,m)->send(SCHEDULE,60*h+m),
                                minutes/60,minutes%60,new ThemeManager(host).clock()==ThemeManager.Clock.H24).show();
                    });
                    bindings.add(()->{
                        int time=c.get(SCHEDULE);
                        start.setText(!c.known(SCHEDULE)||time<0?"Agendar recarga":
                            String.format(Locale.ROOT,"Início diário · %02d:%02d",time/60,time%60));
                    });
                    button(body,"Cancelar agendamento",()->send(SCHEDULE,-1));
                }
                break;
        }
    }
    private String code(Operation op) { return c.known(op)?"código "+c.get(op):"—"; }
}
