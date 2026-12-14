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

    private int tint(View root,int id) {
        android.widget.ImageView icon = root.findViewById(id);
        return java.util.Objects.requireNonNull(icon.getImageTintList()).getDefaultColor();
    }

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
            assertEquals(0,bar.getResources().getIdentifier("global_close","id",bar.getContext().getPackageName()));
            assertTrue(bar.findViewById(R.id.global_play).getWidth() >= ThemeViews.dp(bar,48));
            assertEquals(ThemeViews.dp(bar,56),bar.getHeight());
            assertNull(bar.findViewById(R.id.global_next));
            assertNull(bar.findViewById(R.id.global_previous));
            assertNull(bar.findViewById(R.id.global_repeat));
            assertNull(bar.findViewById(R.id.global_shuffle));
            assertEquals("Sem mídia",((android.widget.TextView)bar.findViewById(R.id.global_song)).getText());
            VehicleCommandController commands=new VehicleCommandController();
            commands.simulation(true,0);
            DockClimate climate = new DockClimate(commands);
            climate.attach(bar,new DockPanel(bar,null,0),theme.resolve(0));
            android.widget.TextView passenger = bar.findViewById(R.id.global_passenger);
            android.widget.TextView badge = bar.findViewById(R.id.fan_badge);
            assertEquals("OFF",passenger.getText());
            assertEquals(View.GONE,badge.getVisibility());
            int gray = tint(bar,R.id.global_driver_up);
            assertEquals(android.graphics.Color.red(gray),android.graphics.Color.blue(gray));
            assertEquals(gray,tint(bar,R.id.global_passenger_down));
            assertEquals(gray,tint(bar,R.id.global_fan));
            passenger.performClick();
            for (int id : new int[]{R.id.global_driver_down,R.id.global_passenger_down}) {
                int blue = tint(bar,id);
                assertTrue(android.graphics.Color.blue(blue) > android.graphics.Color.red(blue));
            }
            for (int id : new int[]{R.id.global_driver_up,R.id.global_passenger_up}) {
                int red = tint(bar,id);
                assertTrue(android.graphics.Color.red(red) > android.graphics.Color.blue(red));
            }
            assertEquals(theme.resolve(0).ink,tint(bar,R.id.global_fan));
            assertTrue(bar.findViewById(R.id.global_fan).isSelected());
            assertSame(bar.findViewById(R.id.passenger_balloon),passenger.getParent());
            assertEquals("22°",passenger.getText());
            bar.findViewById(R.id.global_driver_up).performClick();
            assertEquals("23°",((android.widget.TextView)bar.findViewById(R.id.global_driver)).getText());
            android.widget.TextView driver=bar.findViewById(R.id.global_driver);
            for(int degree=24;degree<=25;degree++) bar.findViewById(R.id.global_driver_up).performClick();
            assertEquals(tint(bar,R.id.global_driver_down),driver.getCurrentTextColor());
            Travel.prefs(bar.getContext()).edit().putInt("temp",1).apply();
            bar.findViewById(R.id.global_driver_up).performClick();
            assertEquals("79°F",driver.getText());
            assertEquals(tint(bar,R.id.global_driver_up),driver.getCurrentTextColor());
            Travel.prefs(bar.getContext()).edit().remove("temp").apply();
            android.widget.GridLayout fan = climate.choices(true);
            assertEquals(9,fan.getChildCount());
            int height = 0;
            for (int i=1;i<=7;i++) {
                View meter = ((android.view.ViewGroup)fan.getChildAt(i)).getChildAt(0);
                assertTrue(meter.getLayoutParams().height > height);
                height = meter.getLayoutParams().height;
                fan.getChildAt(i).performClick();
                assertEquals(View.VISIBLE,badge.getVisibility());
                assertEquals(String.valueOf(i),badge.getText());
            }
            fan.getChildAt(4).performClick();
            android.widget.GridLayout levels = climate.choices(true);
            for (int i=1;i<=7;i++)
                assertEquals(i<=4,((android.view.ViewGroup)levels.getChildAt(i)).getChildAt(0).isActivated());
            assertTrue(climate.choices(true).getChildAt(4).isSelected());
            fan.getChildAt(8).performClick();
            assertEquals(View.GONE,badge.getVisibility());
            fan.getChildAt(0).performClick();
            assertEquals(View.GONE,badge.getVisibility());
            assertEquals("OFF",passenger.getText());
            bar.findViewById(R.id.global_passenger_down).performClick();
            assertEquals("22°",passenger.getText());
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
                    } else if ("equals".equals(method.getName())) {
                        return proxy == args[0];
                    } else if ("hashCode".equals(method.getName())) {
                        return System.identityHashCode(proxy);
                    } else if ("toString".equals(method.getName())) {
                        return "MockWindowManager";
                    }
                    return null;
                });
        DockPanel panels = new DockPanel(bar,windows,android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
        ThemeManager.Palette palette = new ThemeManager(app).resolve(0);
        climate.attach(bar,panels,palette);
        new DockMedia(bar,panels,palette);
        DockPanel.feedback(bar,palette);
        bar.findViewById(R.id.global_player).performClick();
        assertNotNull(shown[0]);
        assertEquals("0:00 / 0:00",((android.widget.TextView)shown[0].findViewById(R.id.media_time)).getText());
        for (int id : new int[]{R.id.global_previous,R.id.global_play,R.id.global_next,
                R.id.global_repeat,R.id.global_shuffle}) {
            assertTrue(shown[0].findViewById(id).isClickable());
            assertNotNull(shown[0].findViewById(id).getForeground());
        }
        bar.findViewById(R.id.global_fan).performClick();
        assertNull(shown[0]);
        assertEquals(MainActivity.CLIMATE,org.robolectric.Shadows.shadowOf(
                org.robolectric.RuntimeEnvironment.getApplication()).getNextStartedActivity().getAction());
        bar.findViewById(R.id.global_defrost).performClick();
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

    @Test public void progressUsesMonotonicTimestamp() {
        android.media.session.PlaybackState state = new android.media.session.PlaybackState.Builder()
                .setState(android.media.session.PlaybackState.STATE_PLAYING,59000,1f,1000).build();
        assertEquals("1:01",DockMedia.time(DockMedia.position(state,120000,3000)));
        assertEquals("2:00",DockMedia.time(DockMedia.position(state,120000,999999)));
        assertEquals("0:00",DockMedia.time(-1));
    }

    @Test public void supportedMediaActions() {
        android.media.session.PlaybackState playback = new android.media.session.PlaybackState.Builder()
                .addCustomAction("toggle_shuffle","Aleatório",R.drawable.dock_shuffle).build();
        assertNull(DockMedia.action(playback,false));
        assertNotNull(DockMedia.action(playback,true));
        assertNull(DockMedia.action(null,true));
    }
}
