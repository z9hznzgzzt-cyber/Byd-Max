package com.bydmax.app;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;

/** Somente callbacks públicos de estado com contrato simétrico e sem comandos. */
final class EngineeringEvents {
    private static final java.util.regex.Pattern PRIVATE_NAME=java.util.regex.Pattern.compile(
            "(?i)(^|[._])((AUTO_?)?VIN|MAC(_?ADDR(ESS)?)?|IMEI|IMSI|SERIAL_NUMBER|LOCATION|GPS|LATITUDE|LONGITUDE|PHONE_NUMBER|PASSWORD|TOKEN|ACCOUNT)([._ ]|$)");
    private final ArrayBlockingQueue<String[]> queue=new ArrayBlockingQueue<>(4096);
    private final List<Runnable> cleanup=new ArrayList<>();
    private volatile boolean active=true;
    private final java.util.concurrent.atomic.AtomicInteger lost=new java.util.concurrent.atomic.AtomicInteger();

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
                    if(nativeApi){
                        try {
                            if(m.getName().equals("onDataEventChanged") && args.length==2 && args[0] instanceof Integer)
                                push(data,group,(Integer)args[0],args[1]);
                            else if(m.getName().equals("onDataChanged") && args.length==1){
                                Object id=data.features.read(args[0],"getFeatureId","getFeatureID","getId","featureId","mFeatureId");
                                if(id instanceof Integer) push(data,group,(Integer)id,args[0]);
                                else {data.features.describe(args[0],data);lost.incrementAndGet();}
                            } else if(m.getName().equals("onError")) lost.incrementAndGet();
                        } catch(RuntimeException | LinkageError ignored){lost.incrementAndGet();}
                        return null;
                    }
                    String area=args.length==2?"("+args[0]+")":"";
                    if(!queue.offer(new String[]{group+".push."+m.getName()+area,String.valueOf(args[args.length-1])}))
                        lost.incrementAndGet();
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
    private void push(EngineeringSession data,String group,int id,Object raw){
        if(id==-1728052840 && group.equals("setting")){
            data.timestamps.incrementAndGet();
            return;
        }
        String key=group+".push."+id;
        String name=data.features.names.get(id);
        if(name!=null && PRIVATE_NAME.matcher(name).find())return;
        EngineeringDecoder.Payload payload=data.features.decode(raw,data);
        if(!payload.area.isEmpty())key+="@"+payload.area;
        if(payload.value==null)data.features.describe(raw,data);
        if(!queue.offer(new String[]{key,payload.value==null?"FORMATO_RESTRITO":payload.value,payload.type}))
            lost.incrementAndGet();
    }
    void drain(EngineeringSession data,long at){
        int pending=active?Math.min(512,queue.size()):queue.size();
        for(int i=0;i<pending;i++){
            String[] event=queue.poll();
            if(event==null)break;
            if(event.length>2 && !event[2].isEmpty())data.info(event[0]+".tipo",event[2]);
            data.push(at,event[0],event[1]);
        }
        if(lost.get()>0)data.info("Eventos descartados",String.valueOf(lost.get()));
    }
    void close(){
        active=false;
        for(Runnable release:cleanup)release.run();
        cleanup.clear();
    }
}
