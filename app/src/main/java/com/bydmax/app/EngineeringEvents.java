package com.bydmax.app;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;

/** Somente callbacks públicos de estado com contrato simétrico e sem comandos. */
final class EngineeringEvents {
    private static final java.util.regex.Pattern PRIVATE_NAME=java.util.regex.Pattern.compile(
            "(?i)(^|[._])((AUTO_?)?VIN|MAC(_?ADDR(ESS)?)?|IMEI|IMSI|SERIAL_NUMBER|LOCATION|GPS|LATITUDE|LONGITUDE|PHONE_NUMBER|PASSWORD|TOKEN|ACCOUNT)([._ ]|$)");
    private final ArrayBlockingQueue<CallbackAudit.Sample> queue=new ArrayBlockingQueue<>(4096);
    private final List<Runnable> cleanup=new ArrayList<>();
    private final HotPushFilter hotFilter=new HotPushFilter();
    static volatile boolean defaultDualCallbackAudit=false;
    boolean dualCallbackAudit=defaultDualCallbackAudit;
    private volatile boolean active=true;


    private static boolean isBinderAccessor(Method method){
        return method.getName().equals("asBinder") && method.getParameterCount()==0 &&
                method.getReturnType()==android.os.IBinder.class && !Modifier.isStatic(method.getModifiers());
    }

