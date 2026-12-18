package com.bydmax.app;

import java.util.EnumSet;
import com.bydmax.app.VehicleCapabilities.Operation;

/** Apenas decisão. Não interpreta números da HAL nem executa comandos. */
final class SafetyGate {
    // Production eligibility is independent of read capabilities and of the laboratory probe.
    static VehicleSignalCatalog feedback(Operation op){
        if(op==null)return null;
        switch(op){
            case AC_POWER:return VehicleSignalCatalog.AC;
            case DRIVER:return VehicleSignalCatalog.LEFT;
            case PASSENGER:return VehicleSignalCatalog.RIGHT;
            case FAN:return VehicleSignalCatalog.WIND;
            case SYNC:return VehicleSignalCatalog.SEPARATE;
            case COMPRESSOR:return VehicleSignalCatalog.COMP;
            case RECIRCULATE:return VehicleSignalCatalog.CYCLE;
            case MAX_AC:return VehicleSignalCatalog.MAX;
            case FRONT:return VehicleSignalCatalog.FRONT_GLASS;
            case REAR:return VehicleSignalCatalog.BACK_GLASS;
            case FACE:case FEET:case GLASS:return VehicleSignalCatalog.FLOW;
            default:return null;
        }
    }

    static Gear gear(Double code){
        if(code==null || code!=Math.rint(code) || code<1 || code>4)return Gear.UNKNOWN;
        switch(code.intValue()){
            case 1:return Gear.P;
            case 2:return Gear.R;
            case 3:return Gear.N;
            case 4:return Gear.D;
            default:return Gear.UNKNOWN;
        }
    }

    static Decision climate(Operation op,int value,boolean demo,VehicleSnapshot v,long nowNs){
        if(demo)return Decision.SIMULATION;
        VehicleSignalCatalog key=feedback(op);
        if(key==null)return Decision.DENIED;
        if(op==Operation.DRIVER || op==Operation.PASSENGER ? value<17 || value>32 :
                op==Operation.FAN ? value<1 || value>7 : value<0 || value>1)return Decision.DENIED;
        if(v==null || gear(v.gear)==Gear.UNKNOWN || v.speed==null ||
                !Double.isFinite(v.speed) || v.speed<0 || v.speed>360)return Decision.INVALID;
        long generation=-1;
        for(VehicleSignalCatalog k:new VehicleSignalCatalog[]{VehicleSignalCatalog.SPEED,VehicleSignalCatalog.GEAR,key}){
            SignalValue s=v.readings.get(k);
            if(s==null || s.status!=SignalValue.Status.VALID || s.source==null || s.source==SignalValue.Source.DEMO ||
                    s.startNanos<=0 || s.endNanos<s.startNanos || s.endNanos>nowNs ||
                    (generation!=-1 && generation!=s.connectionGenerationId) ||
                    (k!=key && nowNs-s.startNanos>1_000_000_000L))return Decision.INVALID;
            generation=s.connectionGenerationId;
        }
        return v.controls.containsKey(op)?Decision.ALLOWED:Decision.UNSUPPORTED;
    }

    static Decision bodywork(boolean demo,boolean manual,Double gear,Double speed,long ageNs) {
        if (demo) return Decision.SIMULATION;
        if (!manual) return Decision.DENIED;
        if (ageNs<0 || ageNs>1_000_000_000L || gear(gear)==Gear.UNKNOWN ||
                speed==null || !Double.isFinite(speed) || VehicleCapabilities.absent(speed))
            return Decision.INVALID;
        if (gear(gear)!=Gear.P) return Decision.PARK_REQUIRED;
        return speed==0 ? Decision.ALLOWED : Decision.STOP_REQUIRED;
    }

    static Decision automationLocal(boolean demo) {
        return demo ? Decision.SIMULATION : Decision.ALLOWED;
    }

    static Decision adbBootstrap(boolean demo, Double speed) {
        if (demo) return Decision.SIMULATION;
        if (speed != null && Double.isFinite(speed) && speed > 0) return Decision.STOP_REQUIRED;
        return Decision.ALLOWED;
    }

