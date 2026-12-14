package com.bydmax.app;

import android.graphics.PixelFormat;
import android.view.*;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

// Janela compartilhada. A barra mantém no máximo um painel aberto.
final class DockPanel {
    private final View bar;
    private final WindowManager manager;
    private final int type;
    private View popup;
    private Runnable onClose;

    DockPanel(View bar,WindowManager manager,int type) {
        this.bar = bar;
        this.manager = manager;
        this.type = type;
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    static void feedback(View view,ThemeManager.Palette p) {
        if (view.isClickable()) {
            view.setForeground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf((p.accent & 0xffffff) | 0x55000000),
                    null,ThemeViews.shape(view,0xffffffff,0,12)));
            view.setOnTouchListener((v,e) -> {
                int action = e.getActionMasked();
                boolean down = action == MotionEvent.ACTION_DOWN;
                if (down || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    float scale = down ? .90f : 1f;
                    v.animate().scaleX(scale).scaleY(scale).setDuration(down ? 75 : 145).start();
                }
                return false;
            });
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) feedback(group.getChildAt(i),p);
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    void show(View anchor, View panel, int width, Runnable closed) {
        dismiss();
        panel.setOnTouchListener((v,event) -> {
            if (event.getActionMasked() != MotionEvent.ACTION_OUTSIDE) return false;
            dismiss();
            return true;
        });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(width,WRAP_CONTENT,type,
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
            onClose = closed;
            panel.setTranslationY(ThemeViews.dp(bar,18));
            panel.setAlpha(0f);
            panel.animate().translationY(0).alpha(1).setDuration(180).start();
        } catch (WindowManager.BadTokenException | SecurityException | IllegalArgumentException |
                WindowManager.InvalidDisplayException denied) {
            if (closed != null) closed.run();
            Toast.makeText(bar.getContext(),"Prévia indisponível na central",Toast.LENGTH_SHORT).show();
        }
    }

    void dismiss() {
        if (popup == null) return;
        popup.animate().cancel();
        try { manager.removeViewImmediate(popup); }
        catch (IllegalArgumentException ignored) { /* Janela já removida. */ }
        popup = null;
        if (onClose != null) onClose.run();
        onClose = null;
    }

}
