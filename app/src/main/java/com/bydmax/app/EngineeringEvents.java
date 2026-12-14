package com.bydmax.app;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;

/** Somente callbacks públicos de estado com contrato simétrico e sem comandos. */
final class EngineeringEvents {
    private final ArrayBlockingQueue<String[]> queue=new ArrayBlockingQueue<>(128);
    private final List<Runnable> cleanup=new ArrayList<>();
    private volatile boolean active=true;
    private final java.util.concurrent.atomic.AtomicInteger lost=new java.util.concurrent.atomic.AtomicInteger();

    boolean attach(String group,Object device,Method register,EngineeringSession data) {
        if(!group.matches("bodywork|doorlock|ac|setting|light") ||
                !register.getName().equals("registerListener") || register.getParameterCount()!=1 ||
                Modifier.isStatic(register.getModifiers()) || register.getReturnType()!=void.class) return false;
        Class<?> type=register.getParameterTypes()[0];
        if(!type.isInterface() || !Modifier.isPublic(type.getModifiers())) return false;
        try {
            Method remove=device.getClass().getMethod("unregisterListener",type);
            if(remove.getReturnType()!=void.class || Modifier.isStatic(remove.getModifiers()))return false;
            int callbacks=0;
            for(Method method:type.getMethods()){
                if(method.getReturnType()!=void.class || !method.getName().matches(
                        "on(AcWindLevel|AcWindMode|AcTemperature|DoorState|DoorLockStatus|WindowOpenPercent|LightAdbState|SeatHeatingState|SeatVentilatingState)Changed")
                        || method.getParameterCount()<1 || method.getParameterCount()>2) return false;
                for(Class<?> arg:method.getParameterTypes())if(arg!=int.class)return false;
                callbacks++;
            }
            if(callbacks==0)return false;
            Object listener=Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(proxy,m,args)->{
                if(m.getName().equals("equals"))return proxy==args[0];
                if(m.getName().equals("hashCode"))return System.identityHashCode(proxy);
                if(m.getName().equals("toString"))return "BYD Max · Engenharia";
                if(active && !data.ended && !data.paused){
                    String area=args.length==2?"("+args[0]+")":"";
                    if(!queue.offer(new String[]{group+".push."+m.getName()+area,String.valueOf(args[args.length-1])}))
                        lost.incrementAndGet();
                }
                return null;
            });
            cleanup.add(()->{
                try{remove.invoke(device,listener);}
                catch(ReflectiveOperationException | RuntimeException | LinkageError error){data.info(group+".push","Falha ao remover");}
            });
            register.invoke(device,listener);
            data.info(group+".push","Ativo · "+type.getSimpleName());
            return true;
        } catch(ReflectiveOperationException | RuntimeException | LinkageError error){
            data.info(group+".push",error.getClass().getSimpleName());return false;
        }
    }
    void drain(EngineeringSession data,long at){
        for(int i=0;i<128;i++){
            String[] event=queue.poll();
            if(event==null)break;
            data.record(at,event[0],event[1],0);
        }
        if(lost.get()>0)data.info("Eventos descartados",String.valueOf(lost.get()));
    }
    void close(){
        active=false;
        for(Runnable release:cleanup)release.run();
        cleanup.clear();queue.clear();
    }
}
