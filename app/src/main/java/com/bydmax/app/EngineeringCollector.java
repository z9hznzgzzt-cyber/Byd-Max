package com.bydmax.app;

import android.os.SystemClock;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

final class EngineeringCollector implements Runnable {
    private final EngineeringSession data;
    private final BydVehicleRepository repo;
    private final List<Reader> readers=new ArrayList<>();
    final AtomicInteger request=new AtomicInteger();
    private final long origin;
    long now(){return SystemClock.elapsedRealtime()-origin;}
    EngineeringCollector(EngineeringSession data,BydVehicleRepository repo){this.data=data;this.repo=repo;origin=data.audit.origin/1000000;}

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
        int period() {
            String name=method.getName();
            if(name.equals("getType") || name.equals("getDevicetype") || name.contains("Config"))return 15000;
            if(name.equals("getCurrentSpeed") || name.equals("getGearboxAutoModeType")) return 250;
            if(name.contains("WindowOpenPercent") || name.contains("DoorLockStatus")
                    || name.equals("getAcWindMode") || name.equals("getVolume")) return 2000;
            if(name.contains("DoorState") || name.contains("LightState") || name.contains("WindLevel")
                    || name.contains("Temprature") || name.contains("EnergyMode") || name.contains("OperationMode")
                    || group.equals("gearbox") || group.equals("multimedia"))return 500;
            return group.equals("statistic")?5000:2000;
        }
        void timing(long ms) {
            if(ms>150 && ++slow>=3) quarantine="LENTIDÃO";
        }
        static boolean isDeadSentinel(String text) {
            if(text==null) return false;
            if(text.equals("65535") || text.equals("-10011") || text.equals("-10013")
                    || text.equals("65535.0") || text.equals("-10011.0") || text.equals("-10013.0")) return true;
            return text.startsWith("[") && (text.contains("65535") || text.contains("-10011") || text.contains("-10013"));
        }
        String read(){
            if(quarantine!=null) return quarantine;
            try {
                Object raw=area==null?method.invoke(target):method.invoke(target,area);
                if(raw==null) return "NULL";
                String text;
                if(raw instanceof Number || raw instanceof Boolean) {
                    text=raw.toString();
                } else {
                    int size=Array.getLength(raw);
                    if(size>16) return "ARRAY_EXTENSO";
                    StringJoiner values=new StringJoiner(", ","[","]");
                    for(int i=0;i<size;i++) values.add(String.valueOf(Array.get(raw,i)));
                    text=values.toString();
                }
                if(isDeadSentinel(text)){
                    if(++errors>=3) quarantine="SENTINELA "+text;
                }else{
                    errors=0;
                }
                return text;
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
                || name.equals("getFuelAccelerateDeepness")
                || lower.matches(".*(gps|address|macaddr|phone|account|password|token|coordinate|bluetoothaddr|deviceid|imsi|positiongps).*")) return false;
        Class<?> t=method.getReturnType();
        if(t.isArray()) t=t.getComponentType();
        return t != null && t.isPrimitive() && t!=void.class && t!=char.class && t!=byte.class;
    }
    private void index(String group,Object target,String name,int first,int last){
        try {
            Method m=target.getClass().getMethod(name,int.class);
            if(eligible(m)) for(int i=first;i<=last;i++) readers.add(new Reader(group,target,m,i));
        } catch(ReflectiveOperationException | RuntimeException | LinkageError error){ data.info(group+"."+name,error.getClass().getSimpleName()); }
    }
    @android.annotation.SuppressLint("PrivateApi")
    private void discover(){
        try {
            Class<?> ids=Class.forName("android.hardware.bydauto.BYDAutoFeatureIds",false,getClass().getClassLoader());
            data.features.index(ids,()->data.heartbeat=now());
            data.info("FeatureIds",data.features.names.size()+" IDs públicos");
        } catch(ReflectiveOperationException | RuntimeException | LinkageError error){
            data.info("FeatureIds",error.getClass().getSimpleName());
        }
        List<String> paths=new ArrayList<>(Arrays.asList(BydTelemetryProbe.CLASSES));
        paths.add("android.hardware.bydauto.radio.BYDAutoRadioDevice");
        for(String path:paths){
            if(data.ended) return;
            String id=path.substring("android.hardware.bydauto.".length()), group=id.substring(0,id.indexOf('.'));
            try {
                data.heartbeat=now();
                Object target=repo.device(id);
                if(target==null){data.info(id,"Indisponível ou restrito");continue;}
                data.info(id,"Conectado");
                if(group.equals("ac"))AcProbe.constants(target,data);
                for(Method m:target.getClass().getMethods()){
                    String n=m.getName();
                    if(n.toLowerCase(Locale.ROOT).contains("listener")){
                        events.attach(group,target,m,data);
                        data.info(group+"."+m,"Assinatura detectada");
                        for(Class<?> type:m.getParameterTypes()) if(type.isInterface())
                            for(Method cb:type.getMethods()) data.info(group+"."+cb,"Callback");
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
        for(Reader r:readers) data.info(r.key,r.method.getReturnType().getSimpleName());
    }
    private final EngineeringEvents events=new EngineeringEvents();
    private android.media.AudioManager audio;
    private android.content.Context app;
    private long sessionAt;
    void androidAudio(android.content.Context context){
        app=context;
        audio=context.getSystemService(android.media.AudioManager.class);
    }
    private void media(){
        if(app!=null && MediaAccess.connected && now()>=sessionAt){
            sessionAt=now()+2000;
            try {
                android.media.session.MediaSessionManager manager=app.getSystemService(android.media.session.MediaSessionManager.class);
                List<android.media.session.MediaController> sessions=manager.getActiveSessions(
                        new android.content.ComponentName(app,MediaAccess.class));
                data.record(now(),"android.mediaSessions",String.valueOf(sessions.size()),0);
                boolean playing=false;
                for(android.media.session.MediaController controller:sessions){
                    android.media.session.PlaybackState state=controller.getPlaybackState();
                    if(state!=null && state.getState()==android.media.session.PlaybackState.STATE_PLAYING)playing=true;
                }
                data.record(now(),"android.sessionPlaying",String.valueOf(playing),0);
            } catch(RuntimeException e){data.info("android.mediaSessions",e.getClass().getSimpleName());}
        }
        if(audio==null)return;
        try {
            data.record(now(),"android.volumeMusic",String.valueOf(audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)),0);
            data.record(now(),"android.musicActive",String.valueOf(audio.isMusicActive()),0);
            data.record(now(),"android.musicMuted",String.valueOf(audio.isStreamMute(android.media.AudioManager.STREAM_MUSIC)),0);
        }catch(RuntimeException e){data.info("android.audio",e.getClass().getSimpleName());audio=null;}
    }
    @Override public void run(){
        synchronized(BydVehicleRepository.class){
            try { if(!data.ended) poll(); }
            catch(java.io.IOException | java.io.UncheckedIOException error){
                data.state("Gravação interrompida · confira espaço livre");
            } finally { events.close(); events.drain(data,now()); }
        }
    }
    private void capture(int shot) throws java.io.IOException {
        Map<String,String> fresh=new TreeMap<>();
        for(Reader r:readers){
            if(data.ended || (data.stopping && shot!=4))return;
            fresh.put(r.key,collect(r));
            events.drain(data,now());
            data.flush(now(),false);
            SystemClock.sleep(3);
        }
        if(shot==5)data.missed(now(),"Estado posterior");
        else if(shot>=3)data.automatic(shot==3,fresh,now());
        else data.capture(shot==1,fresh,now());
        data.flush(now(),true);
    }
    private void poll() throws java.io.IOException {
        discover();media();capture(3);
        PriorityQueue<Reader> due=new PriorityQueue<>(Comparator.comparingLong(r->r.next));
        for(Reader r:readers)if(r.quarantine==null){r.next=now()+r.period();due.add(r);}
        long checkpoint=now()+30000, mediaAt=now()+500;
        while(!data.ended && !data.stopping){
            data.heartbeat=now();
            events.drain(data,now());
            data.probe.step(data,repo::device,now(),VehicleCommandController.shared.demo);
            int shot=request.getAndSet(0);
            if(shot!=0){
                data.state("Capturando "+(shot==1?"A":shot==2?"B":"estado"));
                capture(shot);
            }
            data.state(data.paused?"Pausado":readers.isEmpty()?"Sem dispositivos BYD":"Coletando");
            if(!data.paused){
                if(now()>=mediaAt){media();mediaAt=now()+500;}
                long begin=now();
                for(int calls=0;calls<12 && !data.stopping && !data.ended && !data.paused;calls++){
                    Reader nextDue = due.peek();
                    if(nextDue == null || nextDue.next>now() || now()-begin>=45)break;
                    Reader r=due.remove();
                    if(r.quarantine!=null)continue;
                    if(!r.key.equals("gearbox.getCurrentGear()") || now()>=healthyGearUntil){
                        collect(r);
                    }
                    r.next=now()+(long)r.period()*(1+r.slow);
                    if(r.quarantine==null)due.add(r);
                }
            }
            boolean save=now()>=checkpoint;
            data.flush(now(),save);
            if(save)checkpoint=now()+30000;
            SystemClock.sleep(25);
        }
        if(!data.ended){data.state("Captura final");media();capture(4);data.state("Encerrado");}
    }
    private long healthyGearUntil;
    private String collect(Reader r){
        long start=data.heartbeat=now();
        String value=r.read();
        if(r.key.equals("gearbox.getGearboxAutoModeType()"))
            healthyGearUntil=value.matches("[1-4]")?now()+1000:0;
        long elapsed=now()-start;
        r.timing(elapsed);
        if(r.quarantine!=null) data.info(r.key,"Suspenso · "+r.quarantine);
        data.record(now(),r.key,value,elapsed);
        return value;
    }
}
