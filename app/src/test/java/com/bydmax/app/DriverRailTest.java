package com.bydmax.app;

import android.content.Context;
import android.location.Location;
import androidx.test.core.app.ApplicationProvider;
import java.util.Calendar;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class DriverRailTest {
    private final Context app = ApplicationProvider.getApplicationContext();

    @Test public void airplaneAndRestrictedConnections() {
        android.view.View root = android.view.LayoutInflater.from(app).inflate(R.layout.driver_rail,null);
        DriverRail rail = new DriverRail(root,new ThemeManager(app));
        rail.apply(new ThemeManager(app).resolve(0));
        rail.showConnections(false,null,false,true,true);
        assertEquals(0,root.findViewById(R.id.status_airplane).getVisibility());
        for (int id : new int[]{R.id.status_gps,R.id.status_wifi,R.id.status_bluetooth,R.id.status_cell})
            assertEquals(android.view.View.GONE,root.findViewById(id).getVisibility());
        rail.showConnections(true,true,true,true,true);
        assertEquals(0,root.findViewById(R.id.status_wifi).getVisibility());
        assertEquals(0,root.findViewById(R.id.status_bluetooth).getVisibility());
        assertEquals(android.view.View.GONE,root.findViewById(R.id.status_cell).getVisibility());
        rail.demo = true;
        rail.showConnections(false,false,null,true,false);
        assertEquals(0,root.findViewById(R.id.status_bluetooth).getVisibility());
        assertEquals(0,root.findViewById(R.id.status_cell).getVisibility());
        assertEquals(android.view.View.GONE,root.findViewById(R.id.status_airplane).getVisibility());
    }

    @Test public void compactClock() {
        Calendar time = Calendar.getInstance();
        time.set(2026,0,1,12,59);
        android.text.Spanned label = (android.text.Spanned)DriverRail.clockLabel(time.getTime(),ThemeManager.Clock.H12);
        assertEquals("12:59 PM",label.toString());
        android.text.style.RelativeSizeSpan span = label.getSpans(0,label.length(),android.text.style.RelativeSizeSpan.class)[0];
        assertEquals(.68f,span.getSizeChange(),.001f);
        assertEquals(6,label.getSpanStart(span));
        assertEquals(8,label.getSpanEnd(span));
        android.view.View root = android.view.LayoutInflater.from(app).inflate(R.layout.driver_rail,null);
        android.widget.TextView clock = root.findViewById(R.id.rail_time);
        clock.setText(label);
        int exact = android.view.View.MeasureSpec.EXACTLY;
        clock.measure(android.view.View.MeasureSpec.makeMeasureSpec(clock.getLayoutParams().width,exact),
                android.view.View.MeasureSpec.makeMeasureSpec(clock.getLayoutParams().height,exact));
        clock.layout(0,0,clock.getMeasuredWidth(),clock.getMeasuredHeight());
        assertEquals(1,clock.getLineCount());
        assertEquals(label.length(),clock.getLayout().getLineEnd(0));
        assertTrue(clock.getLayout().getLineWidth(0) <= clock.getWidth());
    }

    @Test public void midnightNoonAndPreferences() {
        ThemeManager theme = new ThemeManager(app);
        theme.reset();
        Calendar time = Calendar.getInstance();
        time.set(2026,0,1,0,5);
        assertEquals("00:05",DriverRail.clock(time.getTime(),theme.clock()));
        theme.set(ThemeManager.Clock.H12);
        ThemeManager reopened = new ThemeManager(app);
        assertEquals("12:05 AM",DriverRail.clock(time.getTime(),reopened.clock()));
        time.set(Calendar.HOUR_OF_DAY,12);
        assertEquals("12:05 PM",DriverRail.clock(time.getTime(),reopened.clock()));
        time.set(Calendar.HOUR_OF_DAY,23);
        assertEquals("11:05 PM",DriverRail.clock(time.getTime(),reopened.clock()));
        theme.reset();
        assertEquals("23:05",DriverRail.clock(time.getTime(),theme.clock()));
    }

    @Test public void wmo() {
        assertEquals(R.drawable.rail_sun,Weather.icon(0));
        assertEquals(R.drawable.rail_cloud,Weather.icon(3));
        assertEquals(R.drawable.rail_fog,Weather.icon(48));
        assertEquals(R.drawable.rail_rain,Weather.icon(63));
        assertEquals(R.drawable.rail_rain,Weather.icon(82));
        assertEquals(R.drawable.rail_snow,Weather.icon(85));
        assertEquals(R.drawable.rail_storm,Weather.icon(99));
        assertEquals(R.drawable.rail_neutral,Weather.icon(1234));
    }

    @Test public void offlineAndInvalidResponsesKeepLastGoodObservation() {
        Weather weather = new Weather(app);
        assertEquals("--°",weather.degrees());
        assertEquals(R.drawable.rail_neutral,weather.icon());
        weather.cache(21.8,95);
        weather.cache(Double.NaN,0);
        Weather restored = new Weather(app);
        assertEquals("22°",restored.degrees());
        assertEquals(R.drawable.rail_storm,restored.icon());
    }

    @Test public void throttleSurvivesRecreationAndMovement() {
        Location fix = new Location("gps");
        fix.setLatitude(-23);
        fix.setLongitude(-46);
        assertTrue(new Weather(app).reserve(fix,1000));
        Weather weather = new Weather(app);
        assertFalse(weather.reserve(fix,1200999));
        assertTrue(weather.reserve(fix,1201000));
        fix.setLatitude(-23.04);
        assertFalse(weather.reserve(fix,1202000));
        fix.setLatitude(-23.05);
        assertTrue(weather.reserve(fix,1203000));
        assertFalse(weather.reserve(fix,1203001));
    }

    @Test public void rejectStaleFutureAndInvalidFixes() {
        Location fix = new Location("gps");
        fix.setElapsedRealtimeNanos(10);
        assertTrue(Weather.valid(fix,11));
        assertFalse(Weather.valid(fix,9));
        assertFalse(Weather.valid(fix,3601000000000L));
        fix.setLatitude(Double.NaN);
        assertFalse(Weather.valid(fix,11));
    }

    @Test public void driverRailDisablesStateSaveAcrossOrientations() {
        android.content.res.Configuration portraitCfg = new android.content.res.Configuration(app.getResources().getConfiguration());
        portraitCfg.orientation = android.content.res.Configuration.ORIENTATION_PORTRAIT;
        android.content.res.Configuration landCfg = new android.content.res.Configuration(app.getResources().getConfiguration());
        landCfg.orientation = android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        android.view.View portrait = android.view.LayoutInflater.from(app.createConfigurationContext(portraitCfg))
                .inflate(R.layout.driver_rail, null);
        android.view.View landscape = android.view.LayoutInflater.from(app.createConfigurationContext(landCfg))
                .inflate(R.layout.driver_rail, null);
        assertFalse(portrait.isSaveEnabled());
        assertFalse(landscape.isSaveEnabled());
        android.util.SparseArray<android.os.Parcelable> state = new android.util.SparseArray<>();
        portrait.saveHierarchyState(state);
        assertNull(state.get(R.id.driver_rail));
        landscape.restoreHierarchyState(state);
        state.clear();
        landscape.saveHierarchyState(state);
        assertNull(state.get(R.id.driver_rail));
        portrait.restoreHierarchyState(state);
    }
}
