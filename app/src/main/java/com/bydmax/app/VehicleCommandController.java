package com.bydmax.app;

import java.util.*;
import com.bydmax.app.VehicleCapabilities.Operation;
import static com.bydmax.app.VehicleCapabilities.Operation.*;
import static com.bydmax.app.CommandResult.*;

/** Estado compartilhado na thread da interface. A simulação nunca chama o adaptador real. */
final class VehicleCommandController {
    static final VehicleCommandController shared = new VehicleCommandController();
    volatile VehicleSnapshot current;
    private VehicleFeed feed;
    private final java.util.concurrent.atomic.AtomicLong session = new java.util.concurrent.atomic.AtomicLong();
    private boolean pending;

    void connect(android.content.Context context) {
        if(this==shared)feed=VehicleFeed.from(context);
        if (port instanceof BydCommandPort) ((BydCommandPort) port).connect(context);
    }
    interface Port {
        void send(Operation op, int value) throws Exception;
        Integer read(Operation op) throws Exception;
    }
    private final SafetyGate gate;
    private final Port port;
    private final Set<Runnable> listeners = new LinkedHashSet<>();
    private final ArrayDeque<String> log = new ArrayDeque<>();
    private final EnumMap<Operation,Integer> values = new EnumMap<>(Operation.class);
    VehicleCapabilities caps = new VehicleCapabilities();
    private SafetyGate.Gear gear = SafetyGate.Gear.UNKNOWN;
    private Double speed;
    private long captured;
    volatile boolean demo;
    private final java.util.concurrent.atomic.AtomicLong modeEpoch = new java.util.concurrent.atomic.AtomicLong();
    long epoch(){return modeEpoch.get();}

    String bodywork(BydCommandPort.BodyCommand command,int value,boolean manual,long epoch,
                    java.util.function.BooleanSupplier active) throws Exception {
        if (demo || !manual || modeEpoch.get()!=epoch || !active.getAsBoolean()) return "Bloqueado";
        return command.send(value,()->!demo && modeEpoch.get()==epoch && active.getAsBoolean());
    }
    int min = 16, max = 30;
    private int measuredWind;
    int airflowLevel() {
        return !demo && get(FAN) == 8 && measuredWind > 0 ? measuredWind : get(FAN);
    }
    String message = "";

    VehicleCommandController() { this(new SafetyGate(), null); }
    VehicleCommandController(SafetyGate gate, Port port) {
        this.gate = gate;
        this.port = port;
    }

    void listen(Runnable listener) { listeners.add(listener); }
    void remove(Runnable listener) { listeners.remove(listener); }
    private void changed() { for (Runnable r : new ArrayList<>(listeners)) r.run(); }

    void simulation(boolean enabled, int kmh) {
        if (demo != enabled) {
            session.incrementAndGet();pending=false;
            current=null;
            values.clear();
            caps = new VehicleCapabilities();
            min=16; max=30;
            captured=0;
            message="";
            modeEpoch.incrementAndGet();
            demo=enabled;
            if (enabled) {
                values.put(DRIVER,22); values.put(PASSENGER,22);
                values.put(FACE,1); values.put(CABLE,1); values.put(CHARGING,1);
                values.put(SCHEDULE,-1);
            }
        }
        if (demo) {
            speed=(double)kmh;
            gear=kmh==0 ? SafetyGate.Gear.P : SafetyGate.Gear.D;
        }
        changed();
    }

    void update(VehicleSnapshot snapshot, SafetyGate.Gear verifiedGear) {
        if (demo || snapshot==null) return;
        current=snapshot;
        speed=snapshot.speed;
        gear=verifiedGear;
        captured=snapshot.capturedAt;
        caps=snapshot.capabilities;
        values.clear();
        values.putAll(snapshot.controls);
        measuredWind = snapshot.windLevel;
        min=16; max=30;
        if (snapshot.minTemp>=10 && snapshot.maxTemp<=40 && snapshot.minTemp<snapshot.maxTemp) {
            min=snapshot.minTemp; max=snapshot.maxTemp;
        }
        if(this==shared){min=17;max=32;}
        changed();
    }

    void expire(long now) {
        if (!demo && captured!=0 && (now<captured || now-captured>5000)) clearReading();
    }

    void clearReading() {
        if (demo) return;
        session.incrementAndGet();pending=false;
        current=null;
        speed=null;
        captured=0;
        gear=SafetyGate.Gear.UNKNOWN;
        values.clear();
        changed();
    }

    boolean visible(Operation op) { return caps.visible(op,demo); }
    int get(Operation op) { Integer v = values.get(op); return v == null ? 0 : v; }
    boolean known(Operation op) { return demo || values.containsKey(op); }
    boolean on(Operation op) { return get(op)>0; }
    int seat(boolean left) { return left ? get(HEAT_LEFT)-get(COOL_LEFT) : get(HEAT_RIGHT)-get(COOL_RIGHT); }
    int divisions() { return max-min+1; }
    int temperature(float fraction) {
        return max-Math.min(max-min,Math.max(0,(int)(fraction*divisions())));
    }
    SafetyGate.Decision check(Operation op,long now) {
        SafetyGate.Decision decision=gate.evaluate(op,caps,!demo,speed,gear,captured,now);
        if (decision==SafetyGate.Decision.SIMULATION) {
            SafetyGate.Policy policy=SafetyGate.policy(op);
            if (policy==SafetyGate.Policy.PARK && (speed==null || speed!=0 || gear!=SafetyGate.Gear.P))
                return SafetyGate.Decision.PARK_REQUIRED;
        }
        return decision;
    }
    String badge() {
        if (!demo) return "Real · carroceria exige P + 0 km/h";
        return speed!=null && speed==0 ? "Simulação · Estacionado · P" : "Simulação · Carroceria bloqueada em movimento";
    }

