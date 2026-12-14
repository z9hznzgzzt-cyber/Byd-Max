package com.bydmax.app;

import static org.junit.Assert.*;
import android.view.View;
import android.widget.Button;
import androidx.test.core.app.ActivityScenario;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class DashboardImmersiveTest {
    @Test @Config(qualifiers = "w360dp-h800dp-port")
    public void phone() { checkRail(); }

    @Test @Config(qualifiers = "w960dp-h540dp-land")
    public void wide() { checkRail(); }

    @Test @Config(qualifiers = "w1080dp-h1920dp-port")
    public void rotatingCentralPortrait() { checkRail(); }

    @Test @Config(qualifiers = "w1920dp-h1080dp-land")
    public void rotatingCentralLandscape() { checkRail(); }

    private static int axis(View v, boolean landscape) {
        int[] xy = new int[2];
        v.getLocationOnScreen(xy);
        return landscape ? xy[1] : xy[0];
    }

    private int[] position(MainActivity activity) {
        View rail = activity.findViewById(R.id.driver_rail);
        int[] xy = new int[2];
        rail.getLocationOnScreen(xy);
        return new int[]{xy[0],xy[1],rail.getWidth(),rail.getHeight()};
    }

    private void checkRail() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            int[][] before = new int[1][];
            scenario.onActivity(a -> {
                int[] tabs = {R.id.tab_panel,R.id.tab_trips,R.id.tab_apps,R.id.tab_settings,R.id.tab_controls};
                int[] pages = {R.id.page_panel,R.id.page_trips,R.id.page_apps,R.id.page_settings,R.id.page_controls};
                View rail = a.findViewById(R.id.driver_rail);
                boolean landscape = a.getResources().getConfiguration().orientation ==
                        android.content.res.Configuration.ORIENTATION_LANDSCAPE;
                assertEquals(landscape ? 0 : 1,((android.widget.LinearLayout)a.findViewById(R.id.trip_columns)).getOrientation());
                assertEquals(ThemeViews.dp(rail,76),landscape ? rail.getWidth() : rail.getHeight());
                for (int id : new int[]{R.id.rail_time, R.id.rail_sky, R.id.rail_temp})
                    assertTrue(axis(rail.findViewById(id),landscape) < axis(rail.findViewById(tabs[0]),landscape));
                View wifi = rail.findViewById(R.id.status_wifi);
                View bluetooth = rail.findViewById(R.id.status_bluetooth);
                for (int id : new int[]{R.id.status_gps,R.id.status_wifi,R.id.status_bluetooth,
                        R.id.status_cell,R.id.status_airplane}) {
                    View icon = rail.findViewById(id);
                    if (icon.getVisibility() == View.VISIBLE)
                        assertTrue(axis(icon,landscape) > axis(rail.findViewById(tabs[3]),landscape));
                    else assertEquals(View.GONE,icon.getVisibility());
                }
                assertEquals(ThemeViews.dp(rail,48),wifi.getLayoutParams().width);
                assertEquals(ThemeViews.dp(rail,48),bluetooth.getLayoutParams().height);
                assertTrue(wifi.hasOnClickListeners() && bluetooth.hasOnClickListeners());
                for (int i=0; i<tabs.length; i++) {
                    if (i > 0) assertTrue(axis(rail.findViewById(tabs[i]),landscape)
                            > axis(rail.findViewById(tabs[i-1]),landscape));
                    View button = a.findViewById(tabs[i]);
                    assertTrue(button.getWidth() >= ThemeViews.dp(rail,48));
                    assertTrue(button.getHeight() >= ThemeViews.dp(rail,48));
                    assertNotNull(button.getContentDescription());
                    button.performClick();
                    for (int j=0; j<tabs.length; j++) {
                        assertEquals(j==i,a.findViewById(tabs[j]).isSelected());
                        assertEquals(j==i ? View.VISIBLE : View.GONE,a.findViewById(pages[j]).getVisibility());
                    }
                }
                a.findViewById(R.id.tab_settings).performClick();
                assertTrue(a.findViewById(R.id.enter_immersive).isSelected());
                a.findViewById(R.id.enter_immersive).performClick();
                assertFalse(new ThemeManager(a).fullscreen());
                before[0] = position(a);
                a.findViewById(R.id.enter_immersive).performClick();
            });
            scenario.onActivity(a -> {
                assertArrayEquals(before[0],position(a));
                assertTrue(a.findViewById(R.id.enter_immersive).isSelected());
            });
            scenario.recreate();
            scenario.onActivity(a -> {
                assertTrue(a.findViewById(R.id.tab_settings).isSelected());
                Button toggle = a.findViewById(R.id.enter_immersive);
                assertTrue(toggle.isSelected());
                toggle.performClick();
                assertFalse(toggle.isSelected());
                assertArrayEquals(before[0],position(a));
                toggle.performClick();
                a.findViewById(R.id.tab_apps).performClick();
                a.getOnBackPressedDispatcher().onBackPressed();
                assertFalse(toggle.isSelected());
                assertTrue(a.findViewById(R.id.tab_apps).isSelected());
                assertArrayEquals(before[0],position(a));
            });
        }
    }
}
