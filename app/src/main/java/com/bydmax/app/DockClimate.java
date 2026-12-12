package com.bydmax.app;

import android.graphics.PixelFormat;
import android.view.*;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

// Prévia local. Não possui referência ao veículo, à HAL ou ao repositório de telemetria.
final class DockClimate {
    private int driver = 22, passenger = 22, fan = 8;
    private boolean front, rear, inside;
    private View bar, popup;
    private WindowManager manager;
    private int type;
    private ThemeManager.Palette colors;

    void attach(View view, WindowManager manager, int type, ThemeManager.Palette colors) {
        this.bar = view;
        this.manager = manager;
        this.type = type;
        this.colors = colors;
        for (int id : new int[]{R.id.global_driver_down,R.id.global_driver_up,
                R.id.global_passenger_down,R.id.global_passenger_up,R.id.global_air}) {
            bar.findViewById(id).setOnClickListener(v -> {
                if (id == R.id.global_air) inside = !inside;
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

    private void icon(int id, boolean active, String label) {
        ImageView v = bar.findViewById(id);
        v.setColorFilter(active ? colors.accent : colors.text);
        v.setContentDescription(label + " · simulação");
        v.setSelected(active);
    }

    private void render() {
        ((TextView)bar.findViewById(R.id.global_driver)).setText(driver+"°");
        ((TextView)bar.findViewById(R.id.global_passenger)).setText(passenger+"°");
        String speed = fan == 8 ? "AUTO" : fan == 0 ? "OFF" : String.valueOf(fan);
        ((TextView)bar.findViewById(R.id.global_climate)).setText("Simulação · Ventilador " + speed
                + (inside ? " · Ar interno" : " · Ar externo"));
        icon(R.id.global_air,inside,inside ? "Ar interno" : "Ar externo");
        icon(R.id.global_defrost,front || rear,"Desembaçador");
        icon(R.id.global_fan,fan != 0,"Ventilador " + speed);
    }

    GridLayout choices(boolean ventilation) {
        GridLayout grid = new GridLayout(bar.getContext());
        grid.setColumnCount(ventilation ? 3 : 2);
        int pad = ThemeViews.dp(bar,6);
        grid.setPadding(pad,pad,pad,pad);
        grid.setBackground(ThemeViews.shape(bar,colors.surface,colors.border,16));
        String[] labels = ventilation ? new String[]{"OFF","1","2","3","4","5","6","7","AUTO"}
                : new String[]{"Frontal","Traseiro"};
        for (int i=0;i<labels.length;i++) {
            int index = i;
            Button option = new Button(bar.getContext());
            option.setText(labels[i]);
            option.setAllCaps(false);
            option.setMinWidth(0);
            option.setSelected(ventilation ? fan == index : index == 0 ? front : rear);
            ThemeViews.choice(option,colors);
            option.setOnClickListener(v -> {
                if (ventilation) fan = index;
                else if (index == 0) front = !front;
                else rear = !rear;
                render();
                dismiss();
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = ThemeViews.dp(bar,ventilation ? 76 : 108);
            lp.height = ThemeViews.dp(bar,48);
            lp.setMargins(2,2,2,2);
            grid.addView(option,lp);
        }
        return grid;
    }

    private void show(View anchor,boolean ventilation) {
        dismiss();
        View panel = choices(ventilation);
        panel.setOnTouchListener((v,event) -> {
            if (event.getActionMasked() != MotionEvent.ACTION_OUTSIDE) return false;
            dismiss();
            return true;
        });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WRAP_CONTENT,WRAP_CONTENT,type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        int[] xy = new int[2];
        anchor.getLocationOnScreen(xy);
        lp.x = xy[0] + anchor.getWidth()/2 - bar.getWidth()/2;
        lp.y = bar.getHeight() + ThemeViews.dp(bar,6);
        try {
            manager.addView(panel,lp);
            popup = panel;
        } catch (WindowManager.BadTokenException | SecurityException | IllegalArgumentException |
                WindowManager.InvalidDisplayException denied) {
            Toast.makeText(bar.getContext(),"Prévia indisponível na central",Toast.LENGTH_SHORT).show();
        }
    }

    private void dismiss() {
        if (popup == null) return;
        try { manager.removeViewImmediate(popup); }
        catch (IllegalArgumentException ignored) { /* Janela já removida. */ }
        popup = null;
    }

    void detach() {
        dismiss();
        bar = null;
        manager = null;
    }
}
