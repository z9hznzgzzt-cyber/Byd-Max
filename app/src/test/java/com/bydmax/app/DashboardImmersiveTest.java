package com.bydmax.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;
import androidx.test.core.app.ActivityScenario;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class DashboardImmersiveTest {
    @Test
    @Config(qualifiers = "w360dp-h800dp")
    public void phoneCanShowDockAndRestoreStandardControls() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                View dock = activity.findViewById(R.id.dashboard_dock);
                assertEquals(View.GONE, dock.getVisibility());
                activity.findViewById(R.id.enter_immersive).performClick();
                assertEquals(View.VISIBLE, dock.getVisibility());
                assertEquals(View.GONE, activity.findViewById(R.id.standard_tabs).getVisibility());
                assertFalse(activity.findViewById(R.id.climate_power).isEnabled());
                assertFalse(activity.findViewById(R.id.climate_cooler).isEnabled());
                assertFalse(activity.findViewById(R.id.climate_warmer).isEnabled());

                activity.findViewById(R.id.dock_trips).performClick();
                assertEquals(View.VISIBLE, activity.findViewById(R.id.page_trips).getVisibility());
                activity.findViewById(R.id.exit_immersive).performClick();
                assertEquals(View.GONE, dock.getVisibility());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.standard_tabs).getVisibility());
                assertTrue(activity.findViewById(R.id.tab_trips).isSelected());
            });
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land")
    public void wideDockSurvivesRecreationAndBackRestoresSystemBars() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                activity.findViewById(R.id.enter_immersive).performClick();
                activity.findViewById(R.id.dock_apps).performClick();
            });
            scenario.recreate();
            scenario.onActivity(activity -> {
                assertEquals(View.VISIBLE, activity.findViewById(R.id.dashboard_dock).getVisibility());
                assertTrue(activity.findViewById(R.id.dock_apps).isSelected());
                activity.getOnBackPressedDispatcher().onBackPressed();
                assertEquals(View.GONE, activity.findViewById(R.id.dashboard_dock).getVisibility());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.enter_immersive).getVisibility());
                assertTrue(activity.findViewById(R.id.tab_apps).isSelected());
            });
        }
    }
}
