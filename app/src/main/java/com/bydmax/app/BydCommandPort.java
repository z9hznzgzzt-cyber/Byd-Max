package com.bydmax.app;

import android.content.Context;
import android.os.SystemClock;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import com.bydmax.app.VehicleCapabilities.Operation;
import static com.bydmax.app.VehicleCapabilities.Operation.*;

/** Adaptador DiLink. Uma assinatura conhecida não comprova o protocolo de escrita. */
final class BydCommandPort implements VehicleCommandController.Port {
    static final class BodyCommand {
        private final java.util.function.Function<String,Object> resolve;
        final String label;
        String preview="";
        java.util.function.Supplier<String> orientation=()->"Orientação indisponível";
        private static final java.util.Set<Class<?>> unsupportedLocks=java.util.concurrent.ConcurrentHashMap.newKeySet();
        private static final java.util.Set<Class<?>> unsupportedEPedal=java.util.concurrent.ConcurrentHashMap.newKeySet();

        boolean window(){
            return setter.getName().equals("setBodyWindowCtrlState") || setter.getName().equals("setAllWindowState");
        }

        boolean rotation(){return setter.getName().equals("setPadRotation");}

        boolean energyFeedback(){return setter.getName().equals("setEnergyFeedback");}

        boolean ePedal(){return setter.getName().equals("setEPedalMode");}

        boolean hiddenInControls(){return ePedal() && unsupportedEPedal.contains(target.getClass());}

        static String energyFeedbackLabel(String raw){
            if("2".equals(raw))return "Padrão";
            if("3".equals(raw))return "Alta";
            return raw;
        }

        private boolean lock(){return setter.getName().equals("setDoorLock");}

        private String windowState(int zone)throws Blocked{
            String percent="", binary="";
            for(String name:new String[]{"getWindowPercent","getWindowOpenPercent","getWindowState"}){
                if(!percent.isEmpty() && !name.equals("getWindowState"))continue;
                try {
                    Object value=reader.getClass().getMethod(name,int.class).invoke(reader,zone);
                    if(!(value instanceof Number))continue;
                    double n=((Number)value).doubleValue();
                    if(name.equals("getWindowState")){
                        if(n==0 || n==1)binary=n==0?"Fechado":"Aberto";
                    }else if(n>=0 && n<=100)percent=value+"%";
                }catch(ReflectiveOperationException | RuntimeException ignored){ /* Há firmwares com uma única leitura. */ }
            }
            if(percent.isEmpty() && binary.isEmpty())throw new Blocked("Vidro sem leitura");
            return (percent+" "+binary).trim();
        }

        private void checkLock()throws Exception{
            try {
                Object value=target.getClass().getMethod("getDoorLock").invoke(target);
                if(!(value instanceof Number))throw new Blocked("Travas sem leitura");
                double n=((Number)value).doubleValue();
                if(!Double.isFinite(n) || n<0 || VehicleCapabilities.absent(n))throw new Blocked("Travas indisponíveis");
            }catch(NoSuchMethodException ignored){ /* Usar getDoorLockStatus da HAL de travas. */ }
        }
        final Object target, reader;
        final Method setter, getter;
        final int area, min, max;
        final java.util.Map<String,Integer> constants=new java.util.TreeMap<>();

        BodyCommand(java.util.function.Function<String,Object> resolve,String label,Object target,String set,Object reader,
                    String get,int area,int count,int min,int max) throws Exception {
            this.resolve=resolve;
            this.label=label;
            this.target=target;
            this.reader=reader;
            this.area=area;
            this.min=min;
            this.max=max;
            Class<?>[] types=new Class<?>[count];
            Arrays.fill(types,int.class);
            setter=target.getClass().getMethod(set,types);
            getter=window() || rotation() ? null : reader.getClass().getMethod(get,area==0?new Class<?>[0]:new Class<?>[]{int.class});
            if(Modifier.isStatic(setter.getModifiers()) || (getter!=null && Modifier.isStatic(getter.getModifiers())))
                throw new Blocked("Método estático");
            if(window())return;
            String token=set.substring(3).replaceAll("([a-z])([A-Z])","$1_$2").toUpperCase(java.util.Locale.ROOT);
            for(java.lang.reflect.Field f:target.getClass().getFields()){
                if(f.getType()==int.class && Modifier.isStatic(f.getModifiers()) &&
                        Modifier.isFinal(f.getModifiers()) && f.getName().startsWith(token+"_")){
                    int n=f.getInt(null);
                    if(n>=min && n<=max)constants.put(f.getName(),n);
                }
            }
        }

