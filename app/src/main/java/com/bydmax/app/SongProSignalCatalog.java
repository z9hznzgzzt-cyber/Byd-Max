package com.bydmax.app;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Interpretações do Song Pro. Não autoriza operações e não depende da interface Android. */
final class SongProSignalCatalog {
    enum Confidence { CONFIRMADO, ALTA_CONFIANCA, EXPERIMENTAL, DESCONHECIDO }
    enum Availability { DISPONIVEL, INDISPONIVEL, RESTRITO, DESATUALIZADO, NAO_SUPORTADO }
    enum Kind { CONFIGURACAO, ESTADO, COMANDO_OBSERVADO, INDETERMINADO }
    static final class Definition {
        final String title;
        final Confidence confidence;
        final Kind kind;
        final boolean eventDriven;
        private final String[] states;
        Definition(String title,String[] states,Confidence confidence,Kind kind){
            this(title,states,confidence,kind,false);
        }
        Definition(String title,String[] states,Confidence confidence,Kind kind,boolean eventDriven){
            this.title=title;this.states=states;this.confidence=confidence;this.kind=kind;this.eventDriven=eventDriven;
        }
        String format(String raw){
            if(title.equals("Mudo"))return raw.equals("true")?"Ligado":raw.equals("false")?"Desligado":raw;
            if(title.equals("Rotação do motor (RPM)") && ("8191".equals(raw) || "8191.0".equals(raw))) return "0 (EV)";
            if(title.equals("SOC preciso (%)")){
                try{
                    double v=Double.parseDouble(raw);
                    if(Double.isFinite(v) && v>=0 && v<=1000)
                        return String.format(Locale.forLanguageTag("pt-BR"),"%.1f%%",v/10.0);
                }catch(NumberFormatException ignored){}
            }
            if(title.equals("Estado DM-i")){
                try{
                    int code=Integer.parseInt(raw);
                    switch(code){
                        case 2:return "EV";
                        case 5:return "Regen EV";
                        case 8:return "HEV Paralelo";
                        case 12:return "HEV Direto + Carga";
                        case 15:return "Regen HEV";
                        case 30:return "HEV Série";
                        case 32:return "Transição";
                        default:return raw;
                    }
                }catch(NumberFormatException ignored){}
            }
            if(states!=null)try{
                int i=Integer.parseInt(raw);
                if(i>=0 && i<states.length && states[i]!=null)return states[i];
            }catch(NumberFormatException ignored){}
            return raw;
        }
    }
    private static final Definition UNKNOWN=new Definition("",null,Confidence.DESCONHECIDO,Kind.INDETERMINADO,false);
    private static final Map<String,Definition> definitions=new ConcurrentHashMap<>();
    static Definition lookup(String key){
        int i=key.indexOf('@');
        return definitions.computeIfAbsent(i<0?key:key.substring(0,i),SongProSignalCatalog::define);
    }
    static boolean isEvRpmSentinel(String key,String raw){
        return "engine.getEngineSpeed()".equals(key) && ("8191".equals(raw) || "8191.0".equals(raw));
    }
    static double normalizeEngineSpeed(double raw){
        return raw==8191.0?0.0:raw;
    }
    static boolean isEventDriven(String key){
        if(key==null)return false;
        String base=EngineeringLabels.base(key);
        return base.startsWith("tyre.push.") || base.startsWith("light.push.")
                || base.startsWith("audio.push.") || base.startsWith("ac.push.")
                || base.equals("gearbox.push.692060194")
                || base.equals("setting.push.606076973")
                || base.equals("energy.push.555745294")
                || base.equals("energy.push.874512420")
                || base.equals("energy.push.874512424");
    }
    static Availability availability(String key,String raw,long ageMs,long maxAgeMs){
        if("SecurityException".equals(raw))return Availability.RESTRITO;
        if("NoSuchMethodException".equals(raw))return Availability.NAO_SUPORTADO;
        if(("-1.0".equals(raw)||"-1".equals(raw)) &&
                (key.equals("sensor.getTemperatureSensorValue()") || key.equals("sensor.getHumiditySensorValue()")))
            return Availability.INDISPONIVEL;
        if(raw==null || raw.equals("NULL") || raw.endsWith("Exception") || raw.endsWith("Error") ||
                raw.equals("FORMATO_RESTRITO") || raw.equals("ARRAY_EXTENSO") ||
                raw.equals("-1.0E9") || raw.equals("-1000000000") || raw.equals("-2.147482645E9") ||
                raw.equals("65535") || raw.equals("-10011") || raw.equals("-10013") ||
                (raw.startsWith("[") && (raw.contains("65535") || raw.contains("-10011") || raw.contains("-10013"))))
            return Availability.INDISPONIVEL;
        if(ageMs<0)return Availability.DESATUALIZADO;
        if(isEventDriven(key))return Availability.DISPONIVEL;
        return ageMs>maxAgeMs?Availability.DESATUALIZADO:Availability.DISPONIVEL;
    }
    static String trunk(String lid,String left,String right){
        if(left==null || !left.equals(right))return "Indeterminado";
        if(left.equals("1"))return "Abrindo";
        if(left.equals("2"))return "Fechando";
        if(!left.equals("0"))return "Indeterminado";
        return "0".equals(lid)?"Fechado":"1".equals(lid)?"Aberto":"Indeterminado";
    }
    private static Definition confirmed(String key,String title){
        return new Definition(title,null,Confidence.CONFIRMADO,Kind.ESTADO,isEventDriven(key));
    }
    private static Definition define(String key){
        String title;
        String[] states=null;
        boolean eventDriven=isEventDriven(key);
        switch(key){
            case "tyre.getTyrePressureValue(1)":case "tyre.getTyrePressureValue(2)":
            case "tyre.getTyrePressureValue(3)":case "tyre.getTyrePressureValue(4)":
                return confirmed(key,"Pressão "+key.charAt(key.length()-2)+" (kPa)");
            case "tyre.push.-1728052956":return confirmed(key,"Pressão Diant. Esq. (kPa)");
            case "tyre.push.-1728052952":return confirmed(key,"Pressão Diant. Dir. (kPa)");
            case "tyre.push.-1728052948":return confirmed(key,"Pressão Tras. Esq. (kPa)");
            case "tyre.push.-1728052944":return confirmed(key,"Pressão Tras. Dir. (kPa)");
            case "speed.getCurrentSpeed()":return confirmed(key,"Velocidade (km/h)");
            case "engine.getEnginePower()":return confirmed(key,"Potência total nas rodas (kW)");
            case "engine.getEngineSpeed()":return confirmed(key,"Rotação do motor (RPM)");
            case "energy.push.873463832":case "energy.getEnergyState()":return confirmed(key,"Estado DM-i");
            case "sensor.getSlope()":return new Definition("Inclinação",null,Confidence.ALTA_CONFIANCA,Kind.ESTADO,eventDriven);
            case "statistic.getRemainingBatteryPower()":return confirmed(key,"SOC preciso (%)");
            case "statistic.getElecPercentageValue()":return confirmed(key,"Bateria (%)");
            case "statistic.getInstantFuelConValue()":return new Definition("Consumo instantâneo de combustível",null,Confidence.ALTA_CONFIANCA,Kind.ESTADO,eventDriven);
            case "statistic.getTotalMileageValue()":return confirmed(key,"Odômetro total (km)");
            case "statistic.getEVMileageValue()":return confirmed(key,"Odômetro EV (km)");
            case "statistic.getHEVMileageValue()":return confirmed(key,"Odômetro HEV (km)");
            case "statistic.getFuelDrivingRangeValue()":return confirmed(key,"Autonomia a combustível (km)");
            case "statistic.getFuelPercentageValue()":return confirmed(key,"Combustível (%)");
            case "charging.push.1105199115":
                return new Definition("Carga · 1105199115 (bruto)",null,Confidence.EXPERIMENTAL,Kind.INDETERMINADO,eventDriven);
            case "charging.push.1145045000":return confirmed(key,"Tensão HV (V)");
            case "charging.push.1145045016":return confirmed(key,"Corrente HV bateria (A)");
            case "charging.push.1186988040":return new Definition("Corrente motor de tração (A)",null,Confidence.ALTA_CONFIANCA,Kind.ESTADO,eventDriven);
            case "light.push.321912867":title="Seletor de farol";states=new String[]{null,"Desligado","AUTO","Lanternas","Farol baixo"};break;
            case "light.push.950009864":title="Lanterna dianteira";states=new String[]{"Desligada","Ligada"};break;
            case "light.push.950009866":title="Farol baixo";states=new String[]{"Desligado","Ligado"};break;
            case "bodywork.push.950009896":title="Lanterna traseira";states=new String[]{null,"Ligada","Desligada"};break;
            case "light.push.1340080142":
            case "light.push.1340080148":
                title=key.endsWith("142")?"DRL esquerdo":"DRL direito";
                states=new String[]{null,"Máximo","Reduzido"};break;
            case "light.push.950009900":
            case "light.getTurnLightFlashState()":
                title="Setas / Pisca-alerta";states=new String[]{null,"Desligado","Seta esquerda",null,"Seta direita",null,"Pisca-alerta"};break;
            case "light.push.321912876":
            case "light.getTurnLightState()":
                title="Alavanca de seta";states=new String[]{null,"Centro","Seta esq. leve","Seta esq. travada","Seta dir. leve","Seta dir. travada"};break;
            case "light.getReversingLightState()":title="Luz de ré";states=new String[]{null,"Ligada","Apagada"};break;
            case "light.push.950009874":case "light.getStopLightState()":title="Luz de freio";states=new String[]{null,"Ligada",null,"Apagada"};break;
            case "setting.push.592445488":title="Brilho do painel";break;
            case "setting.push.1196425250":title="Limpador dianteiro";break;
            case "ac.push.1077936164":
                return new Definition("A/C SYNC",new String[]{"SYNC","Independente"},Confidence.CONFIRMADO,Kind.ESTADO,eventDriven);
            case "ac.push.1314914314":
                return new Definition("Ventilação do A/C",new String[]{"Desligado","Ventilação"},Confidence.CONFIRMADO,Kind.ESTADO,eventDriven);
            case "ac.push.1127219248":
                return new Definition("Configuração do A/C frontal",null,Confidence.CONFIRMADO,Kind.CONFIGURACAO,eventDriven);
            case "ac.push.1077936144":
            case "ac.getAcStartState()":title="Ar-condicionado";states=new String[]{"Desligado","Ligado"};break;
            case "ac.push.1077936137":
            case "ac.getAcCompressorMode()":title="Compressor A/C";states=new String[]{"Desligado","Ligado"};break;
            case "ac.push.1077936146":
            case "ac.getAcControlMode()":title="Modo A/C";states=new String[]{"AUTO","Manual"};break;
            case "ac.push.1077936148":
            case "ac.getAcCycleMode()":title="Recirculação A/C";states=new String[]{"Externa","Interna"};break;
            case "ac.push.1077936156":
            case "ac.getAcWindLevel()":title="Ventilação A/C";break;
            case "ac.getAcVentilationState()":title="Ventilação";break;
            case "ac.getAcMaxCoolingState()":title="MAX A/C";break;
            case "ac.push.1077936152":case "ac.getAcWindMode()":title="Direção do ar";states=new String[]{null,"Rosto","Rosto + pés","Pés","Pés + para-brisa","Para-brisa","Todas as saídas","Rosto + para-brisa"};break;
            case "ac.getAcTemperatureControlMode()":title="A/C SYNC";states=new String[]{"Ligado","Independente"};break;
            case "setting.push.1313869840":
            case "setting.getInstrumentAcKeyType()":title="Botão físico A/C";break;
            case "gearbox.push.555745336":case "gearbox.getGearboxAutoModeType()":title="Marcha";states=new String[]{null,"P","R","N","D"};break;
            case "gearbox.getCurrentGear()":title="Marcha";states=new String[]{"N","R","D","P"};break;
            case "bodywork.push.300941320":title="Ângulo do volante (°)";break;
            case "bodywork.push.300941336":title="Velocidade do volante";break;
            case "energy.push.555745294":case "energy.getOperationMode()":title="Modo de condução";states=new String[]{null,"Normal/ECO","Sport"};break;
            case "energy.push.874512420":case "energy.getEnergyMode()":title="Energia";states=new String[]{"Inicial","EV","Só EV","HEV"};break;
            case "charging.push.1186988086":case "charging.push.-960495562":case "charging.getSocSaveSwitch()":title="Gestão SOC";states=new String[]{null,"AUTO","SAVE"};break;
            case "setting.getSOCConfig()":title="Gestão de SOC (AUTO/SAVE)";break;
            case "setting.push.873463848":case "setting.getSOCTarget()":title="Meta de SOC (%)";break;
            case "statistic.getSOCBatteryPercentage()":title="Bateria (%)";break;
            case "statistic.getElecDrivingRangeValue()":title="Autonomia elétrica (km)";break;
            case "audio.getVolume()":
            case "android.volumeMusic":title="Volume";break;
            case "audio.getNaviVolume()":title="Volume da navegação";break;
            case "audio.getMuteState()":
            case "android.musicMuted":title="Mudo";break;
            case "light.push.950009868":title="Farol alto";states=new String[]{"Desligado","Ligado"};break;
            case "light.push.985661476":title="DRL automático";states=new String[]{null,"Ligado","Desligado"};break;
            case "audio.push.1108344840":title="Volume";break;
            case "audio.push.1108344868":title="Volume de navegação";break;
            case "audio.push.1249906718":title="Botão de voz";states=new String[]{"Solto / inativo","Pressionado (Estado 1)","Pulso / Evento 2 (experimental)"};break;
            case "setting.push.1106247688":title="Motor da tela";states=new String[]{null,"Movendo","Parado"};break;
            case "setting.push.1106247692":title="Rotação da tela";states=new String[]{"Parado","Vertical","Horizontal"};break;
            case "setting.push.1106247694":title="Acionamento da rotação";break;
            case "setting.push.1175453710":title="Memória SAVE";states=new String[]{null,"Desligada","Ligada"};break;
            case "setting.push.-972029938":title="Memória SAVE online";states=new String[]{null,"Desligada","Ligada"};break;
            case "setting.push.873463842":title="Regeneração";states=new String[]{null,null,"Padrão","Alta"};break;
            case "setting.push.1074790408":title="Altura configurada da tampa (%)";break;
            case "bodywork.push.692060186":title="Tampa do porta-malas";states=new String[]{"Fechada","Aberta"};break;
            case "bodywork.push.1074790418":title="Motor esquerdo da tampa";states=new String[]{"Parado","Abrindo","Fechando"};break;
            case "bodywork.push.1074790454":title="Motor direito da tampa";states=new String[]{"Parado","Abrindo","Fechando"};break;
            case "doorlock.push.1196425224":title="Botão interno do porta-malas";break;
            case "bodywork.push.692060168":title="Porta do motorista";break;
            case "charging.push.1336934432":title="Tampa AC";break;
            case "setting.push.1196425228":title="Configuração da porta de recarga";break;
            case "gearbox.push.562036753":case "gearbox.getEPBState()":title="Freio de estacionamento";states=new String[]{null,"Desativado",null,"Ativado"};break;
            case "gearbox.push.89129008":case "gearbox.getParkBrakeSwitch()":title="Interruptor do freio de estacionamento";break;
            case "gearbox.push.692060194":case "gearbox.getBrakePedalState()":title="Pedal de freio";states=new String[]{"Solto","Pressionado"};break;
            case "setting.push.606076973":title="Estado do freio na VCU";break;
            case "speed.getAccelerateDeepness()":title="Curso do acelerador";break;
            case "speed.getFuelAccelerateDeepness()":title="Acelerador do motor térmico (bruto)";break;
            case "speed.getBrakeDeepness()":title="Curso do pedal";break;
            case "setting.push.315621408":case "setting.getVehicleState()":title="Estado do veículo (bruto)";break;
            case "ac.push.1077936168":case "ac.getTemprature(1)":title="Temperatura motorista (°C)";break;
            case "ac.push.1077936176":case "ac.getTemprature(2)":title="Temperatura passageiro (°C)";break;
            case "ac.push.1077936184":case "ac.getTemprature(4)":title="Temperatura externa (°C)";break;
            case "ac.push.1077936150":case "ac.getAcDefrostState(1)":title="Desembaçador frontal";states=new String[]{"Desligado","Ligado"};break;
            case "ac.push.1128267825":case "ac.getAcDefrostState(2)":title="Desembaçador traseiro";states=new String[]{"Desligado","Ligado"};break;
            case "ac.push.1033895944":case "ac.getQuickCleanAirState()":title="Purificação rápida";states=new String[]{null,"Ligada",null,"Desligada"};break;
            case "pm2p5.getPM2p5Value()":title="PM2.5 [canal 1, canal 2]";break;
            case "setting.push.1196425264":title="Limpador traseiro";break;
            case "setting.push.877658160":title="Autonomia experimental (bruto)";break;
            case "energy.push.874512424":title="Instrumento de energia 50 (bruto)";break;
            default:
                if(!key.matches("bodywork[.]getWindowOpenPercent[(][1-4][)]"))
                    return eventDriven?new Definition("",null,Confidence.DESCONHECIDO,Kind.INDETERMINADO,true):UNKNOWN;
                title="Vidro "+new String[]{"Motorista","Passageiro","Traseiro Esq.","Traseiro Dir."}[key.charAt(key.length()-2)-'1'];
        }
        Confidence confidence=Confidence.ALTA_CONFIANCA;
        if(key.startsWith("bodywork.getWindowOpenPercent("))confidence=Confidence.CONFIRMADO;
        switch(key){
            case "audio.getVolume()":case "android.volumeMusic":case "audio.push.1108344840":
            case "gearbox.getCurrentGear()":case "gearbox.getGearboxAutoModeType()":case "gearbox.push.555745336":
                confidence=Confidence.CONFIRMADO;break;
            case "charging.push.1336934432":
            case "setting.push.877658160":case "setting.push.315621408":case "setting.getVehicleState()":
            case "setting.push.1196425250":case "setting.push.1196425264":case "setting.push.1106247694":
            case "setting.push.606076973":case "setting.push.-972029938":case "setting.push.1196425228":
            case "setting.getInstrumentAcKeyType()":case "setting.push.1313869840":case "setting.getSOCConfig()":
            case "bodywork.push.692060168":case "doorlock.push.1196425224":case "energy.push.874512424":
            case "gearbox.push.89129008":case "gearbox.getParkBrakeSwitch()":case "pm2p5.getPM2p5Value()":
            case "audio.push.1249906718":case "speed.getFuelAccelerateDeepness()":
                confidence=Confidence.EXPERIMENTAL;break;
        }
        Kind kind=Kind.ESTADO;
        switch(key){
            case "setting.push.1074790408":case "setting.push.1196425228":case "setting.push.592445488":
            case "setting.push.1175453710":case "setting.push.-972029938":case "setting.push.873463842":
            case "setting.push.873463848":case "setting.getSOCTarget()":case "setting.getSOCConfig()":
            case "charging.push.-960495562":case "light.push.985661476":case "light.push.321912867":
            case "ac.push.1077936168":case "ac.push.1077936176":case "ac.getTemprature(1)":case "ac.getTemprature(2)":
                kind=Kind.CONFIGURACAO;break;
            case "gearbox.push.89129008":case "gearbox.getParkBrakeSwitch()":case "setting.push.1106247694":
            case "setting.getInstrumentAcKeyType()":case "setting.push.1313869840":case "doorlock.push.1196425224":
            case "light.push.321912876":case "light.getTurnLightState()":case "audio.push.1249906718":
                kind=Kind.COMANDO_OBSERVADO;break;
        }
        return new Definition(title,states,confidence,kind,eventDriven);
    }
}
