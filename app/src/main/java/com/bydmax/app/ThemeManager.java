package com.bydmax.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Shader;
import android.graphics.BitmapShader;
import android.graphics.drawable.*;
import android.net.Uri;
import java.io.IOException;
import java.io.InputStream;

public final class ThemeManager {
    public enum Mode { AUTO, LIGHT, DARK, OLED }
    public enum Accent { BLUE, CYAN, AMBER, GREEN }
    public enum Background { SOLID, OCEAN, DUSK, IMAGE }
    public enum Gauge { DIGITAL, ANALOG, MINIMAL }
    public final SharedPreferences prefs;
    private final Context app;

    public ThemeManager(Context context) {
        app = context.getApplicationContext();
        prefs = app.getSharedPreferences("dashboard_theme", Context.MODE_PRIVATE);
    }

    private <E extends Enum<E>> E read(E fallback) {
        String key = fallback.getDeclaringClass().getSimpleName();
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), prefs.getString(key, fallback.name()));
        } catch (IllegalArgumentException | ClassCastException invalid) {
            return fallback;
        }
    }

    Mode mode() { return read(Mode.AUTO); }
    Accent accent() { return read(Accent.CYAN); }
    Gauge gauge() { return read(Gauge.DIGITAL); }
    Background background() { return read(Background.SOLID); }
    String image() { return prefs.getString("uri", ""); }

    void set(Enum<?> value) {
        prefs.edit().putString(value.getDeclaringClass().getSimpleName(), value.name()).apply();
    }

    void selectImage(Uri uri) {
        String old = image();
        prefs.edit().putString("uri", uri.toString())
                .putString("Background", Background.IMAGE.name()).apply();
        if (!old.equals(uri.toString())) release(old);
    }

    void reset() {
        String old = image();
        // Android 10 não notifica os listeners de clear() sozinho.
        prefs.edit().clear().putString("Mode", Mode.AUTO.name())
                .putString("Accent", Accent.CYAN.name()).apply();
        release(old);
    }

    private void release(String old) {
        if (old.isEmpty()) return;
        try {
            app.getContentResolver().releasePersistableUriPermission(Uri.parse(old),
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (RuntimeException ignored) { /* Documento removido ou acesso já revogado. */ }
    }

    public Palette resolve(int uiMode) {
        Mode mode = mode();
        boolean night = (uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        return new Palette(mode == Mode.AUTO ? (night ? Mode.DARK : Mode.LIGHT) : mode, accent());
    }

    public static final class Palette {
        public final boolean light;
        public final int base, surface, button, border, text, muted, accent, demo, ink;
        private static final int[] DAY = {0xff1354ae, 0xff00656d, 0xff894000, 0xff006347};
        private static final int[] NIGHT = {0xff83baff, 0xff87e5dc, 0xffffbf62, 0xff60e5ad};

        Palette(Mode mode, Accent choice) {
            light = mode == Mode.LIGHT;
            boolean oled = mode == Mode.OLED;
            base = oled ? Color.BLACK : light ? 0xffeef3f8 : 0xff0c141b;
            surface = oled ? Color.BLACK : light ? 0xffffffff : 0xff16242e;
            button = oled ? 0xff161616 : light ? 0xffe4ecf4 : 0xff243641;
            border = oled ? 0xff404040 : light ? 0xffc2d1de : 0xff314754;
            text = light ? 0xff112335 : 0xfff3f7fa;
            muted = light ? 0xff405568 : 0xffafc2ce;
            accent = color(choice);
            demo = light ? 0xff854000 : 0xffffd28b;
            ink = light ? Color.WHITE : 0xff08141d;
        }
        int color(Accent a) { return (light ? DAY : NIGHT)[a.ordinal()]; }
    }

    // Decodificar fora da UI, inclusive na API 26, sem carregar a foto em resolução original.
    Bitmap load(String path) {
        if (path.isEmpty()) return null;
        Uri uri = Uri.parse(path);
        if (!"content".equals(uri.getScheme())) return null;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        try {
            opts.inJustDecodeBounds = true;
            try (InputStream in = app.getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, opts);
            }
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null;
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = 1;
            while (Math.max(opts.outWidth, opts.outHeight) / opts.inSampleSize > 2048)
                opts.inSampleSize *= 2;
            try (InputStream in = app.getContentResolver().openInputStream(uri)) {
                return BitmapFactory.decodeStream(in, null, opts);
            }
        } catch (IOException | RuntimeException missing) {
            return null;
        }
    }

    Drawable backdrop(Palette p, Bitmap photo) {
        switch (background()) {
            case OCEAN:
            case DUSK:
                boolean sea = background() == Background.OCEAN;
                int start = p.light ? (sea ? 0xffb3e4ef : 0xfff9d8c1) : (sea ? 0xff084858 : 0xff573044);
                int end = p.light ? 0xffc9d6fb : 0xff172550;
                return new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{start,p.base,end});
            case IMAGE:
                if (photo != null) return new Wallpaper(photo, p.light);
                break;
            default: break;
        }
        return new ColorDrawable(p.base);
    }

    private static final class Wallpaper extends Drawable {
        final Bitmap photo;
        final BitmapShader shader;
        final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
        final int tint;

        Wallpaper(Bitmap bitmap, boolean light) {
            photo = bitmap;
            tint = light ? 0xbfffffff : 0xb5000000;
            shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            paint.setShader(shader);
        }
        @Override protected void onBoundsChange(android.graphics.Rect bounds) {
            float scale = Math.max((float) bounds.width()/photo.getWidth(), (float) bounds.height()/photo.getHeight());
            Matrix transform = new Matrix();
            transform.setScale(scale, scale);
            transform.postTranslate(bounds.exactCenterX()-photo.getWidth()*scale/2,
                    bounds.exactCenterY()-photo.getHeight()*scale/2);
            shader.setLocalMatrix(transform);
        }
        @Override public void draw(android.graphics.Canvas canvas) {
            canvas.drawRect(getBounds(), paint);
            canvas.drawColor(tint);
        }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
    }
}
