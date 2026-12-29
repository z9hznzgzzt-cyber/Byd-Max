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
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.io.InputStream;

public final class ThemeManager {
    public enum RailOpacity { OPAQUE, SOFT, GLASS }
    RailOpacity railOpacity() { return read(mode() == Mode.OLED ? RailOpacity.OPAQUE : RailOpacity.SOFT); }
    int railAlpha() {
        if (railOpacity() == RailOpacity.GLASS) return mode() == Mode.OLED ? 0x99 : 0x80;
        int alpha = railOpacity() == RailOpacity.OPAQUE ? 255 : 214;
        return mode() == Mode.OLED ? Math.max(225, alpha) : alpha;
    }

    public enum Clock { H24, H12 }
    boolean fullscreen() { return prefs.getBoolean("fullscreen",true); }
    boolean taskbar() { return prefs.getBoolean("taskbar",true); }
    void fullscreen(boolean on) { prefs.edit().putBoolean("fullscreen",on).apply(); }
    void taskbar(boolean on) { prefs.edit().putBoolean("taskbar",on).apply(); }

    Clock clock() { return read(Clock.H24); }
    public enum Transparency { OPAQUE, SOFT, GLASS }
    Transparency transparency() { return read(Transparency.SOFT); }

    public enum Mode { AUTO, LIGHT, DARK, OLED }
    public enum Accent { BLUE, CYAN, AMBER, GREEN, RED, PURPLE, GRAPHITE, CORAL }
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

    void forgetSource() {
        String old = image();
        prefs.edit().remove("uri").apply();
        release(old);
    }

    @android.annotation.SuppressLint("LogNotTimber")
    void reset() {
        forgetSource();
        prefs.edit().clear().putBoolean("fullscreen",fullscreen()).putBoolean("taskbar",taskbar())
                .putString("Mode", Mode.AUTO.name())
                .putString("byd_global_theme_mode", "AUTO")
                .putString("Accent", Accent.CYAN.name()).apply();
        if (!app.deleteFile("wallpaper.jpg") && wallpaperFile().exists()) {
            android.util.Log.w("BYDMax", "Não foi possível remover a cópia do fundo");
        }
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
        private static final int[] DAY = {0xff1354ae, 0xff00656d, 0xff894000, 0xff006347,
                0xffad1c31, 0xff6336a4, 0xff465263, 0xffa12a58};
        private static final int[] NIGHT = {0xff83baff, 0xff87e5dc, 0xffffbf62, 0xff60e5ad,
                0xffff8989, 0xffc9a4ff, 0xffc5cfde, 0xffff99b9};

        Palette(Mode mode, Accent choice) {
            light = mode == Mode.LIGHT;
            boolean oled = mode == Mode.OLED;
            base = oled ? Color.BLACK : light ? 0xfff2f4f7 : 0xff0c141b;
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

    File wallpaperFile() { return new File(app.getFilesDir(), "wallpaper.jpg"); }

    // O provedor é aberto uma única vez. A leitura das dimensões ocorre no cache privado.
    Bitmap importPhoto(Uri uri) throws IOException {
        if (!"content".equals(uri.getScheme())) throw new IOException("Origem inválida");
        File raw = File.createTempFile("photo", ".tmp", app.getCacheDir());
        try {
            try (InputStream input = app.getContentResolver().openInputStream(uri);
                 FileOutputStream copy = new FileOutputStream(raw)) {
                if (input == null) throw new IOException("Documento indisponível");
                byte[] bytes = new byte[32768];
                int count;
                while ((count = input.read(bytes)) != -1) copy.write(bytes, 0, count);
            }
            Bitmap result = decode(raw);
            if (result == null) throw new IOException("Imagem inválida");
            return result;
        } finally {
            discardTemporary(raw);
        }
    }

    private static Bitmap readBitmap(File file, BitmapFactory.Options opts) {
        try (InputStream input = new java.io.FileInputStream(file)) {
            return BitmapFactory.decodeStream(input, null, opts);
        } catch (IOException | RuntimeException invalid) {
            return null;
        }
    }

    static Bitmap decode(File source) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        readBitmap(source, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;
        options.inJustDecodeBounds = false;
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        options.inSampleSize = 1;
        int longest = Math.max(options.outWidth, options.outHeight);
        while (longest / options.inSampleSize >= 2560) options.inSampleSize *= 2;
        Bitmap decoded = readBitmap(source, options);
        if (decoded == null) return null;
        float scale = Math.min(1f, 1280f / Math.max(decoded.getWidth(), decoded.getHeight()));
        if (scale == 1f && decoded.getConfig() == Bitmap.Config.RGB_565) return decoded;
        Bitmap result = Bitmap.createBitmap(Math.max(1, Math.round(decoded.getWidth()*scale)),
                Math.max(1, Math.round(decoded.getHeight()*scale)), Bitmap.Config.RGB_565);
        new android.graphics.Canvas(result).drawBitmap(decoded, null,
                new android.graphics.Rect(0,0,result.getWidth(),result.getHeight()),
                new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        decoded.recycle();
        return result;
    }

    @android.annotation.SuppressLint("LogNotTimber")
    static void discardTemporary(File file) {
        try {
            Files.deleteIfExists(file.toPath());
        } catch (IOException | SecurityException denied) {
            android.util.Log.w("BYDMax", "Não foi possível excluir o arquivo temporário de fundo");
        }
    }

    File encode(Bitmap bitmap) throws IOException {
        File staging = File.createTempFile("wallpaper", ".tmp", app.getFilesDir());
        try {
            try (FileOutputStream output = new FileOutputStream(staging)) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output))
                    throw new IOException("Falha na compressão");
            }
            return staging;
        } catch (IOException | RuntimeException failure) {
            discardTemporary(staging);
            throw failure;
        }
    }

    void install(File staging) throws IOException {
        Files.move(staging.toPath(), wallpaperFile().toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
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
        final android.graphics.Paint tintPaint = new android.graphics.Paint();

        Wallpaper(Bitmap bitmap, boolean light) {
            photo = bitmap;
            tintPaint.setColor(light ? 0xbfffffff : 0xb5000000);
            shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            paint.setShader(shader);
        }
        @Override protected void onBoundsChange(android.graphics.Rect bounds) {
            if (bounds.isEmpty()) return;
            float scale = Math.max((float) bounds.width()/photo.getWidth(), (float) bounds.height()/photo.getHeight());
            if (scale <= 0 || !Float.isFinite(scale)) return;
            Matrix transform = new Matrix();
            transform.setScale(scale, scale);
            transform.postTranslate(bounds.exactCenterX()-photo.getWidth()*scale/2,
                    bounds.exactCenterY()-photo.getHeight()*scale/2);
            shader.setLocalMatrix(transform);
        }
        @Override public void draw(android.graphics.Canvas canvas) {
            canvas.drawRect(getBounds(), paint);
            canvas.drawRect(getBounds(), tintPaint);
        }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
    }
}
