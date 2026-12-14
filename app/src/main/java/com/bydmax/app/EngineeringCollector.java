package com.bydmax.app;

import android.os.SystemClock;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

final class EngineeringCollector implements Runnable {
    static final String[] PROFILES={"Geral","Vidros","Portas","Climatização","Câmbio","Energia","Áudio","Configurações"};
    private final EngineeringSession data;
    private final BydVehicleRepository repo;
    private final List<Reader> readers=new ArrayList<>();
    final AtomicInteger request=new AtomicInteger();
    final long origin=SystemClock.elapsedRealtime();
    long now(){return SystemClock.elapsedRealtime()-origin;}
    EngineeringCollector(EngineeringSession data,BydVehicleRepository repo){this.data=data;this.repo=repo;}

    static final class Reader {
        final String key, group;
        final Method method;
        final Object target;
        final Integer area;
        long next;
        int slow, errors;
        String quarantine;
        Reader(String group,Object target,Method method,Integer area){
            this.group=group;this.method=method;this.target=target;this.area=area;
            key=group+"."+method.getName()+"("+(area==null?"":area.toString())+")";
        }
        int period(String profile) {
            String name=method.getName();
            boolean window=name.contains("Window"), door=name.contains("Door");
            if(profile.equals("Vidros") && window || profile.equals("Portas") && door ||
                    profile.equals("Climatização") && group.equals("ac") && (name.startsWith("getAcWind") || name.equals("getTemprature")) ||
                    profile.equals("Câmbio") && group.equals("gearbox")) return 250;
            if(window || door || group.equals("speed") || group.equals("gearbox") || group.equals("ac")) return 500;
            if(group.equals("statistic")) return 5000;
            if(group.equals("setting") && !profile.equals("Configurações") ||
                    group.equals("audio") && !profile.equals("Áudio") ||
                    group.equals("charging") && !profile.equals("Energia")) return 0;
            return 2000;
        }
        void timing(long ms) {
            if(ms>150 && ++slow>=3) quarantine="LENTIDÃO";
        }
        String read(){
            if(quarantine!=null) return quarantine;
            try {
                Object raw=area==null?method.invoke(target):method.invoke(target,area);
                errors=0;
                if(raw==null) return "NULL";
                if(raw instanceof Number || raw instanceof Boolean) return raw.toString();
                int size=Array.getLength(raw);
                if(size>16) return "ARRAY_EXTENSO";
                StringJoiner values=new StringJoiner(", ","[","]");
                for(int i=0;i<size;i++) values.add(String.valueOf(Array.get(raw,i)));
                return values.toString();
            } catch(ReflectiveOperationException | RuntimeException | LinkageError ex){
                Throwable cause=ex instanceof InvocationTargetException?ex.getCause():ex;
                String fault=cause==null?"FALHA":cause.getClass().getSimpleName();
                if(cause instanceof SecurityException || cause instanceof NoSuchMethodException || ++errors>=3) quarantine=fault;
                return fault;
            }
        }
    }

