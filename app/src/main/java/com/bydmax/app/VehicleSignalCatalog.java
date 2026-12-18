package com.bydmax.app;

import java.util.*;

// Only confirmed scalar contracts enter production. Area 0 means unzoned.
enum VehicleSignalCatalog {
    SELECTOR("Seletor", "light", 321912867, 0, "", 5000, "", "", "Desligado", "Automático", "Lanternas", "Farol baixo"),
    HEIGHT("Regulagem do farol", "setting", 985661459, 0, "getLeftHeadlampLevel", 5000, ""),
    WIPER("Limpador dianteiro", "setting", 1196425250, 0, "", 5000, "", "", "Desligado", "Leve / intermitente / único", "Rápido"),
    WARN("Pisca-alerta", "bodywork", 692060190, 0, "", 1000, "", "", "Ligado", "Desligado"),
    ECO("Perfil A/C · código", "setting", 1301291032, 0, "getACAutoAir", 5000, ""),
    REMOTE("Duração remota", "ac", 1128267826, 0, "getAcRemoteCtrlTime", 5000, "", "", "10 min", "15 min", "20 min", "25 min", "30 min"),
    AUTO_CLEAN("Purificação automática", "ac", 1301291046, 0, "getAutoCleanAirState", 5000, "", "", "Ligada", "Desligada"),
    PAUSE("Recirculação parado", "setting", 1301291028, 0, "getACPauseCycle", 5000, "", "Desligado", "Ligado"),
    PM_IN("PM2.5 interno", "pm2p5", 0, 0, "getPM2p5Value", 5000, ""),
    PM_OUT("PM2.5 externo", "pm2p5", 0, 0, "getPM2p5Value", 5000, ""),
    STRUT_L("Atuador esquerdo", "bodywork", 1074790418, 0, "", 1000, "", "Parado", "Abrindo", "Fechando"),
    STRUT_R("Atuador direito", "bodywork", 1074790454, 0, "", 1000, "", "Parado", "Abrindo", "Fechando"),
    LOCK_STATUS("Trava do motorista", "doorlock", 0, 1, "getDoorLockStatus", 2000, "", "Destravada", "Travada"),
    BLOCK("Bloqueio dos vidros traseiros · evento", "doorlock", 1196425240, 0, "", 5000, ""),
    GUN("Conector AC", "charging", 876609586, 0, "getChargingGunState", 1000, "", "", "Desconectado", "Conectado", "", "", "", "Transição"),
    PLUG("Carregador", "charging", 89128973, 0, "getChargerState", 1000, "", "Desconectado", "Conectado"),
    BMS("Carga AC", "charging", 876609560, 0, "getBatteryManagementDeviceState", 1000, "", "Iniciando", "Carregando", "Encerrando", "", "", "", "", "", "", "", "", "", "", "Em espera", "", "Ocioso"),
    HV("Tensão HV", "charging", 1145045000, 0, "getChargeBatteryVolt", 1000, " V"),
    AMPS("Corrente HV bateria", "charging", 1145045016, 0, "getChargeCurrent", 1000, " A"),
    TRACTION_AMPS("Corrente motor de tração", "charging", 1186988040, 0, "", 1000, " A"),
    REST("Tempo restante", "charging", 0, 0, "getChargingRestTime", 1000, " min"),
    WIRELESS("Indução", "charging", 0, 0, "getWirelessChargingSwitchState", 1000, "", "", "Habilitada", "Desabilitada"),
    PHONE("Celular", "charging", 0, 0, "getWirelessChargingState", 1000, "", "Carregando", "", "", "Aguardando"),
    VOICE("Tecla de voz", "audio", 1249906718, 0, "", 5000, "", "Solto / inativo","Pressionado (Estado 1)","Pulso / Evento 2 (experimental)"),
    MEDIA("Volume de mídia", "android", 0, 0, "volumeMusic", 1000, ""),
    KEY_POWER("Power", "audio", 1108344846, 0, "", 5000, ""),
    KEY_MUTE("Tecla mudo", "audio", -1728052703, 0, "", 5000, ""),
    RADAR("Sensor de ré", "radar", 644874296, 0, "getReverseRadarSwitchState", 5000, ""),
    INSIDE("Luz interna ao abrir", "setting", 1121976363, 0, "getInsideLightDoorState", 5000, "", "", "Ligada", "Desligada"),
    AUTO_LOCK("Travar em movimento", "setting", 1081081876, 0, "getAutoLockSwitch", 5000, "", "Desligado", "Ligado"),
    RISE("Fechar vidros ao trancar", "setting", 1222639648, 0, "getLockCarRiseWindow", 5000, "", "Desligado", "Ligado"),
    KEY_UP("Chave · subir", "setting", 1222639624, 0, "getRemoteControlUpwindowState", 5000, "", "Desligado", "Ligado"),
    KEY_DOWN("Chave · descer", "setting", 1222639626, 0, "getRemoteControlDownwindowState", 5000, "", "Desligado", "Ligado"),
    HANDLE_UP("Maçaneta · subir", "setting", 1222639628, 0, "getMicroSwitchLockWindowState", 5000, "", "Desligado", "Ligado"),
    HANDLE_DOWN("Maçaneta · descer", "setting", 1222639630, 0, "getMicroSwitchUnlockWindowState", 5000, "", "Desligado", "Ligado"),
    FOLD("Rebatimento automático", "setting", 1081081884, 0, "getAutoExternalRearMirrorFollowUpSwitch", 5000, "", "Desligado", "Ligado"),
    STEER("Direção", "setting", 616562704, 0, "getSteerAssis", 5000, "", "", "Conforto", "Sport"),
    EV_MODE("Autonomia EV", "statistic", 0, 0, "getEVDrivingMileageMode", 5000, "", "", "Padrão", "Dinâmica"),
    AVAS_MODE("Simulador sonoro", "engine", 0, 0, "getEngineVoiceSimulatorState", 5000, ""),
    BRIGHT("Brilho do painel", "setting", 592445488, 0, "", 5000, ""),
    SPORT("Memória Sport", "setting", 1175453706, 0, "", 5000, ""),
    SMART_ON("Smart Power On", "setting", 1261437352, 0, "", 5000, ""),
    SMART_OFF("Smart Power Down", "setting", 1261437354, 0, "", 5000, ""),
    DOOR1("Motorista", "bodywork", 692060168, 1, "getDoorState", 1000, "", "Fechada", "Aberta"),
    DOOR2("Passageiro", "bodywork", 692060170, 2, "getDoorState", 1000, "", "Fechada", "Aberta"),
    DOOR3("Traseira esquerda", "bodywork", 692060172, 3, "getDoorState", 1000, "", "Fechada", "Aberta"),
    DOOR4("Traseira direita", "bodywork", 692060174, 4, "getDoorState", 1000, "", "Fechada", "Aberta"),
    BAND1("Banda 1", "audio", 1108344874, 0, "", 5000, ""),
    BAND2("Banda 2", "audio", 1108344879, 0, "", 5000, ""),
    BAND3("Banda 3", "audio", 1108344884, 0, "", 5000, ""),
    BAND4("Banda 4", "audio", 1108344889, 0, "", 5000, ""),
    BAND5("Banda 5", "audio", 1108344894, 0, "", 5000, ""),
    TYRE1("Diant. Esq.", "tyre", -1728052956, 1, "getTyrePressureValue", 30000, " kPa"),
    TYRE2("Diant. Dir.", "tyre", -1728052952, 2, "getTyrePressureValue", 30000, " kPa"),
    TYRE3("Tras. Esq.", "tyre", -1728052948, 3, "getTyrePressureValue", 30000, " kPa"),
    TYRE4("Tras. Dir.", "tyre", -1728052944, 4, "getTyrePressureValue", 30000, " kPa"),
    ODO_EV("Odômetro EV","statistic",0,0,"getEVMileageValue",10000," km"),
    ODO_HEV("Odômetro HEV","statistic",0,0,"getHEVMileageValue",10000," km"),
    SPEED("Velocidade", "speed",0,0,"getCurrentSpeed",250,"km/h"),
    SOC_PRECISE("Bateria precisa","statistic",0,0,"getRemainingBatteryPower",5000,"%"),
    SOC("Bateria","statistic",0,0,"getSOCBatteryPercentage",5000,"%"),
    FUEL("Combustível","statistic",0,0,"getFuelPercentageValue",5000,"%"),
    INSTANT_FUEL("Consumo instantâneo","statistic",0,0,"getInstantFuelConValue",2000,""),
    EV("Autonomia EV","statistic",0,0,"getElecDrivingRangeValue",5000,"km"),
    RANGE("Autonomia combustível","statistic",0,0,"getFuelDrivingRangeValue",5000,"km"),
    ODO("Odômetro","statistic",0,0,"getTotalMileageValue",10000,"km"),
    RPM("Rotação","engine",0,0,"getEngineSpeed",1000,"rpm"),
    POWER("Potência","engine",0,0,"getEnginePower",1000,"kW"),
    SLOPE("Inclinação","sensor",0,0,"getSlope",2000,""),
    AUX("Bateria auxiliar","bodywork",0,0,"getBatteryVoltageLevel",5000,"V"),
    GEAR("Marcha","gearbox",555745336,0,"getGearboxAutoModeType",500,"","","P","R","N","D"),
    EPB("EPB","gearbox",562036753,0,"getEPBState",2000,"","","Liberado","","Ativo"),
    DRIVE("Condução","energy",555745294,0,"getOperationMode",5000,"","","ECO/Normal","Sport"),
    ENERGY("Energia","energy",874512420,0,"getEnergyMode",5000,"","Inicial","EV","Só EV","HEV"),
    ENERGY_STATE("Estado DM-i","energy",873463832,0,"getEnergyState",1000,""),
    REGEN("Regeneração","setting",873463842,0,"getEnergyFeedback",5000,"","","","Padrão","Alta"),
    SAVE("Gestão SOC","charging",1186988086,0,"getSocSaveSwitch",5000,"","","AUTO","SAVE"),
    CHARGE("Recarga","charging",0,0,"getChargingState",5000,""),
    CAP("Tampa de carga","charging",1336934432,0,"getCapState",3000,"","Fechada","Aberta"),
    WINDOW1("Motorista","bodywork",947912728,1,"getWindowOpenPercent",2000,"%"),
    WINDOW2("Passageiro","bodywork",947912744,2,"getWindowOpenPercent",2000,"%"),
    WINDOW3("Traseiro esquerdo","bodywork",947912736,3,"getWindowOpenPercent",2000,"%"),
    WINDOW4("Traseiro direito","bodywork",1267728408,4,"getWindowOpenPercent",2000,"%"),
    BOOT("Porta-malas","bodywork",692060186,6,"getDoorState",3000,"","Fechado","Aberto"),
    AC("A/C","ac",1077936144,0,"getAcStartState",2000,"","OFF","Ligado"),
    MODE("Modo","ac",1077936146,0,"getAcControlMode",2000,"","AUTO","Manual"),
    WIND("Ventilação","ac",1077936156,0,"getAcWindLevel",2000,""),
    FLOW("Fluxo","ac",1077936152,0,"getAcWindMode",2000,""),
    COMP("Compressor","ac",1077936137,0,"getAcCompressorMode",2000,"","OFF","ON"),
    CYCLE("Recirculação","ac",1077936148,0,"getAcCycleMode",2000,"","OFF","ON"),
    SEPARATE("SYNC","ac",1077936164,0,"getAcTemperatureControlMode",2000,"","Ligado","Independente"),
    LEFT("Motorista","ac",1077936168,1,"getTemprature",2000,"°C"),
    RIGHT("Passageiro","ac",1077936176,2,"getTemprature",2000,"°C"),
    OUTSIDE("Externa","ac",1077936184,4,"getTemprature",5000,"°C"),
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
    EQ("Equalizador","audio",1108344856,0,"getSoundEffect",3000,"","","Padrão / Flat","Jazz","Clássico","Country","Electronic","Retrô","Pop","Rock","Dance","Ópera","Personalizado"),
    FM("Rádio","radio",856301600,0,"getCurFreq",2000,"kHz"),
    CHANNEL("Canal","audio",1108344872,0,"getChannel",2000,"","","Rádio","Mídia"),
    MUTE("Mudo","android",0,0,"musicMuted",1000,"","OFF","ON"),
    PLAY("Reprodução","android",0,0,"musicActive",1000,"","Pausada","Tocando");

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
        confidence=getter.equals("getTyrePressureValue") || getter.endsWith("MileageValue") ||
                getter.equals("getFuelDrivingRangeValue") || getter.equals("getFuelPercentageValue") ||
                getter.equals("getRemainingBatteryPower") || getter.equals("getCurrentSpeed") ||
                getter.equals("getEnginePower") || getter.equals("getEngineSpeed") ||
                getter.equals("getEnergyState") || id==873463832 || id==1145045000 || id==1145045016 ||
                id==321912867 || id==1196425250 || device.equals("pm2p5") ||
                getter.startsWith("getWirelessCharging") ? "CONFIRMADO_NO_VEICULO":
                getter.isEmpty()?"Evento observado":"Leitura";
    }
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
        // 1267728400 colide entre BODYWORK_WINDOW_RIGHT_FRONT_PERCENT e SET_CAR_R_VIEW.
        // Song Pro 2025: setting.getRightViewMirrorFlipAngle() espelha o % do vidro dianteiro direito.
        if(id==0 || id==1267728400)return null;
        if(area==0){
            Map<Integer,VehicleSignalCatalog> group=byId.get(device);
            return group==null?null:group.get(id);
        }
        VehicleSignalCatalog exact=index.get(key(device,id,area));
        return exact!=null?exact:index.get(key(device,id,0));
    }
    static int[] selectiveFeatureIds(String group){
        if(group==null)return new int[0];
        LinkedHashSet<Integer> ids=new LinkedHashSet<>();
        Map<Integer,VehicleSignalCatalog> groupMap=byId.get(group);
        if(groupMap!=null){
            for(Integer featureId:groupMap.keySet()){
                if(featureId==null || featureId==0 || featureId==1267728400
                        || featureId==HotPushFilter.TIMESTAMP_FEATURE_ID)continue;
                ids.add(featureId);
            }
        }
        int[] out=new int[ids.size()];
        int i=0;
        for(Integer id:ids)out[i++]=id;
        return out;
    }
    boolean eventDriven(){
        return pushOnly() || this==TYRE1 || this==TYRE2 || this==TYRE3 || this==TYRE4;
    }
    boolean valid(double n){
        if(!Double.isFinite(n)||VehicleCapabilities.absent(n)||n==-1e9||n==-2147482648d||n==-2147482645d)return false;
        if(states.length>0)return n==Math.rint(n)&&n>=0&&n<states.length&&!states[(int)n].isEmpty();
        if(this==SOC_PRECISE)return n>=0&&n<=100;
        if(unit.equals("%"))return n>=0&&n<=100;
        switch(this){
            case AMPS:case TRACTION_AMPS:return Math.abs(n)<1000;
            case PM_IN:case PM_OUT:return n>=0 && n<10000;
            case HV:return n>0 && n<1000;
            case REST:return n<255*60;
            case OUTSIDE:return n>=-50&&n<=70;
            case LEFT:case RIGHT:return n>=10&&n<=40;
            case SPEED:return n>=0&&n<=360;
            case AUX:return n>=6&&n<=18;
            case POWER:return n>=-600&&n<=600;
            case RPM:return n>=0&&n<=8191;
            case SLOPE:return Math.abs(n)<=90;
            case INSTANT_FUEL:return n>=0&&n<=100;
            case ENERGY_STATE:return n==Math.rint(n)&&n>=0&&n<=255;
            case WIND:return n>=0&&n<=7;
            case FLOW:return n>=1&&n<=7;
            case FM:return n>=76000&&n<=108000;
            default:return n>=0;
        }
    }
    String format(Double n){
        if(n==null||!valid(n))return "—";
        if(states.length>0)return states[n.intValue()];
        if(this==SOC_PRECISE)return String.format(Locale.forLanguageTag("pt-BR"),"%.1f%%",n);
        if(this==ENERGY_STATE)return DmiPowertrainMapper.Mode.fromCode(n.intValue()).label;
        if(this==FM)return String.format(Locale.forLanguageTag("pt-BR"),"%.1f MHz",n/1000);
        return UnitManager.decimal(n)+unit;
    }
}