        Number read(int zone) throws Exception {
            return (Number)getter.invoke(reader,zone==0?new Object[0]:new Object[]{zone});
        }

        String state() throws Exception {
            if(lock() && unsupportedLocks.contains(target.getClass()))throw new Blocked("Travas sem suporte");
            return readback();
        }

        private String readback() throws Exception {
            if(rotation())return orientation.get();
            if(lock())checkLock();
            StringBuilder s=new StringBuilder();
            for(int i=area;i<=(setter.getParameterCount()==4?4:area);i++){
                if(window()){
                    if(i>area)s.append(" / ");
                    s.append(windowState(i));
                    continue;
                }
                Number n=read(i);
                if(n==null || ((lock() || ePedal()) && n.doubleValue()<0) || !Double.isFinite(n.doubleValue()) || VehicleCapabilities.absent(n.doubleValue()))
                    throw new Blocked("Leitura inválida "+n);
                if(i>area)s.append('/');
                String text=String.valueOf(n);
                s.append(energyFeedback()?energyFeedbackLabel(text):text);
            }
            return s.toString();
        }

        private Double scalar(String name,String get) throws Exception {
            Object d=resolve.apply(name);
            if(d==null)return null;
            Object raw=d.getClass().getMethod(get).invoke(d);
            return raw instanceof Number ? ((Number)raw).doubleValue() : null;
        }

        String send(int value,java.util.function.BooleanSupplier active) throws Exception {
            return send(value, active, false);
        }

        String send(int value, java.util.function.BooleanSupplier active, boolean automation) throws Exception {
            if(value<min || value>max || (!constants.isEmpty() && !constants.containsValue(value)))throw new Blocked("Fora da faixa");
            String before=state();
            Object[] args=new Object[setter.getParameterCount()];
            Arrays.fill(args,value);
            if(args.length==2)args[0]=area;
            long start=SystemClock.elapsedRealtimeNanos();
            Double gear=scalar("gearbox.BYDAutoGearboxDevice","getGearboxAutoModeType");
            Double speed=scalar("speed.BYDAutoSpeedDevice","getCurrentSpeed");
            SafetyGate.Decision gate=SafetyGate.bodywork(!active.getAsBoolean(),true,gear,speed,
                    SystemClock.elapsedRealtimeNanos()-start);
            if(gate!=SafetyGate.Decision.ALLOWED) {
                if (automation) throw new Blocked(gate.message);
                return gate.message;
            }
            String result;
            long rawNumber=Long.MIN_VALUE;
            boolean hasRawNumber=false;
            try {
                Object raw=setter.invoke(target,args);
                result=String.valueOf(raw);
                if(raw instanceof Number){
                    rawNumber=((Number)raw).longValue();
                    hasRawNumber=true;
                    if(lock() && rawNumber==-2147482648L)unsupportedLocks.add(target.getClass());
                    if(ePedal() && rawNumber==-2147482648L)unsupportedEPedal.add(target.getClass());
                }
            }
            catch(Exception e){
                if (automation) throw e;
                result="erro "+e.getClass().getSimpleName();
            }
            if (automation && hasRawNumber && rawNumber != 0) {
                if (rawNumber == -2147482648L) throw new UnsupportedOperationException();
                throw new IllegalStateException("Retorno HAL " + rawNumber);
            }
            if(rotation()){
                String targetLabel=value==1?"Horizontal":value==2?"Vertical":String.valueOf(value);
                return setter.getName()+Arrays.toString(args)+" bruto="+result+" · "+before+" → "+targetLabel+" (~3 s)";
            }
            SystemClock.sleep(450);
            String after;
            try {after=readback();} catch(Exception e){after="indisponível "+e.getMessage();}
            if(ePedal() && hasRawNumber && rawNumber==0L && !before.equals(String.valueOf(value)) && after.equals(before))
                unsupportedEPedal.add(target.getClass());
            return setter.getName()+Arrays.toString(args)+" bruto="+result+" · "+before+" → "+after;
        }
    }