    static boolean eligible(Method method){
        String name=method.getName(), lower=name.toLowerCase(Locale.ROOT);
        if(!name.startsWith("get") || method.isSynthetic() || BydTelemetryProbe.sensitive(name)
                || lower.matches(".*(gps|address|macaddr|phone|account|password|token|coordinate|bluetoothaddr|deviceid|imsi|positiongps).*")) return false;
        Class<?> t=method.getReturnType();
        if(t.isArray()) t=t.getComponentType();
        return t.isPrimitive() && t!=void.class && t!=char.class && t!=byte.class;
    }
    private void index(String group,Object target,String name,int first,int last){
        try {
            Method m=target.getClass().getMethod(name,int.class);
            if(eligible(m)) for(int i=first;i<=last;i++) readers.add(new Reader(group,target,m,i));
        } catch(ReflectiveOperationException | RuntimeException | LinkageError error){ data.info(group+"."+name,error.getClass().getSimpleName()); }
    }
    private void discover(){
        for(String path:BydTelemetryProbe.CLASSES){
            if(data.ended) return;
            String id=path.substring("android.hardware.bydauto.".length()), group=id.substring(0,id.indexOf('.'));
            try {
                data.heartbeat=now();
                Object target=repo.device(id);
                if(target==null){data.info(id,"Indisponível ou restrito");continue;}
                data.info(id,"Conectado");
                for(Method m:target.getClass().getMethods()){
                    String n=m.getName();
                    if(n.toLowerCase(Locale.ROOT).contains("listener")){
                        events.attach(group,target,m,data);
                        data.info(group+"."+m.toString(),"Assinatura detectada");
                        for(Class<?> type:m.getParameterTypes()) if(type.isInterface())
                            for(Method cb:type.getMethods()) data.info(group+"."+cb.toString(),"Callback");
                    }
                    if(m.getParameterCount()==0 && eligible(m) && readers.size()<1000)
                        readers.add(new Reader(group,target,m,null));
                }
                switch(group){
                    case "bodywork":
                        index(group,target,"getWindowOpenPercent",1,4);
                        index(group,target,"getWindowState",1,4);
                        index(group,target,"getDoorState",1,6);break;
                    case "ac":index(group,target,"getTemprature",1,4);index(group,target,"getAcDefrostState",1,2);break;
                    case "tyre":index(group,target,"getTyrePressureValue",1,4);index(group,target,"getTyreBatteryValue",1,4);break;
                    case "setting":index(group,target,"getSeatHeatingState",1,2);index(group,target,"getSeatVentilatingState",1,2);break;
                    case "doorlock":index(group,target,"getDoorLockStatus",1,4);break;
                    case "light":index(group,target,"getLightAdbState",0,1);break;
                }
            } catch(RuntimeException | LinkageError ex){data.info(id,ex.getClass().getSimpleName());}
        }
        try {
            Class<?> ids=Class.forName("android.hardware.bydauto.BYDAutoFeatureIds",false,getClass().getClassLoader());
            for(Class<?> type:ids.getDeclaredClasses()){
                String group=type.getSimpleName();
                data.info("FeatureIds."+group,"Grupo");
                if(!group.matches("Ac|Bodywork|Door|Setting|Light|Safety|Sensor|Tyre|Energy|Charging|Audio")) continue;
                StringJoiner names=new StringJoiner(", ");
                for(Field f:type.getDeclaredFields()) if(Modifier.isPublic(f.getModifiers()) && Modifier.isStatic(f.getModifiers())) names.add(f.getName());
                data.info("FeatureIds."+group,names.toString());
            }
        } catch(ReflectiveOperationException | RuntimeException | LinkageError error){data.info("FeatureIds",error.getClass().getSimpleName());}
        for(Reader r:readers) data.info(r.key,r.method.getReturnType().getSimpleName());
    }
    private final EngineeringEvents events=new EngineeringEvents();
    private int cursor;
    @Override public void run(){
        synchronized(BydVehicleRepository.class){
            try { if(!data.ended) poll(); }
            finally { events.close(); }
        }
    }
    private void poll(){
        discover();
        while(!data.ended){
            data.heartbeat=now();
            events.drain(data,now());
            int shot=request.getAndSet(0);
            if(shot!=0) {
                data.state("Capturando "+(shot==1?"A":"B"));
                Map<String,String> fresh=new TreeMap<>();
                for(Reader r:readers){
                    if(data.ended) return;
                    fresh.put(r.key,collect(r));
                    events.drain(data,now());
                    SystemClock.sleep(4);
                }
                if(!data.ended) data.capture(shot==1,fresh,now());
            }
            if(data.ended) return;
            data.state(data.paused?"Pausado":readers.isEmpty()?"Sem leituras disponíveis":"Coletando");
            if(!data.paused && !readers.isEmpty()){
                long begin=now();
                int calls=0;
                for(int i=0;i<readers.size() && !data.ended && !data.paused;i++){
                    Reader r=readers.get(cursor++ % readers.size());
                    int period=r.period(data.profile);
                    if(period==0 || r.quarantine!=null || now()<r.next) continue;
                    collect(r);
                    r.next=now()+period*(1+r.slow);
                    if(++calls>=12 || now()-begin>=45) break;
                }
            }
            SystemClock.sleep(50);
        }
    }
    private String collect(Reader r){
        long start=data.heartbeat=now();
        String value=r.read();
        long elapsed=now()-start;
        r.timing(elapsed);
        if(r.quarantine!=null) data.info(r.key,"Suspenso · "+r.quarantine);
        data.record(now(),r.key,value,elapsed);
        return value;
    }
}
