package com.bydmax.app;

import java.util.EnumMap;

/** Escopo de uma central e firmware. Descartar ao trocar a origem. */
final class VehicleCapabilities {
    static final String BODY="bodywork.BYDAutoBodyworkDevice", SET="setting.BYDAutoSettingDevice",
            LOCKS="doorlock.BYDAutoDoorLockDevice", SEATS="seat.BYDAutoSeatDevice";
    final java.util.Map<String,Integer> flags=new java.util.LinkedHashMap<>();
    final java.util.Map<String,Object> devices=new java.util.LinkedHashMap<>();

    private java.util.function.Supplier<String> orientation=()->"Orientação indisponível";

    private static String orientation(android.content.Context context){
        switch(context.getResources().getConfiguration().orientation){
            case android.content.res.Configuration.ORIENTATION_PORTRAIT:return "Vertical";
            case android.content.res.Configuration.ORIENTATION_LANDSCAPE:return "Horizontal";
            default:return "Orientação indisponível";
        }
    }

    static int flag(android.content.Context context,String key) {
        try {return android.provider.Settings.System.getInt(context.getContentResolver(),"EXIST_"+key,-1);}
        catch(RuntimeException ignored){return -1;}
    }

    static VehicleCapabilities detect(android.content.Context context,BydVehicleRepository repo) {
        VehicleCapabilities caps=new VehicleCapabilities();
        caps.orientation=()->orientation(context);
        for(String key:("AC AC_DEFROST CAR_SETTINGS CAR_WINDOW FAN LOOP RAPID_PURIFICATION READING_LIGHT ROTATION "+
                "SPEED_LEVEL SUNSHADE MOONROOF SUNROOF CAR_DORMANT_WINDOW DRIVER_SEAT_HEATING PASSENGER_SEAT_HEATING SEAT_VENTILATION "+
                "PASSENGER_SEAT_VENTILATION ATMOSPHERE_LIGHT MULTICOLOR_LIGHT").split(" ")) {
            caps.flags.put(key,flag(context,key));
        }
        for(String name:new String[]{BODY,SET,LOCKS,SEATS,"light.BYDAutoLightDevice"})
            caps.devices.put(name,repo.device(name));
        return caps;
    }

    private int flagValue(String flag) {
        Integer value = flags.get(flag);
        return value == null ? -1 : value;
    }

    boolean supports(String flag,boolean method,Number reading) {
        return flagValue(flag)==1 && method && reading!=null &&
                Double.isFinite(reading.doubleValue()) && !absent(reading.doubleValue());
    }

    String snapshot() {
        StringBuilder out=new StringBuilder();
        flags.forEach((key,value)->out.append("EXIST_").append(key).append('=').append(value).append(' '));
        devices.forEach((name,obj)->out.append("\n").append(name).append('=').append(obj!=null));
        return out.toString();
    }

    final java.util.List<BydCommandPort.BodyCommand> commands=new java.util.ArrayList<>();

    void discover(BydVehicleRepository repo) {
        commands.clear();
        add(repo,"Travas","CAR_SETTINGS",SET,"DoorLock",LOCKS,"DoorLockStatus",1,1,0,2);
        for(int i=1;i<=4;i++)
            add(repo,"Vidro "+i,"CAR_WINDOW",BODY,"BodyWindowCtrlState",BODY,"WindowOpenPercent",i,2,0,4);
        add(repo,"Todos os vidros","CAR_WINDOW",BODY,"AllWindowState",BODY,"WindowOpenPercent",1,4,0,4);
        String roof=flagValue("MOONROOF")!=-1?"MOONROOF":"SUNROOF";
        add(repo,"Teto",roof,BODY,"MoonRoofState",BODY,"MoonRoofState",0,1,0,4);
        add(repo,"Persiana","SUNSHADE",BODY,"SunshadeState",BODY,"SunshadeState",0,1,0,4);
        boolean shade=flagValue("SUNSHADE")==1;
        add(repo,"Parar teto/persiana",shade?"SUNSHADE":roof,BODY,"MoonRoofAndSunshadeStop",
                BODY,shade?"SunshadeState":"MoonRoofState",0,0,0,0);
        add(repo,"Rotação","ROTATION",SET,"PadRotation",SET,null,0,1,0,2);
        add(repo,"Energia · regeneração","CAR_SETTINGS",SET,"EnergyFeedback",SET,"EnergyFeedback",0,1,2,3);
        add(repo,"Energia · SOC (%)","CAR_SETTINGS",SET,"SOCTarget",SET,"SOCTarget",0,1,25,70);
        add(repo,"Condução · e-Pedal","CAR_SETTINGS",SET,"EPedalMode",SET,"EPedalMode",0,1,0,2);
    }

