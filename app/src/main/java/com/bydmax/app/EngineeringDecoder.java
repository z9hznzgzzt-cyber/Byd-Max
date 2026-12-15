package com.bydmax.app;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Public metadata only. Never probe a device with a discovered ID. */
final class EngineeringDecoder {
    final Map<Integer,String> names=new ConcurrentHashMap<>();
    private final Map<Class<?>,Map<String,Member>> cache=new ConcurrentHashMap<>();
    private final Set<Class<?>> reported=ConcurrentHashMap.newKeySet();

    void index(Class<?> type,Runnable heartbeat){
        heartbeat.run();
        try {
            for(Field f:type.getDeclaredFields()){
                int flags=f.getModifiers();
                if(f.getType()!=int.class || !Modifier.isPublic(flags) ||
                        !Modifier.isStatic(flags) || !Modifier.isFinal(flags))continue;
                try {
                    names.merge(f.getInt(null),type.getSimpleName()+"."+f.getName(),(a,b)->a+" / "+b);
                } catch(IllegalAccessException | RuntimeException | LinkageError ignored){}
            }
        }catch(RuntimeException | LinkageError ignored){}
        try {
            for(Class<?> child:type.getDeclaredClasses())index(child,heartbeat);
        }catch(RuntimeException | LinkageError ignored){}
    }

    private Map<String,Member> members(Class<?> type){
        Map<String,Member> result=new TreeMap<>();
        try{
            for(Method m:type.getMethods())if(m.getParameterCount()==0 && !Modifier.isStatic(m.getModifiers()))
                result.put(m.getName(),m);
        }catch(RuntimeException | LinkageError ignored){}
        try{
            for(Field f:type.getFields())if(!Modifier.isStatic(f.getModifiers()))result.put(f.getName(),f);
        }catch(RuntimeException | LinkageError ignored){}
        return result;
    }

    Object read(Object obj,String... keys){
        if(obj==null)return null;
        Map<String,Member> all=cache.computeIfAbsent(obj.getClass(),this::members);
        for(String key:keys)try{
            Member m=all.get(key);
            if(m==null)continue;
            Object v=m instanceof Method?((Method)m).invoke(obj):((Field)m).get(obj);
            if(v!=null)return v;
        }catch(ReflectiveOperationException | RuntimeException | LinkageError ignored){}
        return null;
    }

    void describe(Object obj,EngineeringSession data){
        if(obj==null || !reported.add(obj.getClass()))return;
        Class<?> type=obj.getClass();
        Set<String> signature=new TreeSet<>();
        try{for(Field f:type.getFields())signature.add(f.toString());}
        catch(RuntimeException | LinkageError ignored){}
        try{for(Method m:type.getMethods())if(m.getDeclaringClass()!=Object.class)signature.add(m.toString());}
        catch(RuntimeException | LinkageError ignored){}
        data.info("Classe."+type.getName(),String.join(" | ",signature));
    }

    private static String numeric(Object v){
        if(v instanceof Integer || v instanceof Long || v instanceof Boolean || v instanceof Short ||
                v instanceof Byte || v instanceof Float || v instanceof Double)return v.toString();
        if(v instanceof int[])return Arrays.toString((int[])v);
        if(v instanceof double[])return Arrays.toString((double[])v);
        if(v instanceof float[])return Arrays.toString((float[])v);
        if(v instanceof long[])return Arrays.toString((long[])v);
        return null;
    }

    static final class Payload {
        String value,area="",type="";
    }
    Payload decode(Object obj,EngineeringSession data){
        Payload out=new Payload();
        out.value=decode(obj,data,out,0);
        return out;
    }
    private String decode(Object obj,EngineeringSession data,Payload out,int depth){
        if(obj==null || depth>3)return null;
        String direct=numeric(obj);
        if(direct!=null)return direct;
        if(obj instanceof CharSequence)return null;
        Object area=read(obj,"getAreaId","getAreaID","getArea","areaId","area");
        if(area instanceof Integer && out.area.isEmpty())out.area=area.toString();
        Object type=read(obj,"getFeatureType","featureType","getValueType","valueType");
        if(type instanceof Integer || type instanceof Enum<?>)
            out.type=type instanceof Enum<?>?((Enum<?>)type).name():type.toString();
        for(String name:new String[]{"getEventValue","getValue","getData","getBYDAutoEventValue","getAutoEventValue",
                "eventValue","value","mValue","data","mEventValue"}){
            Object child=read(obj,name);
            if(child==null || child==obj)continue;
            String v=decode(child,data,out,depth+1);
            if(v!=null)return v;
        }
        // Preserve all populated slots if the vendor's numeric type tag has unknown semantics.
        Map<String,String> slots=new LinkedHashMap<>();
        for(String kind:new String[]{"Int","Double","Float","Long","Boolean","IntArray","DoubleArray","FloatArray"}){
            String field=Character.toLowerCase(kind.charAt(0))+kind.substring(1)+"Value";
            String v=numeric(read(obj,"get"+kind+"Value",field,"get"+kind));
            if(v!=null)slots.put(field,v);
        }
        if(slots.size()==1)return slots.values().iterator().next();
        describe(obj,data);
        return slots.isEmpty()?null:slots.toString();
    }
}
