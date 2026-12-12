package com.bydmax.app;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.widget.Button;

final class ThemeViews {
    static int dp(View view, int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable shape(View v, int fill, int stroke, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(v, radius));
        if (stroke != 0) drawable.setStroke(dp(v, 1), stroke);
        return drawable;
    }

    static void choice(Button b, ThemeManager.Palette p) {
        b.setBackgroundTintList(null);
        b.setBackground(shape(b, b.isSelected() ? p.accent : p.button, 0, 13));
        b.setTextColor(b.isSelected() ? p.ink : p.text);
    }

    static void button(Button b, ThemeManager.Palette p, boolean highlight) {
        int[][] states = {{android.R.attr.state_selected}, {}};
        StateListDrawable faces = new StateListDrawable();
        faces.addState(states[0], shape(b, p.accent, 0, 13));
        faces.addState(states[1], shape(b, p.button, highlight ? p.accent : 0, 13));
        b.setBackgroundTintList(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(p.light ? 0x22000000 : 0x30ffffff), faces, null));
        b.setTextColor(new ColorStateList(states, new int[]{p.ink, highlight ? p.accent : p.text}));
    }
}
