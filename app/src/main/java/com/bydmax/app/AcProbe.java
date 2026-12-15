package com.bydmax.app;

import android.os.SystemClock;
import java.lang.reflect.*;
import java.util.function.Function;

/** One request per manual session, processed on the existing collector thread. */
final class AcProbe {
    private volatile long requested=-1;
    private boolean used;
    private long verifyAt=-1;
    private volatile long sentAt=-1;
    void feedback(EngineeringSession data,String key,String raw,long at){
        if(sentAt<0 || at<sentAt || at-sentAt>5000)return;
        if(key.equals("ac.push.1077936168") || key.equals("ac.push.1077936176"))
            data.info("sondaAC."+key+"."+at,raw);
    }
    private Object climate;
    private double driver, passenger;
    private int target;
    volatile String status="";
    synchronized boolean request(long now){
        if(used)return false;
        used=true;
        status="Verificando A/C";
        requested=now;
        return true;
    }
    private static double read(Object d,String key,int... zone)throws ReflectiveOperationException{
        Object n=zone.length==0?d.getClass().getMethod(key).invoke(d):
                d.getClass().getMethod(key,int.class).invoke(d,zone[0]);
        return n instanceof Number?((Number)n).doubleValue():Double.NaN;
    }
    private void log(EngineeringSession data,long at,String stage,String text){
        status=text;
        data.info("sondaAC."+stage,text);
        data.mark(at,"Sonda A/C · "+text);
    }
    static void constants(Object d,EngineeringSession data){
        for(Field f:d.getClass().getFields()){
            int flags=f.getModifiers();
            if(!Modifier.isStatic(flags)||!Modifier.isFinal(flags)||f.getType()!=int.class ||
                    !f.getName().matches(".*(TEMP|CELSIUS|SOURCE|UNIT).*"))continue;
            try{data.info("sondaAC.const."+f.getName(),String.valueOf(f.getInt(null)));}
            catch(IllegalAccessException|RuntimeException ignored){}
        }
    }
    void step(EngineeringSession data,Function<String,Object> resolve,long at,boolean demo){
        if(requested<0 && verifyAt<0)return;
        String stage="pré-condição";
        try{
            if(verifyAt>=0){
                if(SystemClock.elapsedRealtime()<verifyAt)return;
                verifyAt=-1;
                stage="releitura";
                double a=read(climate,"getTemprature",1), b=read(climate,"getTemprature",2);
                log(data,at,stage,"Motorista "+driver+" → "+a+" · passageiro "+passenger+" → "+b+
                    (a==target?" · alvo observado":" · alvo não confirmado"));
                return;
            }
            long start=requested;
            requested=-1;
            if(data.paused||data.stopping||data.ended||demo||SystemClock.elapsedRealtime()-start>2000){
                log(data,at,stage,"Cancelada ou expirada");return;
            }
            climate=resolve.apply("ac.BYDAutoAcDevice");
            Object gearbox=resolve.apply("gearbox.BYDAutoGearboxDevice");
            Object speed=resolve.apply("speed.BYDAutoSpeedDevice");
            if(climate==null||gearbox==null||speed==null){log(data,at,stage,"HAL indisponível");return;}
            Method setter=climate.getClass().getMethod("setAcTemperature",int.class,int.class,int.class,int.class);
            if(setter.getReturnType()!=int.class||Modifier.isStatic(setter.getModifiers())){
                log(data,at,stage,"Assinatura incompatível");return;
            }
            passenger=read(climate,"getTemprature",2);
            driver=read(climate,"getTemprature",1);
            double power=read(climate,"getAcStartState"), gear=read(gearbox,"getGearboxAutoModeType");
            double kmh=read(speed,"getCurrentSpeed");
            data.info("sondaAC.antes","P bruto="+gear+" km/h="+kmh+" AC="+power+" zonas="+driver+"/"+passenger);
            if(data.paused||data.stopping||data.ended||!SafetyGate.acProbe(demo || VehicleCommandController.shared.demo,gear,kmh,power,driver,SystemClock.elapsedRealtime()-start)){
                log(data,at,stage,"Bloqueada · confira P, velocidade, A/C e temperatura");return;
            }
            target=Math.min(33,Math.max(17,(int)driver+1));
            stage="escrita";
            try{
                sentAt=at;
                Object result=setter.invoke(climate,1,target,0,1);
                log(data,at,stage,"Alvo "+target+" °C · retorno bruto "+result);
            }finally{verifyAt=SystemClock.elapsedRealtime()+1500;}
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            Throwable cause=error.getCause()==null?error:error.getCause();
            log(data,at,stage,stage+" · "+cause.getClass().getSimpleName());
        }
    }
}
