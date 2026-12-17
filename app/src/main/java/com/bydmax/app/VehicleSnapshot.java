package com.bydmax.app;

final class VehicleSnapshot {
    final long capturedAt;
    Signals signals;
    java.util.Map<VehicleSignalCatalog,SignalValue> readings=java.util.Collections.emptyMap();
    Double value(VehicleSignalCatalog key){
        SignalValue s=readings.get(key);
        return s!=null && s.status==SignalValue.Status.VALID?s.value:null;
    }
    Double musicPreset;
    String label(VehicleSignalCatalog key){
        if(key==VehicleSignalCatalog.EQ && musicPreset!=null)return key.format(musicPreset);
        if(key==VehicleSignalCatalog.BOOT){
            Double left=value(VehicleSignalCatalog.STRUT_L),right=value(VehicleSignalCatalog.STRUT_R);
            if(left!=null && left.equals(right)){
                if(left==1)return "Abrindo";
                if(left==2)return "Fechando";
            }
        }
        if(key==VehicleSignalCatalog.REST && value(key)!=null){
            int minutes=value(key).intValue();
            return minutes/60+" h "+minutes%60+" min";
        }
        return key.format(value(key));
    }
    String chargePower(){
        Double volts=value(VehicleSignalCatalog.HV),amps=value(VehicleSignalCatalog.AMPS);
        if(!Double.valueOf(1).equals(value(VehicleSignalCatalog.BMS)) || volts==null || amps==null || amps>=0)return "—";
        SignalValue v=readings.get(VehicleSignalCatalog.HV),a=readings.get(VehicleSignalCatalog.AMPS);
        if(Math.abs(v.endNanos-a.endNanos)>2000000000L)return "—";
        return String.format(java.util.Locale.forLanguageTag("pt-BR"),"%.2f kW",volts*amps/1000);
    }
    String summary(VehicleSignalCatalog... keys){
        StringBuilder text=new StringBuilder();
        for(VehicleSignalCatalog k:keys){
            if(value(k)==null)continue;
            if(text.length()>0)text.append("  ·  ");
            text.append(k.label).append(" ").append(label(k));
        }
        return text.toString();
    }
    final VehicleCapabilities capabilities = new VehicleCapabilities();
    final java.util.EnumMap<VehicleCapabilities.Operation,Integer> controls =
            new java.util.EnumMap<>(VehicleCapabilities.Operation.class);
    int minTemp, maxTemp, windLevel;
    Double engineVoiceSource, operationMode;
    boolean evRpmMode;
    DmiPowertrainMapper.State dmi;
    final Double speed, battery, fuel, electricRange, fuelRange, odometer, charging, gear, ac, energy, generation;

    VehicleSnapshot(long capturedAt, Double speed, Double battery, Double fuel, Double electricRange,
            Double fuelRange, Double odometer, Double charging, Double gear, Double ac,
            Double energy, Double generation) {
        this.capturedAt = capturedAt;
        this.speed = speed;
        this.battery = battery;
        this.fuel = fuel;
        this.electricRange = electricRange;
        this.fuelRange = fuelRange;
        this.odometer = odometer;
        this.charging = charging;
        this.gear = gear;
        this.ac = ac;
        this.energy = energy;
        this.generation = generation;
    }
}
