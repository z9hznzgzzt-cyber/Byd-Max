package com.bydmax.app;

import android.os.SystemClock;
import java.lang.reflect.*;
import java.util.function.Function;

/** One request per manual session, processed on the existing collector thread. */
final class AcProbe {
    private volatile long requested=-1;
    private static final long QUEUE_MS=5000;
    enum Result {
        EXPIRED("Solicitação expirada"), BLOCKED("Pré-condição não atendida"),
        UNAVAILABLE("Leitura indisponível"), REFUSED("Operação recusada"),
        RETURNED("Retorno recebido"), EFFECT("Verificação de efeito");
        final String label;
        Result(String label){this.label=label;}
    }
    volatile Result resultCode;
    private volatile boolean used;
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
        if(used || requested>=0)return false;
        status="Verificando A/C";
        requested=now;
        return true;
    }
    private static double read(Object d,String key,int... zone)throws ReflectiveOperationException{
        Object n=zone.length==0?d.getClass().getMethod(key).invoke(d):
                d.getClass().getMethod(key,int.class).invoke(d,zone[0]);
        return n instanceof Number?((Number)n).doubleValue():Double.NaN;
    }
    private void log(EngineeringSession data,long at,Result code,String text){
        resultCode=code;
        String stage=code.name();
        text=code.label+" · "+text;
        status=text;
        EngineeringDigest.record("A/C "+text);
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
        Result stage=Result.UNAVAILABLE;
        try{
            if(verifyAt>=0){
                if(SystemClock.elapsedRealtime()<verifyAt)return;
                verifyAt=-1;
                stage=Result.EFFECT;
                double a=read(climate,"getTemprature",1), b=read(climate,"getTemprature",2);
                log(data,at,stage,"Motorista "+driver+" → "+a+" · passageiro "+passenger+" → "+b+
                    (a==target?" · confirmado, alvo observado":" · inconclusivo"));
                return;
            }
            long start=requested;
            long wait=SystemClock.elapsedRealtime()-start;
            data.info("sondaAC.filaMs",Long.toString(wait));
            if(wait<0 || wait>QUEUE_MS){
                log(data,at,Result.EXPIRED,"fila "+wait+" ms");return;
            }
            if(data.paused||data.stopping||data.ended||demo){
                log(data,at,Result.BLOCKED,"sessão inativa ou simulação");return;
            }
            climate=resolve.apply("ac.BYDAutoAcDevice");
            Object gearbox=resolve.apply("gearbox.BYDAutoGearboxDevice");
            Object speed=resolve.apply("speed.BYDAutoSpeedDevice");
            if(climate==null||gearbox==null||speed==null){log(data,at,stage,"HAL indisponível");return;}
            Method setter=climate.getClass().getMethod("setAcTemperature",int.class,int.class,int.class,int.class);
            if(setter.getReturnType()!=int.class||Modifier.isStatic(setter.getModifiers())){
                log(data,at,stage,"Assinatura incompatível");return;
            }
            long sampled=SystemClock.elapsedRealtime();
            passenger=read(climate,"getTemprature",2);
            driver=read(climate,"getTemprature",1);
            double power=read(climate,"getAcStartState"), gear=read(gearbox,"getGearboxAutoModeType");
            double kmh=read(speed,"getCurrentSpeed");
            data.info("sondaAC.antes","P bruto="+gear+" km/h="+kmh+" AC="+power+" zonas="+driver+"/"+passenger);
            long age=SystemClock.elapsedRealtime()-sampled;
            data.info("sondaAC.leituraMs",Long.toString(age));
            if(!Double.isFinite(driver+power+gear+kmh) || VehicleCapabilities.absent(driver)
                    || VehicleCapabilities.absent(power)||VehicleCapabilities.absent(gear)||VehicleCapabilities.absent(kmh)
                    || age<0 || age>1000){
                log(data,at,Result.UNAVAILABLE,"dados inválidos ou vencidos · "+age+" ms");return;
            }
            if(data.paused||data.stopping||data.ended||!SafetyGate.acProbe(demo || VehicleCommandController.shared.demo,gear,kmh,power,driver,SystemClock.elapsedRealtime()-sampled)){
                log(data,at,Result.BLOCKED,"Bloqueada · confira P, velocidade, A/C e temperatura");return;
            }
            target=Math.min(33,Math.max(17,(int)driver+1));
            stage=Result.REFUSED;
            used=true;
            try{
                sentAt=at;
                Object result=setter.invoke(climate,1,target,0,1);
                log(data,at,Result.RETURNED,"Alvo "+target+" °C · retorno bruto "+result);
            }finally{verifyAt=SystemClock.elapsedRealtime()+1500;}
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            Throwable cause=error.getCause()==null?error:error.getCause();
            if(stage==Result.REFUSED)verifyAt=-1;
            log(data,at,stage,(stage==Result.EFFECT?"inconclusivo · ":"")+cause.getClass().getSimpleName());
        }finally{
            requested=-1;
        }
    }
}
