package com.bydmax.app;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import androidx.test.core.app.ApplicationProvider;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class DockLayoutTest {
    @Test @Config(qualifiers="w360dp-h800dp-port")
    public void portrait() { check(360, LinearLayout.HORIZONTAL); }

    @Test @Config(qualifiers="w960dp-h540dp-land")
    public void landscape() { check(960, LinearLayout.HORIZONTAL); }

    private void check(int width, int orientation) {
        Context app = ApplicationProvider.getApplicationContext();
        ThemeManager theme = new ThemeManager(app);
        for (ThemeManager.Transparency size : ThemeManager.Transparency.values()) {
            theme.set(size);
            LinearLayout bar = (LinearLayout)LayoutInflater.from(app).inflate(R.layout.global_dock,null);
            DockOverlayService.styleBar(bar, theme, app.getResources().getConfiguration());
            int pixels = ThemeViews.dp(bar,width);
            bar.measure(View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            bar.layout(0,0,pixels,bar.getMeasuredHeight());
            assertEquals(orientation, bar.getOrientation());
            View close = bar.findViewById(R.id.global_close);
            assertTrue(close.getWidth() >= ThemeViews.dp(bar,48));
            assertTrue(close.getHeight() >= ThemeViews.dp(bar,48));
            assertTrue(close.getRight() <= ((View)close.getParent()).getWidth());
            assertEquals(View.VISIBLE,close.getVisibility());
            assertTrue(bar.findViewById(R.id.global_play).getWidth() >= ThemeViews.dp(bar,48));
            assertFalse(bar.findViewById(R.id.global_climate).isClickable());
            assertEquals("Sem mídia",((android.widget.TextView)bar.findViewById(R.id.global_song)).getText());
            DockClimate climate = new DockClimate();
            climate.attach(bar,null,0,theme.resolve(0));
            bar.findViewById(R.id.global_driver_up).performClick();
            assertEquals("23°",((android.widget.TextView)bar.findViewById(R.id.global_driver)).getText());
            android.widget.GridLayout fan = climate.choices(true);
            assertEquals(9,fan.getChildCount());
            fan.getChildAt(4).performClick();
            assertTrue(climate.choices(true).getChildAt(4).isSelected());
            android.widget.GridLayout glass = climate.choices(false);
            assertEquals(2,glass.getChildCount());
            glass.getChildAt(1).performClick();
            assertTrue(climate.choices(false).getChildAt(1).isSelected());
            assertFalse(climate.choices(false).getChildAt(0).isSelected());
            climate.detach();
        }
    }

    @Test public void outsideTouchAndDetachClosePopup() {
        Context app = ApplicationProvider.getApplicationContext();
        LinearLayout bar = (LinearLayout)LayoutInflater.from(app).inflate(R.layout.global_dock,null);
        DockClimate climate = new DockClimate();
        View[] shown = new View[1];
        android.view.WindowManager windows = (android.view.WindowManager) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(),new Class[]{android.view.WindowManager.class},(proxy,method,args) -> {
                    if ("addView".equals(method.getName())) {
                        assertNull(shown[0]);
                        shown[0] = (View)args[0];
                        android.view.WindowManager.LayoutParams lp = (android.view.WindowManager.LayoutParams)args[1];
                        assertTrue(lp.y > 0);
                        assertTrue((lp.flags & android.view.WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH) != 0);
                    } else if ("removeViewImmediate".equals(method.getName())) {
                        assertSame(shown[0],args[0]);
                        shown[0] = null;
                    }
                    return null;
                });
        climate.attach(bar,windows,android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                new ThemeManager(app).resolve(0));
        bar.findViewById(R.id.global_fan).performClick();
        assertNotNull(shown[0]);
        android.view.MotionEvent outside = android.view.MotionEvent.obtain(0,1,
                android.view.MotionEvent.ACTION_OUTSIDE,0,0,0);
        shown[0].dispatchTouchEvent(outside);
        outside.recycle();
        assertNull(shown[0]);
        bar.findViewById(R.id.global_defrost).performClick();
        assertNotNull(shown[0]);
        climate.detach();
        assertNull(shown[0]);
    }

    @Test public void supportedMediaActions() {
        android.media.session.PlaybackState playback = new android.media.session.PlaybackState.Builder()
                .addCustomAction("toggle_shuffle","Aleatório",R.drawable.dock_shuffle).build();
        assertNull(DockMedia.action(playback,false));
        assertNotNull(DockMedia.action(playback,true));
        assertNull(DockMedia.action(null,true));
    }
}