    boolean attach(String group,Object device,Method register,EngineeringSession data) {
        if(!group.matches("bodywork|doorlock|ac|setting|light|audio|multimedia|radio|energy|charging|gearbox|tyre|radar") ||
                !register.getName().equals("registerListener") || register.getParameterCount()!=1 ||
                Modifier.isStatic(register.getModifiers()) || register.getReturnType()!=void.class) return false;
        Class<?> type=register.getParameterTypes()[0];
        if(!type.isInterface() || !Modifier.isPublic(type.getModifiers())) return false;
        try {
            Method remove=device.getClass().getMethod("unregisterListener",type);
            if(remove.getReturnType()!=void.class || Modifier.isStatic(remove.getModifiers()))return false;
            boolean nativeApi=type.getName().equals("android.hardware.IBYDAutoListener");
            int callbacks=0;
            for(Method method:type.getMethods()){
                if(nativeApi){
                    if(isBinderAccessor(method))continue;
                    if(method.getReturnType()!=void.class) return false;
                    if(method.getName().equals("onDataEventChanged") || method.getName().equals("onDataChanged")) callbacks++;
                    continue;
                }
                if(method.getReturnType()!=void.class || !method.getName().matches(
                        "on(AcWindLevel|AcWindMode|AcTemperature|DoorState|DoorLockStatus|WindowOpenPercent|LightAdbState|SeatHeatingState|SeatVentilatingState)Changed")
                        || method.getParameterCount()<1 || method.getParameterCount()>2) return false;
                for(Class<?> arg:method.getParameterTypes())if(arg!=int.class)return false;
                callbacks++;
            }
            if(callbacks==0)return false;
            // Stable local identity only. This does not implement a remote AIDL stub.
            final android.os.IBinder binder=nativeApi?new android.os.Binder():null;
            Object listener=Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(proxy,m,args)->{
                if(m.getName().equals("equals"))return proxy==args[0];
                if(m.getName().equals("hashCode"))return System.identityHashCode(proxy);
                if(m.getName().equals("toString"))return "BYD Max · Engenharia";
                if(nativeApi && isBinderAccessor(m))return binder;
                if(args==null || args.length==0)return null;
                if(active && !data.ended && !data.paused){
                    CallbackAudit audit=data.audit;
                    long ns=audit.now(),seq=audit.sequence.incrementAndGet();
                    try{
                        if(nativeApi){
                            if(m.getName().equals("onAutoSystemStateChanged") && args.length==1 && args[0] instanceof Integer){
                                enqueue(data,new CallbackAudit.Sample(group,group+".push.onAutoSystemStateChanged",
                                        args[0].toString(),m.getName(),"",ns,seq));
                            }else if(m.getName().equals("onDataEventChanged")){
                                audit.modern.incrementAndGet();
                                if(args.length==2 && args[0] instanceof Integer)
                                    push(data,group,(Integer)args[0],args[1],m.getName(),ns,seq);
                                else audit.missing.incrementAndGet();
                            }else if(m.getName().equals("onDataChanged")){
                                if(dualCallbackAudit){
                                    audit.legacy.incrementAndGet();
                                    legacy(data,group,args[0],ns,seq);
                                }
                            }else if(m.getName().equals("onError"))audit.sdk.incrementAndGet();
                        }else{
                            String area=args.length==2?"("+args[0]+")":"";
                            enqueue(data,new CallbackAudit.Sample(group,group+".push."+m.getName()+area,
                                    String.valueOf(args[args.length-1]),m.getName(),"",ns,seq));
                        }
                    }catch(RuntimeException | LinkageError ignored){audit.exceptions.incrementAndGet();}
                }
                return null;
            });
            register.invoke(device,listener);
            cleanup.add(()->{
                try{remove.invoke(device,listener);}
                catch(ReflectiveOperationException | RuntimeException | LinkageError error){data.info(group+".push","Falha ao remover");}
            });
            data.info(group+".push","Ativo · "+type.getSimpleName());
            return true;
        } catch(ReflectiveOperationException | RuntimeException | LinkageError error){
            data.info(group+".push",error.getClass().getSimpleName());return false;
        }
    }
    private void legacy(EngineeringSession data,String group,Object obj,long ns,long seq){
        EngineeringDecoder d=data.features;
        Object id=d.read(obj,"getFeatureId","getFeatureID","featureId","mFeatureId");
        if(id instanceof Integer){push(data,group,(Integer)id,obj,"onDataChanged",ns,seq);return;}
        Object device=d.read(obj,"getDeviceType"),event=d.read(obj,"getEventType");
        if(!(device instanceof Integer) || !(event instanceof Integer)){
            d.describe(obj,data);data.audit.missing.incrementAndGet();return;
        }
        String key=group+".legacy."+device+"."+event;
        String name=d.names.get(event);
        if(name!=null && PRIVATE_NAME.matcher(name).find()){data.audit.privateEvents.incrementAndGet();return;}
        Object buffer=d.read(obj,"getBufferData");
        Object payload=d.read(obj,"getData");
        String format="deviceType="+device+", eventType="+event+", bufferBytes="+
                (buffer instanceof byte[]?((byte[])buffer).length:0)+", classe="+
                (payload==null?"null":payload.getClass().getName());
        String value=d.legacyValue(obj,payload);
        CallbackAudit.Sample sample=new CallbackAudit.Sample(group,key,value,"onDataChanged",format,ns,seq);
        data.audit.observe(sample);
        enqueue(data,sample);
    }
    private void push(EngineeringSession data,String group,int id,Object raw,String callback,long ns,long seq){
        String key=group+".push."+id;
        String name=data.features.names.get(id);
        if(name!=null && PRIVATE_NAME.matcher(name).find()){data.audit.privateEvents.incrementAndGet();return;}
        EngineeringDecoder.Payload payload=data.features.decode(raw,data);
        if(!payload.area.isEmpty())key+="@"+payload.area;
        if(payload.value==null)data.features.describe(raw,data);
        CallbackAudit.Sample sample=new CallbackAudit.Sample(group,key,payload.value==null?"FORMATO_RESTRITO":payload.value,
                callback,payload.type,ns,seq);
        data.audit.observe(sample);
        if(id==HotPushFilter.TIMESTAMP_FEATURE_ID && group.equals("setting")){data.timestamps.incrementAndGet();return;}
        if(!hotFilter.shouldEnqueue(key,sample.value,ns))return;
        enqueue(data,sample);
    }
    private void enqueue(EngineeringSession data,CallbackAudit.Sample sample){
        if(!queue.offer(sample))data.audit.full.incrementAndGet();
        else data.audit.occupancy(queue.size());
    }
    void drain(EngineeringSession data,long at){
        int pending=active?Math.min(512,queue.size()):queue.size();
        for(int i=0;i<pending;i++){
            CallbackAudit.Sample event=queue.poll();
            if(event==null)break;
            long process=data.audit.now();
            data.audit.latency(Math.max(0,process-event.ns));
            if(!event.type.isEmpty())data.info(event.key+".tipo",event.type);
            data.nativeEvent(event,process);
        }
        if(!active)data.audit.finish();
    }
    void close(){
        active=false;
        hotFilter.clear();
        for(Runnable release:cleanup)release.run();
        cleanup.clear();
    }
}