    private void add(BydVehicleRepository repo,String label,String flag,String writer,String set,
                     String source,String get,int area,int count,int min,int max) {
        Object writerDevice=devices.get(writer);
        Object sourceDevice=devices.get(source);
        if(flagValue(flag)!=1 || writerDevice==null || sourceDevice==null)return;
        try {
            BydCommandPort.BodyCommand cmd=new BydCommandPort.BodyCommand(name -> repo == null ? null : repo.device(name),
                    label,writerDevice,"set"+set,sourceDevice,get==null?null:"get"+get,area,count,min,max);
            cmd.orientation=orientation;
            String current=cmd.state();
            if(cmd.window() || set.equals("PadRotation") || cmd.energyFeedback())cmd.preview=current;
            commands.add(cmd);
        } catch(Exception | LinkageError ignored) { /* assinatura ou leitura indisponível */ }
    }

    Number optional(String flag,String source,String method,int... args) {
        Object device=devices.get(source);
        if(flagValue(flag)!=1 || device==null)return null;
        try {
            Number n=(Number)(args.length==0?device.getClass().getMethod(method).invoke(device):
                    device.getClass().getMethod(method,int.class).invoke(device,args[0]));
            return supports(flag,true,n)?n:null;
        } catch(Exception | LinkageError ignored){return null;}
    }

    enum State { UNKNOWN, RESTRICTED, SIMULATED, DETECTED, EXPERIMENTAL, UNAVAILABLE, VALIDATED }
    enum Operation {
        READ_TYRES, READ_ENGINE, READ_LIGHTS, READ_AUDIO,
        WINDOW, LOCK, SEAT, TRUNK, MIRROR, MEMORY,
        DRL, ADB, STEERING, CALL_REDUCTION, ENGINE_SOUND, AUDIO, AVAS, SCHEDULE,
        AC_POWER, FAN, DRIVER, PASSENGER, COMPRESSOR, SYNC, MAX_AC, FACE, FEET, GLASS,
        FRONT, REAR, RECIRCULATE, PURIFY, HEAT_LEFT, COOL_LEFT, HEAT_RIGHT, COOL_RIGHT,
        CABLE, CHARGING, SEAT_RETURN, MIRROR_FLIP, WINDOW_PERCENT, ALL_WINDOWS,
        ENGINE_SOURCE, OPERATION_MODE, SCHEDULE_ENABLED, ADB_SECOND
    }

    private final EnumMap<Operation, State> states = new EnumMap<>(Operation.class);

    State state(Operation operation) {
        return states.getOrDefault(operation, State.UNKNOWN);
    }

    static boolean absent(double value) {
        return value == 65535 || value == -10011 || value == -10013;
    }

    void observe(Operation op, Number value) {
        if (value == null || !Double.isFinite(value.doubleValue())) return;
        if (absent(value.doubleValue())) record(op, State.UNAVAILABLE);
        else if (state(op) != State.VALIDATED) record(op, State.DETECTED);
    }

    boolean visible(Operation op, boolean simulation) {
        if (simulation) return true;
        if (state(op) == State.UNAVAILABLE) return false;
        switch (op) {
            case HEAT_LEFT: case COOL_LEFT: case HEAT_RIGHT: case COOL_RIGHT:
                return state(op) == State.DETECTED || state(op) == State.VALIDATED;
            default: return true;
        }
    }

    void record(Operation operation, State state) {
        if (state == null) states.remove(operation);
        else states.put(operation, state);
    }
}
