package com.bydmax.app;

import java.util.*;

// Only confirmed scalar contracts enter production. Area 0 means unzoned.
enum VehicleSignalCatalog {
    SPEED("Velocidade", "speed",0,0,"getCurrentSpeed",250,"km/h"),
    SOC("Bateria","statistic",0,0,"getSOCBatteryPercentage",5000,"%"),
    FUEL("Combustível","statistic",0,0,"getFuelPercentageValue",5000,"%"),
    EV("Autonomia EV","statistic",0,0,"getElecDrivingRangeValue",5000,"km"),
    RANGE("Autonomia combustível","statistic",0,0,"getFuelDrivingRangeValue",5000,"km"),
    ODO("Odômetro","statistic",0,0,"getTotalMileageValue",10000,"km"),
    RPM("Rotação","engine",0,0,"getEngineSpeed",1000,"rpm"),
    POWER("Potência","engine",0,0,"getEnginePower",1000,"kW"),
    AUX("Bateria auxiliar","bodywork",0,0,"getBatteryVoltageLevel",5000,"V"),
    GEAR("Marcha","gearbox",555745336,0,"getGearboxAutoModeType",1000,"","","P","R","N","D"),
    EPB("EPB","gearbox",562036753,0,"getEPBState",2000,"","","Liberado","","Ativo"),
    DRIVE("Condução","energy",555745294,0,"getOperationMode",5000,"","","ECO/Normal","Sport"),
    ENERGY("Energia","energy",874512420,0,"getEnergyMode",5000,"","Inicial","EV","Só EV","HEV"),
    REGEN("Regeneração","setting",873463842,0,"getEnergyFeedback",5000,"","","","Padrão","Alta"),
    SAVE("Gestão SOC","charging",1186988086,0,"getSocSaveSwitch",5000,"","","AUTO","SAVE"),
    CHARGE("Recarga","charging",0,0,"getChargingState",5000,""),
    CAP("Tampa de carga","charging",1336934432,0,"getCapState",3000,"","Fechada","Aberta"),
    WINDOW1("Motorista","bodywork",947912728,1,"getWindowOpenPercent",2000,"%"),
    WINDOW2("Passageiro","bodywork",947912744,2,"getWindowOpenPercent",2000,"%"),
    WINDOW3("Traseiro esquerdo","bodywork",947912736,3,"getWindowOpenPercent",2000,"%"),
    WINDOW4("Traseiro direito","bodywork",1267728408,4,"getWindowOpenPercent",2000,"%"),
    BOOT("Porta-malas","bodywork",692060186,0,"",3000,"","Fechado","Aberto"),
    AC("A/C","ac",1077936144,0,"getAcStartState",2000,"","OFF","Ligado"),
    MODE("Modo","ac",1077936146,0,"getAcControlMode",2000,"","AUTO","Manual"),
    WIND("Ventilação","ac",1077936156,0,"getAcWindLevel",2000,""),
    FLOW("Fluxo","ac",1077936152,0,"getAcWindMode",2000,""),
    COMP("Compressor","ac",1077936137,0,"getAcCompressorMode",2000,"","OFF","ON"),
    CYCLE("Recirculação","ac",1077936148,0,"getAcCycleMode",2000,"","OFF","ON"),
    SEPARATE("SYNC","ac",1077936164,0,"getAcTemperatureControlMode",2000,"","Ligado","Independente"),
    LEFT("Motorista","ac",1077936168,1,"getTemprature",2000,"°C"),
    RIGHT("Passageiro","ac",1077936176,2,"getTemprature",2000,"°C"),
    OUTSIDE("Externa","ac",0,4,"getTemprature",5000,"°C"),
    FRONT_GLASS("Frontal","ac",0,1,"getAcDefrostState",2000,"","OFF","ON"),
    BACK_GLASS("Traseiro","ac",0,2,"getAcDefrostState",2000,"","OFF","ON"),
    MAX("MAX A/C","ac",0,0,"getAcMaxCoolingState",2000,"","OFF","ON"),
    CLEAN("Purificação","ac",0,0,"getQuickCleanAirState",2000,"","","ON","","OFF"),
    DRL_LEFT("DRL esquerdo","light",1340080142,0,"",3000,"","","Máximo","Reduzido"),
    DRL_RIGHT("DRL direito","light",1340080148,0,"",3000,"","","Máximo","Reduzido"),
    LOW("Farol baixo","light",950009866,0,"",3000,"","OFF","ON"),
    HIGH("Farol alto","light",950009868,0,"",3000,"","OFF","ON"),
    SIDE("Lanterna","light",950009864,0,"",3000,"","OFF","ON"),
    FOG("Neblina traseiro","light",950009872,0,"",3000,"","","ON","OFF"),
    REVERSE("Ré","light",950009876,0,"getReversingLightState",3000,"","","ON","OFF"),
    DAY("DRL","light",0,0,"getDayTimeLightState",3000,"","","ON","OFF"),
    TURN("Setas","light",950009900,0,"getTurnLightFlashState",1500,"","","OFF","Esquerda","","Direita","","Alerta"),
    VOLUME("Volume","audio",1108344840,0,"getVolume",2000,""),
    NAV("Navegação","audio",1108344868,0,"getNaviVolume",3000,""),
    EQ("Equalizador","audio",1108344856,0,"getSoundEffect",3000,"","","Não identificado","Jazz","Clássico","Country","Electronic","Retrô","Pop","Rock","Dance","Ópera","Usuário"),
    FM("Rádio","radio",856301600,0,"getCurFreq",2000,"kHz"),
    CHANNEL("Canal","audio",1108344872,0,"getChannel",2000,"","","Rádio","Mídia"),
    MUTE("Mudo","android",0,0,"musicMuted",1000,"","OFF","ON"),
    PLAY("Reprodução","android",0,0,"musicActive",1000,"","Pausada","Tocando");

