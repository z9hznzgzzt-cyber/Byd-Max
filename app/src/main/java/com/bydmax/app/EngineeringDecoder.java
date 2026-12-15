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

    private final Map<Class<?>,Set<Double>> invalid=new ConcurrentHashMap<>();
    private Set<Double> sentinels(Class<?> type){
        Set<Double> values=new HashSet<>(Arrays.asList(-1.0E9,-2147482645d,-2147483648d));
        for(String name:new String[]{"INVALID_FLOAT","INVALID_DOUBLE","INVAILD_INT","INVALID_INT"})try{
            Field f=type.getField(name);
            if(Modifier.isStatic(f.getModifiers()) && Modifier.isFinal(f.getModifiers()) && f.getType().isPrimitive()){
                Object n=f.get(null);
                if(n instanceof Number && ((Number)n).doubleValue()!=0)values.add(((Number)n).doubleValue());
            }
        }catch(ReflectiveOperationException | RuntimeException | LinkageError ignored){}
        return values;
    }

    private String numeric(Object v,Class<?> owner){
        if(v instanceof Boolean)return v.toString();
        if(v instanceof Integer || v instanceof Long || v instanceof Short || v instanceof Byte ||
                v instanceof Float || v instanceof Double){
            double n=((Number)v).doubleValue();
            if(!Double.isFinite(n) || invalid.computeIfAbsent(owner,this::sentinels).contains(n))return null;
            if(v instanceof Float || v instanceof Double)return new java.math.BigDecimal(v.toString())
                    .setScale(2,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
            return v.toString();
        }
        if(v instanceof int[] || v instanceof long[] || v instanceof float[] || v instanceof double[]){
            StringJoiner result=new StringJoiner(", ","[","]");
            int size=Array.getLength(v);
            boolean valid=false;
            for(int i=0;i<size;i++){
                String item=numeric(Array.get(v,i),owner);
                if(item!=null)valid=true;
                result.add(item==null?"—":item);
            }
            return valid?result.toString():null;
        }
        return null;
    }

    String legacyValue(Object event,Object payload){
        String value=numeric(read(event,"getValue"),event.getClass());
        String decimal=numeric(read(event,"getDoubleValue"),event.getClass());
        String scalar=payload instanceof Number || payload instanceof Boolean?numeric(payload,event.getClass()):null;
        if(scalar!=null)return scalar;
        if(decimal!=null && !decimal.equals("0") && (value==null || value.equals("0")))return decimal;
        if(value!=null)return value;
        return decimal==null?"FORMATO_RESTRITO":decimal;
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
        String direct=numeric(obj,obj.getClass());
        if(direct!=null)return direct;
        if(obj instanceof CharSequence || obj instanceof Number || obj.getClass().isArray())return null;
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
            String v=numeric(read(obj,"get"+kind+"Value",field,"get"+kind),obj.getClass());
            if(v!=null)slots.put(field,v);
        }
        if(slots.size()>1){
            slots.values().removeIf(value->value.equals("0") || value.equals("false"));
            if(slots.isEmpty())return "0";
        }
        if(slots.size()==1)return slots.values().iterator().next();
        if(data!=null)describe(obj,data);
        return slots.isEmpty()?null:slots.toString();
    }
}
