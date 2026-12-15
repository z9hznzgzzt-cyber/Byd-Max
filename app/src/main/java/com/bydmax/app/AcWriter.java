package com.bydmax.app;

import java.lang.reflect.*;
import java.util.function.BooleanSupplier;
import com.bydmax.app.VehicleCapabilities.Operation;
import static com.bydmax.app.VehicleCapabilities.Operation.*;

/** Resolve one compatible public method before dispatch. Never probe by invoking a setter. */
final class AcWriter {
    private static int constant(Object ac,String name,int fallback) throws ReflectiveOperationException {
        try {
            Field f=ac.getClass().getField(name);
            if(!Modifier.isStatic(f.getModifiers()) || f.getType()!=int.class)throw new IllegalArgumentException(name);
            return f.getInt(null);
        } catch(NoSuchFieldException absent){return fallback;}
    }
    private static int expected(Object ac,String name,int value) throws ReflectiveOperationException {
        if(constant(ac,name,value)!=value)throw new IllegalArgumentException(name);
        return value;
    }
    static int send(Object ac,Operation op,int value,BooleanSupplier allowed) throws Exception {
        if(ac==null || SafetyGate.feedback(op)==null)throw new NoSuchMethodException();
        int source=expected(ac,"AC_CTRL_SOURCE_UI_KEY",0);
        BydCommandPort.Signature spec=BydCommandPort.signature(op,value);
        Object[] args;
        switch(op){
            case DRIVER:case PASSENGER:
                int min=Math.max(17,constant(ac,"AC_TEMP_IN_CELSIUS_MIN",17));
                int max=Math.min(32,constant(ac,"AC_TEMP_IN_CELSIUS_MAX",32));
                if(value<min || value>max)throw new IllegalArgumentException();
                int separate=BydCommandPort.integer(ac,"getAcTemperatureControlMode");
                expected(ac,"AC_TEMPCTRL_SEPARATE_OFF",0);
                expected(ac,"AC_TEMPCTRL_SEPARATE_ON",1);
                if(separate>1)throw new IllegalArgumentException();
                int zone=separate==0?expected(ac,"AC_TEMPERATURE_MAIN_DEPUTY",0):
                        op==DRIVER?expected(ac,"AC_TEMPERATURE_MAIN",1):expected(ac,"AC_TEMPERATURE_DEPUTY",2);
                args=new Object[]{zone,value,source,1};
                break;
            case FACE:case FEET:case GLASS:
                args=new Object[]{WindModes.change(BydCommandPort.integer(ac,"getAcWindMode"),op,value),source};
                break;
            case FAN:
                if(value<1 || value>7)throw new IllegalArgumentException();
                args=new Object[]{value,source};
                break;
            default:
                if(value!=0 && value!=1)throw new IllegalArgumentException();
                if(op==SYNC)value=expected(ac,value==1?"AC_TEMPCTRL_SEPARATE_OFF":"AC_TEMPCTRL_SEPARATE_ON",1-value);
                if(op==FRONT || op==REAR)args=new Object[]{op==FRONT?1:2,value,source};
                else if(op==MAX_AC)args=new Object[]{value};
                else args=new Object[]{value,source};
        }
        Method setter;
        try{setter=spec.resolve(ac);}
        catch(NoSuchMethodException missing){
            if(op!=AC_POWER && op!=MAX_AC)throw missing;
            int count=spec.count==1?2:1;
            setter=new BydCommandPort.Signature(spec.device,spec.name,count).resolve(ac);
            args=count==1?new Object[]{value}:new Object[]{value,source};
        }
        if(!allowed.getAsBoolean())throw new BydCommandPort.Blocked("Telemetria vencida ou sessão alterada");
        return (Integer)setter.invoke(ac,args);
    }
}