    static final class Blocked extends Exception {
        Blocked(String reason) { super(reason); }
    }

    // Um perfil precisa validar ordem, área, origem e códigos de retorno no firmware.
    interface Profile {
        int[] encode(Operation op, String setter, int value) throws Blocked;
        boolean accepts(int status);
        default boolean permitsWindows(int permit) { return false; }
    }

    private static EnumMap<Operation, Profile> validatedProfiles() {
        // Única lista de operações validadas. Vazia na feature/0.5.9.
        return new EnumMap<>(Operation.class);
    }

    private final EnumMap<Operation, Profile> profiles = validatedProfiles();
    private VehicleCommandController owner;
    private BydVehicleRepository repository;

    static VehicleCommandController controller() {
        BydCommandPort port = new BydCommandPort();
        EnumSet<Operation> allowed = EnumSet.noneOf(Operation.class);
        allowed.addAll(port.profiles.keySet());
        port.owner = new VehicleCommandController(new SafetyGate(allowed), port);
        return port.owner;
    }

    void connect(Context context) {
        repository = new BydVehicleRepository(context.getApplicationContext());
    }

    static final class Signature {
        final String device, name;
        final int count;
        Signature(String device, String name, int count) {
            this.device = device;
            this.name = name;
            this.count = count;
        }
        Method resolve(Object target) throws ReflectiveOperationException, Blocked {
            if (AC.equals(device) && ("start".equals(name) || "stop".equals(name))) {
                new Signature(AC, "start".equals(name) ? "stop" : "start", 1).resolveSingle(target);
            }
            return resolveSingle(target);
        }
        private Method resolveSingle(Object target) throws ReflectiveOperationException, Blocked {
            Class<?>[] parameters = new Class<?>[count];
            Arrays.fill(parameters, int.class);
            Method method = target.getClass().getMethod(name, parameters);
            if (method.getReturnType() != int.class || Modifier.isStatic(method.getModifiers()))
                throw new Blocked("Assinatura incompatível");
            return method;
        }
    }

    private static final String AC = "ac.BYDAutoAcDevice", LIGHT = "light.BYDAutoLightDevice",
            SETTINGS = "setting.BYDAutoSettingDevice", ENGINE = "engine.BYDAutoEngineDevice",
            BODY = "bodywork.BYDAutoBodyworkDevice";