    /**
     * Controle de segurança para modos do cluster via AutoContainer:
     * - Modo 18 (Original BYD): restauração NUNCA é bloqueada.
     * - Modos 16 e 17 (Tela cheia / Meia-tela): bloqueados em movimento (speed > 0) ou Simular.
     * - Qualquer outro código: negado.
     */
    static Decision clusterMode(boolean demo, Double speed, int targetMode) {
        if (targetMode == 18) return Decision.ALLOWED;
        if (targetMode != 16 && targetMode != 17) return Decision.DENIED;
        if (demo) return Decision.SIMULATION;
        if (speed != null && Double.isFinite(speed) && speed > 0) return Decision.STOP_REQUIRED;
        return Decision.ALLOWED;
    }

    static boolean acProbe(boolean demo,double gear,double speed,double power,double temp,long elapsedMs){
        return !demo && gear==1 && speed==0 && power==1 && temp>=17 && temp<=32
                && temp==Math.rint(temp) && elapsedMs>=0 && elapsedMs<=1000;
    }

    enum Gear { UNKNOWN, P, R, N, D }
    enum Decision {
        DENIED("Operação não autorizada"), SIMULATION("Sem atuação física"),
        UNSUPPORTED("Operação não validada"), INVALID("Telemetria inválida ou vencida"),
        STOP_REQUIRED("Pare o veículo"), PARK_REQUIRED("Pare e selecione P"), ALLOWED("Condições atendidas");

        final String message;
        Decision(String message) { this.message = message; }
    }

    private final EnumSet<Operation> allowed = EnumSet.noneOf(Operation.class);

    SafetyGate() {}

    // Lista independente da descoberta de hardware. Nenhuma escrita liberada por padrão.
    SafetyGate(EnumSet<Operation> policy) {
        allowed.addAll(policy);
    }

    enum Policy { PARK, CLIMATE, LIGHTS, SETTINGS, CHARGE, DENY }

    static Policy policy(Operation op) {
        if (op == null) return Policy.DENY;
        switch (op) {
            case WINDOW: case LOCK: case SEAT: case TRUNK: case MEMORY: case MIRROR:
            case ALL_WINDOWS: case SEAT_RETURN: case ENGINE_SOURCE: case OPERATION_MODE:
                return Policy.PARK;
            case AC_POWER: case FAN: case DRIVER: case PASSENGER: case COMPRESSOR: case SYNC: case MAX_AC:
            case FACE: case FEET: case GLASS: case FRONT: case REAR: case RECIRCULATE:
            case PURIFY: case HEAT_LEFT: case COOL_LEFT: case HEAT_RIGHT: case COOL_RIGHT:
                return Policy.CLIMATE;
            case DRL: case ADB: return Policy.LIGHTS;
            case STEERING: case CALL_REDUCTION: case ENGINE_SOUND: case AUDIO: case AVAS:
                return Policy.SETTINGS;
            case SCHEDULE: return Policy.CHARGE;
            default: return Policy.DENY;
        }
    }

    Decision evaluate(Operation op, VehicleCapabilities capabilities, boolean real,
                      Double speed, Gear gear, long capturedAt, long now) {
        Policy policy = policy(op);
        if (policy == Policy.DENY) return Decision.DENIED;
        if (!real) return Decision.SIMULATION;
        if (!allowed.contains(op)) return Decision.DENIED;
        if (capabilities == null || capabilities.state(op) != VehicleCapabilities.State.VALIDATED)
            return Decision.UNSUPPORTED;
        // Limite preliminar para testes com relógio monotônico em milissegundos.
        if (capturedAt <= 0 || now < capturedAt || now - capturedAt > 1000
                || speed == null || !Double.isFinite(speed) || speed < 0 || speed > 360
                || gear == null || gear == Gear.UNKNOWN) return Decision.INVALID;
        if (policy == Policy.PARK && (speed != 0 || gear != Gear.P)) return Decision.PARK_REQUIRED;
        if ((policy == Policy.CHARGE || policy == Policy.LIGHTS || op == Operation.STEERING)
                && speed != 0) return Decision.STOP_REQUIRED;
        return Decision.ALLOWED;
    }
}
