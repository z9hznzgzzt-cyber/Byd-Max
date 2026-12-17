package com.bydmax.app;

import android.content.SharedPreferences;
import static com.bydmax.app.VehicleCapabilities.State;

final class Signals {
    static final String[] LABELS={"Bateria","Combustível","Autonomia EV","Autonomia combustível","Odômetro",
            "Rotação","Potência do motor","A/C · ajuste","Temperatura externa","Bateria auxiliar","Marcha","Recarga · código"};
    private static final double[] SAMPLE={68,54,86,416,17252,1800,36,22,28,12.6,3,0};
    final Double[] values=new Double[LABELS.length];
    final State[] states=new State[LABELS.length];

    Signals() { java.util.Arrays.fill(states,State.UNKNOWN); }
    void standard(VehicleSnapshot v) {
        Double[] basic={v.battery,v.fuel,v.electricRange,v.fuelRange,v.odometer};
        System.arraycopy(basic,0,values,0,5);
        values[10]=v.gear;
        values[11]=v.charging;
        for(int i:new int[]{0,1,2,3,4,10,11}) states[i]=values[i]!=null ? State.VALIDATED :
                states[i]==State.RESTRICTED ? State.RESTRICTED : State.UNAVAILABLE;
    }
    void probe(int i,Object device,String method,double min,double max,int... args) {
        if(device==null) { if(states[i]!=State.RESTRICTED) states[i]=State.UNAVAILABLE; return; }
        try {
            java.lang.reflect.Method m=args.length==0 ? device.getClass().getMethod(method) :
                    device.getClass().getMethod(method,int.class);
            states[i]=State.DETECTED;
            Object raw=args.length==0?m.invoke(device):m.invoke(device,args[0]);
            if(raw instanceof Number) {
                double v=((Number)raw).doubleValue();
                if(Double.isFinite(v) && !VehicleCapabilities.absent(v) && v>=min && v<=max) {
                    values[i]=v;
                    states[i]=State.EXPERIMENTAL;
                }
            }
        } catch(ReflectiveOperationException | RuntimeException | LinkageError e) {
            if(e instanceof SecurityException || e.getCause() instanceof SecurityException) states[i]=State.RESTRICTED;
            else if(states[i]==State.UNKNOWN) states[i]=State.UNAVAILABLE;
        }
    }
    boolean any() { for(Double v:values) if(v!=null) return true; return false; }
    boolean visible(SharedPreferences p,int i,boolean demo) {
        return p.getBoolean("signal"+i,true) && (demo || !p.getBoolean("hideMissing",false) || values[i]!=null);
    }
    String status(int i,boolean demo) {
        if(demo) return "Simulado";
        switch(states[i]) {
            case VALIDATED: return "Disponível";
            case DETECTED: return "Detectado";
            case RESTRICTED: return "Restrito";
            case EXPERIMENTAL: return "Leitura experimental";
            case UNAVAILABLE: return "Indisponível";
            default: return "Aguardando leitura";
        }
    }
    String format(UnitManager u,int i,boolean demo) {
        if(!demo && values[i]==null) return "—";
        double v=demo?SAMPLE[i]:values[i];
        String prefix=!demo && states[i]==State.EXPERIMENTAL?"≈ ":"";
        switch(i) {
            case 0: return String.format(java.util.Locale.forLanguageTag("pt-BR"),"%.1f%%",v);
            case 1: return Math.round(v)+"%";
            case 2: case 3: case 4: return u.format(v);
            case 5: return prefix+Math.round(v)+" rpm";
            case 6: return prefix+UnitManager.decimal(v)+" kW";
            case 7: case 8: return prefix+u.temperature(v);
            case 10: return VehicleSignalCatalog.GEAR.format(v);
            case 9: return prefix+UnitManager.decimal(v)+" V";
            default: return String.valueOf((int)v);
        }
    }
}
