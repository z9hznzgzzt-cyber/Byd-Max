package com.bydmax.app;

import android.content.Intent;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w960dp-h540dp-land")
public class Version58Test {
    private TextView find(View v,String text) {
        if(v instanceof TextView && text.contentEquals(((TextView)v).getText())) return (TextView)v;
        if(v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++) {
                TextView result=find(group.getChildAt(i),text);
                if(result!=null) return result;
            }
        }
        return null;
    }

    @Test public void clockTracksSystemZoneAfterFirstUse() {
        java.util.TimeZone original = java.util.TimeZone.getDefault();
        try {
            java.util.Date instant = new java.util.Date(0);
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
            assertEquals("00:00", DriverRail.clock(instant, ThemeManager.Clock.H24));
            assertEquals("12:00 AM", DriverRail.clock(instant, ThemeManager.Clock.H12));
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("GMT-03:00"));
            assertEquals("21:00", DriverRail.clock(instant, ThemeManager.Clock.H24));
            assertEquals("9:00 PM", DriverRail.clock(instant, ThemeManager.Clock.H12));
        } finally { java.util.TimeZone.setDefault(original); }
    }

    @Test public void legacyMediaAccessRequiresExactComponent() {
        android.content.ComponentName expected = new android.content.ComponentName("com.bydmax.app","com.bydmax.app.MediaAccess");
        assertFalse(DockMedia.hasListener(null,expected));
        assertFalse(DockMedia.hasListener("com.bydmax.app/.MediaAccessOther",expected));
        assertTrue(DockMedia.hasListener("other/.Listener:"+expected.flattenToShortString(),expected));
        assertTrue(DockMedia.hasListener(expected.flattenToString(),expected));
    }

    @Test public void missingLocationPermissionDoesNotArmRecording() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(
                android.Manifest.permission.ACCESS_FINE_LOCATION);
        org.robolectric.android.controller.ServiceController<TelemetryService> controller =
                Robolectric.buildService(TelemetryService.class).create();
        try {
            TelemetryService service = controller.get();
            assertEquals(android.app.Service.START_NOT_STICKY,service.onStartCommand(new Intent(),0,1));
            assertFalse(TelemetryService.active);
            assertFalse(TelemetryService.recording);
        } finally { controller.destroy(); }
    }

    @Test public void defaultsAndUnitsPersist() {
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a->{
                ThemeManager theme=new ThemeManager(a);
                assertTrue(theme.fullscreen());
                assertTrue(theme.taskbar());
                theme.taskbar(false);
                a.findViewById(R.id.tab_settings).performClick();
                assertNotNull(find(a.getWindow().getDecorView(),"Barra de Tarefas"));
                assertNotNull(find(a.getWindow().getDecorView(),"Barra de Status"));
                a.findViewById(R.id.enter_immersive).performClick();
                a.findViewById(R.id.units).performClick();
                View body=a.findViewById(R.id.settings_body);
                for(String name:new String[]{"mi · mph","L/100 km","kWh/km","bar","°F"}) {
                    TextView unit=find(body,name);
                    unit.performClick();
                    assertTrue(unit.isSelected());
                }
                assertFalse(find(body,"°C").isSelected());
                assertTrue(new UnitManager(a).fahrenheit());
            });
            scenario.recreate();
            scenario.onActivity(a->{
                assertFalse(new ThemeManager(a).fullscreen());
                assertFalse(new ThemeManager(a).taskbar());
                assertTrue(new UnitManager(a).miles());
            });
        }
    }

    @Test public void homeIsOptionalAndReversible() {
        android.content.Context c=RuntimeEnvironment.getApplication();
        assertFalse(HomeMode.enabled(c));
        assertTrue(HomeMode.set(c,true));
        Intent home=new Intent(c,MainActivity.class).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        assertTrue(HomeMode.launched(home));
        assertFalse(HomeMode.launched(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)));
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(home)) {
            scenario.onActivity(a->{
                a.getOnBackPressedDispatcher().onBackPressed();
                a.getOnBackPressedDispatcher().onBackPressed();
                assertFalse(a.isFinishing());
                assertTrue(HomeMode.enabled(a));
            });
        }
        assertFalse(HomeMode.set(c,false));
    }
}