    static final String FIRMWARE="eng.build.20260801.040954";
    final String label,device,getter,unit;
    final int id,area,period;
    final long ttl;
    boolean pushOnly(){return getter.isEmpty();}
    final String[] states;
    final String confidence;
    VehicleSignalCatalog(String label,String device,int id,int area,String getter,int period,String unit,String... states){
        this.label=label; this.device=device; this.id=id; this.area=area; this.getter=getter;
        this.period=period; this.unit=unit; this.states=states;
        // Push-only values live until reset. This interval still bounds legacy duplicate suppression.
        ttl=(pushOnly()?30000:Math.max(1500,3*period))*1000000L;
        confidence=getter.isEmpty()?"Evento observado":"Leitura";
    }
    String type(){return states.length>0?"enum":unit.isEmpty()?"int":"number";}
    private static final Map<String,VehicleSignalCatalog> index=new HashMap<>();
    private static final Map<String,Map<Integer,VehicleSignalCatalog>> byId=new HashMap<>();
    private static void register(VehicleSignalCatalog signal,int id){
        index.put(key(signal.device,id,signal.area),signal);
        byId.computeIfAbsent(signal.device,ignored->new HashMap<>()).put(id,signal);
    }
    static {
        for(VehicleSignalCatalog s:values())if(s.id!=0)register(s,s.id);
        register(WINDOW4,947912752);
    }
    static String key(String device,int id,int area){return device+":"+id+":"+area;}
    static VehicleSignalCatalog resolve(String device,int id,int area){
        if(id==0 || id==1267728400)return null;
        if(area==0)return byId.getOrDefault(device,Collections.emptyMap()).get(id);
        VehicleSignalCatalog exact=index.get(key(device,id,area));
        return exact!=null?exact:index.get(key(device,id,0));
    }
    boolean valid(double n){
        if(!Double.isFinite(n)||VehicleCapabilities.absent(n)||n==-1e9||n==-2147482648d||n==-2147482645d)return false;
        if(states.length>0)return n==Math.rint(n)&&n>=0&&n<states.length&&!states[(int)n].isEmpty();
        if(unit.equals("%"))return n>=0&&n<=100;
        switch(this){
            case OUTSIDE:return n>=-50&&n<=70;
            case LEFT:case RIGHT:return n>=10&&n<=40;
            case SPEED:return n>=0&&n<=360;
            case AUX:return n>=6&&n<=18;
            case POWER:return n>=-600&&n<=600;
            case RPM:return n>=0&&n<8191;
            case WIND:return n>=0&&n<=7;
            case FLOW:return n>=1&&n<=7;
            case FM:return n>=76000&&n<=108000;
            default:return n>=0;
        }
    }
    String format(Double n){
        if(n==null||!valid(n))return "—";
        if(states.length>0)return states[n.intValue()];
        if(this==FM)return String.format(Locale.forLanguageTag("pt-BR"),"%.1f MHz",n/1000);
        return UnitManager.decimal(n)+unit;
    }
}
