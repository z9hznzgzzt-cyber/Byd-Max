package com.bydmax.app;

import android.content.*;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.location.Location;
import android.provider.Settings;
import java.math.BigDecimal;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class Version57Test {
    Context app;
    BydMaxDatabase helper;
    UnitManager units;

    @Before public void setup() {
        app=RuntimeEnvironment.getApplication();
        app.deleteDatabase("bydmax.db");
        helper=new BydMaxDatabase(app);
        units=new UnitManager(app);
        units.prefs.edit().clear().commit();
    }

    @After public void close() { helper.close(); }

    @Test public void upgradeV2PreservesPendingAndLegacy() {
        try(SQLiteDatabase old=app.openOrCreateDatabase("bydmax.db",0,null)) {
            old.execSQL("CREATE TABLE trips(id INTEGER PRIMARY KEY, pending INTEGER, end_soc REAL)");
            old.execSQL("INSERT INTO trips VALUES(1,1,34)");
            old.execSQL("CREATE TABLE legacy_import(done INTEGER)");
            old.execSQL("INSERT INTO legacy_import VALUES(1)");
            old.setVersion(2);
        }
        SQLiteDatabase db=helper.getWritableDatabase();
        assertEquals(BydMaxDatabase.DB_VERSION,db.getVersion());
        assertEquals(34,DatabaseUtils.longForQuery(db,"SELECT end_soc FROM trips WHERE pending=1",null));
        assertEquals(1,DatabaseUtils.queryNumEntries(db,"legacy_import"));
        assertEquals(0,DatabaseUtils.queryNumEntries(db,"consumption_markers"));
    }

    @Test public void cleanCascadeEraseAndRetention() {
        SQLiteDatabase db=helper.getWritableDatabase();
        assertEquals(BydMaxDatabase.DB_VERSION,db.getVersion());
        for(int i=1;i<=3;i++) {
            helper.checkpoint(i,1,10,500,36,i==1);
            db.execSQL("INSERT INTO trip_points(trip_id,recorded_at,lat,lng) VALUES(?,?,0,0)",new Object[]{i,i*86400000L});
        }
        helper.discard(1);
        assertEquals(2,DatabaseUtils.queryNumEntries(db,"trip_points"));
        Travel.prune(db,1,4*86400000L);
        assertEquals(1,DatabaseUtils.queryNumEntries(db,"trip_points"));
        assertEquals(1,Travel.erase(db,3));
        assertEquals(2,DatabaseUtils.queryNumEntries(db,"trips"));
    }

    private Location fix(long ms,double lat,float speed) {
        Location p=new Location("gps");
        p.setElapsedRealtimeNanos(ms*1000000);
        p.setLatitude(lat);
        p.setAccuracy(3);
        p.setSpeed(speed);
        return p;
    }

    @Test public void gpsThresholdsAndBreaks() {
        Travel travel=new Travel();
        Location first=fix(0,0,0);
        assertFalse(Travel.valid(first,6000000000L));
        assertTrue(Travel.valid(first,1));
        assertNotNull(travel.sample(first,1,0,0));
        assertNull(travel.sample(fix(6000,0,0),1,0,0));
        assertNotNull(travel.sample(fix(7000,.0001,3),1,0,0));
        assertNull(travel.sample(fix(8000,.00015,3),1,0,0));
        assertNotNull(travel.sample(fix(9000,.0004,15),1,0,0));
        travel.lost(true);
        assertEquals(1,(int)java.util.Objects.requireNonNull(travel.sample(fix(45000,.001,1),1,0,0)).getAsInteger("segment"));
        assertEquals(2,(int)java.util.Objects.requireNonNull(travel.sample(fix(46000,.002,1),1,0,1)).getAsInteger("segment"));
        Travel.consent(app,true);
        long token=Travel.epoch.get();
        Travel.consent(app,false);
        assertTrue(Travel.epoch.get()>token);
        assertFalse(units.prefs.getBoolean("routes",true));
    }

    @Test public void automaticStopsOnlyAfterContinuousStandstill() {
        Travel travel=new Travel();
        assertFalse(travel.start(fix(0,0,3),0));
        assertTrue(travel.start(fix(10000,.0001,3),10000));
        for(int min:new int[]{3,5,10,0}) {
            travel.lost(true);
            assertFalse(travel.stop(fix(0,0,0),0,min));
            travel.lost(true);
            assertFalse(travel.stop(fix(0,0,0),1000,min));
            assertEquals(min!=0,travel.stop(fix(0,0,0),1000+min*60000,min));
        }
    }

    @Test public void energyUsesAllTripsAndHistoricalPrices() {
        SQLiteDatabase db=helper.getWritableDatabase();
        for(int i=1;i<=65;i++) helper.checkpoint(i,i*20000L,10,1000,60,false);
        assertEquals(65,Energy.km(db,0,2000000),.001);
        assertEquals(50,Energy.km(db,Energy.reference(db,0),2000000),.001);
        assertTrue(Energy.from(0,System.currentTimeMillis())>Energy.from(1,System.currentTimeMillis()));
        assertEquals(1235,Energy.cents(new BigDecimal("10"),1234500));
        for(int i=1;i<=3;i++) {
            ContentValues v=new ContentValues();
            v.put("kind","fuel");
            v.put("recorded_at",i);
            v.put("created_at",i);
            v.put("odometer_km",100*i);
            v.put("full_tank",i==2?0:1);
            v.put("amount",10);
            v.put("unit_price_micros",5000000);
            v.put("total_cost_cents",5000);
            Energy.save(db,-1,v);
        }
        units.prefs.edit().putLong("gasPrice",7000000).apply();
        assertTrue(Energy.metrics(db,units,3,3,2000000).spend.contains("150,00"));
        assertEquals("10,00 km/L",Energy.consumption(db,units,true,0,4));
        assertEquals(3,Energy.reference(db,2));
        Energy.save(db,3,null);
        assertEquals(2,Energy.reference(db,2));
        assertEquals("—",Energy.consumption(db,units,true,0,4));
        db.execSQL("INSERT INTO consumption_markers(kind,recorded_at) VALUES('reset',12)");
        assertEquals(12,Energy.reference(db,3));
        assertEquals(65,DatabaseUtils.queryNumEntries(db,"trips"));
    }

    @Test public void comparableChargesAndMissingPrices() {
        SQLiteDatabase db=helper.getWritableDatabase();
        db.execSQL("INSERT INTO energy_logs(kind,recorded_at,created_at,amount,odometer_km,end_soc) VALUES"
                +"('charge',1,1,20,0,90),('charge',2,2,5,40,80),('charge',3,3,15,100,90)");
        assertEquals("20,00 kWh/100 km",Energy.consumption(db,units,false,0,4));
        assertEquals("—",Energy.consumption(db,units,false,1,2));
        assertEquals("—",Energy.metrics(db,units,3,3,4).spend);
    }

    @Test public void unitsAndVisibility() {
        Signals signals=new Signals();
        assertTrue(signals.visible(units.prefs,0,false));
        units.prefs.edit().putInt("distance",1).putInt("temp",1).putInt("pressure",1)
                .putInt("powerUnit",1).putInt("fuelUnit",1).putBoolean("hideMissing",true)
                .putBoolean("signal1",false).apply();
        assertFalse(signals.visible(units.prefs,0,false));
        assertTrue(signals.visible(units.prefs,0,true));
        assertFalse(signals.visible(units.prefs,1,true));
        assertEquals("77°F",units.temperature(25));
        assertEquals("1 mph",units.speed(1.609344));
        assertEquals("100 ft",units.format(.03048));
        assertEquals("2,50 bar",units.pressure(250));
        assertEquals("5,00 L/100 km",units.consumption(true,5,100));
        assertEquals("0,20 kWh/km",units.consumption(false,20,100));
    }

    @Test public void blockedCellSettingsFallThrough() {
        List<String> attempts=new ArrayList<>();
        SystemSettingsNavigator.cell(new ContextWrapper(app) {
            @Override public void startActivity(Intent intent) {
                attempts.add(intent.getAction());
                assertTrue((intent.getFlags()&Intent.FLAG_ACTIVITY_NEW_TASK)!=0);
                if(attempts.size()==1) throw new SecurityException();
                if(attempts.size()==2) throw new ActivityNotFoundException();
            }
        });
        assertEquals(Arrays.asList(Settings.ACTION_DATA_ROAMING_SETTINGS,Settings.ACTION_WIRELESS_SETTINGS,
                Settings.ACTION_SETTINGS),attempts);
    }
}
