package com.bydmax.app;

import android.content.Intent;
import androidx.test.core.app.ActivityScenario;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w960dp-h540dp-land")
public class ClimateNavigationTest {
    @Test public void climateRotationKeepsStateAndBackOpensControls() {
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a->{
                a.findViewById(R.id.toggle_demo).performClick();
                a.onNewIntent(new Intent(MainActivity.CLIMATE));
                VehicleCommandController.shared.command(VehicleCapabilities.Operation.PASSENGER,26);
                VehicleCommandController.shared.command(VehicleCapabilities.Operation.FAN,0);
            });
            scenario.recreate();
            scenario.onActivity(a->{
                assertTrue(a.findViewById(R.id.tab_controls).isSelected());
                VehiclePages page=a.findViewById(R.id.page_controls);
                assertEquals(0,page.section);
                assertEquals(26,VehicleCommandController.shared.get(VehicleCapabilities.Operation.PASSENGER));
                a.getOnBackPressedDispatcher().onBackPressed();
                assertEquals(1,page.section);
            });
        }
    }

}
