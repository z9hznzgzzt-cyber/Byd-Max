package com.bydmax.app;

import java.util.*;
import static com.bydmax.app.VehicleSignalCatalog.*;
import static com.bydmax.app.SignalValue.Status.*;
import static com.bydmax.app.SignalValue.Source.*;
import com.bydmax.app.VehicleCapabilities.Operation;

/** All timestamps use elapsed realtime including deep sleep. No SDK objects escape. */
final class VehicleReadings {
    private final EnumMap<VehicleSignalCatalog,SignalValue> data=new EnumMap<>(VehicleSignalCatalog.class);
    private final EnumMap<VehicleSignalCatalog,Long> modern=new EnumMap<>(VehicleSignalCatalog.class);
    private final DmiPowertrainMapper dmiMapper=new DmiPowertrainMapper();
    private boolean evRpmMode;
    private long voiceUntil;
    private Double savedPreset;
    private long generation;
    private VehicleSnapshot cached;
    private long nextExpiry=Long.MAX_VALUE;
    synchronized long reset(){
        data.replaceAll((key,s)->s.stale());
        cached=null;
        voiceUntil=0; savedPreset=null; evRpmMode=false;
        dmiMapper.reset();
        modern.clear();
        return ++generation;
    }
    synchronized void recordBatteryCurrentSample(double amps,long nowMs){
        Double volts=get(HV);
        if(volts!=null)dmiMapper.recordBatterySample(volts,amps,nowMs);
    }
    synchronized boolean accept(VehicleSignalCatalog key,Double value,SignalValue.Source source,
                                long start,long end,long epoch,boolean restricted){
        if(key==null || (key.pushOnly() && source==POLL) || source==DEMO || generation!=epoch || end<start)return false;
        SignalValue previous=data.get(key);
        if(previous!=null && previous.connectionGenerationId==epoch &&
                (start<previous.startNanos || (source==POLL && previous.source!=POLL && start<=previous.endNanos)))return false;
        Long modernEnd = modern.get(key);
        if (source == LEGACY && modernEnd != null && end - modernEnd < key.ttl) return false;
        boolean valid=value!=null && key.valid(value);
        if(!valid && source!=POLL)return false;
        if(!valid && key!=SPEED && key!=GEAR && !restricted && previous!=null && previous.status==VALID && end-previous.endNanos<key.ttl)return false;
        if(valid && key==RPM){
            if(value==8191.0){
                evRpmMode=true;
                value=0.0;
            }else{
                evRpmMode=false;
            }
        }
        if(valid && (key==HV || key==AMPS)){
            Double volts=key==HV?value:get(HV);
            Double amps=key==AMPS?value:get(AMPS);
            if(volts!=null && amps!=null)dmiMapper.recordBatterySample(volts,amps,end/1_000_000L);
        }
        if(valid && key==VOICE && value!=0){
            if(end>=voiceUntil) savedPreset=get(EQ);
            voiceUntil=end+15_000_000_000L;
        }else if(valid && key==VOICE && end<voiceUntil){
            voiceUntil=end+10_000_000_000L;
        }
        if(key==EQ && valid && value!=1 && end<voiceUntil)savedPreset=value;
        if(source==PUSH)modern.put(key,end);
        cached=null;
        data.put(key,new SignalValue(valid?value:null,source,valid?VALID:restricted?RESTRICTED:UNAVAILABLE,start,end,epoch));
        return true;
    }
    private Double get(VehicleSignalCatalog k){
        SignalValue s=data.get(k);
        return s!=null && s.status==VALID?s.value:null;
    }
    private static void bind(VehicleSnapshot v,Operation op,Double n){
        if(n==null || n!=Math.rint(n))return;
        v.controls.put(op,n.intValue());
        v.capabilities.observe(op,n);
    }
    synchronized VehicleSnapshot snapshot(long now){
        if(cached!=null && now<=nextExpiry)return cached;
        nextExpiry=Long.MAX_VALUE;
        data.replaceAll((k,s)->{
            if(s.status!=VALID || k.eventDriven())return s;
            long deadline=s.endNanos+k.ttl;
            if(now>deadline)return s.stale();
            nextExpiry=Math.min(nextExpiry,deadline);
            return s;
        });
        Double soc=get(SOC_PRECISE);
        if(soc==null)soc=get(SOC);
        VehicleSnapshot v=new VehicleSnapshot(now/1000000,get(SPEED),soc,get(FUEL),get(EV),get(RANGE),
                get(ODO),get(CHARGE),get(GEAR),get(AC),get(ENERGY),null);
        v.evRpmMode=evRpmMode;
        Double es=get(ENERGY_STATE);
        boolean acCharging=DmiPowertrainMapper.isActiveCharging(get(BMS),get(CHARGE),get(GUN),get(PLUG));
        v.dmi=dmiMapper.evaluate(es==null?null:es.intValue(),get(POWER),get(HV),get(AMPS),
                get(RPM),get(SPEED),evRpmMode,acCharging,now/1_000_000L);
        v.readings=Collections.unmodifiableMap(new EnumMap<>(data));
        v.signals=new Signals();
        v.signals.standard(v);
        int i=0;
        for(VehicleSignalCatalog k:new VehicleSignalCatalog[]{SOC,FUEL,EV,RANGE,ODO,RPM,POWER,LEFT,OUTSIDE,AUX,GEAR,CHARGE}){
            Double val = k==SOC ? soc : get(k);
            v.signals.values[i]=val;
            SignalValue sv = (k==SOC && get(SOC_PRECISE)!=null) ? data.get(SOC_PRECISE) : data.get(k);
            v.signals.states[i++]=val!=null?VehicleCapabilities.State.VALIDATED:
                    sv!=null&&sv.status==RESTRICTED?VehicleCapabilities.State.RESTRICTED:VehicleCapabilities.State.UNAVAILABLE;
        }
        for(Operation op:Operation.values())v.capabilities.record(op,VehicleCapabilities.State.UNAVAILABLE);
        bind(v,Operation.AC_POWER,get(AC));
        bind(v,Operation.DRIVER,get(LEFT));bind(v,Operation.PASSENGER,get(RIGHT));
        bind(v,Operation.FRONT,get(FRONT_GLASS));bind(v,Operation.REAR,get(BACK_GLASS));
        bind(v,Operation.COMPRESSOR,get(COMP));bind(v,Operation.RECIRCULATE,get(CYCLE));
        bind(v,Operation.MAX_AC,get(MAX));bind(v,Operation.WINDOW_PERCENT,get(WINDOW1));
        bind(v,Operation.AUDIO,get(EQ));bind(v,Operation.CHARGING,get(CHARGE));
        Double drive = get(DRIVE);
        bind(v,Operation.OPERATION_MODE,drive);v.operationMode=drive;
        Double day = get(DAY);
        if(day!=null)bind(v,Operation.DRL,day==1?1d:0d);
        Double separate = get(SEPARATE);
        if(separate!=null)bind(v,Operation.SYNC,1-separate);
        Double clean = get(CLEAN);
        if(clean!=null)bind(v,Operation.PURIFY,clean==1?1d:0d);
        Double wind = get(WIND);
        if(wind!=null)v.windLevel=wind.intValue();
        if(v.ac!=null && v.ac==0)bind(v,Operation.FAN,0d);
        else if(v.ac!=null && Double.valueOf(0).equals(get(MODE)))bind(v,Operation.FAN,8d);
        else bind(v,Operation.FAN,wind);
        Double flow = get(FLOW);
        if(flow!=null){
            int mask=WindModes.mask(flow.intValue());
            bind(v,Operation.FACE,(double)(mask&1));bind(v,Operation.FEET,(double)((mask>>1)&1));
            bind(v,Operation.GLASS,(double)((mask>>2)&1));
        }
        if(now<voiceUntil && savedPreset!=null && Double.valueOf(1).equals(get(EQ))){
            v.musicPreset=savedPreset;
            nextExpiry=Math.min(nextExpiry,voiceUntil-1);
        }
        cached=v;
        return v;
    }
}