package com.bydmax.app;

final class EngineeringLabels {
    private static final String[] WINDOWS={"","Motorista","Passageiro","Traseiro Esq.","Traseiro Dir."};
    private static String provisional(String text){return text+" (provisório) · ";}
    static String label(String key,String raw){
        if(raw.equals("65535") || raw.equals("-10011") || raw.equals("-10013") || raw.equals("-2.147482645E9"))
            return "Indisponível · ";
        if(key.contains("getWindowOpenPercent(")){
            int i=Character.digit(key.charAt(key.length()-2),10);
            if(i>0 && i<=4)return "Vidro "+WINDOWS[i]+" · ";
        }
        if(key.contains("getTyrePressureValue"))return provisional("Pressão em kPa");
        if(key.contains("getDoorLockStatus"))return "Trava não confirmada · ";
        if(key.contains("getEngineSpeed") && raw.equals("8191"))return "RPM suspeita · ";
        String value=change(key,"",raw,null);
        return value.startsWith("[")?"":value+" · ";
    }

    static String base(String key){
        int split=key.indexOf('@');
        return split<0?key:key.substring(0,split);
    }

    static String change(String key,String old,String raw,EngineeringDecoder decoder){
        if(key.equals("Marcador"))return "● "+raw;
        String title;
        String[] states=null;
        switch(base(key)){
            case "light.push.321912867":title="Seletor de farol";states=new String[]{null,"Desligado","AUTO","Lanternas","Farol baixo"};break;
            case "light.push.950009864":title="Lanterna dianteira";states=new String[]{"Desligada","Ligada"};break;
            case "light.push.950009866":title="Farol baixo";states=new String[]{"Desligado","Ligado"};break;
            case "bodywork.push.950009896":title="Lanterna traseira";states=new String[]{null,"Ligada","Desligada"};break;
            case "light.push.1340080142":
            case "light.push.1340080148":
                title=base(key).endsWith("142")?"DRL esquerdo":"DRL direito";
                states=new String[]{null,"Máximo","Reduzido"};break;
            case "light.push.950009900":
            case "light.getTurnLightFlashState()":
                title="Setas / Pisca-alerta";states=new String[]{null,"Desligado","Seta esquerda",null,"Seta direita",null,"Pisca-alerta"};break;
            case "light.push.321912876":
            case "light.getTurnLightState()":
                title="Alavanca de seta";states=new String[]{null,"Centro","Seta esq. leve","Seta esq. travada","Seta dir. leve","Seta dir. travada"};break;
            case "light.getReversingLightState()":title="Luz de ré";states=new String[]{null,"Ligada","Apagada"};break;
            case "light.getStopLightState()":title="Luz de freio";states=new String[]{null,"Ligada",null,"Apagada"};break;
            case "setting.push.592445488":title="Brilho do painel";break;
            case "setting.push.1196425250":title="Limpador dianteiro";break;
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
            case "ac.getAcWindMode()":title="Direção do ar";states=new String[]{null,"Rosto","Rosto + pés","Pés","Pés + para-brisa","Para-brisa","Todas as saídas","Rosto + para-brisa"};break;
            case "ac.getAcTemperatureControlMode()":title="A/C SYNC";states=new String[]{"Ligado","Independente"};break;
            case "setting.push.1313869840":
            case "setting.getInstrumentAcKeyType()":title="Botão físico A/C";break;
            case "gearbox.getGearboxAutoModeType()":title="Marcha";states=new String[]{null,"P","R","N","D"};break;
            case "gearbox.getCurrentGear()":title="Marcha";states=new String[]{"N","R","D","P"};break;
            case "bodywork.push.300941320":title="Ângulo do volante (°)";break;
            case "bodywork.push.300941336":title="Velocidade do volante";break;
            case "charging.push.1145045016":title="Corrente de carga (A)";break;
            case "energy.getOperationMode()":title="Modo de condução (código)";break;
            case "energy.getEnergyMode()":title="Modo EV/HEV (código)";break;
            case "charging.getSocSaveSwitch()":title="Modo SAVE (chave)";break;
            case "setting.getSOCConfig()":title="Gestão de SOC (AUTO/SAVE)";break;
            case "setting.getSOCTarget()":title="Meta de SOC (%)";break;
            case "statistic.getSOCBatteryPercentage()":title="Bateria (%)";break;
            case "statistic.getElecDrivingRangeValue()":title="Autonomia elétrica (km)";break;
            case "audio.getVolume()":
            case "android.volumeMusic":title="Volume";break;
            case "audio.getNaviVolume()":title="Volume da navegação";break;
            case "audio.getMuteState()":
            case "android.musicMuted":title="Mudo";old=mute(old);raw=mute(raw);break;
            default:
                if(key.contains("getWindowOpenPercent(")){
                    int i=Character.digit(key.charAt(key.length()-2),10);
                    if(i>0 && i<=4 && old.isEmpty())return "Vidro "+WINDOWS[i]+": "+raw+"%";
                    if(i>0 && i<=4)try{
                        int a=Integer.parseInt(old),b=Integer.parseInt(raw);
                        if(a>=0 && b>=0 && a<=100 && b<=100)
                            return "Vidro "+WINDOWS[i]+": "+a+"% → "+b+"% · "+(b>a?"abrindo":"fechando");
                    }catch(NumberFormatException ignored){}
                }
                int pos=key.indexOf(".push.");
                title="[DESCONHECIDO] "+key;
                if(pos>=0 && decoder!=null){
                    String id=key.substring(pos+6).split("@")[0];
                    try{
                        String name=decoder.names.get(Integer.parseInt(id));
                        if(name!=null)title="[NOVO] "+name+" · "+key;
                    }catch(NumberFormatException ignored){}
                }
        }
        return title+": "+(old.isEmpty()?"":state(old,states)+" → ")+state(raw,states);
    }
    private static String mute(String value){
        return value.equals("true")?"Ligado":value.equals("false")?"Desligado":value;
    }
    private static String state(String value,String[] states){
        if(states!=null)try{
            int i=Integer.parseInt(value);
            if(i>=0 && i<states.length && states[i]!=null)return states[i];
        }catch(NumberFormatException ignored){}
        return value;
    }
}
