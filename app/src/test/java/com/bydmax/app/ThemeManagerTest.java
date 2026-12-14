package com.bydmax.app;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static com.bydmax.app.ThemeManager.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ThemeManagerTest {
    private final Context context = ApplicationProvider.getApplicationContext();
    private final ThemeManager theme = new ThemeManager(context);
    private static final int DAY = Configuration.UI_MODE_NIGHT_NO;
    private static final int NIGHT = Configuration.UI_MODE_NIGHT_YES;

    @Before public void init() { theme.reset(); }

    @Test public void persistsAllChoices() {
        theme.set(Mode.DARK);
        theme.set(Accent.GREEN);
        theme.set(Gauge.ANALOG);
        theme.set(Background.DUSK);
        ThemeManager reopened = new ThemeManager(context);
        assertEquals(Mode.DARK, reopened.mode());
        assertEquals(Accent.GREEN, reopened.accent());
        assertEquals(Gauge.ANALOG, reopened.gauge());
        assertEquals(Background.DUSK, reopened.background());
    }

    @Test public void followsNightMaskAndHonorsManualOverrides() {
        assertTrue(theme.resolve(DAY | Configuration.UI_MODE_TYPE_CAR).light);
        assertFalse(theme.resolve(NIGHT | Configuration.UI_MODE_TYPE_CAR).light);
        theme.set(Mode.LIGHT);
        assertTrue(theme.resolve(NIGHT).light);
        theme.set(Mode.DARK);
        assertFalse(theme.resolve(DAY).light);
        theme.set(Mode.OLED);
        assertEquals(Color.BLACK, theme.resolve(DAY).base);
        assertEquals(Color.BLACK, theme.resolve(NIGHT).surface);
    }

    @Test public void missingDocumentFallsBackToSolid() {
        Uri removed = Uri.parse("content://absent.invalid/removed");
        org.robolectric.Shadows.shadowOf(context.getContentResolver())
                .registerInputStreamSupplier(removed, () -> { throw new SecurityException("Revogado"); });
        assertThrows(SecurityException.class, () -> theme.importPhoto(removed));
        theme.set(Background.IMAGE);
        Palette palette = theme.resolve(DAY);
        assertEquals(palette.base, ((ColorDrawable) theme.backdrop(palette,null)).getColor());
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void privateJpegIsIndependentAndBounded() throws Exception {
        Uri uri = Uri.parse("content://provider.test/picture");
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(800,1600,
                android.graphics.Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.BLUE);
        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,bytes);
        java.util.concurrent.atomic.AtomicInteger opens = new java.util.concurrent.atomic.AtomicInteger();
        org.robolectric.Shadows.shadowOf(context.getContentResolver())
                .registerInputStreamSupplier(uri, () -> {
                    opens.incrementAndGet();
                    return new java.io.ByteArrayInputStream(bytes.toByteArray());
                });
        android.graphics.Bitmap scaled = theme.importPhoto(uri);
        assertEquals(1, opens.get());
        assertEquals(1280, scaled.getHeight());
        assertEquals(640, scaled.getWidth());
        assertEquals(android.graphics.Bitmap.Config.RGB_565, scaled.getConfig());
        theme.install(theme.encode(scaled));
        theme.set(Background.IMAGE);
        bytes.reset();
        byte[] jpeg = java.nio.file.Files.readAllBytes(theme.wallpaperFile().toPath());
        assertEquals(0xff, jpeg[0] & 255);
        assertEquals(0xd8, jpeg[1] & 255);
        assertEquals(1280, java.util.Objects.requireNonNull(ThemeManager.decode(theme.wallpaperFile())).getHeight());
        assertEquals(1, opens.get());
        android.graphics.drawable.Drawable drawable = theme.backdrop(theme.resolve(NIGHT), scaled);
        android.graphics.Bitmap target = android.graphics.Bitmap.createBitmap(32,32,
                android.graphics.Bitmap.Config.ARGB_8888);
        drawable.setBounds(1,1,1,1);
        drawable.setBounds(5,5,25,25);
        drawable.draw(new android.graphics.Canvas(target));
        assertEquals(Color.TRANSPARENT, target.getPixel(0,0));
        assertNotEquals(Color.TRANSPARENT, target.getPixel(10,10));
        theme.reset();
        assertFalse(theme.wallpaperFile().exists());
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void invalidCopyFallsBackToSolid() throws Exception {
        java.nio.file.Files.write(theme.wallpaperFile().toPath(), new byte[]{1,2,3});
        theme.set(Background.IMAGE);
        assertNull(ThemeManager.decode(theme.wallpaperFile()));
        WallpaperModel model = new WallpaperModel();
        try {
            model.refresh(theme);
            for (int i=0; i<100 && !model.failed; i++) {
                Thread.sleep(10);
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            }
            assertTrue(model.failed);
            assertEquals(Background.SOLID, theme.background());
            assertNull(model.current());
        } finally {
            model.onCleared();
        }
    }

    @Test public void restoreAlsoClearsPhoto() {
        theme.set(Background.IMAGE);
        theme.set(Transparency.GLASS);
        theme.set(Mode.OLED);
        theme.set(Accent.AMBER);
        theme.set(Gauge.MINIMAL);
        theme.reset();
        ThemeManager result = new ThemeManager(context);
        assertEquals(Mode.AUTO, result.mode());
        assertEquals(Accent.CYAN, result.accent());
        assertEquals(Gauge.DIGITAL, result.gauge());
        assertEquals(Background.SOLID, result.background());
        assertEquals(Transparency.SOFT, result.transparency());
        assertTrue(result.image().isEmpty());
    }

    @Test public void readableColors() {
        for (Mode mode : Mode.values()) for (Accent choice : Accent.values()) {
            theme.set(mode);
            theme.set(choice);
            Palette p = theme.resolve(DAY);
            for (int[] pair : new int[][]{{p.text,p.surface},{p.muted,p.surface},
                    {p.ink,p.accent},{p.accent,p.button},{p.text,p.button}}) {
                double a = Color.luminance(pair[0]) + .05;
                double b = Color.luminance(pair[1]) + .05;
                assertTrue(mode + " " + choice, Math.max(a/b,b/a) >= 4.5);
            }
        }
    }

    @Test @Config(qualifiers="w960dp-h540dp-land")
    public void splitAndContrast() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> a.findViewById(R.id.tab_settings).performClick());
            scenario.onActivity(a -> {
                View left = a.findViewById(R.id.settings_home);
                View right = a.findViewById(R.id.settings_detail);
                assertTrue(left.isShown() && right.isShown());
                assertTrue(left.getRight() < right.getLeft());
                assertTrue(left.getWidth() < right.getWidth());
                assertFalse(a.findViewById(R.id.settings_back).isShown());
                View title = a.findViewById(R.id.detail_title);
                assertSame(right,title.getParent());
                for (Mode mode : new Mode[]{Mode.DARK,Mode.OLED}) {
                    right.findViewWithTag(mode).performClick();
                    Palette p = theme.resolve(0);
                    View menu = a.findViewById(R.id.personalize);
                    assertEquals(p.ink,((android.widget.TextView)menu.findViewById(R.id.category_title)).getCurrentTextColor());
                    assertEquals(p.accent,java.util.Objects.requireNonNull(((android.graphics.drawable.GradientDrawable)
                            menu.getBackground()).getColor()).getDefaultColor());
                    assertEquals(8,Accent.values().length);
                    for (Accent color : Accent.values()) {
                        android.widget.Button choice = right.findViewWithTag(color);
                        assertNull(choice.getCompoundDrawables()[0]);
                        assertEquals(4,((ViewGroup)choice.getParent()).getChildCount());
                    }
                    for (Enum<?> tag : new Enum<?>[]{mode,theme.accent(),theme.background(),Mode.LIGHT,
                            theme.gauge(),theme.clock(),theme.railOpacity(),theme.transparency()}) {
                        if (tag instanceof Gauge) a.findViewById(R.id.gauge_settings).performClick();
                        if (tag instanceof Clock) a.findViewById(R.id.rail_settings).performClick();
                        if (tag instanceof Transparency) a.findViewById(R.id.global_dock).performClick();
                        android.widget.Button b = right.findViewWithTag(tag);
                        boolean chosen = tag != Mode.LIGHT;
                        assertEquals(chosen,b.isSelected());
                        assertEquals(chosen ? p.ink : p.text,b.getCurrentTextColor());
                        android.graphics.drawable.GradientDrawable bg =
                                (android.graphics.drawable.GradientDrawable)b.getBackground();
                        assertEquals(chosen ? p.accent : p.button,java.util.Objects.requireNonNull(bg.getColor()).getDefaultColor());
                    }
                    a.findViewById(R.id.personalize).performClick();
                }
                a.findViewById(R.id.hidden_apps).performClick();
                assertTrue(left.isShown() && right.isShown());
                assertTrue(a.findViewById(R.id.hidden_apps).isSelected());
            });
        }
    }

    @Test public void railIndependentFromGlobal() {
        theme.reset();
        assertEquals(214, theme.railAlpha());
        theme.set(Transparency.OPAQUE);
        theme.set(RailOpacity.GLASS);
        assertEquals(128, theme.railAlpha());
        assertEquals(Transparency.OPAQUE, theme.transparency());
        theme.set(Mode.OLED);
        assertEquals(153, theme.railAlpha());
        theme.reset();
        theme.set(Mode.OLED);
        assertEquals(255, theme.railAlpha());
    }

    @Test @Config(qualifiers="w360dp-h800dp-port")
    public void narrowLayoutOpensPersonalization() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                View info = a.findViewById(R.id.open_diagnostics);
                assertTrue(info.getRight() <= ((View)info.getParent()).getWidth());
                a.findViewById(R.id.tab_settings).performClick();
                a.findViewById(R.id.personalize).performClick();
                View decor = a.findViewById(R.id.settings_detail);
                a.findViewById(R.id.gauge_settings).performClick();
                decor.findViewWithTag(Gauge.MINIMAL).performClick();
                assertEquals(Gauge.MINIMAL, theme.gauge());
            });
        }
    }

    @Test @Config(qualifiers="w960dp-h540dp-land")
    public void previewSurvivesRecreation() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                a.findViewById(R.id.tab_settings).performClick();
                a.findViewById(R.id.personalize).performClick();
                ViewGroup decor = a.findViewById(R.id.settings_detail);
                decor.findViewWithTag(Mode.OLED).performClick();
                a.findViewById(R.id.gauge_settings).performClick();
                decor.findViewWithTag(Gauge.ANALOG).performClick();
                assertEquals(Color.BLACK, a.getWindow().getStatusBarColor());
            });
            scenario.recreate();
            scenario.onActivity(a -> {
                assertTrue(a.findViewById(R.id.settings_detail).isShown());
                View decor = a.findViewById(R.id.settings_detail);
                assertTrue(decor.findViewWithTag(Gauge.ANALOG).isSelected());
                assertTrue(decor.findViewWithTag("gauge_preview").getHeight() >= ThemeViews.dp(decor,90));
                a.findViewById(R.id.personalize).performClick();
                assertTrue(decor.findViewWithTag(Mode.OLED).isSelected());
            });
        }
    }
}
