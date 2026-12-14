package com.bydmax.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Locale;

final class UnitManager {
    static final double MILE = 1.609344;
    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");
    final SharedPreferences prefs;
    UnitManager(Context app) { prefs = Travel.prefs(app); }
    boolean miles() { return prefs.getInt("distance",0)==1; }
    double distance(double km) { return miles() ? km/MILE : km; }
    double km(double distance) { return miles() ? distance*MILE : distance; }
    String length() { return miles() ? "mi" : "km"; }
    String speedUnit() { return miles() ? "mph" : "km/h"; }
    String speed(double kmh) { return Math.round(distance(kmh))+" "+speedUnit(); }
    String format(double km) {
        if (distance(km)<1) return Math.round(km*1000/(miles() ? .3048 : 1))+(miles() ? " ft" : " m");
        return decimal(distance(km))+" "+length();
    }
    boolean fahrenheit() { return prefs.getInt("temp",0)==1; }
    String temperature(double c) { return Math.round(fahrenheit() ? c*1.8+32 : c)+"°"+(fahrenheit() ? "F":"C"); }
    String pressure(double kpa) {
        int option = prefs.getInt("pressure",0);
        if (option==0) return decimal(kpa/6.894757)+" PSI";
        return option==1 ? decimal(kpa/100)+" bar" : decimal(kpa)+" kPa";
    }
    String consumption(boolean fuel,double amount,double km) {
        if (!(amount>0 && km>0)) return "—";
        if (fuel && prefs.getInt("fuelUnit",0)==0) return decimal(km/amount)+" km/L";
        if (!fuel && prefs.getInt("powerUnit",0)==1) return decimal(amount/km)+" kWh/km";
        return decimal(amount*100/km)+(fuel ? " L/100 km" : " kWh/100 km");
    }
    static String decimal(double value) { return String.format(PT_BR,"%.2f",value); }
}
