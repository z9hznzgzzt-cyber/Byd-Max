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
                int[] tabs = {R.id.tab_panel,R.id.tab_trips,R.id.tab_apps,R.id.tab_settings};
                int[] pages = {R.id.page_panel,R.id.page_trips,R.id.page_apps,R.id.page_settings};
                View rail = a.findViewById(R.id.driver_rail);
                assertEquals(ThemeViews.dp(rail,76),rail.getWidth());
                for (int i=0; i<tabs.length; i++) {
                    View button = a.findViewById(tabs[i]);
                    assertTrue(button.getHeight() >= ThemeViews.dp(rail,48));
                    assertNotNull(button.getContentDescription());
                    button.performClick();
                    for (int j=0; j<tabs.length; j++) {
                        assertEquals(j==i,a.findViewById(tabs[j]).isSelected());
                        assertEquals(j==i ? View.VISIBLE : View.GONE,a.findViewById(pages[j]).getVisibility());
                    }
                }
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
