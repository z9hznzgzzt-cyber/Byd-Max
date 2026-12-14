package com.bydmax.app;

import android.view.*;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

// Prévia local. Não possui referência ao veículo, à HAL ou ao repositório de telemetria.
final class DockClimate {
    private int driver = 22, passenger = 22, fan = 0;
    private boolean front, rear, inside;
    private View bar;
    private DockPanel panels;
    private ThemeManager.Palette colors;

    void attach(View view, DockPanel panels, ThemeManager.Palette colors) {
        this.bar = view;
        this.panels = panels;
        this.colors = colors;
        for (int id : new int[]{R.id.global_driver,R.id.global_passenger,R.id.global_driver_down,R.id.global_driver_up,
                R.id.global_passenger_down,R.id.global_passenger_up,R.id.global_air}) {
            bar.findViewById(id).setOnClickListener(v -> {
                if (id == R.id.global_air) inside = !inside;
                else if (fan == 0) fan = 8;
                else if (id == R.id.global_driver || id == R.id.global_passenger) fan = 0;
                else if (id == R.id.global_driver_up || id == R.id.global_driver_down)
                    driver = adjust(driver,id == R.id.global_driver_up);
                else passenger = adjust(passenger,id == R.id.global_passenger_up);
                render();
            });
        }
        bar.findViewById(R.id.global_fan).setOnClickListener(v -> show(v,true));
        bar.findViewById(R.id.global_defrost).setOnClickListener(v -> show(v,false));
        render();
    }

    private int adjust(int value,boolean up) {
        return Math.min(30,Math.max(16,value + (up ? 1 : -1)));
    }

    private void tint(int id,int color) {
        ImageView icon = bar.findViewById(id);
        icon.clearColorFilter();
        icon.setImageTintList(android.content.res.ColorStateList.valueOf(color));
    }

    private void icon(int id, boolean active, String label) {
        ImageView v = bar.findViewById(id);
        v.setBackground(ThemeViews.shape(v,active ? colors.accent : 0,0,16));
        tint(id,active ? colors.ink : id==R.id.global_fan ? gray() : colors.muted);
        v.setContentDescription(label + " · simulação");
        v.setSelected(active);
    }

    private void temperature(int label,int minus,int plus,int value,String side) {
        TextView text = bar.findViewById(label);
        View group=(View)text.getParent();
        group.setBackground(ThemeViews.shape(group,colors.button,0,24));
        UnitManager units=new UnitManager(text.getContext());
        text.setText(fan == 0 ? "OFF" : units.fahrenheit()?units.temperature(value):value+"°");
        text.setContentDescription(side+" · "+text.getText()+" · simulação");
        int blue = colors.light ? 0xff0959bf : 0xff69baff;
        int red = colors.light ? 0xffbf2239 : 0xffff7474;
        text.setTextColor(fan==0 ? colors.muted : value>25 ? red : blue);
        tint(minus,fan == 0 ? gray() : blue);
        tint(plus,fan == 0 ? gray() : red);
    }

    private int gray() { return colors.light ? 0xff707070 : 0xff999999; }

    private void render() {
        temperature(R.id.global_driver,R.id.global_driver_down,R.id.global_driver_up,driver,"Motorista");
        temperature(R.id.global_passenger,R.id.global_passenger_down,R.id.global_passenger_up,passenger,"Passageiro");
        TextView badge = bar.findViewById(R.id.fan_badge);
        badge.setVisibility(fan > 0 && fan <= 7 ? View.VISIBLE : View.GONE);
        badge.setText(String.valueOf(fan));
        badge.setTextColor(colors.ink);
        badge.setBackground(ThemeViews.shape(bar,colors.accent,0,8));
        String speed = fan == 8 ? "AUTO" : fan == 0 ? "OFF" : String.valueOf(fan);
        icon(R.id.global_air,inside,inside ? "Ar interno" : "Ar externo");
        icon(R.id.global_defrost,front || rear,"Desembaçador");
        icon(R.id.global_fan,fan != 0,"Ventilador " + speed);
    }

    GridLayout choices(boolean ventilation) {
        GridLayout grid = new GridLayout(bar.getContext());
        grid.setColumnCount(ventilation ? 9 : 2);
        int available = bar.getResources().getConfiguration().screenWidthDp;
        int levelWidth = Math.max(24, Math.min(48,(available - 168)/7));
        int pad = ThemeViews.dp(bar,6);
        grid.setPadding(pad,pad,pad,pad);
        grid.setBackground(ThemeViews.shape(bar,colors.surface,colors.border,16));
        String[] labels = ventilation ? new String[]{"OFF","1","2","3","4","5","6","7","AUTO"}
                : new String[]{"Frontal","Traseiro"};
        for (int i=0;i<labels.length;i++) {
            int index = i;
            boolean level = ventilation && i > 0 && i < 8;
            View option;
            if (level) {
                FrameLayout slot = new FrameLayout(bar.getContext());
                View meter = new View(bar.getContext());
                boolean filled = fan < 8 && i <= fan;
                meter.setBackground(ThemeViews.shape(bar,filled ? colors.accent : colors.border,0,5));
                meter.setActivated(filled);
                FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(ThemeViews.dp(bar,14),
                        ThemeViews.dp(bar,7+5*i),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
                size.bottomMargin = ThemeViews.dp(bar,3);
                slot.addView(meter,size);
                slot.setContentDescription("Ventilador · nível "+i);
                option = slot;
            } else {
                Button button = new Button(bar.getContext());
                button.setText(labels[i]);
                button.setAllCaps(false);
                button.setTextSize(13);
                button.setPadding(0,0,0,0);
                button.setMinWidth(0);
                option = button;
            }
            option.setSelected(ventilation ? fan == index : index == 0 ? front : rear);
            if (option instanceof Button) ThemeViews.choice((Button)option,colors);
            option.setOnClickListener(v -> {
                if (ventilation) fan = index;
                else if (index == 0) front = !front;
                else rear = !rear;
                render();
                panels.dismiss();
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = ThemeViews.dp(bar,level ? levelWidth : ventilation ? 58 : 108);
            lp.height = ThemeViews.dp(bar,48);
            if(!ventilation) {
                Button b=(Button)option;
                android.graphics.drawable.Drawable symbol=bar.getContext().getDrawable(i==0?R.drawable.dock_defrost:R.drawable.dock_rear);
                if (symbol != null) symbol.mutate().setTint(b.isSelected()?colors.ink:colors.text);
                b.setPadding(pad,0,pad,0);
                b.setCompoundDrawablesRelativeWithIntrinsicBounds(symbol,null,null,null);
            }
            lp.setMargins(!ventilation && i==1 ? ThemeViews.dp(bar,10) : 0,2,0,2);
            grid.addView(option,lp);
        }
        DockPanel.feedback(grid,colors);
        return grid;
    }

    private void show(View anchor,boolean ventilation) {
        panels.show(anchor,choices(ventilation),WRAP_CONTENT,null);
    }

    void detach() {
        if (panels != null) panels.dismiss();
        panels = null;
        bar = null;
    }
}