    static Signature signature(Operation op, int value) throws Blocked {
        switch (op) {
            case AC_POWER:
                if (value != 0 && value != 1) throw new Blocked("Estado de A/C inválido");
                return new Signature(AC, value == 1 ? "start" : "stop", 1);
            case DRIVER: case PASSENGER: return new Signature(AC, "setAcTemperature", 4);
            case FAN: return new Signature(AC, value == 8 ? "setAcControlMode" : "setAcWindLevel", 2);
            case COMPRESSOR: return new Signature(AC, "setAcCompressorMode", 2);
            case RECIRCULATE: return new Signature(AC, "setAcCycleMode", 2);
            case FACE: case FEET: case GLASS: return new Signature(AC, "setAcWindMode", 2);
            case MAX_AC: return new Signature(AC, "setAcMaxCoolingState", 1);
            case FRONT: case REAR: return new Signature(AC, "setAcDefrostState", 3);
            case PURIFY: return new Signature(AC, "setQuickCleanAirState", 1);
            case SYNC: return new Signature(AC, "setAcTemperatureControlMode", 2);
            case DRL: return new Signature(LIGHT, "setDayTimeLightState", 1);
            case ADB: return new Signature(LIGHT, "setAcLightAdbState", 1);
            case STEERING: return new Signature(SETTINGS, "setSteerAssis", 1);
            case CALL_REDUCTION: return new Signature(SETTINGS, "setACBTWind", 1);
            case LOCK: return new Signature(SETTINGS, "setDoorLock", 1);
            case MIRROR: return new Signature(SETTINGS, "setRearViewMirrorAutoFoldMode", 1);
            case TRUNK: return new Signature(SETTINGS, "setBackDoorElectricMode", 1);
            case SEAT_RETURN: return new Signature(SETTINGS, "setDriverSeatAutoReturn", 1);
            case HEAT_LEFT: case HEAT_RIGHT: return new Signature(SETTINGS, "setSeatHeatingState", 2);
            case COOL_LEFT: case COOL_RIGHT: return new Signature(SETTINGS, "setSeatVentilatingState", 2);
            case ENGINE_SOUND: return new Signature(ENGINE, "setEngineVoiceSimulatorState", 1);
            case ENGINE_SOURCE: return new Signature(ENGINE, "setEngineSimulatorVoiceSource", 1);
            case OPERATION_MODE: return new Signature("energy.BYDAutoEnergyDevice", "setOperationMode", 1);
            case AUDIO: return new Signature("audio.BYDAutoAudioDevice", "setSoundEffect", 1);
            case WINDOW: return new Signature(BODY, "setBodyWindowCtrlState", 2);
            case ALL_WINDOWS: return new Signature(BODY, "setAllWindowState", 4);
            default: throw new Blocked("Sem assinatura validável");
        }
    }

    private void requireAllowed(Operation op) throws Blocked {
        if (owner == null || repository == null || !profiles.containsKey(op)
                || owner.check(op, SystemClock.elapsedRealtime()) != SafetyGate.Decision.ALLOWED)
            throw new Blocked("Operação não autorizada");
    }

    static int integer(Object device, String getter) throws ReflectiveOperationException, Blocked {
        Method method = device.getClass().getMethod(getter);
        if (method.getReturnType() != int.class) throw new Blocked("Leitura incompatível");
        Object raw = method.invoke(device);
        if (!(raw instanceof Integer)) throw new Blocked("Leitura inválida");
        int value = (Integer) raw;
        if (value < 0 || VehicleCapabilities.absent(value)) throw new Blocked("Leitura inválida");
        return value;
    }

    @Override public void send(Operation op, int value) throws Exception {
        requireAllowed(op);
        Signature signature = signature(op, value);
        Profile profile = profiles.get(op);
        if (profile == null) throw new Blocked("Operação não autorizada");
        Object target = repository.device(signature.device);
        if (target == null) throw new Blocked("Dispositivo indisponível");
        Method setter;
        Object[] arguments;
        try {
            setter = signature.resolve(target);
            if ((op == WINDOW || op == ALL_WINDOWS)
                    && !profile.permitsWindows(integer(target, "getWindowPermitState")))
                throw new Blocked("Vidros sem permissão");
            int resolvedValue = (op == FACE || op == FEET || op == GLASS)
                    ? WindModes.change(integer(target, "getAcWindMode"), op, value) : value;
            int[] encoded = profile.encode(op, signature.name, resolvedValue);
            if (encoded == null || encoded.length != signature.count) throw new Blocked("Parâmetros inválidos");
            arguments = new Object[encoded.length];
            for (int i = 0; i < encoded.length; i++) arguments[i] = encoded[i];
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            throw new Blocked("Pré-condição da HAL indisponível");
        }
        requireAllowed(op);
        Object rawStatus = setter.invoke(target, arguments);
        if (!(rawStatus instanceof Integer) || !profile.accepts((Integer) rawStatus))
            throw new IllegalStateException("Retorno não confirmado");
    }

    @Override public Integer read(Operation op) throws Blocked {
        if (repository == null || !profiles.containsKey(op)) throw new Blocked("Sem perfil");
        // Não inferir o estado dos quatro vidros a partir da área 1.
        if (op == ALL_WINDOWS) return null;
        return repository.read().controls.get(op);
    }
}