    private boolean valid(Operation op,int v) {
        if (op==null) return false;
        switch(op) {
            case DRIVER: case PASSENGER: return v>=min && v<=max;
            case FAN: return v>=0 && v<=8; // 8 = AUTO
            case HEAT_LEFT: case COOL_LEFT: case HEAT_RIGHT: case COOL_RIGHT:
            case AUDIO: case SEAT: case MEMORY: return v>=0 && v<=3;
            case SCHEDULE: return v>=-1 && v<1440;
            case ENGINE_SOURCE: case OPERATION_MODE:
            case STEERING: case ENGINE_SOUND: case AVAS: return v>=0 && v<=2;
            default: return v==0 || v==1;
        }
    }

    CommandResult command(Operation op,int v) {
        if(this!=shared || demo)return execute(op,v,android.os.SystemClock.elapsedRealtime());
        SafetyGate.Decision decision=SafetyGate.climate(op,v,demo,current,android.os.SystemClock.elapsedRealtimeNanos());
        if(decision!=SafetyGate.Decision.ALLOWED)return result(op,BLOCKED,decision.message);
        if(feed==null || pending)return result(op,BLOCKED,pending?"Aguarde o retorno":"HAL indisponível");
        pending=true;
        long token=session.get();
        feed.climate(op,v,()->session.get()==token && !demo,(status,detail)->{
            EngineeringDigest.record("A/C "+op+" "+status+" "+detail);
            if(session.get()!=token || demo)return;
            pending=false;
            result(op,status,detail);
        });
        return result(op,SENT,"Verificando A/C…");
    }
    CommandResult execute(Operation op,int v,long now) {
        SafetyGate.Decision decision=check(op,now);
        if (!valid(op,v)) return result(op,BLOCKED,"Valor inválido");
        if (!demo && !visible(op)) return result(op,BLOCKED,"Recurso indisponível");
        if (decision==SafetyGate.Decision.SIMULATION) {
            simulate(op,v);
            return result(op,CONFIRMED,"Simulação");
        }
        if (decision!=SafetyGate.Decision.ALLOWED || port==null)
            return result(op,BLOCKED,decision==SafetyGate.Decision.ALLOWED?"Adaptador indisponível":decision.message);
        try {
            port.send(op,v);
            Integer actual=port.read(op);
            if (actual==null) return result(op,SENT,"Enviado sem retorno");
            if (actual!=v) return result(op,UNCERTAIN,"Retorno divergente");
            values.put(op,v);
            return result(op,CONFIRMED,"Confirmado");
        } catch (BydCommandPort.Blocked blocked) {
            return result(op, BLOCKED, blocked.getMessage());
        } catch (Exception | LinkageError error) {
            return result(op,UNCERTAIN,"Falha de comunicação");
        }
    }
    private CommandResult result(Operation op,CommandResult status,String reason) {
        message=reason;
        if(log.size()>=24) log.removeFirst();
        log.addLast((demo?"SIM ":"REAL ")+op+" "+status+" · "+reason);
        changed();
        return status;
    }
    String diagnostic() { return "Comandos · "+badge()+"\n"+String.join("\n",log); }

    private void simulate(Operation op,int v) {
        values.put(op,v);
        switch(op) {
            case SYNC: if(v==1) values.put(PASSENGER,get(DRIVER)); break;
            case DRIVER: case PASSENGER:
                if(on(SYNC)) { values.put(DRIVER,v); values.put(PASSENGER,v); }
                if(!on(FAN)) values.put(FAN,8);
                values.put(MAX_AC,0);
                break;
            case FAN:
                values.put(MAX_AC,0);
                if(v==0) { values.put(COMPRESSOR,0); values.put(PURIFY,0); }
                break;
            case MAX_AC:
                if(v==1) {
                    values.put(FAN,7); values.put(COMPRESSOR,1); values.put(RECIRCULATE,1);
                    values.put(DRIVER,min); values.put(PASSENGER,min);
                }
                break;
            case COMPRESSOR: case PURIFY:
                if(v==1 && !on(FAN)) values.put(FAN,8);
                if(op==COMPRESSOR && v==0) values.put(MAX_AC,0);
                break;
            case HEAT_LEFT: values.put(COOL_LEFT,0); break;
            case COOL_LEFT: values.put(HEAT_LEFT,0); break;
            case HEAT_RIGHT: values.put(COOL_RIGHT,0); break;
            case COOL_RIGHT: values.put(HEAT_RIGHT,0); break;
            case MEMORY: values.put(SEAT,v); break;
            case SEAT: values.put(MEMORY,v); break;
            default: break;
        }
    }
}
