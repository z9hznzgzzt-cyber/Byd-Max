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
import org.robolectric.shadows.ShadowDialog;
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
        theme.selectImage(removed);
        ThemeManager reopened = new ThemeManager(context);
        assertEquals(Background.IMAGE, reopened.background());
        assertNull(reopened.load(reopened.image()));
        Palette palette = reopened.resolve(DAY);
        assertEquals(palette.base, ((ColorDrawable) reopened.backdrop(palette,null)).getColor());
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void deletedOrTruncatedImageAfterValidPhoto() {
        Uri uri = Uri.parse("content://provider.test/picture");
        org.robolectric.shadows.ShadowContentResolver resolver =
                org.robolectric.Shadows.shadowOf(context.getContentResolver());
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(20,10,
                android.graphics.Bitmap.Config.ARGB_8888);
        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,bytes);
        resolver.registerInputStreamSupplier(uri, () -> new java.io.ByteArrayInputStream(bytes.toByteArray()));
        theme.selectImage(uri);
        assertEquals(20, theme.load(theme.image()).getWidth());
        bytes.reset();
        assertNull(theme.load(theme.image()));
        assertTrue(theme.backdrop(theme.resolve(NIGHT), null) instanceof ColorDrawable);
    }

    @Test public void restoreAlsoClearsPhoto() {
        theme.selectImage(Uri.parse("content://absent.invalid/photo"));
        theme.set(Mode.OLED);
        theme.set(Accent.AMBER);
        theme.set(Gauge.MINIMAL);
        theme.reset();
        ThemeManager result = new ThemeManager(context);
        assertEquals(Mode.AUTO, result.mode());
        assertEquals(Accent.CYAN, result.accent());
        assertEquals(Gauge.DIGITAL, result.gauge());
        assertEquals(Background.SOLID, result.background());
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

    @Test @Config(qualifiers="w360dp-h800dp-port")
    public void narrowLayoutOpensPersonalization() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                View info = a.findViewById(R.id.open_diagnostics);
                assertTrue(info.getRight() <= ((View)info.getParent()).getWidth());
                a.findViewById(R.id.personalize).performClick();
                View decor = ShadowDialog.getLatestDialog().getWindow().getDecorView();
                decor.findViewWithTag(Gauge.MINIMAL).performClick();
                assertEquals(Gauge.MINIMAL, theme.gauge());
            });
        }
    }

    @Test @Config(qualifiers="w960dp-h540dp-land")
    public void previewSurvivesRecreation() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                a.findViewById(R.id.personalize).performClick();
                ViewGroup decor = (ViewGroup)ShadowDialog.getLatestDialog().getWindow().getDecorView();
                decor.findViewWithTag(Mode.OLED).performClick();
                decor.findViewWithTag(Gauge.ANALOG).performClick();
                assertEquals(Color.BLACK, a.getWindow().getStatusBarColor());
            });
            scenario.recreate();
            scenario.onActivity(a -> {
                assertTrue(ShadowDialog.getLatestDialog().isShowing());
                View decor = ShadowDialog.getLatestDialog().getWindow().getDecorView();
                assertTrue(decor.findViewWithTag(Gauge.ANALOG).isSelected());
                assertTrue(decor.findViewWithTag(Mode.OLED).isSelected());
            });
        }
    }
}
